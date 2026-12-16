import CoreBluetooth
import Foundation
import UIKit

/// 面對面對戰 over Bluetooth LE (design 2026-12-08 §5.3). Android speaks the same protocol over the same UUIDs, so the
/// shape here is fixed:
///
/// - The host (A) is a peripheral: one service (`FaceToFace.serviceUUID`) with 給房間 (`toHostUUID`, write) and 給加入者
///   (`toGuestUUID`, notify), advertised with the service UUID and the 4-digit room number as the local name. The
///   first central to subscribe to 給加入者 is the opponent; any later one gets a single `busy` and is otherwise ignored.
/// - The guest (B) is a central: it scans for the service only, lists the rooms whose local name is a room number,
///   connects to the one picked and turns on 給加入者's notifications; `.connected` follows once they are on.
/// - Every message goes with its 4-byte length in front, cut to what the connection carries
///   (`FaceToFaceFraming.chunks`), one piece at a time: the host's next notification waits for
///   `peripheralManagerIsReady(toUpdateSubscribers:)` when the queue is full, the guest's next write for the previous
///   write's response. Each side puts the pieces back together (`FaceToFaceReassembler`); a declared length over the
///   limit ends the connection.
///
/// The managers are made when a room is opened or looked for, never before, so iOS asks for Bluetooth only then. They
/// call back on the main queue, so every delegate method steps onto the main actor with `MainActor.assumeIsolated`.
/// Events reach `onEvent` later on the main actor, one per hop, as `MemoryNearbyLink` delivers them; after `close()`
/// nothing more is reported. Going to the background drops a connection (§5.3: back in front, 「連線中斷了」).
@MainActor final class BluetoothNearbyLink: NSObject, NearbyLink {
    var onEvent: ((NearbyEvent) -> Void)?

    private enum Role: Equatable { case idle, hosting, browsing, joining, joined }

    private static let serviceID = CBUUID(string: FaceToFace.serviceUUID)
    private static let toHostID = CBUUID(string: FaceToFace.toHostUUID)
    private static let toGuestID = CBUUID(string: FaceToFace.toGuestUUID)
    /// A room not heard from for this long is taken off the list.
    private static let roomExpiry: TimeInterval = 6
    /// A join that has not reached `.connected` by then has failed.
    private static let joinTimeout: TimeInterval = 15

    private var role: Role = .idle
    /// `close()` was called: nothing more happens.
    private var closed = false
    /// The connection (or the join) ended and `.disconnected` was posted: everything else is ignored until `close()`.
    private var lost = false
    private var lastRadio: NearbyRadio?
    private var reassembler = FaceToFaceReassembler()
    private var backgroundObserver: NSObjectProtocol?

    // Host (peripheral)
    private var peripheralManager: CBPeripheralManager?
    private var roomCode = ""
    private var service: CBMutableService?
    private var toGuest: CBMutableCharacteristic?
    private var serviceAdded = false
    private var opponent: CBCentral?
    /// Centrals that subscribed after the opponent and were sent `busy`.
    private var turnedAway: Set<UUID> = []
    /// Notifications waiting to go, oldest first, each to one central.
    private var notifications: [(chunk: Data, central: CBCentral)] = []

    // Guest (central)
    private var centralManager: CBCentralManager?
    /// Rooms in reach by peripheral id: `order` is when the room was first heard (it keeps the list steady).
    private var found: [String: (peripheral: CBPeripheral, room: NearbyRoom, seen: Date, order: Int)] = [:]
    private var nextOrder = 0
    private var listed: [NearbyRoom]?
    private var pruneTask: Task<Void, Never>?
    private var joinTask: Task<Void, Never>?
    private var peripheral: CBPeripheral?
    private var toHost: CBCharacteristic?
    private var toGuestRemote: CBCharacteristic?
    /// Writes waiting to go, oldest first; `writing` while one waits for its response.
    private var writes: [Data] = []
    private var writing = false
    /// Messages that came before the notifications were confirmed on: handed over right after `.connected`.
    private var early: [Data] = []

    /// Events waiting to reach `onEvent`, oldest first.
    private var inbox: [NearbyEvent] = []
    private var delivering = false

    // MARK: NearbyLink

    func host(roomCode: String) {
        guard !closed, role == .idle else { return }
        role = .hosting
        self.roomCode = roomCode
        watchBackground()
        expectPermissionAlert()
        peripheralManager = CBPeripheralManager(delegate: self, queue: .main)
    }

    func browse() {
        guard !closed, role == .idle else { return }
        role = .browsing
        watchBackground()
        expectPermissionAlert()
        centralManager = CBCentralManager(delegate: self, queue: .main)
    }

    /// The first time, iOS asks for Bluetooth as the manager starts: that alert makes the scene inactive with the app
    /// behind it, so the App 上鎖 cover must not flash there.
    private func expectPermissionAlert() {
        if CBManager.authorization == .notDetermined { AppLock.shared.expectSystemPrompt(within: 30) }
    }

    func join(_ room: NearbyRoom) {
        guard !closed, !lost, role == .browsing else { return }
        guard let central = centralManager, central.state == .poweredOn, let entry = found[room.id] else {
            lose()
            return
        }
        role = .joining
        stopScanning()
        peripheral = entry.peripheral
        entry.peripheral.delegate = self
        central.connect(entry.peripheral, options: nil)
        let nanoseconds = UInt64(Self.joinTimeout * 1_000_000_000)
        joinTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: nanoseconds)
            guard !Task.isCancelled, let self, self.role == .joining else { return }
            self.lose()
        }
    }

    func send(_ message: Data) {
        guard !closed, !lost else { return }
        switch role {
        case .hosting:
            guard let opponent else { return }
            for chunk in FaceToFaceFraming.chunks(message, size: opponent.maximumUpdateValueLength) {
                notifications.append((chunk, opponent))
            }
            pumpNotifications()
        case .joined:
            guard let peripheral else { return }
            // ATT MTU - 3, so each piece is one plain write: Android hosts never have to handle prepared (long) writes.
            writes += FaceToFaceFraming.chunks(message, size: peripheral.maximumWriteValueLength(for: .withoutResponse))
            pumpWrites()
        case .idle, .browsing, .joining:
            break
        }
    }

    func close() {
        guard !closed else { return }
        // What is still queued (a last `bye`) gets one try before the connection goes; it may or may not arrive.
        if !lost {
            pumpNotifications()
            if role == .joined, let peripheral, let toHost {
                for chunk in writes { peripheral.writeValue(chunk, for: toHost, type: .withResponse) }
                writes.removeAll()
            }
        }
        tearDown()
        closed = true
        inbox.removeAll()
    }

    // MARK: Host

    private func hostStateChanged(_ manager: CBPeripheralManager) {
        guard !closed, !lost, manager === peripheralManager else { return }
        report(manager.state)
        guard manager.state == .poweredOn else {
            // The system dropped the service; it is added again if the radio comes back before anyone joined.
            serviceAdded = false
            if opponent != nil { lose() }
            return
        }
        guard !serviceAdded, opponent == nil else { return }
        let toHost = CBMutableCharacteristic(type: Self.toHostID, properties: [.write], value: nil,
                                             permissions: [.writeable])
        let toGuest = CBMutableCharacteristic(type: Self.toGuestID, properties: [.notify], value: nil,
                                              permissions: [.readable])
        let service = CBMutableService(type: Self.serviceID, primary: true)
        service.characteristics = [toHost, toGuest]
        self.service = service
        self.toGuest = toGuest
        serviceAdded = true
        manager.removeAllServices()
        manager.add(service)
    }

    private func hostAdded(_ manager: CBPeripheralManager, failed: Bool) {
        guard !closed, !lost, manager === peripheralManager else { return }
        if failed {
            post(.cannotHost)
            return
        }
        manager.startAdvertising([
            CBAdvertisementDataServiceUUIDsKey: [Self.serviceID],
            CBAdvertisementDataLocalNameKey: roomCode,
        ])
    }

    private func hostAdvertising(_ manager: CBPeripheralManager, failed: Bool) {
        guard !closed, !lost, manager === peripheralManager, failed else { return }
        post(.cannotHost)
    }

    private func hostSubscribed(_ manager: CBPeripheralManager, central: CBCentral, to characteristic: CBCharacteristic) {
        guard !closed, !lost, manager === peripheralManager, characteristic.uuid == Self.toGuestID else { return }
        if let opponent {
            // The room is taken: one `busy`, then this central is ignored.
            guard central.identifier != opponent.identifier, !turnedAway.contains(central.identifier) else { return }
            turnedAway.insert(central.identifier)
            let busy = FaceToFaceMessage.busy.encoded()
            for chunk in FaceToFaceFraming.chunks(busy, size: central.maximumUpdateValueLength) {
                notifications.append((chunk, central))
            }
            pumpNotifications()
            return
        }
        opponent = central
        // Nobody else should find a full room.
        if manager.isAdvertising { manager.stopAdvertising() }
        post(.connected)
    }

    private func hostUnsubscribed(_ manager: CBPeripheralManager, central: CBCentral) {
        guard !closed, !lost, manager === peripheralManager else { return }
        if let opponent, opponent.identifier == central.identifier {
            lose()
        } else {
            notifications.removeAll { $0.central.identifier == central.identifier }
        }
    }

    private func hostReceived(_ manager: CBPeripheralManager, requests: [CBATTRequest]) {
        guard !closed, manager === peripheralManager, let first = requests.first else { return }
        guard requests.allSatisfy({ $0.characteristic.uuid == Self.toHostID }) else {
            manager.respond(to: first, withResult: .requestNotSupported)
            return
        }
        // Every write is answered, so no central is left waiting; only the opponent's are read.
        manager.respond(to: first, withResult: .success)
        guard !lost, let opponent, first.central.identifier == opponent.identifier else { return }
        for request in requests.sorted(by: { $0.offset < $1.offset }) {
            guard let value = request.value else { continue }
            take(value)
            if closed || lost { return }
        }
    }

    private func hostReady(_ manager: CBPeripheralManager) {
        guard !closed, !lost, manager === peripheralManager else { return }
        pumpNotifications()
    }

    private func pumpNotifications() {
        guard let manager = peripheralManager, let toGuest else { return }
        while let next = notifications.first {
            guard manager.updateValue(next.chunk, for: toGuest, onSubscribedCentrals: [next.central]) else {
                // The queue is full: `peripheralManagerIsReady(toUpdateSubscribers:)` calls again.
                return
            }
            notifications.removeFirst()
        }
    }

    // MARK: Guest

    private func guestStateChanged(_ manager: CBCentralManager) {
        guard !closed, !lost, manager === centralManager else { return }
        report(manager.state)
        guard manager.state == .poweredOn else {
            if role == .joining || role == .joined {
                lose()
            } else {
                stopScanning()
                found.removeAll()
                listRooms()
            }
            return
        }
        guard role == .browsing, !manager.isScanning else { return }
        // Duplicates on, so each room's signal stays current and a room that went away can be taken off the list.
        manager.scanForPeripherals(withServices: [Self.serviceID],
                                   options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
        listRooms()
        pruneTask?.cancel()
        let nanoseconds: UInt64 = 2_000_000_000
        pruneTask = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: nanoseconds)
                guard !Task.isCancelled, let self else { return }
                self.pruneRooms()
            }
        }
    }

    private func guestDiscovered(_ manager: CBCentralManager, peripheral: CBPeripheral, name: String?, rssi: Int) {
        guard !closed, !lost, manager === centralManager, role == .browsing else { return }
        guard let name, FaceToFace.roomCode(name) else { return }
        let id = peripheral.identifier.uuidString
        // 127 means the strength could not be read: keep the last one. Otherwise it is rounded down to 10 dB, so a
        // room's place in the list moves only for a real change, not for every flicker of the signal.
        let signal = rssi == 127 ? (found[id]?.room.signal ?? -100) : Self.bucket(rssi)
        let order: Int
        if let known = found[id]?.order {
            order = known
        } else {
            order = nextOrder
            nextOrder += 1
        }
        found[id] = (peripheral, NearbyRoom(id: id, code: name, signal: signal), Date(), order)
        listRooms()
    }

    private func pruneRooms() {
        guard !closed, !lost, role == .browsing else { return }
        let now = Date()
        found = found.filter { now.timeIntervalSince($0.value.seen) < Self.roomExpiry }
        listRooms()
    }

    /// RSSI rounded down to a multiple of 10 dB (-47 is -50, -40 stays -40).
    private static func bucket(_ rssi: Int) -> Int {
        Int((Double(rssi) / 10).rounded(.down)) * 10
    }

    /// Posts the list, stronger signal (in 10 dB steps) first, then in the order the rooms were first heard. Only a
    /// change in which rooms are listed, their numbers or their order is posted, so rows never swap under a finger
    /// for a signal that only flickers.
    private func listRooms() {
        let rooms = found.values.sorted {
            $0.room.signal != $1.room.signal ? $0.room.signal > $1.room.signal : $0.order < $1.order
        }.map { $0.room }
        if let listed, listed.map(\.id) == rooms.map(\.id), listed.map(\.code) == rooms.map(\.code) { return }
        listed = rooms
        post(.rooms(rooms))
    }

    private func stopScanning() {
        pruneTask?.cancel()
        pruneTask = nil
        if let manager = centralManager, manager.state == .poweredOn, manager.isScanning { manager.stopScan() }
    }

    private func guestConnected(_ manager: CBCentralManager, peripheral: CBPeripheral) {
        guard !closed, !lost, manager === centralManager, role == .joining, peripheral === self.peripheral else { return }
        peripheral.discoverServices([Self.serviceID])
    }

    private func guestLostPeripheral(_ manager: CBCentralManager, peripheral: CBPeripheral) {
        guard !closed, !lost, manager === centralManager, peripheral === self.peripheral else { return }
        lose()
    }

    private func guestServices(_ peripheral: CBPeripheral, failed: Bool) {
        guard !closed, !lost, role == .joining, peripheral === self.peripheral else { return }
        guard !failed, let service = peripheral.services?.first(where: { $0.uuid == Self.serviceID }) else {
            lose()
            return
        }
        peripheral.discoverCharacteristics([Self.toHostID, Self.toGuestID], for: service)
    }

    private func guestCharacteristics(_ peripheral: CBPeripheral, service: CBService, failed: Bool) {
        guard !closed, !lost, role == .joining, peripheral === self.peripheral, service.uuid == Self.serviceID else { return }
        let characteristics = service.characteristics ?? []
        guard !failed,
              let toHost = characteristics.first(where: { $0.uuid == Self.toHostID }),
              let toGuest = characteristics.first(where: { $0.uuid == Self.toGuestID }) else {
            lose()
            return
        }
        self.toHost = toHost
        toGuestRemote = toGuest
        peripheral.setNotifyValue(true, for: toGuest)
    }

    private func guestNotifying(_ peripheral: CBPeripheral, characteristic: CBCharacteristic, failed: Bool) {
        guard !closed, !lost, role == .joining, peripheral === self.peripheral,
              characteristic.uuid == Self.toGuestID else { return }
        guard !failed, characteristic.isNotifying else {
            lose()
            return
        }
        role = .joined
        joinTask?.cancel()
        joinTask = nil
        post(.connected)
        for message in early { post(.received(message)) }
        early.removeAll()
        pumpWrites()
    }

    private func guestValue(_ peripheral: CBPeripheral, characteristic: CBCharacteristic, value: Data?, failed: Bool) {
        guard !closed, !lost, peripheral === self.peripheral, characteristic.uuid == Self.toGuestID else { return }
        // A piece that came with an error is lost: the pieces after it would be put together wrong, so the
        // connection ends here instead.
        guard !failed else {
            lose()
            return
        }
        guard let value else { return }
        take(value)
    }

    private func guestWrote(_ peripheral: CBPeripheral, characteristic: CBCharacteristic, failed: Bool) {
        guard !closed, !lost, peripheral === self.peripheral, characteristic.uuid == Self.toHostID else { return }
        guard !failed else {
            lose()
            return
        }
        writing = false
        pumpWrites()
    }

    private func guestServicesChanged(_ peripheral: CBPeripheral, invalidated: [CBService]) {
        guard !closed, !lost, peripheral === self.peripheral else { return }
        // The host closed its room (its service went away).
        if invalidated.contains(where: { $0.uuid == Self.serviceID }) { lose() }
    }

    private func pumpWrites() {
        guard role == .joined, !writing, let peripheral, let toHost, !writes.isEmpty else { return }
        writing = true
        peripheral.writeValue(writes.removeFirst(), for: toHost, type: .withResponse)
    }

    // MARK: Both

    /// Bytes from the other phone: each completed message is posted; a declared length over the limit ends it all.
    private func take(_ bytes: Data) {
        let messages: [Data]
        do {
            messages = try reassembler.append(bytes)
        } catch {
            lose()
            return
        }
        for message in messages {
            if role == .joining {
                early.append(message)
            } else {
                post(.received(message))
            }
        }
    }

    private func report(_ state: CBManagerState) {
        let radio: NearbyRadio
        switch state {
        case .poweredOn: radio = .on
        case .poweredOff: radio = .off
        case .unauthorized: radio = .unauthorized
        case .unsupported: radio = .unsupported
        case .unknown, .resetting: radio = .unknown
        @unknown default: radio = .unknown
        }
        guard radio != lastRadio else { return }
        lastRadio = radio
        post(.radio(radio))
    }

    /// The connection (or the join) is gone: everything stops and `.disconnected` is posted once.
    private func lose() {
        guard !closed, !lost else { return }
        lost = true
        tearDown()
        post(.disconnected)
    }

    private func watchBackground() {
        guard backgroundObserver == nil else { return }
        backgroundObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main
        ) { [weak self] _ in
            MainActor.assumeIsolated { self?.enteredBackground() }
        }
    }

    /// iOS stops a foreground-only app's Bluetooth in the background: a connection (or a join) ends here, so the
    /// screen says so when the app is back. A room still waiting for a guest stays open.
    private func enteredBackground() {
        guard !closed, !lost else { return }
        if opponent != nil || role == .joining || role == .joined { lose() }
    }

    /// Stops advertising, scanning and the connection, and lets go of both managers.
    private func tearDown() {
        pruneTask?.cancel()
        pruneTask = nil
        joinTask?.cancel()
        joinTask = nil
        if let manager = peripheralManager {
            if manager.state == .poweredOn {
                if manager.isAdvertising { manager.stopAdvertising() }
                manager.removeAllServices()
            }
            manager.delegate = nil
        }
        if let manager = centralManager {
            if manager.state == .poweredOn {
                if manager.isScanning { manager.stopScan() }
                if let peripheral { manager.cancelPeripheralConnection(peripheral) }
            }
            manager.delegate = nil
        }
        peripheral?.delegate = nil
        peripheralManager = nil
        centralManager = nil
        service = nil
        toGuest = nil
        serviceAdded = false
        opponent = nil
        turnedAway.removeAll()
        notifications.removeAll()
        found.removeAll()
        peripheral = nil
        toHost = nil
        toGuestRemote = nil
        writes.removeAll()
        writing = false
        early.removeAll()
        reassembler = FaceToFaceReassembler()
        if let backgroundObserver { NotificationCenter.default.removeObserver(backgroundObserver) }
        backgroundObserver = nil
    }

    // MARK: Delivery

    private func post(_ event: NearbyEvent) {
        guard !closed else { return }
        inbox.append(event)
        guard !delivering else { return }
        delivering = true
        Task { @MainActor [weak self] in self?.deliverNext() }
    }

    /// One event per hop, as `MemoryNearbyLink` delivers them.
    private func deliverNext() {
        guard !closed, !inbox.isEmpty else {
            delivering = false
            return
        }
        let event = inbox.removeFirst()
        onEvent?(event)
        guard !closed, !inbox.isEmpty else {
            delivering = false
            return
        }
        Task { @MainActor [weak self] in self?.deliverNext() }
    }
}

// The managers were made with `queue: .main`, so CoreBluetooth calls these on the main thread and
// `MainActor.assumeIsolated` holds.

extension BluetoothNearbyLink: CBPeripheralManagerDelegate {
    nonisolated func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
        MainActor.assumeIsolated { self.hostStateChanged(peripheral) }
    }

    nonisolated func peripheralManager(_ peripheral: CBPeripheralManager, didAdd service: CBService, error: Error?) {
        let failed = error != nil
        MainActor.assumeIsolated { self.hostAdded(peripheral, failed: failed) }
    }

    nonisolated func peripheralManagerDidStartAdvertising(_ peripheral: CBPeripheralManager, error: Error?) {
        let failed = error != nil
        MainActor.assumeIsolated { self.hostAdvertising(peripheral, failed: failed) }
    }

    nonisolated func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral,
                                       didSubscribeTo characteristic: CBCharacteristic) {
        MainActor.assumeIsolated { self.hostSubscribed(peripheral, central: central, to: characteristic) }
    }

    nonisolated func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral,
                                       didUnsubscribeFrom characteristic: CBCharacteristic) {
        MainActor.assumeIsolated { self.hostUnsubscribed(peripheral, central: central) }
    }

    nonisolated func peripheralManager(_ peripheral: CBPeripheralManager, didReceiveWrite requests: [CBATTRequest]) {
        MainActor.assumeIsolated { self.hostReceived(peripheral, requests: requests) }
    }

    nonisolated func peripheralManagerIsReady(toUpdateSubscribers peripheral: CBPeripheralManager) {
        MainActor.assumeIsolated { self.hostReady(peripheral) }
    }
}

extension BluetoothNearbyLink: CBCentralManagerDelegate {
    nonisolated func centralManagerDidUpdateState(_ central: CBCentralManager) {
        MainActor.assumeIsolated { self.guestStateChanged(central) }
    }

    nonisolated func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral,
                                    advertisementData: [String: Any], rssi RSSI: NSNumber) {
        let name = advertisementData[CBAdvertisementDataLocalNameKey] as? String
        let rssi = RSSI.intValue
        MainActor.assumeIsolated { self.guestDiscovered(central, peripheral: peripheral, name: name, rssi: rssi) }
    }

    nonisolated func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        MainActor.assumeIsolated { self.guestConnected(central, peripheral: peripheral) }
    }

    nonisolated func centralManager(_ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral,
                                    error: Error?) {
        MainActor.assumeIsolated { self.guestLostPeripheral(central, peripheral: peripheral) }
    }

    nonisolated func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral,
                                    error: Error?) {
        MainActor.assumeIsolated { self.guestLostPeripheral(central, peripheral: peripheral) }
    }
}

extension BluetoothNearbyLink: CBPeripheralDelegate {
    nonisolated func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        let failed = error != nil
        MainActor.assumeIsolated { self.guestServices(peripheral, failed: failed) }
    }

    nonisolated func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService,
                                error: Error?) {
        let failed = error != nil
        MainActor.assumeIsolated { self.guestCharacteristics(peripheral, service: service, failed: failed) }
    }

    nonisolated func peripheral(_ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic,
                                error: Error?) {
        let failed = error != nil
        MainActor.assumeIsolated { self.guestNotifying(peripheral, characteristic: characteristic, failed: failed) }
    }

    nonisolated func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic,
                                error: Error?) {
        let failed = error != nil
        let value = failed ? nil : characteristic.value
        MainActor.assumeIsolated {
            self.guestValue(peripheral, characteristic: characteristic, value: value, failed: failed)
        }
    }

    nonisolated func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic,
                                error: Error?) {
        let failed = error != nil
        MainActor.assumeIsolated { self.guestWrote(peripheral, characteristic: characteristic, failed: failed) }
    }

    nonisolated func peripheral(_ peripheral: CBPeripheral, didModifyServices invalidatedServices: [CBService]) {
        MainActor.assumeIsolated { self.guestServicesChanged(peripheral, invalidated: invalidatedServices) }
    }
}
