package com.bekti.portl.vpn

import com.bekti.portl.data.Profile
import com.bekti.portl.data.Transport
import org.junit.Assert.assertEquals
import org.junit.Test

class RedactTest {
    private val key = "0123456789abcdef".repeat(4)
    private val profile = Profile(
        domain = "t.example.com",
        publicKey = key,
        transport = Transport.Doh,
        resolver = "https://resolver.example/dns-query"
    )

    @Test
    fun `removes the key, domain, and resolver`() {
        assertEquals(
            "server <domain> at <resolver> with <key>",
            redact("server t.example.com at https://resolver.example/dns-query with $key", profile)
        )
    }

    @Test
    fun `redacts mixed case output`() {
        assertEquals("<domain> <resolver> <key>", redact("T.Example.com RESOLVER.EXAMPLE ${key.uppercase()}", profile))
    }

    @Test
    fun `leaves other output alone`() {
        assertEquals("connection refused", redact("connection refused", profile))
    }

    @Test
    fun `removes a resolver hostname when only the host is printed`() {
        assertEquals("query via <resolver>", redact("query via resolver.example", profile))
    }

    @Test
    fun `removes a UDP resolver address without its port`() {
        val udp = profile.copy(transport = Transport.Udp, resolver = "1.1.1.1:53")
        assertEquals("query via <resolver>", redact("query via 1.1.1.1", udp))
    }

    @Test
    fun `removes a bracketed IPv6 resolver address`() {
        val dot = profile.copy(transport = Transport.Dot, resolver = "[2606:4700:4700::1111]:853")
        assertEquals("query via <resolver>", redact("query via 2606:4700:4700::1111", dot))
    }
}
