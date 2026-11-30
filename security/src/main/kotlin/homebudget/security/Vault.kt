package homebudget.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

class Vault(context: Context) {
    private val directory = context.noBackupFilesDir
    private val preferences = context.getSharedPreferences("lock", Context.MODE_PRIVATE)
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(): SecretKey {
        val alias = "homebudget.storage.v1"
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }

    private fun encrypt(bytes: ByteArray, label: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(label.toByteArray())
        return cipher.iv + cipher.doFinal(bytes)
    }

    private fun decrypt(bytes: ByteArray, label: String): ByteArray {
        require(bytes.size >= 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        cipher.updateAAD(label.toByteArray())
        return cipher.doFinal(bytes, 12, bytes.size - 12)
    }

    @Synchronized
    fun databaseKey(): ByteArray {
        val file = AtomicFile(File(directory, "wrapped-db-key"))
        if (file.baseFile.exists()) return decrypt(file.readFully(), "database")
        val secret = randomBytes(32)
        val output = file.startWrite()
        try {
            output.write(encrypt(secret, "database"))
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            secret.fill(0)
            throw e
        }
        return secret
    }

    fun sealBlob(bytes: ByteArray, id: String): ByteArray = encrypt(bytes, "attachment/$id")
    fun openBlob(bytes: ByteArray, id: String): ByteArray = decrypt(bytes, "attachment/$id")

    val hasPin: Boolean get() = File(directory, "pin").exists()

    @Synchronized
    fun setPin(pin: String) {
        require(pin.matches(Regex("[0-9]{6,12}")))
        val salt = randomBytes(16)
        val verifier = encrypt(salt + derive(pin.toCharArray(), salt), "pin")
        val file = AtomicFile(File(directory, "pin"))
        val output = file.startWrite()
        try {
            output.write(verifier)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
        preferences.edit().remove("attempts").remove("until").commit()
    }

    @Synchronized
    fun verifyPin(pin: String): Boolean {
        val now = System.currentTimeMillis()
        if (now < preferences.getLong("until", 0)) return false
        if (!pin.matches(Regex("[0-9]{6,12}"))) return false
        val value = decrypt(AtomicFile(File(directory, "pin")).readFully(), "pin")
        val matches = MessageDigest.isEqual(value.copyOfRange(16, value.size), derive(pin.toCharArray(), value.copyOf(16)))
        val attempts = if (matches) 0 else (preferences.getInt("attempts", 0) + 1).coerceAtMost(14)
        val until = if (attempts >= 5) now + (1000L shl (attempts - 5)) else 0
        check(preferences.edit().putInt("attempts", attempts).putLong("until", until).commit())
        return matches
    }

    companion object {
        fun randomBytes(size: Int): ByteArray = ByteArray(size).also(SecureRandom()::nextBytes)

        fun derive(password: CharArray, salt: ByteArray): ByteArray {
            val specification = PBEKeySpec(password, salt, 600_000, 256)
            return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(specification).encoded }
            finally { specification.clearPassword(); password.fill('\u0000') }
        }
    }
}
