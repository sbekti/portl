package com.bekti.portl.vpn

import java.net.Inet6Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkResolverTest {
    private val linkLocal = Inet6Address.getByAddress(
        null,
        byteArrayOf(0xfe.toByte(), 0x80.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1),
        3
    )

    @Test
    fun `IPv4 servers come first`() {
        assertEquals("10.0.0.1:53", networkResolver(listOf(linkLocal, InetAddress.getByName("10.0.0.1"))))
    }

    @Test
    fun `a scoped IPv6 server is used when there is no IPv4 one`() {
        assertEquals("[fe80:0:0:0:0:0:0:1%3]:53", networkResolver(listOf(linkLocal)))
    }

    @Test
    fun `no servers give no resolver`() {
        assertNull(networkResolver(emptyList()))
    }
}
