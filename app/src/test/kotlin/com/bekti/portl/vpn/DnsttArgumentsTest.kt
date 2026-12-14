package com.bekti.portl.vpn

import com.bekti.portl.data.Profile
import com.bekti.portl.data.Transport
import org.junit.Assert.assertEquals
import org.junit.Test

class DnsttArgumentsTest {
    private val key = "0123456789abcdef".repeat(4)

    private fun profile(transport: Transport, resolver: String) = Profile(
        domain = "t.example.com",
        publicKey = key,
        transport = transport,
        resolver = resolver
    )

    @Test
    fun `plain UDP`() {
        assertEquals(
            listOf("-udp", "1.1.1.1:53", "-pubkey", key, "t.example.com", "127.0.0.1:7000"),
            dnsttArguments(profile(Transport.Udp, "1.1.1.1:53"), 7000)
        )
    }

    @Test
    fun `DoT`() {
        assertEquals(
            listOf("-dot", "one.one.one.one:853", "-pubkey", key, "t.example.com", "127.0.0.1:7000"),
            dnsttArguments(profile(Transport.Dot, "one.one.one.one:853"), 7000)
        )
    }

    @Test
    fun `DoH`() {
        assertEquals(
            listOf(
                "-doh",
                "https://cloudflare-dns.com/dns-query",
                "-pubkey",
                key,
                "t.example.com",
                "127.0.0.1:7000"
            ),
            dnsttArguments(profile(Transport.Doh, "https://cloudflare-dns.com/dns-query"), 7000)
        )
    }
}
