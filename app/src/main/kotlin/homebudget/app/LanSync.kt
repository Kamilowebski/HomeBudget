package homebudget.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.InetAddresses
import android.net.NetworkCapabilities
import android.net.Network
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import homebudget.data.Replication
import homebudget.domain.Role
import homebudget.network.Channel
import homebudget.network.PairingTicket
import homebudget.security.Vault
import java.io.DataInputStream
import java.io.DataOutputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.Date
import java.util.UUID
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.security.auth.x500.X500Principal
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

data class Device(val pin: String, val author: String, val name: String, val role: Role)
data class Link(val budget: String, val owner: String, val host: String, val role: Role)
data class Pending(val device: Device, val expires: Long)

class LanSync(context: Context, private val replication: Replication, private val vault: Vault, private val author: String) {
    private val manager = context.getSystemService(NsdManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val prefs = context.getSharedPreferences("lan", Context.MODE_PRIVATE)
    private val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val keyAlias = "homebudget.lan.v1"
    private val cert by lazy {
        if (!keys.containsAlias(keyAlias)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(java.security.spec.ECGenParameterSpec("secp256r1"))
                    // Conscrypt gives Android Keystore a prehashed input for TLS signatures.
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(X500Principal("CN=HomeBudget"))
                    .setCertificateSerialNumber(BigInteger(1, Vault.randomBytes(16)))
                    .setCertificateNotBefore(Date(1577836800000L))
                    .setCertificateNotAfter(Date(2208988800000L)).build())
            }.generateKeyPair()
        }
        keys.getCertificate(keyAlias) as X509Certificate
    }
    private val privateKey get() = keys.getKey(keyAlias, null) as java.security.PrivateKey
    val fingerprint get() = Channel.fingerprint(cert)
    @Volatile private var socket: SSLServerSocket? = null
    @Volatile private var activeConnection: SSLSocket? = null
    @Volatile private var activeBudget: String? = null
    @Volatile private var ticket: PairingTicket? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private var attempt: String? = null
    val devices = MutableStateFlow<List<Device>>(emptyList())
    val request = MutableStateFlow<Pending?>(null)
    val discovered = MutableStateFlow<List<String>>(emptyList())
    val last = MutableStateFlow<Instant?>(null)

    @Suppress("DEPRECATION")
    private fun wifiNetwork(): Network? {
        val candidates = listOfNotNull(connectivity.activeNetwork) + connectivity.allNetworks
        return candidates.firstOrNull { network ->
            connectivity.getNetworkCapabilities(network)?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            } == true
        }
    }

    private fun wifiAddress(network: Network? = wifiNetwork()): InetAddress? = network?.let {
        connectivity.getLinkProperties(it)?.linkAddresses?.map { address -> address.address }?.filter(Channel::local)
            ?.minByOrNull { address -> address.address.size }
    }

    suspend fun host(budget: String) = withContext(Dispatchers.IO) {
        val ip = wifiAddress() ?: return@withContext
        val listener = (Channel.context(cert, privateKey, { pin ->
            val now = SystemClock.elapsedRealtime()
            socket != null && activeBudget == budget && (
                devices.value.any { it.pin == pin } ||
                    ticket?.available(now) == true ||
                    request.value?.let { it.expires >= now && it.device.pin == pin } == true)
        }).serverSocketFactory
            .createServerSocket() as SSLServerSocket).apply {
            enabledProtocols = arrayOf("TLSv1.3")
            needClientAuth = true
            soTimeout = 1000
            bind(InetSocketAddress(ip, Channel.PORT), 4)
        }
        activeBudget = budget
        socket = listener
        devices.value = readDevices(budget)
        register()
        try {
            while (isActive && socket === listener) {
                if (wifiAddress() != ip) break
                val incoming = try { listener.accept() as SSLSocket } catch (_: java.net.SocketTimeoutException) { continue }
                incoming.use { link ->
                    if (Channel.local(link.inetAddress)) {
                        activeConnection = link
                        try { bounded(link) { handle(link, budget) } }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { /* Drop invalid or interrupted sessions. */ }
                        finally { if (activeConnection === link) activeConnection = null }
                    }
                }
            }
        } finally {
            listener.close()
            if (socket === listener) stop()
        }
    }

    fun stop() {
        val listener = socket
        socket = null
        activeConnection?.close()
        listener?.close()
        registration?.let { runCatching { manager.unregisterService(it) } }
        registration = null
        activeBudget = null
        request.value = null
        ticket = null
        devices.value = emptyList()
    }

    fun close() {
        stop()
        discovery?.let { runCatching { manager.stopServiceDiscovery(it) } }
        discovery = null
    }

    private fun register() {
        val callback = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(service: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(service: NsdServiceInfo, error: Int) = Unit
            override fun onServiceUnregistered(service: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(service: NsdServiceInfo, error: Int) = Unit
        }
        registration = callback
        manager.registerService(NsdServiceInfo().apply {
            serviceName = "HomeBudget-${fingerprint.take(12)}"
            serviceType = SERVICE
            port = Channel.PORT
        }, NsdManager.PROTOCOL_DNS_SD, callback)
    }

    @Suppress("DEPRECATION")
    fun discover() {
        if (discovery != null) return
        val callback = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) { discovery = null }
            override fun onStopDiscoveryFailed(type: String, error: Int) { discovery = null }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceName.startsWith("HomeBudget-")) return
                manager.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(service: NsdServiceInfo, error: Int) = Unit
                    override fun onServiceResolved(service: NsdServiceInfo) {
                        val address = service.host ?: return
                        if (service.port == Channel.PORT && Channel.local(address)) {
                            address.hostAddress?.let { discovered.value = (discovered.value + it).distinct().takeLast(16) }
                        }
                    }
                })
            }
        }
        discovery = callback
        manager.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, callback)
    }

    suspend fun invite(): String = withContext(Dispatchers.IO) {
        requireNotNull(activeBudget)
        val host = requireNotNull(wifiAddress()?.hostAddress)
        val issued = PairingTicket.issue(SystemClock.elapsedRealtime())
        ticket = issued
        request.value = null
        "$host|${fingerprint}|${issued.code}"
    }

    @Synchronized
    fun approve(role: Role?) {
        val budget = activeBudget ?: return
        val pending = request.value ?: return
        request.value = null
        if (role == null || role == Role.OWNER || pending.expires < SystemClock.elapsedRealtime()) return
        val devices = readDevices(budget)
        require(devices.size < 32)
        val value = devices.filterNot { it.pin == pending.device.pin || it.author == pending.device.author }
        require(value.size == devices.size)
        saveDevices(budget, value + pending.device.copy(role = role))
    }

    @Synchronized
    fun revoke(pin: String) {
        val budget = activeBudget ?: return
        saveDevices(budget, readDevices(budget).filterNot { it.pin == pin })
    }

    private fun saveDevices(budget: String, value: List<Device>) {
        val json = org.json.JSONArray(value.map { JSONObject().put("pin", it.pin).put("author", it.author)
            .put("name", it.name).put("role", it.role.name) })
        val key = "peers/$budget"
        check(prefs.edit().putString(key, seal(key, json.toString())).commit())
        devices.value = value
    }

    private fun readDevices(budget: String): List<Device> {
        val key = "peers/$budget"
        val value = prefs.getString(key, null) ?: return emptyList()
        val data = org.json.JSONArray(unseal(key, value))
        return List(data.length()) { index ->
            data.getJSONObject(index).let { Device(it.getString("pin"), it.getString("author"), it.getString("name"), Role.valueOf(it.getString("role"))) }
        }
    }

    fun binding(budget: String): Link? {
        val key = "link/$budget"
        return prefs.getString(key, null)?.let {
            val value = JSONObject(unseal(key, it))
            Link(budget, value.getString("owner"), value.getString("host"), Role.valueOf(value.getString("role")))
        }
    }

    fun clearBindings() {
        check(prefs.edit().clear().commit())
        request.value = null
        devices.value = emptyList()
    }

    private fun seal(key: String, value: String): String = Base64.encodeToString(vault.sealBlob(value.toByteArray(), key), Base64.NO_WRAP)
    private fun unseal(key: String, value: String): String = vault.openBlob(Base64.decode(value, Base64.NO_WRAP), key).toString(Charsets.UTF_8)

    private suspend fun handle(link: SSLSocket, budget: String) {
        link.soTimeout = 4000
        link.enabledProtocols = arrayOf("TLSv1.3")
        link.startHandshake()
        val pin = Channel.fingerprint(link.session.peerCertificates.single() as X509Certificate)
        val input = DataInputStream(link.inputStream)
        val output = DataOutputStream(link.outputStream)
        val message = JSONObject(Channel.checkedJson(Channel.read(input).toString(Charsets.UTF_8)))
        require(message.getInt("version") == 1)
        val mode = message.getString("mode")
        val peer = devices.value.find { it.pin == pin }
        if (mode == "pair") {
            if (peer == null) pairRequest(message, pin, budget)
            send(output, JSONObject().put("state", if (peer == null) "pending" else "approved")
                .put("budget", if (peer == null) JSONObject.NULL else budget).put("role", peer?.role?.name ?: JSONObject.NULL))
            return
        }
        require(mode == "sync" && peer != null && message.getString("budget") == budget)
        fun stillTrusted() = activeBudget == budget && peer in devices.value
        val rows = message.getJSONArray("rows")
        if (rows.length() > 0) replication.apply(budget, rows, peer.role, peer.author, ::stillTrusted)
        check(stillTrusted())
        val delta = replication.delta(budget, message.getLong("cursor"), true)
        check(stillTrusted())
        send(output, JSONObject().put("rows", delta.rows).put("cursor", delta.cursor))
        last.value = Instant.now()
        prefs.edit().putLong("last/$budget", System.currentTimeMillis()).apply()
    }

    @Synchronized
    private fun pairRequest(message: JSONObject, pin: String, budget: String) {
        val now = SystemClock.elapsedRealtime()
        val peerAuthor = message.getString("author")
        require(UUID.fromString(peerAuthor).toString() == peerAuthor && peerAuthor != author)
        val pending = request.value
        if (pending?.device?.pin == pin && pending.device.author == peerAuthor && pending.expires >= now) return
        val current = requireNotNull(ticket)
        require(activeBudget == budget && current.consume(message.getString("code"), now))
        val name = message.getString("name").trim()
        require(name.length in 1..64 && name.none(Char::isISOControl))
        require(readDevices(budget).none { it.author == peerAuthor })
        ticket = null
        request.value = Pending(Device(pin, peerAuthor, name, Role.VIEWER), now + 180_000)
    }

    suspend fun join(invite: String, name: String): Pair<String, Role>? = withContext(Dispatchers.IO) {
        val components = invite.trim().split('|')
        require(components.size == 3 && components[1].matches(Regex("[a-f0-9]{64}")) && components[2].matches(Regex("[A-Za-z0-9_-]{24}")))
        val (host, owner, code) = components
        val response = exchange(host, owner, JSONObject().put("mode", "pair").put("code", code)
            .put("author", author).put("name", name))
        if (response.getString("state") == "pending") return@withContext null
        require(response.getString("state") == "approved")
        val budget = response.getString("budget")
        require(UUID.fromString(budget).toString() == budget)
        val role = Role.valueOf(response.getString("role"))
        require(role != Role.OWNER)
        check(replication.mayJoin(budget, binding(budget)?.owner == owner))
        val key = "link/$budget"
        val value = JSONObject().put("owner", owner).put("host", host).put("role", role.name)
        check(prefs.edit().putString(key, seal(key, value.toString())).commit())
        budget to role
    }

    suspend fun sync(link: Link, overrideHost: String? = null) = withContext(Dispatchers.IO) {
        synchronized(this@LanSync) {
            check(attempt == null)
            attempt = link.budget
        }
        try {
            var received = prefs.getLong("received/${link.budget}", 0)
            var sent = prefs.getLong("sent/${link.budget}", 0)
            repeat(64) {
                val changes = if (link.role == Role.MEMBER && received != 0L) replication.delta(link.budget, sent, false) else null
                val response = exchange(overrideHost ?: link.host, link.owner, JSONObject().put("mode", "sync").put("budget", link.budget)
                    .put("cursor", received).put("rows", changes?.rows ?: org.json.JSONArray()))
                val rows = response.getJSONArray("rows")
                val newCursor = response.getLong("cursor")
                require(newCursor >= received)
                if (rows.length() > 0) replication.apply(link.budget, rows, Role.OWNER)
                sent = changes?.cursor ?: sent
                check(prefs.edit().putLong("received/${link.budget}", newCursor).putLong("sent/${link.budget}", sent)
                    .putLong("last/${link.budget}", System.currentTimeMillis()).commit())
                last.value = Instant.now()
                received = newCursor
                if (rows.length() == 0 && (changes?.rows?.length() ?: 0) == 0) return@withContext
            }
        } finally { synchronized(this@LanSync) { attempt = null } }
    }

    fun restoreLast(budget: String) {
        last.value = prefs.getLong("last/$budget", 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
    }

    private suspend fun exchange(host: String, owner: String, request: JSONObject): JSONObject {
        val network = requireNotNull(wifiNetwork())
        require(wifiAddress(network) != null)
        require(host.length in 1..128)
        val address = InetAddresses.parseNumericAddress(host)
        require(Channel.local(address))
        val context = Channel.context(cert, privateKey, { it == owner })
        return Socket().use { transport ->
            network.bindSocket(transport)
            transport.connect(InetSocketAddress(address, Channel.PORT), 3000)
            (context.socketFactory.createSocket(transport, host, Channel.PORT, true) as SSLSocket).use { socket ->
                bounded(socket) {
                    socket.enabledProtocols = arrayOf("TLSv1.3")
                    socket.soTimeout = 5000
                    socket.startHandshake()
                    send(DataOutputStream(socket.outputStream), request.put("version", 1))
                    JSONObject(Channel.checkedJson(Channel.read(DataInputStream(socket.inputStream)).toString(Charsets.UTF_8)))
                }
            }
        }
    }

    private suspend fun <T> bounded(socket: SSLSocket, action: suspend () -> T): T = coroutineScope {
        val timer = launch(Dispatchers.IO) {
            delay(15_000)
            runCatching { socket.close() }
        }
        try { action() } finally { timer.cancel() }
    }

    private fun send(output: DataOutputStream, json: JSONObject) = Channel.write(output, json.toString().toByteArray())

    companion object { private const val SERVICE = "_homebudget._tcp." }
}
