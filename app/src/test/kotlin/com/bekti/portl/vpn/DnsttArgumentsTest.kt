package com.bekti.portl.vpn

import com.bekti.portl.data.Profile
import com.bekti.portl.data.Transport
import com.bekti.portl.data.defaultResolver
import org.junit.Assert.assertEquals
import org.junit.Test

class DnsttArgumentsTest {
    @Test
    fun `each transport has its own flag before the resolver`() {
        val key = "0123456789abcdef".repeat(4)
        for ((transport, flag) in listOf(Transport.Udp to "-udp", Transport.Dot to "-dot", Transport.Doh to "-doh")) {
            val resolver = transport.defaultResolver
            val profile = Profile(domain = "t.example.com", publicKey = key, transport = transport, resolver = resolver)
            assertEquals(
                listOf(flag, resolver, "-pubkey", key, "t.example.com", "127.0.0.1:7000"),
                dnsttArguments(profile, 7000)
            )
        }
    }
}
