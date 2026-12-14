package com.bekti.portl.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.bekti.portl.data.Profile
import com.bekti.portl.ui.profile.ProfileFormScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ProfileFormBehaviorTest {
    @get:Rule val compose = createComposeRule()

    @Test fun editorReportsUnsavedChangesToSettings() {
        var dirty = false
        compose.setContent { MaterialTheme { ProfileFormScreen(null, { true }, null, null, { dirty = it }) } }
        compose.onNodeWithText("Name").performTextInput("Draft server")
        compose.runOnIdle { assertEquals(true, dirty) }
    }

    @Test fun draftSurvivesSavedStateRestoration() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { MaterialTheme { ProfileFormScreen(null, { true }, null, {}) } }
        compose.onNodeWithText("Name").performTextInput("Draft server")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Name").assertTextContains("Draft server")
    }

    @Test fun saveUsesDraftValuesAndPreservesIdentity() {
        val original = Profile(id = "existing", name = "Server", domain = "t.example.com", publicKey = "a".repeat(64))
        var saved: Profile? = null
        compose.setContent {
            MaterialTheme {
                ProfileFormScreen(original, {
                    saved = it
                    true
                }, null, {})
            }
        }
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { assertEquals(original, saved) }
    }

    @Test fun networkDnsReplacesTheResolverForUdpOnly() {
        val original = Profile(id = "existing", name = "Server", domain = "t.example.com", publicKey = "a".repeat(64))
        var saved: Profile? = null
        compose.setContent {
            MaterialTheme {
                ProfileFormScreen(original, {
                    saved = it
                    true
                }, null, {})
            }
        }
        compose.onNodeWithText("Use this network's DNS server").performClick()
        compose.onAllNodesWithText("DNS server").assertCountEquals(0)
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { assertEquals(original.copy(useNetworkDns = true), saved) }

        compose.onNodeWithText("DoT").performClick()
        compose.onAllNodesWithText("Use this network's DNS server").assertCountEquals(0)
        compose.onNodeWithText("DNS server").assertIsDisplayed()
    }
}
