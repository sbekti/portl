package com.bekti.portl.vpn

import com.bekti.portl.data.Profile
import com.bekti.portl.data.Transport
import com.bekti.portl.data.usesNetworkDns
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class Traffic(
    val upPackets: Long = 0,
    val upBytes: Long = 0,
    val downPackets: Long = 0,
    val downBytes: Long = 0
) {
    operator fun plus(other: Traffic) = Traffic(
        upPackets + other.upPackets,
        upBytes + other.upBytes,
        downPackets + other.downPackets,
        downBytes + other.downBytes
    )

    fun delta(previous: Traffic) = Traffic(
        (upPackets - previous.upPackets).coerceAtLeast(0),
        (upBytes - previous.upBytes).coerceAtLeast(0),
        (downPackets - previous.downPackets).coerceAtLeast(0),
        (downBytes - previous.downBytes).coerceAtLeast(0)
    )
}

internal data class Sample(val time: Long, val interval: Long, val change: Traffic)

internal data class SessionStats(
    val start: Long,
    val serverId: String,
    val transport: Transport,
    val networkDns: Boolean = false,
    val time: Long = start,
    val lastCheck: Long? = null,
    val retries: Int = 0,
    val totals: Traffic = Traffic(),
    val samples: List<Sample> = emptyList()
)

/** Times use elapsed realtime. Each native engine starts its counters at zero. */
internal class TrafficMeter(start: Long, profile: Profile) {
    var stats = SessionStats(start, profile.id, profile.transport, profile.usesNetworkDns)
        private set
    private var previous = Traffic()

    fun sample(now: Long, counters: Traffic, final: Boolean = false) {
        val delta = counters.delta(previous)
        previous = if (final) Traffic() else counters
        val elapsed = now - stats.time
        val history = stats.samples.filter { now - it.time < 60_000 }
        stats = stats.copy(
            time = now,
            totals = stats.totals + delta,
            samples = if (elapsed > 0) history + Sample(now, elapsed, delta) else history
        )
    }

    fun checked(now: Long) {
        stats = stats.copy(lastCheck = now)
    }

    fun retry() {
        stats = stats.copy(retries = stats.retries + 1)
    }
}

internal object TunnelTraffic {
    private val mutable = MutableStateFlow<SessionStats?>(null)
    val stats = mutable.asStateFlow()

    fun publish(stats: SessionStats) {
        mutable.value = stats
    }
}
