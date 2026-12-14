package com.bekti.portl.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bekti.portl.R
import com.bekti.portl.data.Profile
import com.bekti.portl.diag.AndroidDiagnosticsEnvironment
import com.bekti.portl.diag.Check
import com.bekti.portl.diag.CheckId
import com.bekti.portl.diag.CheckStatus
import com.bekti.portl.diag.Diagnostics
import com.bekti.portl.diag.Route
import com.bekti.portl.diag.checklist
import com.bekti.portl.diag.route
import com.bekti.portl.diag.running
import com.bekti.portl.ui.theme.success
import kotlinx.coroutines.launch

/** Settings > Diagnostics: runs the checklist and saves a working route on Use. */
@Composable
fun DiagnosticsScreen(
    profile: Profile?,
    connected: Boolean,
    onUse: suspend (Route) -> Boolean,
    onReconnect: () -> Unit,
    onBack: (() -> Unit)?
) {
    val context = LocalContext.current
    val checks by Diagnostics.checks.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val reconnect by rememberUpdatedState(onReconnect)
    val stillConnected by rememberUpdatedState(connected)
    val saved = stringResource(R.string.diag_saved_reconnect)
    val reconnectLabel = stringResource(R.string.reconnect)
    val saveError = stringResource(R.string.error_save)
    DiagnosticsContent(
        checks = checks,
        profile = profile,
        onRun = { Diagnostics.run(AndroidDiagnosticsEnvironment(context.applicationContext), profile) },
        onUse = { route ->
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                when {
                    !onUse(route) -> snackbar.showSnackbar(saveError)

                    stillConnected -> {
                        val result = snackbar.showSnackbar(saved, reconnectLabel, duration = SnackbarDuration.Long)
                        if (result == SnackbarResult.ActionPerformed) reconnect()
                    }
                }
            }
        },
        onBack = onBack,
        snackbar = snackbar
    )
}

/** The checklist without its session, for previews and tests. Before a first run it lists the checks to come. */
@Composable
internal fun DiagnosticsContent(
    checks: List<Check>,
    profile: Profile?,
    onRun: () -> Unit,
    onUse: (Route) -> Unit,
    onBack: (() -> Unit)? = null,
    snackbar: SnackbarHostState? = null
) {
    val running = checks.running
    val rows = checks.ifEmpty { checklist(profile) }
    val inUse = profile?.route()
    SettingsPage(stringResource(R.string.diagnostics), onBack, snackbar) {
        HelpText(stringResource(R.string.diagnostics_help))
        Button(onClick = onRun, enabled = !running, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                stringResource(
                    when {
                        running -> R.string.diag_running
                        checks.isEmpty() -> R.string.diag_run
                        else -> R.string.diag_run_again
                    }
                )
            )
        }
        Section.entries.forEach { section ->
            SectionTitle(stringResource(section.title))
            rows.filter { it.id.section == section }.forEach { check ->
                CheckRow(check, inUse = check.route != null && check.route == inUse, onUse = onUse)
            }
        }
    }
}

@Composable
private fun CheckRow(check: Check, inUse: Boolean, onUse: (Route) -> Unit) {
    val name = stringResource(check.id.title)
    val detail = check.status.text()
    val description = listOfNotNull(name, stringResource(check.status.word), detail).joinToString(", ")
    val usable = check.route != null && check.status is CheckStatus.Passed
    ListItem(
        headlineContent = { Text(name) },
        supportingContent = detail?.let { { Text(it) } },
        leadingContent = { StatusIcon(check.status) },
        trailingContent = when {
            usable && inUse -> {
                {
                    // Matches the Use button's label and inset, so the column stays aligned.
                    Text(
                        stringResource(R.string.diag_in_use),
                        Modifier.padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            usable -> {
                { TextButton(onClick = { check.route?.let(onUse) }) { Text(stringResource(R.string.diag_use)) } }
            }

            else -> null
        },
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description }
    )
}

/** Shape tells the states apart, so the result does not depend on color alone. */
@Composable
private fun StatusIcon(status: CheckStatus) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        when (status) {
            CheckStatus.Pending -> Icon(
                painterResource(R.drawable.ic_radio_button_unchecked),
                null,
                tint = colors.onSurfaceVariant
            )

            CheckStatus.Running -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)

            is CheckStatus.Passed -> Icon(painterResource(R.drawable.ic_check_circle), null, tint = colors.success)

            is CheckStatus.Failed -> Icon(painterResource(R.drawable.ic_cancel), null, tint = colors.error)

            is CheckStatus.Skipped -> Icon(
                painterResource(R.drawable.ic_do_not_disturb_on),
                null,
                tint = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CheckStatus.text(): String? = when (this) {
    CheckStatus.Pending, CheckStatus.Running -> null
    is CheckStatus.Passed -> stringResource(detail, *args.toTypedArray())
    is CheckStatus.Failed -> stringResource(reason, *args.toTypedArray())
    is CheckStatus.Skipped -> stringResource(reason)
}

private val CheckStatus.word: Int
    get() = when (this) {
        CheckStatus.Pending -> R.string.diag_state_waiting
        CheckStatus.Running -> R.string.diag_state_checking
        is CheckStatus.Passed -> R.string.diag_state_passed
        is CheckStatus.Failed -> R.string.diag_state_failed
        is CheckStatus.Skipped -> R.string.diag_state_skipped
    }

private enum class Section(@StringRes val title: Int) {
    Network(R.string.diag_section_network),
    Routes(R.string.diag_section_routes),
    Tunnel(R.string.diag_section_tunnel)
}

private val CheckId.section: Section
    get() = when (this) {
        CheckId.Network, CheckId.Internet -> Section.Network
        CheckId.Handshake, CheckId.Web -> Section.Tunnel
        else -> Section.Routes
    }

private val CheckId.title: Int
    get() = when (this) {
        CheckId.Network -> R.string.diag_check_network
        CheckId.Internet -> R.string.diag_check_internet
        CheckId.NetworkDns -> R.string.diag_check_network_dns
        CheckId.CloudflareUdp -> R.string.diag_check_cloudflare
        CheckId.Dot -> R.string.diag_check_dot
        CheckId.Doh -> R.string.diag_check_doh
        CheckId.Saved -> R.string.diag_check_saved
        CheckId.Handshake -> R.string.diag_check_handshake
        CheckId.Web -> R.string.diag_check_web
    }
