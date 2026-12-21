package com.bekti.portl.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileValidationTest {
    private val key = "0123456789abcdef".repeat(4)
    private val profile = Profile(name = "Home", domain = "t.example.com", publicKey = key)

    private fun problem(profile: Profile, routing: Routing = Routing()) = ProfileValidation.validate(profile, routing)

    private fun problem(transport: Transport, resolver: String) =
        problem(profile.copy(transport = transport, resolver = resolver))

    @Test
    fun `default resolvers pass for each transport`() {
        Transport.entries.forEach { assertNull(it.name, problem(it, it.defaultResolver)) }
        assertNull(problem(Transport.Dot, "[2606:4700:4700::1111]:853"))
    }

    @Test
    fun `resolver must be an address the transport can use`() {
        assertEquals(ProfileError.ResolverMissing, problem(Transport.Udp, ""))
        val udp = listOf(
            "1.1.1.1",
            "https://cloudflare-dns.com/dns-query",
            "bad..host:53",
            "[not-ip]:53",
            "host:53/path",
            "user@host:53",
            "host:0"
        )
        for (address in udp) assertEquals(address, ProfileError.ResolverInvalid, problem(Transport.Udp, address))
        val doh = listOf(
            "cloudflare-dns.com",
            "http://cloudflare-dns.com/dns-query",
            "https://resolver.example:65536/dns-query"
        )
        for (address in doh) assertEquals(address, ProfileError.ResolverInvalid, problem(Transport.Doh, address))
    }

    @Test
    fun `network DNS skips the resolver for UDP only`() {
        assertNull(problem(profile.copy(resolver = "", useNetworkDns = true)))
        val dot = profile.copy(transport = Transport.Dot, resolver = "", useNetworkDns = true)
        assertEquals(ProfileError.ResolverMissing, problem(dot))
    }

    @Test
    fun `name is required`() {
        assertEquals(ProfileError.NameMissing, problem(profile.copy(name = " ")))
    }

    @Test
    fun `domain is required and must be a real name`() {
        assertEquals(ProfileError.DomainMissing, problem(profile.copy(domain = "")))
        for (domain in listOf("t", "https://t.example.com", "t..example.com", "t.Example.com")) {
            assertEquals(domain, ProfileError.DomainInvalid, problem(profile.copy(domain = domain)))
        }
    }

    @Test
    fun `domain fits the bundled dnstt client`() {
        val longest = "a".repeat(50) + "." + "b".repeat(50)
        assertNull(problem(profile.copy(domain = longest)))
        assertEquals(ProfileError.DomainTooLong, problem(profile.copy(domain = longest + "b")))
    }

    @Test
    fun `public key is required and must be 64 lowercase hex characters`() {
        assertEquals(ProfileError.KeyMissing, problem(profile.copy(publicKey = "")))
        for (bad in listOf("abc", "g".repeat(64), "A".repeat(64))) {
            assertEquals(bad, ProfileError.KeyInvalid, problem(profile.copy(publicKey = bad)))
        }
    }

    @Test
    fun `only mode needs at least one app`() {
        val apps = setOf("com.android.chrome")
        assertEquals(ProfileError.OnlyNoApps, problem(profile, Routing(Routing.Mode.Only)))
        assertNull(problem(profile, Routing(Routing.Mode.Only, apps)))
        assertNull(problem(profile, Routing(Routing.Mode.Except)))
    }

    @Test
    fun `normalization cleans up what people paste`() {
        assertEquals("t.example.com", ProfileValidation.normalizeDomain(" T.Example.COM. "))
        assertEquals(key, ProfileValidation.normalizePublicKey(" ${key.uppercase()} "))
        assertEquals(key, ProfileValidation.normalizePublicKey("0123456789abcdef\n".repeat(4)))
    }
}
