package com.bekti.portl.vpn

import com.bekti.portl.data.Profile
import com.bekti.portl.data.Routing
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Connection state shared by the service and its controller. */
sealed interface TunnelState {
    data object Disconnected : TunnelState

    data class Connecting(val profile: Profile, val message: String? = null, val alwaysOn: Boolean = false) :
        TunnelState

    data class Connected(
        val profile: Profile,
        val since: Instant,
        val routing: Routing = Routing(),
        val alwaysOn: Boolean = false
    ) : TunnelState

    data object Disconnecting : TunnelState

    data class Failed(val profileId: String?, val message: String) : TunnelState
}

/** Whether the tunnel is up or coming up. */
val TunnelState.isActive get() = this is TunnelState.Connecting || this is TunnelState.Connected

/** The id of the profile the tunnel is working on, including a failed one. */
val TunnelState.activeProfileId: String?
    get() = when (this) {
        is TunnelState.Connecting -> profile.id
        is TunnelState.Connected -> profile.id
        is TunnelState.Failed -> profileId
        else -> null
    }

/** The one state the service writes and the UI and controller read. */
object TunnelStatus {
    private val mutable = MutableStateFlow<TunnelState>(TunnelState.Disconnected)
    val state: StateFlow<TunnelState> = mutable.asStateFlow()

    internal fun set(state: TunnelState) {
        mutable.value = state
    }
}

internal fun retryDelayMillis(attempt: Int): Long = if (attempt >= 5) 30_000L else 1_000L shl attempt.coerceAtLeast(0)

val TunnelState.controlledBySystem: Boolean
    get() = when (this) {
        is TunnelState.Connecting -> alwaysOn
        is TunnelState.Connected -> alwaysOn
        else -> false
    }
