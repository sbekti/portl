package com.bekti.portl.ui.home

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bekti.portl.R
import com.bekti.portl.data.AppData
import com.bekti.portl.data.ProfileValidation
import com.bekti.portl.data.Routing
import com.bekti.portl.ui.components.TooltipIconButton
import com.bekti.portl.ui.rememberConnect
import com.bekti.portl.vpn.SessionStats
import com.bekti.portl.vpn.TunnelController
import com.bekti.portl.vpn.TunnelState
import com.bekti.portl.vpn.TunnelTraffic
import com.bekti.portl.vpn.controlledBySystem
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    data: AppData?,
    unreadable: Boolean,
    tunnel: TunnelState,
    controller: TunnelController,
    onServer: () -> Unit,
    onSettings: () -> Unit,
    onLogs: () -> Unit
) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current
    fun show(message: Int) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(resources.getString(message))
        }
    }
    val connect = rememberConnect(
        server = data?.server,
        routing = data?.routing ?: Routing(),
        loaded = data != null,
        onConnect = { profile, routing, retry -> controller.connect(profile, routing, retry) },
        onDenied = ::show
    )
    fun start(retry: Boolean) {
        val profile = data?.server ?: return
        val invalid = ProfileValidation.validate(profile, data.routing)
        if (invalid == null) connect(profile, retry) else show(invalid.message)
    }
    HomeContent(
        data,
        tunnel,
        unreadable,
        snackbar,
        onToggle = {
            when {
                tunnel.controlledBySystem -> context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                tunnel.isActive -> controller.disconnect()
                data?.server == null -> onServer()
                else -> start(false)
            }
        },
        onReconnect = { start(true) },
        onSettings = onSettings,
        onLogs = onLogs
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeContent(
    data: AppData?,
    tunnel: TunnelState,
    unreadable: Boolean,
    snackbar: SnackbarHostState,
    onToggle: () -> Unit,
    onReconnect: () -> Unit,
    onSettings: () -> Unit,
    onLogs: () -> Unit
) {
    val server = data?.server
    val active = tunnel.isActive
    val stats = TunnelTraffic.stats.collectAsStateWithLifecycle().value
        ?.takeIf { server != null && it.serverId == server.id && !unreadable }
    val action = stringResource(
        when {
            tunnel.controlledBySystem -> R.string.vpn_settings
            tunnel is TunnelState.Connecting -> R.string.cancel
            active -> R.string.disconnect
            server == null -> R.string.add_server
            tunnel is TunnelState.Failed -> R.string.retry
            else -> R.string.connect
        }
    )
    val enabled = active || (!unreadable && data != null && tunnel !is TunnelState.Disconnecting)
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    Switch(
                        checked = active,
                        onCheckedChange = { onToggle() },
                        enabled = enabled && server != null && !tunnel.controlledBySystem,
                        modifier = Modifier.padding(horizontal = 12.dp).semantics { contentDescription = action }
                    )
                },
                title = { Title(server?.name, tunnel, stats) },
                actions = { TooltipIconButton(R.drawable.ic_settings, stringResource(R.string.settings), onSettings) },
                scrollBehavior = scrollBehavior
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        if (data == null) return@Scaffold
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (tunnel is TunnelState.Connecting || tunnel is TunnelState.Disconnecting) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (tunnel.controlledBySystem) TextButton(onClick = onToggle) { Text(action) }
                when {
                    tunnel is TunnelState.Connected && (tunnel.profile != server || tunnel.routing != data.routing) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.pending_changes),
                                Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = onReconnect) { Text(stringResource(R.string.reconnect)) }
                        }

                    tunnel is TunnelState.Connecting && tunnel.message != null ->
                        TextButton(onClick = onReconnect) { Text(stringResource(R.string.retry)) }
                }
                val failure = when {
                    unreadable -> stringResource(R.string.error_data_read)
                    tunnel is TunnelState.Failed && server != null -> tunnel.message
                    else -> null
                }
                if (failure != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(failure, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = onLogs) { Text(stringResource(R.string.view_logs)) }
                    }
                } else if (server == null) {
                    SetupPrompt(onToggle)
                }
                if (stats != null) Dashboard(stats, live = active)
            }
        }
    }
}

/** The server name over its status. The timer stays out of the live region, so TalkBack does not read every tick. */
@Composable
private fun Title(name: String?, tunnel: TunnelState, stats: SessionStats?) {
    Column {
        Text(name ?: stringResource(R.string.app_name), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row {
            val style = MaterialTheme.typography.bodySmall
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            Text(
                when (tunnel) {
                    is TunnelState.Connecting -> tunnel.message ?: stringResource(R.string.status_connecting)
                    is TunnelState.Connected -> stringResource(R.string.connected)
                    TunnelState.Disconnecting -> stringResource(R.string.status_disconnecting)
                    else -> stringResource(R.string.status_disconnected)
                },
                Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite },
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = style
            )
            if (tunnel is TunnelState.Connected && stats != null) {
                Text(
                    " " + stringResource(R.string.connected_for, duration(stats.time - stats.start)),
                    color = color,
                    maxLines = 1,
                    style = style
                )
            }
        }
    }
}

/** The switch needs a server, so a new install gets one way to add it. */
@Composable
private fun SetupPrompt(onAdd: () -> Unit) {
    Column(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            painterResource(R.drawable.ic_tunnel),
            contentDescription = null,
            modifier = Modifier.size(40.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            stringResource(R.string.setup_prompt),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.add_server)) }
    }
}

private val TunnelState.isActive: Boolean
    get() = this is TunnelState.Connecting || this is TunnelState.Connected
