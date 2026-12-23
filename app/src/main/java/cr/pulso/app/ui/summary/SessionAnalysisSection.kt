package cr.pulso.app.ui.summary

import android.util.Log
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cr.pulso.app.analysis.ChartPoint
import cr.pulso.app.analysis.HeartRecovery
import cr.pulso.app.analysis.HrTime
import cr.pulso.app.analysis.RoutineComparison
import cr.pulso.app.analysis.SessionAnalysis
import cr.pulso.app.analysis.SessionCharts
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.StepResult
import cr.pulso.app.data.SessionDetail
import cr.pulso.app.data.SessionRepository
import cr.pulso.app.export.TcxExport.toRecord
import cr.pulso.app.ui.common.ChartAxis
import cr.pulso.app.ui.common.ChartSeries
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.TimeLineChart
import cr.pulso.app.ui.common.ZoneBars
import cr.pulso.app.ui.common.formatPace
import cr.pulso.app.ui.common.formatSessionDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private data class SessionAnalysisData(
    val charts: SessionCharts?,
    val recoveries: List<HeartRecovery>,
    val histogram: List<HrTime>,
)

/** Charts, time in zones and heart-rate recovery, computed from the stored track. */
@Composable
internal fun SessionAnalysisSection(
    detail: SessionDetail,
    summary: SessionSummary,
    repository: SessionRepository,
    zones: List<HrZone>?,
) {
    val sessionId = detail.session.id
    var data by remember(sessionId) { mutableStateOf<SessionAnalysisData?>(null) }
    LaunchedEffect(sessionId) {
        data = try {
            withContext(Dispatchers.Default) {
                val points = repository.getTrackPoints(sessionId).map { it.toRecord() }
                SessionAnalysisData(
                    charts = SessionAnalysis.charts(points, detail.plan.steps),
                    recoveries = SessionAnalysis.recoveries(points, detail.plan.steps),
                    histogram = repository.getHrHistogram(listOf(sessionId)),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The rest of the summary does not depend on it.
            Log.w("SessionAnalysis", "No se pudo analizar la sesión $sessionId", e)
            null
        }
    }
    val loaded = data ?: return

    loaded.charts?.let { charts ->
        SectionTitle("Gráficas")
        ChartsCard(charts, summary)
    }
    if (zones != null && loaded.histogram.isNotEmpty()) {
        val times = remember(loaded.histogram, zones) { SessionAnalysis.zoneTimes(loaded.histogram, zones) }
        SectionTitle("Tiempo en zonas")
        OutlinedSectionCard {
            ZoneBars(times)
            Note("Calculado con tus zonas actuales.")
        }
    }
    if (loaded.recoveries.isNotEmpty()) {
        SectionTitle("Recuperación cardíaca")
        RecoveryCard(loaded.recoveries)
    }
}

@Composable
private fun ChartsCard(charts: SessionCharts, summary: SessionSummary) {
    var cursorMs by remember(charts) { mutableStateOf<Long?>(null) }
    OutlinedSectionCard {
        charts.heartRate.axis(step = 10.0)?.let { axis ->
            TimeLineChart(
                title = "Pulso",
                summary = summary.avgHr?.let { "media $it bpm" }.orEmpty(),
                series = ChartSeries.HEART_RATE,
                points = charts.heartRate,
                totalMs = charts.totalMs,
                axis = axis,
                format = { "${it.roundToInt()}" },
                highlighted = charts.workRanges,
                cursorMs = cursorMs,
                onCursorChange = { cursorMs = it },
            )
        }
        charts.pace.paceAxis()?.let { axis ->
            TimeLineChart(
                title = "Ritmo",
                summary = "medio ${formatPace(summary.avgPaceSecPerKm)} /km",
                series = ChartSeries.PACE,
                points = charts.pace,
                totalMs = charts.totalMs,
                axis = axis,
                format = { formatPace(it.roundToInt()) },
                highlighted = charts.workRanges,
                cursorMs = cursorMs,
                onCursorChange = { cursorMs = it },
            )
        }
        charts.cadence.axis(step = 10.0)?.let { axis ->
            TimeLineChart(
                title = "Cadencia",
                summary = summary.avgCadence?.let { "media $it pasos/min" }.orEmpty(),
                series = ChartSeries.CADENCE,
                points = charts.cadence,
                totalMs = charts.totalMs,
                axis = axis,
                format = { "${it.roundToInt()}" },
                highlighted = charts.workRanges,
                cursorMs = cursorMs,
                onCursorChange = { cursorMs = it },
            )
        }
        Note(
            "Toca o desliza sobre una gráfica para ver los valores de ese momento." +
                if (charts.workRanges.isNotEmpty()) " Las series van sombreadas." else "",
        )
    }
}

private fun List<ChartPoint>.axis(step: Double): ChartAxis? {
    val values = mapNotNull { it.value }
    if (values.size < 2) return null
    val bottom = floor(values.min() / step) * step
    val top = ceil(values.max() / step) * step
    return ChartAxis(bottom, if (top > bottom) top else bottom + step)
}

/** Faster is higher. Much slower than the usual pace (walking) is drawn at the bottom edge. */
private fun List<ChartPoint>.paceAxis(): ChartAxis? {
    val values = mapNotNull { it.value }.sorted()
    if (values.size < 2) return null
    val slowest = minOf(values.last(), values[values.size / 2] * 1.6)
    val bottom = ceil(slowest / 30.0) * 30.0
    val top = floor(values.first() / 30.0) * 30.0
    return ChartAxis(bottom, if (top < bottom) top else bottom - 30.0)
}

@Composable
private fun RecoveryCard(recoveries: List<HeartRecovery>) {
    OutlinedSectionCard {
        recoveries.forEach { recovery ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tras ${recovery.afterLabel}",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Note("${recovery.startBpm} → ${recovery.afterBpm} bpm")
                }
                Text(
                    text = signed(-recovery.dropBpm) + " bpm",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (recoveries.size > 1) {
            HorizontalDivider()
            Text(
                text = "Bajada media: ${recoveries.map { it.dropBpm }.average().roundToInt()} bpm",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Note(
            "Cuánto baja el pulso en el primer minuto de descanso. " +
                "Compara siempre la misma rutina: si baja más, te recuperas mejor.",
        )
    }
}

/** Work intervals of this session next to an earlier run of the same routine. */
@Composable
internal fun RoutineComparisonSection(
    detail: SessionDetail,
    summary: SessionSummary,
    repository: SessionRepository,
) {
    val sessionId = detail.session.id
    var earlier by remember(sessionId) { mutableStateOf<List<SessionDetail>>(emptyList()) }
    var selectedId by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    LaunchedEffect(sessionId) {
        earlier = try {
            withContext(Dispatchers.IO) { repository.getEarlierSameRoutine(detail) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SessionAnalysis", "No se pudo buscar la rutina anterior", e)
            emptyList()
        }
    }
    val previous = earlier.firstOrNull { it.session.id == selectedId } ?: earlier.firstOrNull() ?: return
    val previousSummary = previous.summary ?: return
    val pairs = remember(summary, previousSummary) { RoutineComparison.pairs(summary, previousSummary) }
    if (pairs.none { it.previous != null }) return

    SectionTitle("Comparado con antes")
    OutlinedSectionCard {
        if (earlier.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                earlier.forEach { option ->
                    FilterChip(
                        selected = option.session.id == previous.session.id,
                        onClick = { selectedId = option.session.id },
                        label = { Text(formatSessionDateTime(option.session.startedAtMs)) },
                    )
                }
            }
        } else {
            Note("La misma rutina el ${formatSessionDateTime(previous.session.startedAtMs)}.")
        }
        pairs.forEach { pair ->
            HorizontalDivider()
            Text(text = pair.label.ifBlank { "Serie" }, style = MaterialTheme.typography.titleMedium)
            val before = pair.previous
            if (before == null) {
                Note("La vez anterior no la completaste.")
            } else {
                IntervalComparison(pair.current, before)
            }
        }
        val matched = pairs.filter { it.previous != null }
        val now = RoutineComparison.averagePace(matched.map { it.current })
        val before = RoutineComparison.averagePace(matched.mapNotNull { it.previous })
        if (matched.size > 1 && now != null && before != null) {
            HorizontalDivider()
            Text(text = "Media de las series", style = MaterialTheme.typography.titleMedium)
            ComparisonRow("Ritmo", formatPace(now), formatPace(before), paceChange(now, before))
        }
        Note("Cada fila: hoy, antes y la diferencia.")
    }
}

@Composable
private fun IntervalComparison(now: StepResult, before: StepResult) {
    val nowPace = now.avgPaceSecPerKm
    val beforePace = before.avgPaceSecPerKm
    if (nowPace != null && beforePace != null) {
        ComparisonRow("Ritmo", formatPace(nowPace), formatPace(beforePace), paceChange(nowPace, beforePace))
    }
    CountRow("Pulso", now.avgHr, before.avgHr)
    CountRow("Cadencia", now.avgCadence, before.avgCadence)
}

@Composable
private fun CountRow(label: String, now: Int?, before: Int?) {
    if (now == null || before == null) return
    ComparisonRow(label, "$now", "$before", if (now == before) "igual" else signed(now - before))
}

@Composable
private fun ComparisonRow(label: String, now: String, before: String, change: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            now,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(0.7f),
        )
        Text(
            before,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.7f),
        )
        Text(change, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1.6f))
    }
}

private fun paceChange(now: Int, before: Int): String = when {
    now == before -> "igual"
    now < before -> "${before - now} s más rápido"
    else -> "${now - before} s más lento"
}

private fun signed(value: Int): String = when {
    value > 0 -> "+$value"
    value < 0 -> "−${abs(value)}"
    else -> "0"
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
