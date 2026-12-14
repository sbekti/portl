package com.bekti.portl.diag

import com.bekti.portl.data.AppData
import com.bekti.portl.vpn.TunnelState

/**
 * The text behind About > Copy diagnostics. It never includes a domain, public key,
 * resolver, or packet data, so it is safe to paste into a bug report.
 */
internal fun diagnosticsText(
    version: String,
    android: String,
    device: String,
    data: AppData,
    tunnel: TunnelState,
    log: List<LogLine>,
    maxLogLines: Int = 200
): String = buildString {
    appendLine("Portl $version")
    appendLine("Android $android on $device")
    appendLine("Tunnel: ${tunnel.summary()}")
    appendLine("Server: ${if (data.server == null) "none" else "saved"}")
    appendLine("Routing: ${data.routing.mode.name} (${data.routing.packages.size} apps selected)")
    appendLine()
    appendLine("Log (last ${minOf(log.size, maxLogLines)} lines):")
    if (log.isEmpty()) {
        append("(empty)")
    } else {
        append(logClipboardText(log.takeLast(maxLogLines)))
    }
}

private fun TunnelState.summary(): String = when (this) {
    TunnelState.Disconnected -> "Disconnected"
    is TunnelState.Connecting -> "Connecting"
    is TunnelState.Connected -> "Connected since $since"
    TunnelState.Disconnecting -> "Disconnecting"
    is TunnelState.Failed -> "Failed: $message"
}
