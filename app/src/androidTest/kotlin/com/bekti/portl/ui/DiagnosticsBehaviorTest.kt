package com.bekti.portl.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.bekti.portl.R
import com.bekti.portl.data.Profile
import com.bekti.portl.data.Transport
import com.bekti.portl.data.defaultResolver
import com.bekti.portl.diag.Check
import com.bekti.portl.diag.CheckId
import com.bekti.portl.diag.CheckStatus
import com.bekti.portl.diag.Route
import com.bekti.portl.diag.using
import com.bekti.portl.ui.settings.DiagnosticsContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DiagnosticsBehaviorTest {
    @get:Rule val compose = createComposeRule()

    private val server = Profile(name = "Home", domain = "t.example.com", publicKey = "a".repeat(64))
    private val doh = Route(Transport.Doh, Transport.Doh.defaultResolver)
    private val finished = listOf(
        Check(CheckId.Network, CheckStatus.Passed(R.string.diag_wifi)),
        Check(CheckId.Doh, CheckStatus.Passed(R.string.diag_millis, listOf(640L)), doh)
    )

    private fun show(checks: List<Check>, profile: Profile = server, onUse: (Route) -> Unit = {}) {
        compose.setContent { MaterialTheme { DiagnosticsContent(checks, profile, onRun = {}, onUse = onUse) } }
    }

    @Test fun usePassesTheWorkingRoute() {
        var used: Route? = null
        show(finished) { used = it }
        compose.onNodeWithText("Use").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(doh, used) }
    }

    @Test fun inUseFollowsTheSavedServer() {
        show(finished, profile = server.using(doh))
        compose.onNodeWithText("In use").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Use").assertCountEquals(0)
    }

    @Test fun runIsDisabledWhileChecking() {
        show(finished + Check(CheckId.Web, CheckStatus.Running))
        compose.onNodeWithText("Checking…").assertIsNotEnabled()
    }

    @Test fun eachRowReadsAsOneSentence() {
        show(finished)
        compose.onNodeWithContentDescription(
            "Cloudflare, DNS over HTTPS, passed, 640 ms"
        ).performScrollTo().assertIsDisplayed()
    }
}
