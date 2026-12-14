package com.bekti.portl.diag

import com.bekti.portl.R
import com.bekti.portl.data.Profile
import com.bekti.portl.data.Transport
import com.bekti.portl.data.defaultResolver
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsRunnerTest {
    private val server = Profile(name = "Home", domain = "t.example.com", publicKey = "a".repeat(64))

    private open class Fake(
        val type: NetworkType? = NetworkType.Wifi,
        val validated: Boolean = true,
        val captive: Boolean = false,
        val port: Int? = null,
        val handshakeOk: Boolean = true
    ) : DiagnosticsEnvironment {
        val probed = mutableListOf<Route>()
        override fun networkType() = type
        override fun isValidated() = validated
        override fun isCaptivePortal() = captive
        override suspend fun probe(route: Route, domain: String): ProbeResult {
            synchronized(probed) { probed += route }
            return ProbeResult.Reached(640)
        }
        override fun socksPort() = port
        override suspend fun handshake(port: Int) = handshakeOk
        override suspend fun webCheck(port: Int): Long? = 900
    }

    private fun run(environment: DiagnosticsEnvironment, profile: Profile? = server) =
        runBlocking { DiagnosticsRunner(environment).checks(profile).last() }

    private fun List<Check>.status(id: CheckId) = first { it.id == id }.status

    private val routeIds = listOf(CheckId.NetworkDns, CheckId.CloudflareUdp, CheckId.Dot, CheckId.Doh)

    @Test
    fun `without a server the route checks are skipped`() {
        val checks = run(Fake(), profile = null)
        routeIds.forEach { assertEquals(CheckStatus.Skipped(R.string.diag_add_server), checks.status(it)) }
    }

    @Test
    fun `while disconnected the tunnel checks are skipped`() {
        val checks = run(Fake(port = null))
        assertEquals(CheckStatus.Skipped(R.string.diag_connect_first), checks.status(CheckId.Handshake))
        assertEquals(CheckStatus.Skipped(R.string.diag_connect_first), checks.status(CheckId.Web))
    }

    @Test
    fun `without a network every check fails without probing`() {
        val fake = Fake(type = null, validated = false)
        val checks = run(fake)
        assertEquals(CheckStatus.Failed(R.string.diag_no_network), checks.status(CheckId.Network))
        routeIds.forEach { assertEquals(CheckStatus.Failed(R.string.diag_no_network), checks.status(it)) }
        assertTrue(fake.probed.isEmpty())
    }

    @Test
    fun `a sign-in page fails the internet check`() {
        val checks = run(Fake(validated = false, captive = true))
        assertEquals(CheckStatus.Failed(R.string.diag_sign_in_page), checks.status(CheckId.Internet))
    }

    @Test
    fun `working routes pass with their time`() {
        val checks = run(Fake())
        assertEquals(CheckStatus.Passed(R.string.diag_millis, listOf(640L)), checks.status(CheckId.Doh))
        assertEquals(Route(Transport.Doh, Transport.Doh.defaultResolver), checks.first { it.id == CheckId.Doh }.route)
    }

    @Test
    fun `the saved route is checked only when it differs from the standard ones`() {
        assertFalse(run(Fake()).any { it.id == CheckId.Saved })
        val custom = server.copy(resolver = "8.8.8.8:53")
        val saved = run(Fake(), custom).first { it.id == CheckId.Saved }
        assertEquals(Route(Transport.Udp, "8.8.8.8:53"), saved.route)
        assertFalse(run(Fake(), server.copy(useNetworkDns = true)).any { it.id == CheckId.Saved })
    }

    @Test
    fun `a failed handshake fails and skips the web check`() {
        val checks = run(Fake(port = 4000, handshakeOk = false))
        assertEquals(CheckStatus.Failed(R.string.diag_handshake_failed), checks.status(CheckId.Handshake))
        assertEquals(CheckStatus.Skipped(R.string.diag_needs_handshake), checks.status(CheckId.Web))
    }

    @Test
    fun `a connected tunnel passes both tunnel checks`() {
        val checks = run(Fake(port = 4000))
        assertEquals(CheckStatus.Passed(R.string.diag_handshake_ok), checks.status(CheckId.Handshake))
        assertEquals(CheckStatus.Passed(R.string.diag_millis, listOf(900L)), checks.status(CheckId.Web))
    }

    @Test
    fun `using a route updates only the route of the saved server`() {
        val doh = server.using(Route(Transport.Doh, Transport.Doh.defaultResolver))
        assertEquals(server.copy(transport = Transport.Doh, resolver = Transport.Doh.defaultResolver), doh)
        val network = doh.using(Route(Transport.Udp, "", networkDns = true))
        assertEquals(Transport.Udp, network.transport)
        assertEquals(Transport.Udp.defaultResolver, network.resolver)
        assertTrue(network.useNetworkDns)
        assertEquals(Route(Transport.Udp, "", networkDns = true), network.route())
    }
}
