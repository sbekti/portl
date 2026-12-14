package com.bekti.portl.data

import org.junit.Assert.assertFalse
import org.junit.Test

class ProfilePrivacyTest {
    private val profile = Profile(
        id = "one",
        name = "Home",
        domain = "t.example.com",
        publicKey = "ab".repeat(32),
        transport = Transport.Doh,
        resolver = "https://secret.example/dns-query"
    )

    @Test
    fun `profile text never prints the capability or resolver`() {
        val text = AppData(server = profile).toString()

        assertFalse(text.contains(profile.domain))
        assertFalse(text.contains(profile.publicKey))
        assertFalse(text.contains(profile.resolver))
    }
}
