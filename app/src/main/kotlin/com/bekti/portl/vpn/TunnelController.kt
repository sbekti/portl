package com.bekti.portl.vpn

import android.content.Context
import android.content.Intent
import com.bekti.portl.R
import com.bekti.portl.data.Profile
import com.bekti.portl.data.Routing
import com.bekti.portl.data.Vault
import com.bekti.portl.diag.Logger
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Starts and stops the tunnel service. It carries the request in the intent, so no binding
 * is needed. The controller reserves the connecting state synchronously; the service owns
 * later transitions through [TunnelStatus].
 */
class TunnelController(private val context: Context) {
    private val log = Logger("vpn")

    val state: StateFlow<TunnelState> = TunnelStatus.state

    fun connect(profile: Profile, routing: Routing, reconnect: Boolean = false): Boolean {
        val current = state.value
        val active = current is TunnelState.Connecting || current is TunnelState.Connected
        if (current is TunnelState.Disconnecting) return false
        if (!reconnect && active) return false
        if (reconnect && (!active || current.activeProfileId != profile.id)) return false
        val intent = Intent(context, PortlVpnService::class.java)
            .setAction(if (reconnect) PortlVpnService.ACTION_RECONNECT else PortlVpnService.ACTION_CONNECT)
            .putExtra(PortlVpnService.EXTRA_ID, profile.id)
            .putExtra(PortlVpnService.EXTRA_NAME, profile.name)
            .putExtra(PortlVpnService.EXTRA_DOMAIN, profile.domain)
            .putExtra(PortlVpnService.EXTRA_PUBLIC_KEY, profile.publicKey)
            .putExtra(PortlVpnService.EXTRA_TRANSPORT, profile.transport.name)
            .putExtra(PortlVpnService.EXTRA_RESOLVER, profile.resolver)
            .putExtra(PortlVpnService.EXTRA_NETWORK_DNS, profile.useNetworkDns)
            .putExtra(PortlVpnService.EXTRA_ROUTING_MODE, routing.mode.name)
            .putExtra(PortlVpnService.EXTRA_PACKAGES, routing.packages.toTypedArray())
        TunnelStatus.set(TunnelState.Connecting(profile, alwaysOn = current.controlledBySystem))
        try {
            context.startForegroundService(intent)
            return true
        } catch (error: RuntimeException) {
            log.warn("starting the service failed", error)
            TunnelStatus.set(TunnelState.Failed(profile.id, context.getString(R.string.error_start_service)))
            return false
        }
    }

    suspend fun deleteProfile(vault: Vault, id: String) {
        val current = state.value
        val needsStop = current.activeProfileId == id && current !is TunnelState.Failed
        if (needsStop) {
            check(!current.controlledBySystem && requestDisconnect())
        }
        if (needsStop || current is TunnelState.Disconnecting) {
            checkNotNull(withTimeoutOrNull(10_000) { state.first { it is TunnelState.Disconnected } })
        }
        vault.saveProfile(null)
    }

    fun disconnect() {
        requestDisconnect()
    }

    private fun requestDisconnect(): Boolean {
        try {
            return context.startService(
                Intent(context, PortlVpnService::class.java)
                    .setAction(PortlVpnService.ACTION_DISCONNECT)
            ) != null
        } catch (error: RuntimeException) {
            log.warn("stopping the service failed", error)
            return false
        }
    }
}
