package com.sonia.etftogo.account

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.sonia.etftogo.core.support.CoreJson
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Where the session (both tokens) is kept (iPhone `SessionVault`). */
interface SessionVault {
    fun read(): AuthSession?
    fun save(session: AuthSession)
    fun remove()
}

/** UI tests and unit tests: nothing on disk. */
class MemorySessionVault(var session: AuthSession? = null) : SessionVault {
    override fun read(): AuthSession? = session
    override fun save(session: AuthSession) { this.session = session }
    override fun remove() { session = null }
}

/** Seals and opens the session's bytes. The app uses [KeystoreCipher]; tests use a key of their own. */
interface SessionCipher {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
}

/**
 * AES-GCM with a given key: 12-byte IV, then the ciphertext with its tag. [KeystoreCipher] gives it a key that never
 * leaves the Android Keystore.
 */
open class AesGcmCipher(private val key: () -> SecretKey) : SessionCipher {
    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        require(sealed.size > 12) { "too short" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12))
        return cipher.doFinal(sealed, 12, sealed.size - 12)
    }
}

/**
 * A 256-bit AES key made in and kept by the Android Keystore (it cannot be read out, backed up or moved to another
 * phone, like the iPhone's `…ThisDeviceOnly` Keychain item).
 */
class KeystoreCipher(private val alias: String = "etftogo.account.session") : AesGcmCipher({ keystoreKey(alias) }) {
    companion object {
        private fun keystoreKey(alias: String): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(alias, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            return generator.generateKey()
        }
    }
}

/**
 * The session in one sealed file. The app puts it in `noBackupFilesDir` (never in Google's backup nor a device
 * transfer; the backup rules exclude everything outside `files/ETFToGo/` as well). A file that cannot be opened (the
 * key is gone after a restore, the file is damaged) reads as signed out and is removed: signing in again fixes it, and
 * the records are untouched.
 */
class FileSessionVault(private val file: File, private val cipher: SessionCipher) : SessionVault {
    override fun read(): AuthSession? {
        if (!file.exists()) return null
        return try {
            CoreJson.json.decodeFromString(AuthSession.serializer(), String(cipher.open(file.readBytes())))
        } catch (_: Exception) {
            file.delete()
            null
        }
    }

    override fun save(session: AuthSession) {
        val sealed = cipher.seal(CoreJson.json.encodeToString(AuthSession.serializer(), session).toByteArray())
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeBytes(sealed)
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    override fun remove() {
        file.delete()
    }
}
