package com.bekti.portl.ui.home

import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.bekti.portl.R
import com.bekti.portl.data.Transport
import com.bekti.portl.vpn.Sample
import com.bekti.portl.vpn.SessionStats

/** Elapsed time such as 12:41 or 1:02:03. */
internal fun duration(ms: Long): String {
    val seconds = ms / 1000
    val hours = seconds / 3600
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, seconds / 60 % 60, seconds % 60)
    } else {
        "%d:%02d".format(seconds / 60, seconds % 60)
    }
}

/** Digits of equal width, so live values do not jitter. */
private val Tabular = TextStyle(fontFeatureSettings = "tnum")

/** The smallest 1, 2, or 5 × 10ⁿ at or above [value], for a clean axis maximum. */
internal fun niceCeiling(value: Long): Long {
    if (value <= 1) return 1
    var magnitude = 1L
    while (magnitude * 10 < value) magnitude *= 10
    return longArrayOf(1, 2, 5, 10).first { it * magnitude >= value } * magnitude
}

@Composable
internal fun Dashboard(stats: SessionStats, live: Boolean) {
    var packets by rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        if (maxWidth >= 840.dp && LocalDensity.current.fontScale < 1.4f) {
            Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                Column(Modifier.weight(1.6f)) { Plot(stats, live, packets) { packets = it } }
                Column(Modifier.weight(1f)) { Summary(stats, live) }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Column { Plot(stats, live, packets) { packets = it } }
                Column { Summary(stats, live) }
            }
        }
    }
}

@Composable
private fun Summary(stats: SessionStats, live: Boolean) {
    val context = LocalContext.current
    val totals = stats.totals
    Text(stringResource(R.string.session), style = MaterialTheme.typography.titleMedium)
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile(R.string.downloaded, Formatter.formatShortFileSize(context, totals.downBytes))
            Tile(R.string.uploaded, Formatter.formatShortFileSize(context, totals.upBytes))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile(R.string.received, "%,d".format(totals.downPackets))
            Tile(R.string.sent, "%,d".format(totals.upPackets))
        }
    }
    Text(
        stringResource(R.string.health),
        Modifier.padding(top = 12.dp),
        style = MaterialTheme.typography.titleMedium
    )
    Detail(
        R.string.label_transport,
        stringResource(
            when (stats.transport) {
                Transport.Udp -> if (stats.networkDns) R.string.transport_udp_network else R.string.transport_udp
                Transport.Dot -> R.string.transport_dot
                Transport.Doh -> R.string.transport_doh
            }
        )
    )
    if (live) {
        Detail(
            R.string.check_age,
            stats.lastCheck?.let { stringResource(R.string.time_ago, duration((stats.time - it).coerceAtLeast(0))) }
                ?: stringResource(R.string.not_yet)
        )
    }
    Detail(R.string.retries, stats.retries.toString())
}

@Composable
private fun RowScope.Tile(label: Int, value: String) {
    OutlinedCard(Modifier.weight(1f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(label),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium
            )
            Text(value, style = MaterialTheme.typography.titleLarge.merge(Tabular))
        }
    }
}

@Composable
private fun Detail(label: Int, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(label), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge.merge(Tabular))
    }
}

@Composable
private fun Plot(stats: SessionStats, live: Boolean, packets: Boolean, onPackets: (Boolean) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    fun rate(sample: Sample, down: Boolean): Long {
        val change = sample.change
        val amount = when {
            packets && down -> change.downPackets
            packets -> change.upPackets
            down -> change.downBytes
            else -> change.upBytes
        }
        return amount * 1000 / sample.interval
    }
    val resources = LocalResources.current
    fun format(value: Long) = if (packets) {
        resources.getString(R.string.packets_per_second, value)
    } else {
        resources.getString(R.string.per_second, Formatter.formatShortFileSize(context, value))
    }
    val samples = stats.samples
    val peak = samples.maxOfOrNull { maxOf(rate(it, true), rate(it, false)) } ?: 0
    val top = niceCeiling(peak)
    val now = samples.lastOrNull()
    val down = format(now?.let { rate(it, true) } ?: 0)
    val up = format(now?.let { rate(it, false) } ?: 0)

    Text(
        stringResource(if (live) R.string.traffic else R.string.last_session),
        style = MaterialTheme.typography.titleMedium
    )
    SingleChoiceSegmentedButtonRow(Modifier.padding(vertical = 12.dp)) {
        listOf(R.string.speed, R.string.packets).forEachIndexed { index, label ->
            SegmentedButton(
                selected = packets == (index == 1),
                onClick = { onPackets(index == 1) },
                shape = SegmentedButtonDefaults.itemShape(index, 2)
            ) { Text(stringResource(label)) }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        // A finished session has no current rate, so its keys show without values.
        Reading(Modifier.weight(1f), colors.primary, R.string.download, down.takeIf { live })
        Reading(Modifier.weight(1f), colors.tertiary, R.string.upload, up.takeIf { live })
    }
    val axis = MaterialTheme.typography.labelSmall
    Text(
        // An idle chart has no meaningful scale; the empty label keeps the layout steady.
        if (peak > 0) format(top) else "",
        Modifier.padding(top = 16.dp, bottom = 4.dp),
        color = colors.onSurfaceVariant,
        style = axis
    )
    val description = stringResource(R.string.chart_description, down, up)
    Canvas(Modifier.fillMaxWidth().height(160.dp).semantics { contentDescription = description }) {
        val hairline = 1.dp.toPx()
        for (fraction in listOf(0f, 0.5f, 1f)) {
            val y = size.height * fraction
            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), hairline)
        }
        if (samples.size < 2) return@Canvas
        fun line(download: Boolean) = Path().apply {
            samples.forEachIndexed { index, sample ->
                val x = size.width * (1f - (stats.time - sample.time) / 60_000f)
                val y = size.height * (1f - rate(sample, download).toFloat() / top)
                if (index == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val downLine = line(true)
        val area = Path().apply {
            addPath(downLine)
            lineTo(size.width * (1f - (stats.time - samples.last().time) / 60_000f), size.height)
            lineTo(size.width * (1f - (stats.time - samples.first().time) / 60_000f), size.height)
            close()
        }
        drawPath(area, colors.primary.copy(alpha = 0.1f))
        drawPath(downLine, colors.primary, style = stroke)
        drawPath(line(false), colors.tertiary, style = stroke)
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.minute_ago), color = colors.onSurfaceVariant, style = axis)
        Text(stringResource(if (live) R.string.now else R.string.end), color = colors.onSurfaceVariant, style = axis)
    }
}

/** A series key and its latest value. The dot carries the series color; the text stays in text colors. */
@Composable
private fun Reading(modifier: Modifier, color: Color, label: Int, value: String?) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Text(
                stringResource(label),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge
            )
        }
        value?.let { Text(it, style = MaterialTheme.typography.headlineSmall.merge(Tabular)) }
    }
}
