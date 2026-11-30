package homebudget.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import homebudget.domain.newId
import homebudget.network.Channel
import java.net.InetAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransportTest {
    @Test fun tls13RequiresBothPinnedKeystoreIdentities() {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val a = newId()
        val b = newId()
        fun identity(alias: String) = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
            initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(java.security.spec.ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256).build())
            generateKeyPair()
        }
        val executor = Executors.newSingleThreadExecutor()
        try {
            val hostKey = identity(a).private
            val peerKey = identity(b).private
            val hostCert = keys.getCertificate(a) as X509Certificate
            val peerCert = keys.getCertificate(b) as X509Certificate
            val hostPin = Channel.fingerprint(hostCert)
            val peerPin = Channel.fingerprint(peerCert)
            val host = Channel.context(hostCert, hostKey) { it == peerPin }
            val local = InetAddress.getLoopbackAddress()
            fun connect(trusted: Boolean) {
                (host.serverSocketFactory.createServerSocket(0, 1, local) as SSLServerSocket).use { server ->
                    server.enabledProtocols = arrayOf("TLSv1.3")
                    server.needClientAuth = true
                    server.soTimeout = 20_000
                    val reply = executor.submit<Result<Unit>> {
                        runCatching {
                            (server.accept() as SSLSocket).use { socket ->
                                socket.soTimeout = 20_000
                                socket.startHandshake()
                                check(socket.session.protocol == "TLSv1.3")
                                check(socket.inputStream.read() == 42)
                                socket.outputStream.write(7)
                            }
                        }
                    }
                    val client = Channel.context(peerCert, peerKey) { trusted && it == hostPin }
                    val result = runCatching {
                        (client.socketFactory.createSocket(local, server.localPort) as SSLSocket).use {
                            it.enabledProtocols = arrayOf("TLSv1.3")
                            it.soTimeout = 20_000
                            it.startHandshake()
                            it.outputStream.write(42)
                            assertEquals(7, it.inputStream.read())
                        }
                    }
                    val received = reply.get(25, TimeUnit.SECONDS)
                    if (trusted) {
                        check(result.isSuccess && received.isSuccess) {
                            "Client: ${result.exceptionOrNull()?.stackTraceToString()}\nServer: ${received.exceptionOrNull()?.stackTraceToString()}"
                        }
                    } else {
                        assertTrue(result.isFailure)
                        assertTrue(received.isFailure)
                    }
                }
            }
            connect(true)
            connect(false)
        } finally {
            executor.shutdownNow()
            keys.deleteEntry(a)
            keys.deleteEntry(b)
        }
    }
}
