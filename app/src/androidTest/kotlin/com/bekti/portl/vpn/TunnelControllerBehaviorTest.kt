package com.bekti.portl.vpn

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.bekti.portl.data.Profile
import com.bekti.portl.data.Routing
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TunnelControllerBehaviorTest {
    @Before fun reset() {
        TunnelStatus.set(TunnelState.Disconnected)
    }

    @After fun cleanUp() {
        TunnelStatus.set(TunnelState.Disconnected)
    }

    @Test fun nativeEngineLoadsAndStartsIdle() {
        assertFalse(HevTunnel.TProxyIsRunning())
    }

    @Test fun duplicateConnectDoesNotReplaceActiveRequest() {
        val context = RecordingContext()
        val controller = TunnelController(context)
        assertTrue(controller.connect(Profile(id = "first"), Routing()))
        assertFalse(controller.connect(Profile(id = "second"), Routing()))
        assertEquals("first", controller.state.value.activeProfileId)
        assertEquals(1, context.starts)
    }

    @Test fun delayedReconnectCannotRestartADisconnectedTunnel() {
        val context = RecordingContext()
        val controller = TunnelController(context)
        assertFalse(controller.connect(Profile(id = "old"), Routing(), reconnect = true))
        assertEquals(0, context.starts)
    }

    @Test fun reconnectPreservesSystemOwnershipUntilServiceResponds() {
        val profile = Profile(id = "active")
        TunnelStatus.set(TunnelState.Connecting(profile, alwaysOn = true))
        val controller = TunnelController(RecordingContext())
        assertTrue(controller.connect(profile, Routing(), reconnect = true))
        assertTrue(controller.state.value.controlledBySystem)
    }

    @Test fun startFailureReleasesReservationAndReportsFailure() {
        val context = RecordingContext(fail = true)
        val controller = TunnelController(context)
        assertFalse(controller.connect(Profile(id = "first"), Routing()))
        assertTrue(controller.state.value is TunnelState.Failed)
    }

    private class RecordingContext(private val fail: Boolean = false) :
        ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
        var starts = 0
        override fun startForegroundService(service: Intent): ComponentName? {
            starts++
            if (fail) throw IllegalStateException("Service start rejected")
            return service.component
        }
    }
}
