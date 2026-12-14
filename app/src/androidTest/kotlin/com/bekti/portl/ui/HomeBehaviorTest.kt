package com.bekti.portl.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.bekti.portl.data.AppData
import com.bekti.portl.data.Profile
import com.bekti.portl.data.Routing
import com.bekti.portl.ui.home.HomeContent
import com.bekti.portl.vpn.TunnelState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeBehaviorTest {
    @get:Rule val compose = createComposeRule()

    private val profile = Profile(name = "Test")
    private var toggles = 0
    private var retries = 0
    private var logs = 0

    private fun show(tunnel: TunnelState, routing: Routing = Routing()) {
        compose.setContent {
            MaterialTheme {
                HomeContent(
                    data = AppData(server = profile, routing = routing),
                    tunnel = tunnel,
                    unreadable = false,
                    snackbar = remember { SnackbarHostState() },
                    onToggle = { toggles++ },
                    onReconnect = { retries++ },
                    onSettings = {},
                    onLogs = { logs++ }
                )
            }
        }
    }

    @Test fun changingRoutingWhileConnectedRequiresExplicitReconnect() {
        show(TunnelState.Connected(profile, Instant.EPOCH), Routing(Routing.Mode.Only, setOf("test.app")))
        compose.onNodeWithContentDescription("Disconnect").assertIsOn().performClick()
        compose.runOnIdle { assertEquals(1 to 0, toggles to retries) }
        compose.onNodeWithText("Reconnect").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun failureShowsTheErrorAndRetriesFromTheSwitch() {
        show(TunnelState.Failed(profile.id, "Your server didn't answer."))
        compose.onNodeWithText("Your server didn't answer.").assertExists()
        compose.onNodeWithContentDescription("Retry").assertIsOff().performClick()
        compose.onNodeWithText("View logs").performClick()
        compose.runOnIdle { assertEquals(1 to 1, toggles to logs) }
    }
}
