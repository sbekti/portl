package com.bekti.portl.diag

import com.bekti.portl.data.AppData
import com.bekti.portl.data.Profile
import com.bekti.portl.data.Routing
import com.bekti.portl.vpn.TunnelState
import java.time.Instant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {
    private val profile = Profile(
        id = "one",
        name = "Home",
        domain = "secret.example.com",
        publicKey = "ab".repeat(32),
        resolver = "https://secret.example.com/dns-query"
    )

    @Test
    fun `text has state and counts but no profile details`() {
        val text = diagnosticsText(
            version = "0.1.0 (1)",
            android = "17 (SDK 37)",
            device = "Test Phone",
            data = AppData(
                server = profile,
                routing = Routing(Routing.Mode.Only, setOf("com.example.one", "com.example.two"))
            ),
            tunnel = TunnelState.Connected(profile, Instant.parse("2026-12-10T12:00:00Z")),
            log = listOf(LogLine("12:00:00.000", 'I', "app", "start"))
        )

        assertTrue(text.contains("Portl 0.1.0 (1)"))
        assertTrue(text.contains("Android 17 (SDK 37) on Test Phone"))
        assertTrue(text.contains("Tunnel: Connected since 2026-12-10T12:00:00Z"))
        assertTrue(text.contains("Server: saved"))
        assertTrue(text.contains("Routing: Only (2 apps selected)"))
        assertTrue(text.contains("12:00:00.000 I app: start"))
        assertFalse(text.contains(profile.domain))
        assertFalse(text.contains(profile.publicKey))
        assertFalse(text.contains(profile.resolver))
    }

    @Test
    fun `failure message is included`() {
        val text = diagnosticsText(
            version = "0.1.0 (1)",
            android = "17 (SDK 37)",
            device = "Test Phone",
            data = AppData(),
            tunnel = TunnelState.Failed(null, "The tunnel client stopped."),
            log = emptyList()
        )

        assertTrue(text.contains("Tunnel: Failed: The tunnel client stopped."))
        assertTrue(text.contains("Log (last 0 lines):"))
    }
}
