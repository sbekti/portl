package com.bekti.portl.ui.settings

import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bekti.portl.PortlApplication
import com.bekti.portl.R
import com.bekti.portl.data.AppData
import com.bekti.portl.diag.TunnelLog
import com.bekti.portl.diag.diagnosticsText
import com.bekti.portl.ui.components.copyText
import com.bekti.portl.ui.components.systemConfirmsCopy
import kotlinx.coroutines.launch

/** Settings > About: version, licenses, links, and a diagnostics copy. */
@Composable
fun AboutScreen(onBack: (() -> Unit)?) {
    val context = LocalContext.current
    val app = context.applicationContext as PortlApplication
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val data by app.vault.data.collectAsStateWithLifecycle(initialValue = AppData())
    val tunnel by app.tunnels.state.collectAsStateWithLifecycle()
    val copied = stringResource(R.string.diagnostics_copied)

    val info = remember {
        val manager = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            manager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            manager.getPackageInfo(context.packageName, 0)
        }
    }
    val version = stringResource(
        R.string.version_name,
        info.versionName.orEmpty(),
        info.longVersionCode
    )

    AboutContent(version, onBack, snackbar) {
        scope.launch {
            clipboard.copyText(
                diagnosticsText(
                    version = "${info.versionName.orEmpty()} (${info.longVersionCode})",
                    android = "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                    device = "${Build.MANUFACTURER} ${Build.MODEL}",
                    data = data,
                    tunnel = tunnel,
                    log = TunnelLog.lines.value
                )
            )
            if (!systemConfirmsCopy) snackbar.showSnackbar(copied)
        }
    }
}

@Composable
internal fun AboutContent(version: String, onBack: (() -> Unit)?, snackbar: SnackbarHostState, onCopy: () -> Unit) {
    SettingsPage(stringResource(R.string.about), onBack, snackbar) {
        ListItem(supportingContent = { Text(version) }) { Text(stringResource(R.string.version)) }
        ListItem(supportingContent = {
            Text(stringResource(R.string.license_body))
        }) { Text(stringResource(R.string.license)) }
        SectionTitle(stringResource(R.string.links))
        LinkRow(R.string.link_dnstt, "https://www.bamsoftware.com/software/dnstt/")
        LinkRow(R.string.link_hev, "https://github.com/heiher/hev-socks5-tunnel")
        SectionTitle(stringResource(R.string.report_problem))
        HelpText(stringResource(R.string.diagnostics_body))
        ListItem(
            trailingContent = { Icon(painterResource(R.drawable.ic_content_copy), contentDescription = null) },
            modifier = Modifier.clickable(onClick = onCopy)
        ) { Text(stringResource(R.string.copy_diagnostics)) }
    }
}

@Composable
private fun LinkRow(label: Int, url: String) {
    val opener = LocalUriHandler.current
    ListItem(
        supportingContent = { Text(url) },
        trailingContent = { Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null) },
        modifier = Modifier.clickable {
            try {
                opener.openUri(url)
            } catch (_: Exception) {
                // No installed app can open the link; leaving the row inert is enough.
            }
        }
    ) {
        Text(stringResource(label))
    }
}
