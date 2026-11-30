package homebudget.security

import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object BackupCrypto {
    private val magic = "HBK1".toByteArray(Charsets.US_ASCII)
    const val MAX_PLAINTEXT = 32 * 1024 * 1024
    const val OVERHEAD = 48

    fun encrypt(plain: ByteArray, password: CharArray): ByteArray {
        require(plain.size <= MAX_PLAINTEXT && password.size in 10..256)
        val salt = Vault.randomBytes(16)
        val nonce = Vault.randomBytes(12)
        val header = magic + salt + nonce
        return header + cipher(Cipher.ENCRYPT_MODE, password, salt, nonce, header).doFinal(plain)
    }

    fun decrypt(wire: ByteArray, password: CharArray): ByteArray {
        require(wire.size in OVERHEAD..(MAX_PLAINTEXT + OVERHEAD) && password.size in 10..256)
        require(wire.copyOfRange(0, 4).contentEquals(magic))
        val header = wire.copyOfRange(0, 32)
        return cipher(Cipher.DECRYPT_MODE, password, wire.copyOfRange(4, 20), wire.copyOfRange(20, 32), header)
            .doFinal(wire, 32, wire.size - 32)
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, nonce: ByteArray, header: ByteArray): Cipher {
        val derived = Vault.derive(password, salt)
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(derived, "AES"), GCMParameterSpec(128, nonce))
                updateAAD(header)
            }
        } finally { derived.fill(0) }
    }
}
