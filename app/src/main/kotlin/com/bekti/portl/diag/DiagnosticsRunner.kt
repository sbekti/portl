package com.bekti.portl.diag

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.annotation.StringRes
import com.bekti.portl.R
import com.bekti.portl.data.Profile
import com.bekti.portl.data.Transport
import com.bekti.portl.data.defaultResolver
import com.bekti.portl.data.usesNetworkDns
import com.bekti.portl.vpn.TunnelLink
import com.bekti.portl.vpn.socksGreeting
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class CheckId { Network, Internet, NetworkDns, CloudflareUdp, Dot, Doh, Saved, Handshake, Web }

sealed interface CheckStatus {
    data object Pending : CheckStatus

    data object Running : CheckStatus

    data class Passed(@StringRes val detail: Int, val args: List<Any> = emptyList()) : CheckStatus

    data class Failed(@StringRes val reason: Int, val args: List<Any> = emptyList()) : CheckStatus

    data class Skipped(@StringRes val reason: Int) : CheckStatus
}

/** One row of the checklist. Route checks carry the route that Use would save. */
data class Check(val id: CheckId, val status: CheckStatus = CheckStatus.Pending, val route: Route? = null)

enum class NetworkType { Wifi, Cellular, Ethernet, Other }

/** What the checks need from the device; a fake stands in for it in tests. */
interface DiagnosticsEnvironment {
    /** The physical network's type, or null without one. */
    fun networkType(): NetworkType?

    fun isValidated(): Boolean

    fun isCaptivePortal(): Boolean

    suspend fun probe(route: Route, domain: String): ProbeResult

    /** The live tunnel's local port, or null when not connected. */
    fun socksPort(): Int?

    suspend fun handshake(port: Int): Boolean

    /** Milliseconds to load the test page through the tunnel, or null when it fails. */
    suspend fun webCheck(port: Int): Long?
}

/** The route a saved server uses, in the form the checklist compares against. */
fun Profile.route(): Route = if (usesNetworkDns) {
    Route(Transport.Udp, "", networkDns = true)
} else {
    Route(transport, resolver.trim())
}

/** This server switched to [route], keeping a usable UDP resolver behind the network DNS setting. */
fun Profile.using(route: Route): Profile = if (route.networkDns) {
    copy(
        transport = Transport.Udp,
        resolver = if (transport == Transport.Udp) resolver else Transport.Udp.defaultResolver,
        useNetworkDns = true
    )
} else {
    copy(transport = route.transport, resolver = route.resolver, useNetworkDns = false)
}

private val standardRoutes = listOf(
    CheckId.NetworkDns to Route(Transport.Udp, "", networkDns = true),
    CheckId.CloudflareUdp to Route(Transport.Udp, Transport.Udp.defaultResolver),
    CheckId.Dot to Route(Transport.Dot, Transport.Dot.defaultResolver),
    CheckId.Doh to Route(Transport.Doh, Transport.Doh.defaultResolver)
)

/** Every check for [profile], none run yet. The saved route gets its own row only when it is not a standard one. */
fun checklist(profile: Profile?): List<Check> {
    val saved = profile?.route()?.takeIf { route -> standardRoutes.none { it.second == route } }
    return buildList {
        add(Check(CheckId.Network))
        add(Check(CheckId.Internet))
        standardRoutes.forEach { (id, route) -> add(Check(id, route = route)) }
        saved?.let { add(Check(CheckId.Saved, route = it)) }
        add(Check(CheckId.Handshake))
        add(Check(CheckId.Web))
    }
}

class DiagnosticsRunner(private val environment: DiagnosticsEnvironment) {
    /** Emits the whole checklist after every change and completes when every check has a result. */
    fun checks(profile: Profile?): Flow<List<Check>> = channelFlow {
        var rows = checklist(profile)
        val routes = rows.mapNotNull { check -> check.route?.let { check.id to it } }
        val lock = Mutex()
        suspend fun set(id: CheckId, status: CheckStatus) = lock.withLock {
            rows = rows.map { if (it.id == id) it.copy(status = status) else it }
            send(rows)
        }
        send(rows)

        val type = environment.networkType()
        set(CheckId.Network, type?.let { CheckStatus.Passed(it.label) } ?: CheckStatus.Failed(R.string.diag_no_network))
        set(
            CheckId.Internet,
            when {
                environment.isValidated() -> CheckStatus.Passed(R.string.diag_works_without_tunnel)
                environment.isCaptivePortal() -> CheckStatus.Failed(R.string.diag_sign_in_page)
                else -> CheckStatus.Failed(R.string.diag_no_internet)
            }
        )

        routes.map { (id, route) ->
            launch {
                when {
                    profile == null -> set(id, CheckStatus.Skipped(R.string.diag_add_server))

                    type == null -> set(id, CheckStatus.Failed(R.string.diag_no_network))

                    else -> {
                        set(id, CheckStatus.Running)
                        set(id, environment.probe(route, profile.domain).status)
                    }
                }
            }
        }.forEach { it.join() }

        val port = environment.socksPort()
        if (port == null) {
            set(CheckId.Handshake, CheckStatus.Skipped(R.string.diag_connect_first))
            set(CheckId.Web, CheckStatus.Skipped(R.string.diag_connect_first))
        } else {
            set(CheckId.Handshake, CheckStatus.Running)
            if (environment.handshake(port)) {
                set(CheckId.Handshake, CheckStatus.Passed(R.string.diag_handshake_ok))
                set(CheckId.Web, CheckStatus.Running)
                set(
                    CheckId.Web,
                    environment.webCheck(port)?.let { CheckStatus.Passed(R.string.diag_millis, listOf(it)) }
                        ?: CheckStatus.Failed(R.string.diag_web_failed)
                )
            } else {
                set(CheckId.Handshake, CheckStatus.Failed(R.string.diag_handshake_failed))
                set(CheckId.Web, CheckStatus.Skipped(R.string.diag_needs_handshake))
            }
        }
    }
}

private val NetworkType.label: Int
    get() = when (this) {
        NetworkType.Wifi -> R.string.diag_wifi
        NetworkType.Cellular -> R.string.diag_cellular
        NetworkType.Ethernet -> R.string.diag_ethernet
        NetworkType.Other -> R.string.diag_other_network
    }

private val ProbeResult.status: CheckStatus
    get() = when (this) {
        is ProbeResult.Reached -> if (server != null) {
            CheckStatus.Passed(R.string.diag_millis_server, listOf(server, millis))
        } else {
            CheckStatus.Passed(R.string.diag_millis, listOf(millis))
        }

        is ProbeResult.Failed -> CheckStatus.Failed(reason)
    }

/**
 * The device side of the checks. Portl is excluded from its own VPN, so the active network
 * here is the physical one even while the tunnel is up.
 */
class AndroidDiagnosticsEnvironment(context: Context) : DiagnosticsEnvironment {
    private val log = Logger("diag")
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    private fun capabilities() = connectivity.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }

    override fun networkType(): NetworkType? {
        val capabilities = capabilities() ?: return null
        return when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkType.Wifi
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkType.Cellular
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkType.Ethernet
            else -> NetworkType.Other
        }
    }

    override fun isValidated() = capabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

    override fun isCaptivePortal() =
        capabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true

    override suspend fun probe(route: Route, domain: String): ProbeResult {
        val network = connectivity.activeNetwork ?: return ProbeResult.Failed(R.string.diag_no_network)
        return probe(route, domain, network, connectivity.getLinkProperties(network)?.dnsServers.orEmpty())
    }

    override fun socksPort(): Int? = TunnelLink.socksPort

    override suspend fun handshake(port: Int): Boolean = withContext(Dispatchers.IO) {
        Socket().use { socksGreeting(it, port, TUNNEL_TIMEOUT_MILLIS) }
    }

    override suspend fun webCheck(port: Int): Long? = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
        val connection = URL(TEST_PAGE).openConnection(proxy) as HttpURLConnection
        try {
            connection.connectTimeout = TUNNEL_TIMEOUT_MILLIS
            connection.readTimeout = TUNNEL_TIMEOUT_MILLIS
            if (connection.responseCode == HttpURLConnection.HTTP_NO_CONTENT) {
                (System.nanoTime() - started) / 1_000_000
            } else {
                null
            }
        } catch (error: IOException) {
            log.warn("test page through the tunnel failed", error)
            null
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TUNNEL_TIMEOUT_MILLIS = 15_000
        const val TEST_PAGE = "https://www.gstatic.com/generate_204"
    }
}
