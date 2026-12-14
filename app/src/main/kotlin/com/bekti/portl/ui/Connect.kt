package com.bekti.portl.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.bekti.portl.R
import com.bekti.portl.data.Profile
import com.bekti.portl.data.Routing
import com.bekti.portl.data.Transport
import java.net.InetAddress
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ConnectStep { Consent, Connect }

/** Permission results wait for the saved server to load after activity recreation. */
@Composable
fun rememberConnect(
    server: Profile?,
    routing: Routing,
    onConnect: (Profile, Routing, Boolean) -> Unit,
    onDenied: (Int) -> Unit,
    loaded: Boolean = true
): (Profile, Boolean) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preparing by remember { mutableStateOf(false) }
    var reconnect by rememberSaveable { mutableStateOf(false) }
    var pendingId by rememberSaveable { mutableStateOf<String?>(null) }
    var step by rememberSaveable { mutableStateOf<ConnectStep?>(null) }
    val currentRouting by rememberUpdatedState(routing)
    val currentConnect by rememberUpdatedState(onConnect)
    val currentDenied by rememberUpdatedState(onDenied)

    fun clear() {
        pendingId = null
        step = null
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            step = ConnectStep.Connect
        } else {
            clear()
            currentDenied(R.string.error_permission_revoked)
        }
    }
    val permissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants[Manifest.permission.ACCESS_LOCAL_NETWORK] == false) {
                clear()
                currentDenied(R.string.error_local_permission)
            } else {
                step = ConnectStep.Consent
            }
        }

    LaunchedEffect(pendingId, step, loaded, server) {
        if (!loaded || step == null) return@LaunchedEffect
        val profile = server?.takeIf { it.id == pendingId }
        if (profile == null) {
            clear()
            return@LaunchedEffect
        }
        when (step) {
            ConnectStep.Consent -> {
                step = null
                val prepare = VpnService.prepare(context)
                if (prepare == null) step = ConnectStep.Connect else consent.launch(prepare)
            }

            ConnectStep.Connect -> {
                clear()
                currentConnect(profile, currentRouting, reconnect)
            }

            null -> Unit
        }
    }

    return { profile, retry ->
        if (loaded && !preparing && pendingId == null) {
            preparing = true
            reconnect = retry
            scope.launch {
                try {
                    val requested = buildList {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
                            withContext(Dispatchers.IO) { usesLocalResolver(profile) }
                        ) {
                            add(Manifest.permission.ACCESS_LOCAL_NETWORK)
                        }
                    }
                    val missing = requested.filter {
                        context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
                    }
                    pendingId = profile.id
                    if (missing.isEmpty()) step = ConnectStep.Consent else permissions.launch(missing.toTypedArray())
                } finally {
                    preparing = false
                }
            }
        }
    }
}

private fun usesLocalResolver(profile: Profile): Boolean = try {
    val host = when (profile.transport) {
        Transport.Doh -> URI(profile.resolver).host.removeSurrounding("[", "]")
        else -> profile.resolver.substringBeforeLast(':').removeSurrounding("[", "]")
    }
    InetAddress.getAllByName(host).any { it.isSiteLocalAddress || it.isLinkLocalAddress }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    // A hostname that cannot be resolved yet may belong to the local network.
    true
}
