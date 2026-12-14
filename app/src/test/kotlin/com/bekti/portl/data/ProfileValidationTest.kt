package com.bekti.portl.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileValidationTest {
    @Test fun rejectsMalformedResolverAddresses() {
        for (address in listOf("bad..host:53", "[not-ip]:53", "host:53/path", "user@host:53", "host:0")) {
            assertFalse(address, ProfileValidation.isResolverValid(Transport.Udp, address))
        }
        assertFalse(ProfileValidation.isResolverValid(Transport.Doh, "https://resolver.example:65536/dns-query"))
    }

    private fun profile(
        name: String = "Home",
        domain: String = "t.example.com",
        key: String = "0123456789abcdef".repeat(4),
        transport: Transport = Transport.Udp,
        resolver: String = transport.defaultResolver
    ) = Profile(name = name, domain = domain, publicKey = key, transport = transport, resolver = resolver)

    @Test
    fun `valid profiles pass for each transport`() {
        Transport.entries.forEach { transport ->
            assertNull(transport.name, ProfileValidation.validate(profile(transport = transport), Routing()))
        }
    }

    @Test
    fun `name is required`() {
        assertEquals(ProfileError.NameMissing, ProfileValidation.validate(profile(name = " "), Routing()))
    }

    @Test
    fun `domain fits the bundled dnstt client`() {
        val longest = "a".repeat(50) + "." + "b".repeat(50)
        assertEquals(null, ProfileValidation.validate(profile(domain = longest), Routing()))
        assertEquals(
            ProfileError.DomainTooLong,
            ProfileValidation.validate(profile(domain = longest + "b"), Routing())
        )
    }

    @Test
    fun `domain is required and must be a real name`() {
        assertEquals(ProfileError.DomainMissing, ProfileValidation.validate(profile(domain = ""), Routing()))
        assertEquals(ProfileError.DomainInvalid, ProfileValidation.validate(profile(domain = "t"), Routing()))
        assertEquals(
            ProfileError.DomainInvalid,
            ProfileValidation.validate(profile(domain = "https://t.example.com"), Routing())
        )
        assertEquals(
            ProfileError.DomainInvalid,
            ProfileValidation.validate(profile(domain = "t..example.com"), Routing())
        )
        assertEquals(
            ProfileError.DomainInvalid,
            ProfileValidation.validate(profile(domain = "t.Example.com"), Routing())
        )
    }

    @Test
    fun `public key is required and must be 64 lowercase hex characters`() {
        assertEquals(ProfileError.KeyMissing, ProfileValidation.validate(profile(key = ""), Routing()))
        assertEquals(ProfileError.KeyInvalid, ProfileValidation.validate(profile(key = "abc"), Routing()))
        assertEquals(
            ProfileError.KeyInvalid,
            ProfileValidation.validate(profile(key = "g".repeat(64)), Routing())
        )
        assertEquals(
            ProfileError.KeyInvalid,
            ProfileValidation.validate(profile(key = "A".repeat(64)), Routing())
        )
    }

    @Test
    fun `resolver must match the transport`() {
        assertEquals(
            ProfileError.ResolverInvalid,
            ProfileValidation.validate(profile(resolver = "1.1.1.1"), Routing())
        )
        assertEquals(
            ProfileError.ResolverInvalid,
            ProfileValidation.validate(profile(resolver = "https://cloudflare-dns.com/dns-query"), Routing())
        )
        assertEquals(
            ProfileError.ResolverInvalid,
            ProfileValidation.validate(
                profile(transport = Transport.Doh, resolver = "cloudflare-dns.com"),
                Routing()
            )
        )
        assertEquals(
            ProfileError.ResolverInvalid,
            ProfileValidation.validate(
                profile(transport = Transport.Doh, resolver = "http://cloudflare-dns.com/dns-query"),
                Routing()
            )
        )
        assertNull(
            ProfileValidation.validate(
                profile(transport = Transport.Dot, resolver = "[2606:4700:4700::1111]:853"),
                Routing()
            )
        )
    }

    @Test
    fun `only mode needs at least one app`() {
        assertEquals(
            ProfileError.OnlyNoApps,
            ProfileValidation.validate(profile(), Routing(Routing.Mode.Only))
        )
        assertNull(
            ProfileValidation.validate(
                profile(),
                Routing(Routing.Mode.Only, setOf("com.android.chrome"))
            )
        )
    }

    @Test
    fun `all and except accept any selection`() {
        assertNull(ProfileValidation.validate(profile(), Routing(Routing.Mode.All)))
        assertNull(
            ProfileValidation.validate(
                profile(),
                Routing(Routing.Mode.All, setOf("com.android.chrome"))
            )
        )
        assertNull(ProfileValidation.validate(profile(), Routing(Routing.Mode.Except)))
        assertNull(
            ProfileValidation.validate(
                profile(),
                Routing(Routing.Mode.Except, setOf("com.android.chrome"))
            )
        )
    }

    @Test
    fun `normalization strips the trailing dot and lowercases`() {
        assertEquals("t.example.com", ProfileValidation.normalizeDomain(" T.Example.COM. "))
        assertEquals(
            "0123456789abcdef".repeat(4),
            ProfileValidation.normalizePublicKey(" ${"0123456789ABCDEF".repeat(4)} ")
        )
    }

    @Test
    fun `normalization removes line breaks from a pasted public key`() {
        val wrapped = "0123456789abcdef\n".repeat(3) + "0123456789abcdef"
        assertEquals("0123456789abcdef".repeat(4), ProfileValidation.normalizePublicKey(wrapped))
    }

    @Test
    fun `network DNS skips the resolver for UDP only`() {
        val udp = profile(resolver = "").copy(useNetworkDns = true)
        assertNull(ProfileValidation.validate(udp, Routing()))
        val dot = profile(transport = Transport.Dot, resolver = "").copy(useNetworkDns = true)
        assertEquals(ProfileError.ResolverMissing, ProfileValidation.validate(dot, Routing()))
    }
}
