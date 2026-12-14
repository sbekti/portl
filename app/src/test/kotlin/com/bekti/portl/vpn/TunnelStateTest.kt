package com.bekti.portl.vpn

import com.bekti.portl.data.Profile
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TunnelStateTest {
    private val profile = Profile(id = "one")

    @Test
    fun `active profile id follows the tunnel state`() {
        assertNull(TunnelState.Disconnected.activeProfileId)
        assertEquals("one", TunnelState.Connecting(profile).activeProfileId)
        assertEquals("one", TunnelState.Connected(profile, Instant.EPOCH).activeProfileId)
        assertNull(TunnelState.Disconnecting.activeProfileId)
    }

    @Test
    fun `failed keeps its profile id when there is one`() {
        assertEquals("one", TunnelState.Failed("one", "stopped").activeProfileId)
        assertNull(TunnelState.Failed(null, "bad request").activeProfileId)
    }
}
