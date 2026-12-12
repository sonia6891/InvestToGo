package com.sonia.etftogo.battle.nearby

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.sonia.etftogo.core.game.FaceToFace
import com.sonia.etftogo.core.game.FaceToFaceFraming
import com.sonia.etftogo.core.game.FaceToFaceMessage
import com.sonia.etftogo.core.game.FaceToFaceReassembler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.floor

/**
 * 面對面對戰 over Bluetooth LE (design 2026-12-08 §5.3), the same protocol and UUIDs as iPhone's `BluetoothNearbyLink`,
 * so an Android phone and an iPhone can play each other:
 *
 * - The host (A) is a peripheral: one service (`FaceToFace.serviceUUID`) with 給房間 (`toHostUUID`, write) and 給加入者
 *   (`toGuestUUID`, notify, with its 0x2902 descriptor), advertised with the service UUID and the 4-digit room number
 *   as the local name. Android can only advertise the adapter's own name, so while a room waits for its guest the
 *   phone's Bluetooth name is the room number; it is put back the moment the guest is in or the room closes, and on
 *   the next visit to 面對面對戰 should the app have been killed first ([restoreLeftoverName]). The first central to
 *   subscribe to 給加入者 is the opponent; any later one gets a single `busy`.
 * - The guest (B) is a central: it scans for the service only, lists the rooms whose local name is a room number,
 *   connects to the one picked, asks for an MTU of 185 (20-byte pieces when that fails) and turns on 給加入者's
 *   notifications; `Connected` follows once they are on.
 * - Every message goes with its 4-byte length in front, cut to the connection's MTU − 3, one piece at a time: the
 *   host's next notification waits for `onNotificationSent`, the guest's next write for the previous write's answer.
 *
 * Nothing is asked of the radio before a room is opened or looked for. Events reach `onEvent` on the main thread, one
 * per hop; after [close] nothing more is reported. Going to the background drops a connection, as on iPhone.
 */
@SuppressLint("MissingPermission")
class BluetoothNearbyLink(context: Context, private val scope: CoroutineScope = MainScope()) : NearbyLink {
    override var onEvent: ((NearbyEvent) -> Unit)? = null

    private enum class Role { IDLE, HOSTING, BROWSING, JOINING, JOINED }

    companion object {
        val serviceID: UUID = UUID.fromString(FaceToFace.serviceUUID)
        val toHostID: UUID = UUID.fromString(FaceToFace.toHostUUID)
        val toGuestID: UUID = UUID.fromString(FaceToFace.toGuestUUID)
        /** Client Characteristic Configuration, where a central turns notifications on. */
        val cccdID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val roomExpiryMs = 6_000L
        private const val joinTimeoutMs = 15_000L
        /** What the guest asks for (design §5.3); 23 (20-byte pieces) when the phone across does not agree. */
        const val requestedMtu = 185
        private const val defaultMtu = 23
        private const val prefs = "face-to-face-bluetooth"
        private const val savedNameKey = "originalName"

        /** The runtime permissions a room needs: 附近的裝置 on Android 12+, location for scanning before that. */
        fun permissions(host: Boolean): List<String> = if (Build.VERSION.SDK_INT >= 31) {
            listOf(Manifest.permission.BLUETOOTH_CONNECT, if (host) Manifest.permission.BLUETOOTH_ADVERTISE else Manifest.permission.BLUETOOTH_SCAN)
        } else if (host) emptyList() else listOf(Manifest.permission.ACCESS_FINE_LOCATION)

        /** Every permission either kind of room could need, asked together so one answer covers both. */
        fun allPermissions(): List<String> = if (Build.VERSION.SDK_INT >= 31) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
        } else listOf(Manifest.permission.ACCESS_FINE_LOCATION)

        fun granted(context: Context, host: Boolean): Boolean =
            permissions(host).all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

        /** RSSI rounded down to a multiple of 10 dB (-47 is -50, -40 stays -40). */
        fun bucket(rssi: Int): Int = floor(rssi / 10.0).toInt() * 10

        /** A Bluetooth name left as a room number by a host that never closed (the app was killed): put back. */
        fun restoreLeftoverName(context: Context) {
            val store = context.getSharedPreferences(prefs, Context.MODE_PRIVATE)
            val saved = store.getString(savedNameKey, null) ?: return
            if (!granted(context, host = true)) return
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
            try {
                if (adapter.isEnabled && FaceToFace.roomCode(adapter.name ?: "")) adapter.setName(saved)
                if (adapter.isEnabled) store.edit().remove(savedNameKey).apply()
            } catch (_: SecurityException) {}
        }
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val manager: BluetoothManager? = app.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = manager?.adapter
    private val inbox = EventInbox(scope) { onEvent?.invoke(it) }

    private var role = Role.IDLE
    private var closed = false
    private var lost = false
    private var lastRadio: NearbyRadio? = null
    private var reassembler = FaceToFaceReassembler()
    private var stateReceiver: BroadcastReceiver? = null

    // Host (peripheral)
    private var roomCode = ""
    private var server: BluetoothGattServer? = null
    private var toGuest: BluetoothGattCharacteristic? = null
    private var advertising = false
    private var originalName: String? = null
    private var opponent: BluetoothDevice? = null
    private val turnedAway = HashSet<String>()
    private val mtus = HashMap<String, Int>()
    private val notifications = ArrayDeque<Pair<ByteArray, BluetoothDevice>>()
    private var notifying = false
    private val preparedWrites = HashMap<String, ByteArray>()
    private var renameJob: Job? = null

    // Guest (central)
    private data class Found(val device: BluetoothDevice, val room: NearbyRoom, val seen: Long, val order: Int)
    private val found = HashMap<String, Found>()
    private var nextOrder = 0
    private var listed: List<NearbyRoom>? = null
    private var scanning = false
    private var pruneJob: Job? = null
    private var joinJob: Job? = null
    private var gatt: BluetoothGatt? = null
    private var mtu = defaultMtu
    private var discovering = false
    private var toHost: BluetoothGattCharacteristic? = null
    private val writes = ArrayDeque<ByteArray>()
    private var writing = false
    private val early = ArrayList<ByteArray>()

    // MARK: NearbyLink

    override fun host(roomCode: String) {
        if (closed || role != Role.IDLE) return
        role = Role.HOSTING
        this.roomCode = roomCode
        watchRadio()
        if (reportRadio(host = true) != NearbyRadio.ON) return
        guard { startHosting() }
    }

    override fun browse() {
        if (closed || role != Role.IDLE) return
        role = Role.BROWSING
        watchRadio()
        if (reportRadio(host = false) != NearbyRadio.ON) return
        guard { startScanning() }
    }

    override fun join(room: NearbyRoom) {
        if (closed || lost || role != Role.BROWSING) return
        val entry = found[room.id]
        if (adapter?.isEnabled != true || entry == null) { lose(); return }
        role = Role.JOINING
        stopScanning()
        guard {
            gatt = entry.device.connectGatt(app, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            if (gatt == null) lose()
        }
        joinJob = scope.launch {
            delay(joinTimeoutMs)
            if (role == Role.JOINING) lose()
        }
    }

    override fun send(message: ByteArray) {
        if (closed || lost) return
        when (role) {
            Role.HOSTING -> {
                val device = opponent ?: return
                for (chunk in FaceToFaceFraming.chunks(message, chunkSize(device))) notifications.addLast(chunk to device)
                pumpNotifications()
            }
            Role.JOINED -> {
                FaceToFaceFraming.chunks(message, mtu - 3).forEach { writes.addLast(it) }
                pumpWrites()
            }
            else -> {}
        }
    }

    override fun close() {
        if (closed) return
        // What is still queued (a last `bye`) gets one try before the connection goes.
        if (!lost) guard {
            if (role == Role.HOSTING) {
                val s = server
                val c = toGuest
                if (s != null && c != null) while (notifications.isNotEmpty()) {
                    val (chunk, d) = notifications.removeFirst()
                    notify(s, d, c, chunk)
                }
            } else if (role == Role.JOINED) {
                val g = gatt
                val c = toHost
                if (g != null && c != null) while (writes.isNotEmpty()) write(g, c, writes.removeFirst())
            }
        }
        tearDown()
        closed = true
        inbox.close()
    }

    override fun enteredBackground() {
        if (closed || lost) return
        if (opponent != null || role == Role.JOINING || role == Role.JOINED) lose()
    }

    // MARK: Radio

    private fun radioNow(host: Boolean): NearbyRadio {
        val a = adapter
        if (a == null || !app.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) return NearbyRadio.UNSUPPORTED
        if (!granted(app, host)) return NearbyRadio.UNAUTHORIZED
        return if (a.isEnabled) NearbyRadio.ON else NearbyRadio.OFF
    }

    private fun reportRadio(host: Boolean): NearbyRadio = radioNow(host).also { report(it) }

    private fun report(radio: NearbyRadio) {
        if (radio == lastRadio) return
        lastRadio = radio
        post(NearbyEvent.Radio(radio))
    }

    private fun watchRadio() {
        if (stateReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (closed || lost) return
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                    BluetoothAdapter.STATE_OFF -> {
                        report(NearbyRadio.OFF)
                        if (opponent != null || role == Role.JOINING || role == Role.JOINED) lose()
                    }
                    BluetoothAdapter.STATE_ON -> report(NearbyRadio.ON)
                }
            }
        }
        stateReceiver = receiver
        // A system broadcast: delivered to a not-exported receiver as well.
        ContextCompat.registerReceiver(app, receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** A permission taken away mid-room: the same as never having had it. */
    private inline fun guard(block: () -> Unit) {
        try { block() } catch (_: SecurityException) { report(NearbyRadio.UNAUTHORIZED) }
    }

    // MARK: Host

    private fun startHosting() {
        val a = adapter ?: return
        if (a.bluetoothLeAdvertiser == null || !a.isMultipleAdvertisementSupported) { post(NearbyEvent.CannotHost); return }
        val toHostChar = BluetoothGattCharacteristic(toHostID, BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE)
        val toGuestChar = BluetoothGattCharacteristic(toGuestID, BluetoothGattCharacteristic.PROPERTY_NOTIFY, BluetoothGattCharacteristic.PERMISSION_READ)
        toGuestChar.addDescriptor(BluetoothGattDescriptor(cccdID, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
        val service = BluetoothGattService(serviceID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(toHostChar)
        service.addCharacteristic(toGuestChar)
        toGuest = toGuestChar
        val s = manager?.openGattServer(app, serverCallback)
        if (s == null) { post(NearbyEvent.CannotHost); return }
        server = s
        if (!s.addService(service)) post(NearbyEvent.CannotHost)
    }

    /** The room number becomes the Bluetooth name (kept to be put back), then the room is advertised. */
    private fun renameAndAdvertise() {
        val a = adapter ?: return
        val current = a.name
        if (current != roomCode) {
            originalName = current
            app.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().putString(savedNameKey, current).apply()
            a.setName(roomCode)
        }
        renameJob = scope.launch {
            // setName works in the background; the advertisement carries whatever name the adapter has when it starts.
            var waited = 0
            while (isActive && waited < 3_000 && runCatching { a.name }.getOrNull() != roomCode) { delay(100); waited += 100 }
            if (closed || lost || role != Role.HOSTING || opponent != null) return@launch
            guard { startAdvertising() }
        }
    }

    private fun startAdvertising() {
        val advertiser = adapter?.bluetoothLeAdvertiser ?: run { post(NearbyEvent.CannotHost); return }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .build()
        // The service UUID (16 bytes) fills most of the 31-byte packet, so the name goes in the scan response.
        val data = AdvertiseData.Builder().addServiceUuid(ParcelUuid(serviceID)).build()
        val response = AdvertiseData.Builder().setIncludeDeviceName(true).build()
        advertiser.startAdvertising(settings, data, response, advertiseCallback)
        advertising = true
    }

    private fun stopAdvertising() {
        renameJob?.cancel()
        renameJob = null
        if (advertising) guard { adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback) }
        advertising = false
    }

    private fun restoreName() {
        val original = originalName ?: return
        originalName = null
        guard {
            val a = adapter
            if (a != null && a.isEnabled) {
                if (a.name == roomCode) a.setName(original)
                app.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().remove(savedNameKey).apply()
            }
        }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            main.post {
                if (closed || lost || errorCode == ADVERTISE_FAILED_ALREADY_STARTED) return@post
                advertising = false
                post(NearbyEvent.CannotHost)
            }
        }
    }

    private fun chunkSize(device: BluetoothDevice): Int = (mtus[device.address] ?: defaultMtu) - 3

    private fun subscribed(device: BluetoothDevice) {
        val current = opponent
        if (current != null) {
            // The room is taken: one `busy`, then this central is ignored.
            if (device.address == current.address || !turnedAway.add(device.address)) return
            for (chunk in FaceToFaceFraming.chunks(FaceToFaceMessage.Busy.encoded(), chunkSize(device))) notifications.addLast(chunk to device)
            pumpNotifications()
            return
        }
        opponent = device
        // Nobody else should find a full room; the phone's own name comes back now.
        stopAdvertising()
        restoreName()
        post(NearbyEvent.Connected)
    }

    private fun notify(s: BluetoothGattServer, device: BluetoothDevice, c: BluetoothGattCharacteristic, chunk: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            s.notifyCharacteristicChanged(device, c, false, chunk) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                c.value = chunk
                s.notifyCharacteristicChanged(device, c, false)
            }
        }

    private fun pumpNotifications() {
        if (notifying) return
        val s = server ?: return
        val c = toGuest ?: return
        val (chunk, device) = notifications.firstOrNull() ?: return
        guard {
            if (notify(s, device, c, chunk)) {
                notifications.removeFirst()
                notifying = true
            } else {
                // The stack is busy: try again shortly.
                scope.launch { delay(30); if (!closed && !lost) pumpNotifications() }
            }
        }
    }

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            main.post {
                if (closed || lost || role != Role.HOSTING) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) post(NearbyEvent.CannotHost) else guard { renameAndAdvertise() }
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            main.post {
                if (closed || lost || newState != BluetoothProfile.STATE_DISCONNECTED) return@post
                if (opponent?.address == device.address) lose()
                else notifications.removeAll { it.second.address == device.address }
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            main.post { mtus[device.address] = mtu }
        }

        override fun onDescriptorReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) {
            val on = opponent?.address == device.address
            guard {
                server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0,
                    if (on) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
            }
        }

        override fun onDescriptorWriteRequest(device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor, preparedWrite: Boolean,
                                              responseNeeded: Boolean, offset: Int, value: ByteArray?) {
            if (responseNeeded) guard { server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, value) }
            if (descriptor.uuid != cccdID || descriptor.characteristic?.uuid != toGuestID) return
            val enabled = value != null && value.isNotEmpty() && (value[0].toInt() and 0x03) != 0
            main.post {
                if (closed || lost || role != Role.HOSTING) return@post
                if (enabled) subscribed(device)
                else if (opponent?.address == device.address) lose()
                else notifications.removeAll { it.second.address == device.address }
            }
        }

        override fun onCharacteristicWriteRequest(device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
                                                  preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?) {
            if (characteristic.uuid != toHostID) {
                if (responseNeeded) guard { server?.sendResponse(device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, 0, null) }
                return
            }
            // Every write is answered, so no central is left waiting; only the opponent's are read.
            if (responseNeeded) guard { server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value) }
            val bytes = value ?: return
            main.post {
                if (closed || lost || opponent?.address != device.address) return@post
                if (preparedWrite) {
                    val held = preparedWrites[device.address] ?: ByteArray(0)
                    val grown = if (held.size < offset + bytes.size) held.copyOf(offset + bytes.size) else held
                    bytes.copyInto(grown, offset)
                    preparedWrites[device.address] = grown
                } else take(bytes)
            }
        }

        override fun onExecuteWrite(device: BluetoothDevice, requestId: Int, execute: Boolean) {
            guard { server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null) }
            main.post {
                val held = preparedWrites.remove(device.address)
                if (closed || lost || !execute || held == null || opponent?.address != device.address) return@post
                take(held)
            }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            main.post {
                notifying = false
                if (closed || lost) return@post
                pumpNotifications()
            }
        }
    }

    // MARK: Guest

    private fun startScanning() {
        val scanner = adapter?.bluetoothLeScanner ?: run { report(NearbyRadio.OFF); return }
        val filters = listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(serviceID)).build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(filters, settings, scanCallback)
        scanning = true
        listRooms()
        pruneJob?.cancel()
        pruneJob = scope.launch {
            while (isActive) {
                delay(2_000)
                pruneRooms()
            }
        }
    }

    private fun stopScanning() {
        pruneJob?.cancel()
        pruneJob = null
        if (scanning) guard { if (adapter?.isEnabled == true) adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        scanning = false
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName
            val rssi = result.rssi
            val device = result.device
            main.post { discovered(device, name, rssi) }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            for (r in results) onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, r)
        }
    }

    private fun discovered(device: BluetoothDevice, name: String?, rssi: Int) {
        if (closed || lost || role != Role.BROWSING) return
        if (name == null || !FaceToFace.roomCode(name)) return
        val id = device.address
        val known = found[id]
        // 127 means the strength could not be read: keep the last one.
        val signal = if (rssi == 127) (known?.room?.signal ?: -100) else bucket(rssi)
        val order = known?.order ?: nextOrder++
        found[id] = Found(device, NearbyRoom(id, name, signal), System.currentTimeMillis(), order)
        listRooms()
    }

    private fun pruneRooms() {
        if (closed || lost || role != Role.BROWSING) return
        val now = System.currentTimeMillis()
        found.entries.removeAll { now - it.value.seen >= roomExpiryMs }
        listRooms()
    }

    /** Stronger signal (10 dB steps) first, then in the order first heard; posted only when the list really changed. */
    private fun listRooms() {
        val rooms = found.values.sortedWith(compareByDescending<Found> { it.room.signal }.thenBy { it.order }).map { it.room }
        val last = listed
        if (last != null && last.map { it.id } == rooms.map { it.id } && last.map { it.code } == rooms.map { it.code }) return
        listed = rooms
        post(NearbyEvent.Rooms(rooms))
    }

    private fun write(g: BluetoothGatt, c: BluetoothGattCharacteristic, chunk: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, chunk, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                c.value = chunk
                g.writeCharacteristic(c)
            }
        }

    private fun pumpWrites() {
        if (role != Role.JOINED || writing) return
        val g = gatt ?: return
        val c = toHost ?: return
        val chunk = writes.firstOrNull() ?: return
        guard {
            if (write(g, c, chunk)) {
                writes.removeFirst()
                writing = true
            } else {
                scope.launch { delay(30); if (!closed && !lost) pumpWrites() }
            }
        }
    }

    private fun discover(g: BluetoothGatt) {
        if (discovering) return
        discovering = true
        guard { if (!g.discoverServices()) lose() }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                if (closed || lost || g != gatt) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS && role == Role.JOINING) {
                    guard { if (!g.requestMtu(requestedMtu)) discover(g) }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                    lose()
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            main.post {
                if (closed || lost || g != gatt) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) this@BluetoothNearbyLink.mtu = mtu
                if (role == Role.JOINING) discover(g)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            main.post {
                if (closed || lost || g != gatt || role != Role.JOINING) return@post
                val service = g.getService(serviceID)
                val host = service?.getCharacteristic(toHostID)
                val guest = service?.getCharacteristic(toGuestID)
                val cccd = guest?.getDescriptor(cccdID)
                if (status != BluetoothGatt.GATT_SUCCESS || host == null || guest == null || cccd == null) { lose(); return@post }
                toHost = host
                guard {
                    g.setCharacteristicNotification(guest, true)
                    val ok = if (Build.VERSION.SDK_INT >= 33) {
                        g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        run {
                            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            g.writeDescriptor(cccd)
                        }
                    }
                    if (!ok) lose()
                }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            main.post {
                if (closed || lost || g != gatt || role != Role.JOINING || descriptor.uuid != cccdID) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) { lose(); return@post }
                role = Role.JOINED
                joinJob?.cancel()
                joinJob = null
                post(NearbyEvent.Connected)
                for (message in early) post(NearbyEvent.Received(message))
                early.clear()
                pumpWrites()
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid != toGuestID) return
            val copy = value.copyOf()
            main.post { if (!closed && !lost && g == gatt) take(copy) }
        }

        @Deprecated("Android 12L and lower only")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= 33) return
            val value = characteristic.value ?: return
            onCharacteristicChanged(g, characteristic, value)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            main.post {
                if (closed || lost || g != gatt || characteristic.uuid != toHostID) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) { lose(); return@post }
                writing = false
                pumpWrites()
            }
        }

        override fun onServiceChanged(g: BluetoothGatt) {
            // The host closed its room (its service went away).
            main.post { if (!closed && !lost && g == gatt) lose() }
        }
    }

    // MARK: Both

    /** Bytes from the other phone: each completed message is posted; a declared length over the limit ends it all. */
    private fun take(bytes: ByteArray) {
        val messages = try { reassembler.append(bytes) } catch (_: FaceToFaceReassembler.TooLong) { lose(); return }
        for (m in messages) if (role == Role.JOINING) early += m else post(NearbyEvent.Received(m))
    }

    /** The connection (or the join) is gone: everything stops and `Disconnected` is posted once. */
    private fun lose() {
        if (closed || lost) return
        lost = true
        tearDown()
        post(NearbyEvent.Disconnected)
    }

    private fun tearDown() {
        pruneJob?.cancel(); pruneJob = null
        joinJob?.cancel(); joinJob = null
        stopAdvertising()
        guard {
            server?.let { s ->
                opponent?.let { s.cancelConnection(it) }
                s.clearServices()
                s.close()
            }
        }
        restoreName()
        stopScanning()
        guard { gatt?.let { it.disconnect(); it.close() } }
        server = null; toGuest = null; opponent = null
        turnedAway.clear(); mtus.clear(); notifications.clear(); notifying = false; preparedWrites.clear()
        found.clear(); gatt = null; toHost = null
        writes.clear(); writing = false; early.clear(); discovering = false
        reassembler = FaceToFaceReassembler()
        stateReceiver?.let { runCatching { app.unregisterReceiver(it) } }
        stateReceiver = null
    }

    private fun post(event: NearbyEvent) { if (!closed) inbox.post(event) }
}
