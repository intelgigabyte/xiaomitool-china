package io.github.intelgigabyte.xiaomitool.core.adb

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.BindException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Resilient mDNS discovery for Android 11–17 Wireless Debugging on Xiaomi / Redmi HyperOS.
 *
 * Fixes three critical failures in upstream `libadb-android`'s `AdbMdns`:
 * 1. Upstream bound `ServerSocket` to `127.0.0.1:port` to test port liveness; because `adbd` Wireless
 *    Debugging binds to the Wi-Fi interface IP (e.g. `192.168.1.x`) and NOT `127.0.0.1`, binding
 *    `127.0.0.1:port` succeeded and upstream falsely discarded every valid pairing & connect port.
 * 2. Acquires `WifiManager.MulticastLock` so HyperOS Wi-Fi power saving does not drop mDNS packets.
 * 3. Serializes `NsdManager.resolveService` calls through a sequential queue to avoid Android's
 *    `FAILURE_ALREADY_ACTIVE` error when IPv4 and IPv6 mDNS records arrive simultaneously.
 */
class XiaomiAdbMdns(
    private val context: Context,
    private val serviceType: String,
    private val onServiceFound: (host: String, port: Int) -> Unit,
    private val onServiceLost: () -> Unit = {},
) {
    private val nsdManager: NsdManager? = context.getSystemService(NsdManager::class.java)
    private val wifiManager: WifiManager? = context.applicationContext.getSystemService(WifiManager::class.java)

    private val running = AtomicBoolean(false)
    private val discoveryRegistered = AtomicBoolean(false)

    private var scope: CoroutineScope? = null
    private var resolveChannel: Channel<NsdServiceInfo>? = null
    private var workerJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    @Volatile
    private var activeServiceName: String? = null

    private val discoveryListener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(regType: String) {
            discoveryRegistered.set(true)
        }

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            discoveryRegistered.set(false)
        }

        override fun onDiscoveryStopped(serviceType: String) {
            discoveryRegistered.set(false)
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
            discoveryRegistered.set(false)
        }

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            if (!running.get()) return
            resolveChannel?.trySend(serviceInfo)
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            if (!running.get()) return
            if (activeServiceName != null && activeServiceName == serviceInfo.serviceName) {
                activeServiceName = null
                onServiceLost()
            }
        }
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val mgr = nsdManager ?: return

        acquireMulticastLock()

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val channel = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        scope = newScope
        resolveChannel = channel

        workerJob = newScope.launch {
            for (candidate in channel) {
                if (!running.get()) break
                val resolved = resolveWithRetry(mgr, candidate) ?: continue
                if (!running.get()) break
                val hostAddr = resolved.host ?: continue
                val port = resolved.port
                if (port !in 1024..65535) continue

                if (!AdbNetworkUtils.isOwnDeviceAddress(hostAddr)) {
                    continue
                }

                val listeningHost = AdbNetworkUtils.findListeningLocalHost(
                    context = context,
                    reportedHost = hostAddr,
                    port = port,
                )
                if (listeningHost != null) {
                    activeServiceName = resolved.serviceName
                    onServiceFound(listeningHost, port)
                }
            }
        }

        runCatching {
            mgr.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        resolveChannel?.close()
        resolveChannel = null
        workerJob?.cancel()
        workerJob = null
        scope?.cancel()
        scope = null
        activeServiceName = null

        if (discoveryRegistered.getAndSet(false)) {
            runCatching { nsdManager?.stopServiceDiscovery(discoveryListener) }
        }
        releaseMulticastLock()
    }

    private suspend fun resolveWithRetry(mgr: NsdManager, info: NsdServiceInfo): NsdServiceInfo? {
        repeat(3) { attempt ->
            if (!running.get()) return null
            val (resolved, errorCode) = resolveOnce(mgr, info)
            if (resolved != null) return resolved
            if (errorCode == NsdManager.FAILURE_ALREADY_ACTIVE && attempt < 2) {
                delay(160L * (attempt + 1))
            } else {
                return null
            }
        }
        return null
    }

    private suspend fun resolveOnce(
        mgr: NsdManager,
        info: NsdServiceInfo,
    ): Pair<NsdServiceInfo?, Int> {
        return withTimeoutOrNull(2_500L) {
            suspendCancellableCoroutine { cont ->
                val resumed = AtomicBoolean(false)
                val listener = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                        if (resumed.compareAndSet(false, true) && cont.isActive) {
                            cont.resume(null to errorCode)
                        }
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo?) {
                        if (resumed.compareAndSet(false, true) && cont.isActive) {
                            cont.resume(serviceInfo to 0)
                        }
                    }
                }
                runCatching {
                    @Suppress("DEPRECATION")
                    mgr.resolveService(info, listener)
                }.onFailure {
                    if (resumed.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(null to NsdManager.FAILURE_INTERNAL_ERROR)
                    }
                }
            }
        } ?: (null to NsdManager.FAILURE_INTERNAL_ERROR)
    }

    private fun acquireMulticastLock() {
        runCatching {
            val lock = wifiManager?.createMulticastLock("xiaomitool_adb_mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
            multicastLock = lock
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            multicastLock?.let {
                if (it.isHeld) it.release()
            }
        }
        multicastLock = null
    }

    companion object {
        const val SERVICE_PAIRING = "_adb-tls-pairing._tcp"
        const val SERVICE_CONNECT = "_adb-tls-connect._tcp"
    }
}

/**
 * Local network interface and active port probing utilities for on-device Wireless ADB.
 */
object AdbNetworkUtils {

    /**
     * Returns the active Wi-Fi IPv4 address (e.g. `192.168.1.15`) shown in Android's
     * Wireless Debugging settings screen, or `null` if unavailable.
     */
    fun getActiveWifiIpv4(context: Context): String? {
        runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val active = cm?.activeNetwork
            val linkProps = if (active != null) cm.getLinkProperties(active) else null
            val ipv4 = linkProps?.linkAddresses
                ?.map { it.address }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
            if (!ipv4.isNullOrBlank()) return ipv4
        }

        return runCatching {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            val preferred = interfaces.sortedBy { ni ->
                when {
                    ni.name.startsWith("wlan", ignoreCase = true) -> 0
                    ni.name.startsWith("ap", ignoreCase = true) -> 1
                    else -> 2
                }
            }
            for (ni in preferred) {
                if (ni.isLoopback || !ni.isUp) continue
                for (addr in Collections.list(ni.inetAddresses)) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank()) return@runCatching ip
                    }
                }
            }
            null
        }.getOrNull()
    }

    /**
     * Strips any `%iface` IPv6 scope suffix for canonical host comparison.
     */
    fun normalizeHost(rawHost: String): String = rawHost.substringBefore('%').trim()

    /**
     * Checks whether [candidate] belongs to one of THIS phone's network interfaces.
     */
    fun isOwnDeviceAddress(candidate: InetAddress): Boolean {
        if (candidate.isLoopbackAddress) return true
        val candidateBytes = candidate.address
        val candidateNorm = candidate.hostAddress?.let(::normalizeHost).orEmpty()

        return runCatching {
            for (ni in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (local in Collections.list(ni.inetAddresses)) {
                    if (local.address.contentEquals(candidateBytes)) return@runCatching true
                    val localNorm = local.hostAddress?.let(::normalizeHost).orEmpty()
                    if (candidateNorm.isNotEmpty() && candidateNorm.equals(localNorm, ignoreCase = true)) {
                        return@runCatching true
                    }
                }
            }
            false
        }.getOrDefault(false)
    }

    /**
     * Determines the exact local IP address on which `adbd` is currently listening for [port]
     * without opening a client connection to `adbd`'s accept queue.
     *
     * In the Linux kernel (`inet_csk_bind_conflict`), attempting to `bind()` a new `ServerSocket`
     * from our unprivileged app UID to an `(IP, port)` already in `TCP_LISTEN` by `adbd` (`uid 2000`)
     * deterministically throws [BindException] (`EADDRINUSE`), whereas stale mDNS ports or unbound
     * interfaces bind and close immediately.
     */
    fun findListeningLocalHost(
        context: Context,
        reportedHost: InetAddress?,
        port: Int,
    ): String? {
        if (port !in 1024..65535) return null

        val candidates = LinkedHashMap<String, InetAddress>()
        fun addCandidate(addr: InetAddress?) {
            val host = addr?.hostAddress ?: return
            if (host.isNotBlank() && !candidates.containsKey(host)) {
                candidates[host] = addr
            }
        }

        // 1. Prefer active Wi-Fi IPv4 first (avoids IPv6 scope ID issues in Java Socket/SSLSocket)
        getActiveWifiIpv4(context)?.let { ip ->
            runCatching { InetAddress.getByName(ip) }.getOrNull()?.let(::addCandidate)
        }

        // 2. Match reportedHost against local NetworkInterface addresses so IPv6 link-local has %wlan0 scope
        if (reportedHost != null) {
            val matchedScoped = findMatchingScopedLocalAddress(reportedHost)
            addCandidate(matchedScoped ?: reportedHost)
        }

        // 3. All other active local IPv4 addresses
        runCatching {
            for (ni in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp || ni.isLoopback) continue
                for (addr in Collections.list(ni.inetAddresses)) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addCandidate(addr)
                    }
                }
            }
        }

        // 4. Loopback IPv4 (covers `adb tcpip 5555` or wildcard 0.0.0.0 listeners)
        runCatching { InetAddress.getByName("127.0.0.1") }.getOrNull()?.let(::addCandidate)

        for ((hostStr, inetAddr) in candidates) {
            if (isPortActivelyBound(inetAddr, port)) {
                return hostStr
            }
        }
        return null
    }

    /**
     * Builds an ordered list of candidate host strings to try when pairing or connecting to [port].
     * Even if the user entered `127.0.0.1` manually while `adbd` only bound `192.168.1.x`,
     * the actual listening local interface is placed first.
     */
    fun buildCandidateHosts(context: Context, requestedHost: String, port: Int): List<String> {
        val ordered = LinkedHashSet<String>()
        val cleanReq = requestedHost.trim().ifBlank { "127.0.0.1" }
        val reqInet = runCatching { InetAddress.getByName(cleanReq) }.getOrNull()

        // If port is locally verifiable as bound on a specific local IP, try that exact IP first!
        findListeningLocalHost(context, reqInet, port)?.let { ordered.add(it) }

        ordered.add(cleanReq)
        getActiveWifiIpv4(context)?.let { ordered.add(it) }
        ordered.add("127.0.0.1")
        return ordered.toList()
    }

    private fun findMatchingScopedLocalAddress(target: InetAddress): InetAddress? {
        val targetBytes = target.address
        return runCatching {
            for (ni in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp) continue
                for (local in Collections.list(ni.inetAddresses)) {
                    if (local.address.contentEquals(targetBytes)) {
                        return@runCatching local
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun isPortActivelyBound(address: InetAddress, port: Int): Boolean {
        return try {
            ServerSocket().use { socket ->
                socket.reuseAddress = false
                socket.bind(InetSocketAddress(address, port), 1)
            }
            false
        } catch (_: BindException) {
            true
        } catch (_: IOException) {
            false
        }
    }
}
