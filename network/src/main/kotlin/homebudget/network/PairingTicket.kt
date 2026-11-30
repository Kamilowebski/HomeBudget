package homebudget.network

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

class PairingTicket private constructor(val code: String, private val expires: Long) {
    private var attempts = 0
    private var used = false

    @Synchronized
    fun available(now: Long): Boolean = !used && now < expires && attempts < 5

    @Synchronized
    fun consume(supplied: String, now: Long): Boolean {
        if (!available(now)) return false
        attempts++
        val correct = supplied.length == 24 && MessageDigest.isEqual(code.toByteArray(), supplied.toByteArray())
        if (correct) used = true
        return correct
    }

    companion object {
        fun issue(now: Long): PairingTicket {
            val token = ByteArray(18).also(SecureRandom()::nextBytes)
            return PairingTicket(Base64.getUrlEncoder().withoutPadding().encodeToString(token), Math.addExact(now, 180_000))
        }
    }
}
