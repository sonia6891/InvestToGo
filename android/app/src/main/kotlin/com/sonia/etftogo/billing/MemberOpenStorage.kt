package com.sonia.etftogo.billing

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import com.google.android.gms.auth.blockstore.Blockstore
import com.google.android.gms.auth.blockstore.RetrieveBytesRequest
import com.google.android.gms.auth.blockstore.StoreBytesData
import com.sonia.etftogo.core.models.MemberOpenRead
import com.sonia.etftogo.core.models.MemberOpenRecord
import com.sonia.etftogo.core.models.MemberOpenVault
import com.sonia.etftogo.core.support.CoreJson
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume

// 前 7 天全開's record on Android (iPhone `KeychainMemberOpenVault`: Keychain, this device only, survives a reinstall).
//
// Android has no Keychain that outlives the app, so the record is kept twice:
// 1. A file in `noBackupFilesDir` ([FileMemberOpenVault]), always present while the app is installed and the one the
//    rules read. Auto Backup and device-to-device transfer never copy that folder ("Files in directories returned by
//    getCacheDir(), getCodeCacheDir(), or getNoBackupFilesDir() are always excluded even if you try to include them",
//    https://developer.android.com/identity/data/autobackup), and it is not under `files/ETFToGo`, so the app's own
//    exported backups never hold it. It is removed with the app.
// 2. A copy in Google's Block Store ([BlockStoreDeviceCopy], play-services-auth-blockstore), which "If the user enables
//    Backup services (Settings > Google > Backup) … is persisted across an app uninstall and reinstall"
//    (https://developer.android.com/identity/block-store, "Same device uninstall and reinstall"). Only read when the
//    file is missing (a reinstall), so a reinstall does not start a new 7 days. Cloud backup is left off
//    (`setShouldBackupToCloud` unset), but Block Store data also moves in a phone-to-phone restore; the copy therefore
//    carries this phone's tag ([MemberOpenDeviceCopy.deviceTag], from ANDROID_ID, which is "unique to each combination of
//    app-signing key, user, and device" and "may change if a factory reset is performed",
//    https://developer.android.com/reference/android/provider/Settings.Secure#ANDROID_ID), and a copy from another phone
//    is ignored: a new phone has its own 7 days, as on iPhone (Keychain "ThisDeviceOnly").
// Without Google Play services, or with Backup services off, a reinstall finds no copy and starts the 7 days again.

/** The always-present copy: a JSON file in `noBackupFilesDir`. [onSaved] mirrors each save (to Block Store). */
class FileMemberOpenVault(private val file: File, private val onSaved: (MemberOpenRecord) -> Unit = {}) : MemberOpenVault {
    override fun read(): MemberOpenRead {
        if (!file.exists()) return MemberOpenRead.Missing
        return try {
            MemberOpenRead.Found(CoreJson.decode(MemberOpenRecord.serializer(), file.readBytes()))
        } catch (_: Exception) {
            // An item that cannot be decoded is not a start: unreadable, so it is never replaced by a new one (iPhone).
            MemberOpenRead.Unreadable
        }
    }

    override fun save(record: MemberOpenRecord) {
        write(record)
        onSaved(record)
    }

    /** Writes the file only (a copy found in Block Store coming back after a reinstall). */
    fun write(record: MemberOpenRecord) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(CoreJson.json.encodeToString(MemberOpenRecord.serializer(), record))
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) throw java.io.IOException("member-open record not kept")
        }
    }

    val exists: Boolean get() = file.exists()
}

/** The Block Store copy's bytes: the record and the phone it belongs to (pure, unit-tested). */
object MemberOpenDeviceCopy {
    /** Block Store key (at most 16 entries of 4 KB per app; this is one small entry). */
    const val key = "com.sonia.etftogo.memberOpen"

    @Serializable
    private data class Copy(val device: String, val record: MemberOpenRecord)

    /** SHA-256 of ANDROID_ID (never the id itself), hex. */
    fun deviceTag(androidId: String): String =
        MessageDigest.getInstance("SHA-256").digest("etftogo-member-open:$androidId".toByteArray()).joinToString("") { "%02x".format(it) }

    fun encode(record: MemberOpenRecord, device: String): ByteArray =
        CoreJson.json.encodeToString(Copy.serializer(), Copy(device, record)).toByteArray()

    /** The record when [bytes] are this phone's copy; null for another phone's copy or bytes that cannot be read. */
    fun decode(bytes: ByteArray?, device: String): MemberOpenRecord? {
        if (bytes == null || bytes.isEmpty()) return null
        val copy = try { CoreJson.json.decodeFromString(Copy.serializer(), bytes.decodeToString()) } catch (_: Exception) { return null }
        return copy.record.takeIf { copy.device == device }
    }
}

/** Where the second copy lives (Block Store on a phone; memory in tests). */
interface DeviceCopyStore {
    /** The bytes kept, null when none or the store cannot be asked. */
    suspend fun read(): ByteArray?
    fun write(bytes: ByteArray)
}

/** Google Block Store (`com.google.android.gms:play-services-auth-blockstore`). Failures are silent: the file is the source. */
class BlockStoreDeviceCopy(context: Context) : DeviceCopyStore {
    private val client = Blockstore.getClient(context)

    override suspend fun read(): ByteArray? = withTimeoutOrNull(4_000) {
        suspendCancellableCoroutine { cont ->
            val request = RetrieveBytesRequest.Builder().setKeys(listOf(MemberOpenDeviceCopy.key)).build()
            client.retrieveBytes(request)
                .addOnSuccessListener { cont.resume(it.blockstoreDataMap[MemberOpenDeviceCopy.key]?.bytes) }
                .addOnFailureListener { cont.resume(null) }
        }
    }

    override fun write(bytes: ByteArray) {
        // No setShouldBackupToCloud: kept on this phone (and Google's same-device reinstall restore), not in the cloud.
        runCatching { client.storeBytes(StoreBytesData.Builder().setKey(MemberOpenDeviceCopy.key).setBytes(bytes).build()) }
    }

    companion object {
        @SuppressLint("HardwareIds") // Used only hashed, to tell this phone's copy from another phone's.
        fun androidId(context: Context): String = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
    }
}

/**
 * Puts the two copies together at launch (before the 7 days are read): the file wins; with no file, this phone's Block
 * Store copy is written back to the file; with a file but no copy, the copy is made.
 */
object MemberOpenRecovery {
    suspend fun prepare(file: FileMemberOpenVault, copy: DeviceCopyStore, device: String) {
        val kept = copy.read()
        if (file.exists) {
            if (MemberOpenDeviceCopy.decode(kept, device) == null) {
                (file.read() as? MemberOpenRead.Found)?.let { copy.write(MemberOpenDeviceCopy.encode(it.record, device)) }
            }
            return
        }
        MemberOpenDeviceCopy.decode(kept, device)?.let { runCatching { file.write(it) } }
    }
}
