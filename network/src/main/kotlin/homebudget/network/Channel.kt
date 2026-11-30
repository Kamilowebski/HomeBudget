package homebudget.network

import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.*

object Channel {
    const val MAX_FRAME = 12_000_000
    const val PORT = 41963

    fun fingerprint(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it.toInt() and 255) }

    fun context(identity: X509Certificate, key: PrivateKey, trust: (String) -> Boolean): SSLContext {
        val alias = "homebudget"
        val keyManager = object : X509ExtendedKeyManager() {
            override fun getClientAliases(type: String, issuers: Array<Principal>?) = aliases(type)
            override fun getServerAliases(type: String, issuers: Array<Principal>?) = aliases(type)
            private fun aliases(type: String) = if (type == "EC" || type == "ECDSA") arrayOf(alias) else null
            override fun chooseClientAlias(types: Array<String>, issuers: Array<Principal>?, socket: Socket?) =
                types.firstNotNullOfOrNull { aliases(it)?.first() }
            override fun chooseServerAlias(type: String, issuers: Array<Principal>?, socket: Socket?) = aliases(type)?.first()
            override fun chooseEngineClientAlias(types: Array<String>, issuers: Array<Principal>?, engine: SSLEngine?) =
                chooseClientAlias(types, issuers, null)
            override fun chooseEngineServerAlias(type: String, issuers: Array<Principal>?, engine: SSLEngine?) =
                chooseServerAlias(type, issuers, null)
            override fun getCertificateChain(requested: String?) = if (requested == alias) arrayOf(identity) else null
            override fun getPrivateKey(requested: String?) = if (requested == alias) key else null
        }
        val manager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = verify(chain)
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = verify(chain)
            private fun verify(chain: Array<X509Certificate>) {
                if (chain.size != 1) throw CertificateException("Unexpected identity chain")
                val cert = chain.single()
                cert.checkValidity()
                if (cert.subjectX500Principal != cert.issuerX500Principal) throw CertificateException("Unexpected issuer")
                cert.verify(cert.publicKey)
                if (!trust(fingerprint(cert))) throw CertificateException("Unknown identity")
            }
        }
        return SSLContext.getInstance("TLSv1.3").apply { init(arrayOf(keyManager), arrayOf(manager), null) }
    }

    fun local(address: InetAddress): Boolean =
        !address.isAnyLocalAddress && !address.isLoopbackAddress && !address.isMulticastAddress &&
            (address.isSiteLocalAddress || address.isLinkLocalAddress || address.address.size == 16 && (address.address[0].toInt() and 254) == 252)

    fun checkedJson(text: String): String {
        var depth = 0
        var quoted = false
        var escaped = false
        for (character in text) {
            if (quoted) {
                if (escaped) escaped = false
                else if (character == '\\') escaped = true
                else if (character == '"') quoted = false
            } else {
                when (character) {
                    '"' -> quoted = true
                    '{', '[' -> require(++depth <= 20)
                    '}', ']' -> require(--depth >= 0)
                }
            }
        }
        require(!quoted && depth == 0)
        return text
    }

    fun read(input: DataInputStream): ByteArray {
        val size = input.readInt()
        require(size in 1..MAX_FRAME)
        return ByteArray(size).also(input::readFully)
    }

    fun write(output: DataOutputStream, data: ByteArray) {
        require(data.size in 1..MAX_FRAME)
        output.writeInt(data.size)
        output.write(data)
        output.flush()
    }
}
