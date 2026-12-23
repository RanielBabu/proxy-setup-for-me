package com.cliproxy.monitor.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.cliproxy.monitor.overview.DashboardController
import com.cliproxy.monitor.overview.QuotaHistoryPoint
import kotlinx.coroutines.delay

@Composable
fun BurnRateScreen(controller: DashboardController, keeperUrl: String? = null, modifier: Modifier = Modifier) {
    val state by controller.state.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(controller) { controller.refreshIfNeeded() }
    LaunchedEffect(controller, state.autoRefreshIntervalMs) {
        val interval = state.autoRefreshIntervalMs
        if (interval > 0L) while (true) {
            delay(interval)
            controller.refresh()
        }
    }

    var range by remember { mutableStateOf("7 days") }
    val rangeMs = when (range) {
        "24 hours" -> 24L * 60 * 60 * 1000
        "30 days" -> 30L * 24 * 60 * 60 * 1000
        else -> 7L * 24 * 60 * 60 * 1000
    }
    val now = System.currentTimeMillis()
    val visibleHistory = remember(state.quotaHistory, rangeMs) { state.quotaHistory.filter { it.sampledAtEpochMs >= now - rangeMs } }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Burn rate", style = MaterialTheme.typography.headlineSmall)
            }
            IconButton(onClick = controller::refresh, enabled = !state.isRefreshing && !state.isLoadingQuotas) {
                if (state.isRefreshing || state.isLoadingQuotas) {
                    CircularProgressIndicator(modifier = Modifier.padding(10.dp), strokeWidth = 2.dp)
                } else Icon(Icons.Filled.Refresh, contentDescription = "Refresh quota burn data")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("24 hours", "7 days", "30 days").forEach { option ->
                FilterChip(selected = range == option, onClick = { range = option }, label = { Text(option) })
            }
        }

        if (keeperUrl != null) {
            OutlinedButton(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(keeperUrl)))
            }) {
                Text("Open CPA Usage Keeper")
            }
            Text(
                "Keeper collects server-side usage and quota history. This chart shows samples collected while this app refreshes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val grouped = remember(visibleHistory) { visibleHistory.groupBy { it.providerLabel to it.quotaLabel } }
        if (grouped.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (state.quotaHistory.isEmpty()) "Collecting quota history" else "No quota samples in this range", style = MaterialTheme.typography.titleSmall)
                    Text(if (state.quotaHistory.isEmpty()) "Refresh to collect samples." else "Try a longer range.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            grouped.toSortedMap(compareBy<Pair<String, String>> { it.first }.thenBy { it.second }).forEach { (key, points) ->
                BurnRateCard(key.first, key.second, points)
            }
        }

    }
}

private data class TrendAnalysis(
    val provider: String,
    val quotaLabel: String,
    val points: List<QuotaHistoryPoint>,
    val accountCount: Int,
    val ratePerDay: Double?,
    val resetInDays: Double?,
    val depletionDays: Double?,
) {
    val latest: QuotaHistoryPoint get() = points.last()
}

private fun analyzeTrend(raw: List<QuotaHistoryPoint>): TrendAnalysis? {
    if (raw.isEmpty()) return null
    val points = raw.groupBy { it.sampledAtEpochMs }.map { (time, sample) ->
        sample.first().copy(
            remainingPercent = sample.map { it.remainingPercent }.average().toInt(),
            resetAtEpochMs = sample.mapNotNull { it.resetAtEpochMs }.minOrNull(),
            sampledAtEpochMs = time,
        )
    }.sortedBy { it.sampledAtEpochMs }
    val latest = points.last()
    val recent = points.takeLast(12)
    val first = recent.firstOrNull()
    val elapsedDays = if (first != null && latest.sampledAtEpochMs > first.sampledAtEpochMs) {
        (latest.sampledAtEpochMs - first.sampledAtEpochMs) / 86_400_000.0
    } else 0.0
    val ratePerDay = if (first != null && elapsedDays > 0) (latest.remainingPercent - first.remainingPercent) / elapsedDays else null
    val resetInDays = latest.resetAtEpochMs?.let { (it - latest.sampledAtEpochMs).coerceAtLeast(0L) / 86_400_000.0 }
    val depletionDays = ratePerDay?.takeIf { it < -0.05 }?.let { latest.remainingPercent / -it }
    return TrendAnalysis(
        provider = raw.first().providerLabel,
        quotaLabel = raw.first().quotaLabel,
        points = recent,
        accountCount = raw.map { it.seriesKey }.distinct().size,
        ratePerDay = ratePerDay,
        resetInDays = resetInDays,
        depletionDays = depletionDays,
    )
}

@Composable
private fun BurnRateCard(provider: String, quotaLabel: String, rawPoints: List<QuotaHistoryPoint>) {
    val analysis = analyzeTrend(rawPoints) ?: return
    val latest = analysis.latest
    val projected = analysis.ratePerDay?.let {
        (latest.remainingPercent + it * (analysis.resetInDays ?: 0.0)).toInt().coerceIn(0, 100)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("$provider · $quotaLabel", style = MaterialTheme.typography.titleSmall)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${latest.remainingPercent}%", style = MaterialTheme.typography.titleMedium)
                }
            }
            QuotaTrendChart(analysis.points, projected)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${analysis.points.size} samples", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(analysis.resetInDays?.let { "Reset in ${durationText(it)}" } ?: "No reset time", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricBox("Recent burn", analysis.ratePerDay?.let { "${kotlin.math.abs(it).formatOneDecimal()}% / day" } ?: "Need more samples", Modifier.weight(1f))
                val outlook = when {
                    analysis.depletionDays == null -> "No burn detected"
                    analysis.resetInDays != null && analysis.depletionDays < analysis.resetInDays -> "Empty in ${durationText(analysis.depletionDays)}"
                    analysis.resetInDays != null -> "Lasts to reset"
                    else -> "${durationText(analysis.depletionDays)} to empty"
                }
                MetricBox("Outlook", outlook, Modifier.weight(1f), danger = analysis.depletionDays != null && analysis.resetInDays != null && analysis.depletionDays < analysis.resetInDays)
            }
        }
    }
}

@Composable
private fun MetricBox(label: String, value: String, modifier: Modifier = Modifier, danger: Boolean = false) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodySmall, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun QuotaTrendChart(points: List<QuotaHistoryPoint>, projectedRemainingPercent: Int?) {
    val color = MaterialTheme.colorScheme.primary
    val projection = MaterialTheme.colorScheme.error
    val latest = points.lastOrNull()
    val description = latest?.let {
        buildString {
            append("Quota remaining trend. Latest: ${it.remainingPercent} percent")
            append(" across ${points.size} samples.")
            projectedRemainingPercent?.let { value -> append(" Projected remaining at reset: $value percent.") }
        }
    } ?: "No quota trend data"
    val axisPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 12f
            this.color = android.graphics.Color.GRAY
        }
    }
    Canvas(Modifier.fillMaxWidth().height(150.dp).clearAndSetSemantics { contentDescription = description }) {
        val left = 32.dp.toPx(); val right = size.width - 4.dp.toPx(); val top = 8.dp.toPx(); val bottom = size.height - 10.dp.toPx()
        for (percent in listOf(0, 25, 50, 75, 100)) {
            val y = bottom - (bottom - top) * percent / 100f
            drawLine(color.copy(alpha = 0.16f), Offset(left, y), Offset(right, y), strokeWidth = 1.dp.toPx())
            axisPaint.textSize = 12.dp.toPx()
            drawContext.canvas.nativeCanvas.drawText("$percent%", 0f, y + 3.dp.toPx(), axisPaint)
        }
        fun y(percent: Int) = bottom - (bottom - top) * percent.coerceIn(0, 100) / 100f
        if (points.size >= 2) {
            val start = points.first().sampledAtEpochMs.toDouble(); val end = points.last().sampledAtEpochMs.toDouble()
            val span = (end - start).coerceAtLeast(1.0)
            val path = Path()
            points.forEachIndexed { i, point ->
                val x = left + (right - left) * ((point.sampledAtEpochMs - start) / span).toFloat()
                if (i == 0) path.moveTo(x, y(point.remainingPercent)) else path.lineTo(x, y(point.remainingPercent))
            }
            drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
            projectedRemainingPercent?.let { drawLine(projection, Offset(right, y(points.last().remainingPercent)), Offset(right, y(it)), strokeWidth = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))) }
            drawLine(color.copy(alpha = 0.5f), Offset(right, top), Offset(right, bottom), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
        } else if (points.isNotEmpty()) {
            drawLine(color, Offset(left, y(points.last().remainingPercent)), Offset(right, y(points.last().remainingPercent)), strokeWidth = 2.dp.toPx())
        }
    }
}

private fun Double.formatOneDecimal() = String.format(java.util.Locale.getDefault(), "%.1f", this)
private fun durationText(days: Double): String = when {
    days < 1.0 -> "${(days * 24).toInt().coerceAtLeast(1)}h"
    else -> "${days.toInt()}d ${((days - days.toInt()) * 24).toInt()}h"
}
