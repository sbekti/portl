package com.bekti.portl.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.bekti.portl.MainActivity
import com.bekti.portl.PortlApplication
import com.bekti.portl.R
import com.bekti.portl.data.Profile
import com.bekti.portl.data.ProfileValidation
import com.bekti.portl.data.Routing
import com.bekti.portl.data.Transport
import com.bekti.portl.data.usesNetworkDns
import com.bekti.portl.diag.Logger
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Instant
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Owns the VPN descriptor and serializes the process-wide native engine across service instances. */
class PortlVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val log = Logger("vpn")
    private val vault get() = (application as PortlApplication).vault

    @Volatile private var session: Job? = null

    @Volatile private var latestStartId = 0
    private var tun: ParcelFileDescriptor? = null

    // A reconnect keeps the old TUN open until the next session establishes its own, as Android's VPN
    // handover allows, so routed apps never fall back to the ordinary network in between.
    @Volatile private var handover = false
    private var retiringTun: ParcelFileDescriptor? = null

    @Volatile private var dnstt: DnsttClient? = null
    private var hevStarted = false
    private var sampler: Job? = null
    private lateinit var meter: TrafficMeter

    @Volatile private var foreground = false
    private var currentProfileId: String? = null
    private var lastCommandId = 0
    private var processWatch: Job? = null
    private val recoveryEvents = Channel<Unit>(Channel.CONFLATED)

    @Volatile private var network: Network? = null
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            if (this@PortlVpnService.network == network) updateNetwork(null)
        }
        override fun onAvailable(network: Network) = updateNetwork(network)
    }

    override fun onCreate() {
        super.onCreate()
        // The default callback can switch to our own VPN when the TUN comes up.
        val upstream = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        getSystemService(ConnectivityManager::class.java)
            .registerBestMatchingNetworkCallback(upstream, networkCallback, Handler(mainLooper))
        val channel =
            NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastCommandId = startId
        when (intent?.action) {
            ACTION_CONNECT, ACTION_RECONNECT, null -> {
                if (intent?.action == ACTION_RECONNECT) stopTunnel(handover = true)
                beginForeground()
                if (session?.isActive != true || intent?.action == ACTION_RECONNECT) {
                    latestStartId = startId
                    session = scope.launch {
                        engineMutex.withLock {
                            // The session this one replaces has ended, so a later end is not a handover.
                            handover = false
                            try {
                                currentProfileId = null
                                val data = if (intent?.action == null) vault.data.first() else null
                                if (data != null && vault.unreadable.value) {
                                    publish(TunnelState.Failed(null, getString(R.string.error_data_read)))
                                    return@withLock
                                }
                                val profile = data?.server ?: intent?.toProfile()
                                if (data != null && profile == null) {
                                    publish(TunnelState.Failed(null, getString(R.string.error_always_on_profile)))
                                    return@withLock
                                }
                                val routing = data?.routing ?: intent?.toRouting()
                                runTunnel(profile, routing)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                log.warn("tunnel failed", error)
                                publish(
                                    TunnelState.Failed(currentProfileId, getString(R.string.error_unexpected))
                                )
                            } finally {
                                withContext(NonCancellable) {
                                    releaseResources()
                                    if (TunnelStatus.state.value !is TunnelState.Failed) {
                                        publish(
                                            TunnelState.Disconnected
                                        )
                                    }
                                    finishSession(startId)
                                }
                            }
                        }
                    }
                }
            }

            ACTION_DISCONNECT -> {
                if (isAlwaysOn) {
                    startActivity(
                        Intent(android.provider.Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } else {
                    stopTunnel()
                }
            }

            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun beginForeground() {
        val notification = startNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foreground = true
    }

    private fun stopTunnel(handover: Boolean = false) {
        this.handover = handover
        if (TunnelStatus.state.value is TunnelState.Connecting || TunnelStatus.state.value is TunnelState.Connected) {
            publish(TunnelState.Disconnecting)
        }
        val stopping = session
        val requestId = latestStartId
        stopping?.cancel()
        dnstt?.kill()
        scope.launch {
            stopping?.join()
            if (latestStartId != requestId || session !== stopping) return@launch
            engineMutex.withLock {
                if (latestStartId == requestId && session === stopping) {
                    publish(TunnelState.Disconnected)
                    finishSession(requestId)
                }
            }
        }
    }

    private suspend fun finishSession(requestId: Int) = withContext(NonCancellable + Dispatchers.Main.immediate) {
        // Service commands arrive on main. Check ownership and remove the notification there
        // as one operation so an old session cannot stop a newer foreground connection.
        if (latestStartId == requestId) {
            if (foreground) stopForeground(STOP_FOREGROUND_REMOVE)
            foreground = false
            stopSelf(lastCommandId)
        }
    }

    override fun onRevoke() {
        log.warn(getString(R.string.error_revoked))
        stopTunnel()
    }

    override fun onDestroy() {
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback)
        stopTunnel()
        scope.cancel()
        if (TunnelStatus.state.value !is TunnelState.Failed) TunnelStatus.set(TunnelState.Disconnected)
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        super.onDestroy()
    }

    private suspend fun runTunnel(profile: Profile?, routing: Routing?) {
        if (profile == null || routing == null) {
            publish(TunnelState.Failed(null, getString(R.string.error_bad_request)))
            return
        }
        currentProfileId = profile.id
        val invalid = ProfileValidation.validate(profile, routing)
        if (invalid != null || prepare(this) != null) {
            publish(
                TunnelState.Failed(profile.id, getString(invalid?.message ?: R.string.error_permission_revoked))
            )
            return
        }
        val selected = installedPackages(routing.packages)
        if (routing.mode == Routing.Mode.Only && selected.isEmpty()) {
            publish(TunnelState.Failed(profile.id, getString(R.string.error_only_missing)))
            return
        }
        publish(TunnelState.Connecting(profile, alwaysOn = isAlwaysOn))
        tun = establish(routing, selected)
        // Android now routes through the new TUN, so the old one can go.
        retiringTun?.closeQuietly()
        retiringTun = null
        meter = TrafficMeter(SystemClock.elapsedRealtime(), profile)
        TunnelTraffic.publish(meter.stats)
        sampler = scope.launch {
            while (isActive) {
                delay(1_000)
                sampleTraffic()
            }
        }
        var attempt = 0
        var connectedBefore = false
        while (coroutineContext.isActive) {
            publish(
                TunnelState.Connecting(
                    profile,
                    when {
                        !hasNetwork() -> getString(R.string.status_waiting_network)
                        connectedBefore || attempt > 0 -> getString(R.string.status_reconnecting)
                        else -> null
                    },
                    isAlwaysOn
                )
            )
            if (!hasNetwork()) {
                recoveryEvents.receive()
                continue
            }
            val attemptNetwork = underlyingNetwork()
            try {
                if (connectedBefore || attempt > 0) synchronized(meter) { meter.retry() }
                val client = startDnstt(profile)
                dnstt = client
                processWatch = scope.launch {
                    client.awaitExit()
                    if (isActive && dnstt === client) {
                        log.warn(getString(R.string.error_dnstt_exited))
                        recoveryEvents.trySend(Unit)
                    }
                }
                coroutineContext.ensureActive()
                if (!client.awaitSocks(HANDSHAKE_TIMEOUT_MILLIS)) throw IOException(getString(R.string.error_handshake))
                if (underlyingNetwork() != attemptNetwork) throw IOException("Underlying network changed")
                log.info("socks handshake ok")
                TunnelLink.socksPort = client.port
                val config = writeHevConfig(client.port)
                if (!HevTunnel.TProxyStartService(
                        config.path,
                        checkNotNull(tun).fd
                    )
                ) {
                    throw IOException(getString(R.string.error_hev_start))
                }
                synchronized(meter) {
                    meter.checked(SystemClock.elapsedRealtime())
                    hevStarted = true
                }
                publish(TunnelState.Connected(profile, Instant.now(), routing, isAlwaysOn))
                log.info("connected")
                connectedBefore = true
                attempt = 0
                var failures = 0
                val network = attemptNetwork
                while (coroutineContext.isActive && client.isRunning && HevTunnel.TProxyIsRunning() &&
                    underlyingNetwork() == network
                ) {
                    val changed = withTimeoutOrNull(HEALTH_INTERVAL_MILLIS) { recoveryEvents.receive() }
                    coroutineContext.ensureActive()
                    if (changed == null) {
                        if (client.awaitSocks(HANDSHAKE_TIMEOUT_MILLIS)) {
                            synchronized(meter) { meter.checked(SystemClock.elapsedRealtime()) }
                            failures = 0
                        } else {
                            failures++
                        }
                        if (failures >= 2) break
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: LinkageError) {
                log.warn("native engine unavailable", error)
                val message = getString(R.string.error_unsupported_device)
                // Always-on restarts a stopped VPN service, so it stays up with traffic blocked instead.
                if (!isAlwaysOn) {
                    publish(TunnelState.Failed(profile.id, message))
                    return
                }
                publish(TunnelState.Connecting(profile, message, isAlwaysOn))
                kotlinx.coroutines.awaitCancellation()
            } catch (error: IOException) {
                log.warn("connection attempt failed", error)
            } finally {
                stopEngines()
            }
            coroutineContext.ensureActive()
            publish(TunnelState.Connecting(profile, getString(R.string.status_reconnecting), isAlwaysOn))
            while (recoveryEvents.tryReceive().isSuccess) {
                // Discard the completed attempt's exit signal before starting backoff.
            }
            if (underlyingNetwork() == attemptNetwork) {
                withTimeoutOrNull(retryDelayMillis(attempt)) { recoveryEvents.receive() }
            }
            attempt = (attempt + 1).coerceAtMost(5)
        }
    }

    /** Establishes the TUN with self-exclusion and the chosen per-app mode. */
    private fun establish(routing: Routing, selected: Set<String>): ParcelFileDescriptor {
        val builder = Builder()
            .setSession("Portl")
            .setMtu(MTU)
            // No IPv6 address or route: Android then blocks IPv6 for routed apps at once, since the server is
            // IPv4-only and an IPv6 connection would only fail after a round trip through the tunnel.
            .addAddress(VPN_IPV4, 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(DNS_IPV4)

        when (routing.mode) {
            Routing.Mode.All -> builder.addDisallowedApplication(packageName)

            Routing.Mode.Only -> {
                var added = 0
                selected.forEach { if (runCatching { builder.addAllowedApplication(it) }.isSuccess) added++ }
                if (added == 0) throw IOException(getString(R.string.error_only_missing))
            }

            Routing.Mode.Except -> {
                builder.addDisallowedApplication(packageName)
                selected.forEach {
                    try {
                        builder.addDisallowedApplication(it)
                    } catch (_: PackageManager.NameNotFoundException) {
                        // Skip an app that was uninstalled since the selection was made.
                    }
                }
            }
        }

        return builder.establish() ?: throw IOException(getString(R.string.error_tun))
    }

    private suspend fun startDnstt(saved: Profile): DnsttClient {
        val binary = File(applicationInfo.nativeLibraryDir, "libdnstt.so")
        if (!binary.canExecute()) throw IOException(getString(R.string.error_unsupported_device))
        val profile = if (saved.usesNetworkDns) saved.copy(resolver = networkDnsResolver()) else saved

        repeat(LOCAL_PORT_ATTEMPTS) {
            coroutineContext.ensureActive()
            val client = DnsttClient(binary, profile, freePort())
            try {
                client.start(scope)
            } catch (error: IOException) {
                throw IOException(getString(R.string.error_unsupported_device), error)
            }
            dnstt = client
            coroutineContext.ensureActive()
            if (client.awaitListening(LISTEN_TIMEOUT_MILLIS)) return client
            val wasRunning = client.isRunning
            client.stop()
            if (wasRunning) throw IOException(getString(R.string.error_dnstt_listen))
            log.warn("dnstt exited before listening; retrying")
        }
        throw IOException(getString(R.string.error_dnstt_start))
    }

    private fun sampleTraffic(stopping: Boolean = false) = synchronized(meter) {
        val counters = if (hevStarted) {
            val values = HevTunnel.TProxyGetStats()
            Traffic(values[0], values[1], values[2], values[3])
        } else {
            Traffic()
        }
        meter.sample(SystemClock.elapsedRealtime(), counters, stopping)
        TunnelTraffic.publish(meter.stats)
        if (stopping) hevStarted = false
    }

    private suspend fun stopEngines() = withContext(NonCancellable + Dispatchers.IO) {
        TunnelLink.socksPort = null
        processWatch?.cancel()
        processWatch = null
        if (hevStarted) {
            sampleTraffic(stopping = true)
            HevTunnel.TProxyStopService()
        }
        val client = dnstt
        dnstt = null
        client?.stop()
    }

    private suspend fun releaseResources() {
        sampler?.cancelAndJoin()
        sampler = null
        stopEngines()
        if (handover) {
            retiringTun = tun ?: retiringTun
        } else {
            tun?.closeQuietly()
            retiringTun?.closeQuietly()
            retiringTun = null
        }
        tun = null
    }

    private fun updateNetwork(value: Network?) {
        if (network == value) return
        network = value
        recoveryEvents.trySend(Unit)
    }

    private fun underlyingNetwork() = network

    /** The current network's DNS server, read on every attempt so a new network brings its own. */
    private fun networkDnsResolver(): String {
        val servers = network?.let { getSystemService(ConnectivityManager::class.java).getLinkProperties(it) }
            ?.dnsServers.orEmpty()
        return networkResolver(servers) ?: throw IOException(getString(R.string.error_no_network_dns))
    }

    private fun hasNetwork() = network != null

    private fun installedPackages(packages: Set<String>): Set<String> = packages
        .filter { it != packageName }
        .filter { runCatching { packageManager.getApplicationInfo(it, 0) }.isSuccess }
        .toSet()

    private fun freePort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private fun ParcelFileDescriptor.closeQuietly() {
        try {
            close()
        } catch (_: IOException) {
            // Already closed or the kernel is tearing it down.
        }
    }

    private fun writeHevConfig(port: Int): File {
        val file = File(filesDir, "hev.yaml")
        val hevLog = File(filesDir, "hev.log")
        if (hevLog.length() > MAX_HEV_LOG_BYTES) hevLog.delete()
        try {
            file.writeText(
                """
                tunnel:
                  name: tun0
                  mtu: $MTU
                  ipv4: $VPN_IPV4
                socks5:
                  address: 127.0.0.1
                  port: $port
                  # dnstt is TCP-only, so UDP ASSOCIATE is attempted and fails for non-DNS UDP.
                  udp: 'udp'
                # Stand-in addresses come from the benchmarking range, clear of the tunnel addresses above and
                # of 100.64.0.0/10, which Tailscale uses.
                mapdns:
                  address: $DNS_IPV4
                  port: 53
                  network: 198.19.0.0
                  netmask: 255.255.0.0
                  cache-size: 10000
                misc:
                  log-file: '${hevLog.path}'
                  log-level: warn
                  max-session-count: 1024
                """.trimIndent() + "\n"
            )
        } catch (error: IOException) {
            throw IOException(getString(R.string.error_config), error)
        }
        return file
    }

    private fun startNotification(): Notification {
        val state = TunnelStatus.state.value
        return when (state) {
            is TunnelState.Connecting, is TunnelState.Connected, is TunnelState.Disconnecting -> notification(state)
            else -> buildNotification(getString(R.string.status_connecting))
        }
    }

    private fun publish(state: TunnelState) {
        if (TunnelStatus.state.value == state) return
        TunnelStatus.set(state)
        if (foreground) notifyState()
    }

    private fun notifyState() {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification(TunnelStatus.state.value))
    }

    private fun notification(state: TunnelState): Notification {
        val text = when (state) {
            TunnelState.Disconnected -> getString(R.string.status_disconnected)

            is TunnelState.Connecting ->
                state.message
                    ?: getString(R.string.notification_connecting, state.profile.name)

            is TunnelState.Connected -> getString(R.string.notification_connected, state.profile.name)

            TunnelState.Disconnecting -> getString(R.string.status_disconnecting)

            is TunnelState.Failed -> state.message
        }
        return buildNotification(text)
    }

    /** The profile name is enough; the tunnel domain never appears where others can see it. */
    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val disconnect = if (isAlwaysOn) {
            PendingIntent.getActivity(
                this,
                2,
                Intent(android.provider.Settings.ACTION_VPN_SETTINGS),
                PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                this,
                1,
                Intent(this, PortlVpnService::class.java).setAction(ACTION_DISCONNECT),
                PendingIntent.FLAG_IMMUTABLE
            )
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tunnel)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(if (isAlwaysOn) R.string.vpn_settings else R.string.disconnect),
                    disconnect
                ).build()
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private val engineMutex = Mutex()

        const val ACTION_RECONNECT = "com.bekti.portl.RECONNECT"
        const val ACTION_CONNECT = "com.bekti.portl.CONNECT"
        const val ACTION_DISCONNECT = "com.bekti.portl.DISCONNECT"
        const val EXTRA_ID = "id"
        const val EXTRA_NAME = "name"
        const val EXTRA_DOMAIN = "domain"
        const val EXTRA_PUBLIC_KEY = "publicKey"
        const val EXTRA_TRANSPORT = "transport"
        const val EXTRA_RESOLVER = "resolver"
        const val EXTRA_NETWORK_DNS = "network_dns"
        const val EXTRA_ROUTING_MODE = "routingMode"
        const val EXTRA_PACKAGES = "packages"

        private const val CHANNEL = "vpn"
        private const val NOTIFICATION_ID = 1
        private const val MTU = 1500
        private const val VPN_IPV4 = "198.18.0.1"
        private const val DNS_IPV4 = "198.18.0.2"
        private const val HEALTH_INTERVAL_MILLIS = 60_000L
        private const val LISTEN_TIMEOUT_MILLIS = 5_000L
        private const val HANDSHAKE_TIMEOUT_MILLIS = 15_000
        private const val LOCAL_PORT_ATTEMPTS = 3
        private const val MAX_HEV_LOG_BYTES = 1_000_000L

        private fun Intent.toProfile(): Profile? {
            val transport = getStringExtra(EXTRA_TRANSPORT)
                ?.let { runCatching { Transport.valueOf(it) }.getOrNull() } ?: return null
            return Profile(
                id = getStringExtra(EXTRA_ID) ?: return null,
                name = getStringExtra(EXTRA_NAME) ?: return null,
                domain = getStringExtra(EXTRA_DOMAIN) ?: return null,
                publicKey = getStringExtra(EXTRA_PUBLIC_KEY) ?: return null,
                transport = transport,
                resolver = getStringExtra(EXTRA_RESOLVER) ?: return null,
                useNetworkDns = getBooleanExtra(EXTRA_NETWORK_DNS, false)
            )
        }

        private fun Intent.toRouting(): Routing? {
            val mode = getStringExtra(EXTRA_ROUTING_MODE)
                ?.let { runCatching { Routing.Mode.valueOf(it) }.getOrNull() } ?: return null
            return Routing(mode, getStringArrayExtra(EXTRA_PACKAGES)?.toSet() ?: emptySet())
        }
    }
}
