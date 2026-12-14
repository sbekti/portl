package com.bekti.portl.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.bekti.portl.R
import com.bekti.portl.data.AppData
import com.bekti.portl.data.Profile
import com.bekti.portl.data.Routing
import com.bekti.portl.diag.Check
import com.bekti.portl.diag.CheckId
import com.bekti.portl.diag.CheckStatus
import com.bekti.portl.diag.checklist
import com.bekti.portl.ui.home.Dashboard
import com.bekti.portl.ui.home.HomeContent
import com.bekti.portl.ui.logs.LogsScreen
import com.bekti.portl.ui.profile.ProfileFormScreen
import com.bekti.portl.ui.settings.AboutContent
import com.bekti.portl.ui.settings.AppsScreen
import com.bekti.portl.ui.settings.DiagnosticsContent
import com.bekti.portl.ui.settings.SettingsScreen
import com.bekti.portl.vpn.SessionStats
import com.bekti.portl.vpn.Traffic
import com.bekti.portl.vpn.TrafficMeter
import com.bekti.portl.vpn.TunnelState
import com.bekti.portl.vpn.TunnelTraffic
import java.time.Instant

@Preview(widthDp = 400, heightDp = 800)
@Preview(widthDp = 610, heightDp = 800)
@Preview(widthDp = 900, heightDp = 800)
@Preview(widthDp = 400, heightDp = 800, fontScale = 2f)
@Preview(widthDp = 400, heightDp = 800, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Preview(widthDp = 900, heightDp = 500)
annotation class ScreenSizes

@PreviewTest @ScreenSizes @Composable
fun ProfileFormPreview() {
    PreviewTheme {
        ProfileFormScreen(Profile(name = "Personal server"), { true }, null, {})
    }
}

@PreviewTest @ScreenSizes @Composable
fun SettingsPreview() {
    PreviewTheme { Surface { SettingsScreen(null, {}, {}) } }
}

@Composable
private fun HomePreview(tunnel: TunnelState, data: AppData = AppData(server = previewServer)) {
    PreviewTheme {
        HomeContent(
            data = data,
            tunnel = tunnel,
            unreadable = false,
            snackbar = remember { SnackbarHostState() },
            onToggle = {},
            onReconnect = {},
            onSettings = {},
            onLogs = {}
        )
    }
}

@PreviewTest @ScreenSizes @Composable
fun HomeSetupPreview() {
    HomePreview(TunnelState.Disconnected, AppData())
}

@PreviewTest @ScreenSizes @Composable
fun HomeDisconnectedPreview() {
    HomePreview(TunnelState.Disconnected)
}

@PreviewTest @ScreenSizes @Composable
fun HomeFailedPreview() {
    HomePreview(
        TunnelState.Failed(previewServer.id, "The tunnel server did not answer. Check the domain, key, and resolver.")
    )
}

@PreviewTest @ScreenSizes @Composable
fun HomeConnectedPreview() {
    remember { TunnelTraffic.publish(previewStats()) }
    HomePreview(TunnelState.Connected(previewServer, Instant.EPOCH))
}

@PreviewTest @ScreenSizes @Composable
fun AppsPreview() {
    PreviewTheme {
        AppsScreen(Routing(), { true }, {})
    }
}

@PreviewTest @ScreenSizes @Composable
fun LogsPreview() {
    PreviewTheme { LogsScreen({}) }
}

@PreviewTest @ScreenSizes @Composable
fun AboutPreview() {
    PreviewTheme {
        AboutContent("0.1.0 (1)", {}, remember { SnackbarHostState() }, {})
    }
}

@Composable
private fun DiagnosticsPreview(checks: List<Check>, profile: Profile? = previewServer) {
    PreviewTheme { DiagnosticsContent(checks, profile, onRun = {}, onUse = {}) }
}

private fun planeChecks(): List<Check> {
    val status = mapOf(
        CheckId.Network to CheckStatus.Passed(R.string.diag_wifi),
        CheckId.Internet to CheckStatus.Failed(R.string.diag_sign_in_page),
        CheckId.NetworkDns to CheckStatus.Passed(R.string.diag_millis_server, listOf("172.19.0.1", 640L)),
        CheckId.CloudflareUdp to CheckStatus.Failed(R.string.diag_blocked),
        CheckId.Dot to CheckStatus.Failed(R.string.diag_secure_blocked),
        CheckId.Doh to CheckStatus.Passed(R.string.diag_millis, listOf(910L)),
        CheckId.Handshake to CheckStatus.Skipped(R.string.diag_connect_first),
        CheckId.Web to CheckStatus.Skipped(R.string.diag_connect_first)
    )
    return checklist(previewServer).map { it.copy(status = status.getValue(it.id)) }
}

@PreviewTest @ScreenSizes @Composable
fun DiagnosticsIdlePreview() {
    DiagnosticsPreview(emptyList())
}

@PreviewTest @ScreenSizes @Composable
fun DiagnosticsRunningPreview() {
    DiagnosticsPreview(
        planeChecks().map {
            if (it.id in setOf(CheckId.Dot, CheckId.Doh, CheckId.Handshake, CheckId.Web)) {
                it.copy(
                    status = if (it.id == CheckId.Dot ||
                        it.id == CheckId.Doh
                    ) {
                        CheckStatus.Running
                    } else {
                        CheckStatus.Pending
                    }
                )
            } else {
                it
            }
        }
    )
}

@PreviewTest @ScreenSizes @Composable
fun DiagnosticsResultsPreview() {
    DiagnosticsPreview(planeChecks())
}

@PreviewTest @ScreenSizes @Composable
fun DiagnosticsNoServerPreview() {
    DiagnosticsPreview(emptyList(), profile = null)
}

@Composable
private fun PreviewTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(),
        content = content
    )
}

private val previewServer = Profile(id = "preview", name = "Personal server")

/** A minute of bursty traffic. */
private fun previewStats(): SessionStats {
    val meter = TrafficMeter(0, previewServer)
    meter.checked(1000)
    var counters = Traffic()
    for (second in 1..60) {
        val burst = (second % 13).toLong()
        counters += Traffic(burst, burst * 128, burst * 2, burst * 1024)
        meter.sample(second * 1000L, counters)
    }
    return meter.stats
}

@PreviewTest @ScreenSizes @Composable
fun TrafficPreview() {
    val stats = remember { previewStats() }
    PreviewTheme { Surface { Dashboard(stats, live = true) } }
}
