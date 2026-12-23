package cr.pulso.app.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cr.pulso.app.analysis.ChartPoint
import cr.pulso.app.analysis.ZoneTime
import kotlin.math.abs

/** One fixed hue per measure, stepped for each theme and checked for color-blind separation. */
enum class ChartSeries(private val light: Color, private val dark: Color) {
    PACE(Color(0xFF257DE0), Color(0xFF338CED)),
    HEART_RATE(Color(0xFFF47230), Color(0xFFE76624)),
    CADENCE(Color(0xFF00B894), Color(0xFF00A888)),
    ;

    val color: Color
        @Composable get() = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) dark else light
}

/** Values beyond the ends are drawn at the edge, so a walk does not flatten the running pace. */
data class ChartAxis(val bottom: Double, val top: Double) {
    fun fraction(value: Double): Float = ((value - bottom) / (top - bottom)).coerceIn(0.0, 1.0).toFloat()
}

/**
 * Single-measure line over active time. Touching or dragging moves the shared cursor, whose value
 * replaces [summary] in the header, so every chart of the session is read at the same instant.
 */
@Composable
fun TimeLineChart(
    title: String,
    summary: String,
    series: ChartSeries,
    points: List<ChartPoint>,
    totalMs: Long,
    axis: ChartAxis,
    format: (Double) -> String,
    highlighted: List<LongRange>,
    cursorMs: Long?,
    onCursorChange: (Long?) -> Unit,
) {
    val lineColor = series.color
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val cursorColor = MaterialTheme.colorScheme.onSurfaceVariant
    val bandColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    val surface = MaterialTheme.colorScheme.surface
    val changeCursor by rememberUpdatedState(onCursorChange)
    val selected = cursorMs?.let { time -> points.minByOrNull { abs(it.timeMs - time) } }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(10.dp).background(lineColor, CircleShape))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (selected == null) {
                    summary
                } else {
                    "${formatActiveTime(selected.timeMs)} · ${selected.value?.let(format) ?: "sin dato"}"
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected == null) FontWeight.Normal else FontWeight.Bold,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(120.dp)
                    .semantics { contentDescription = "$title: $summary" }
                    .pointerInput(totalMs) {
                        detectTapGestures { offset -> changeCursor(timeAt(offset.x, size.width, totalMs)) }
                    }
                    .pointerInput(totalMs) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            changeCursor(timeAt(change.position.x, size.width, totalMs))
                        }
                    },
            ) {
                fun x(timeMs: Long): Float = (timeMs.toDouble() / totalMs * size.width).toFloat()
                fun y(value: Double): Float = size.height * (1f - axis.fraction(value))

                highlighted.forEach { range ->
                    val left = x(range.first)
                    drawRect(bandColor, Offset(left, 0f), Size(x(range.last) - left, size.height))
                }
                listOf(0f, 0.5f, 1f).forEach { fraction ->
                    val lineY = size.height * fraction
                    drawLine(gridColor, Offset(0f, lineY), Offset(size.width, lineY), 1f)
                }
                val path = Path()
                points.forEachIndexed { index, point ->
                    val value = point.value ?: return@forEachIndexed
                    val connected = points.getOrNull(index - 1)?.value != null
                    if (connected) path.lineTo(x(point.timeMs), y(value)) else path.moveTo(x(point.timeMs), y(value))
                    if (!connected && points.getOrNull(index + 1)?.value == null) {
                        drawCircle(lineColor, 1.5.dp.toPx(), Offset(x(point.timeMs), y(value)))
                    }
                }
                drawPath(
                    path,
                    lineColor,
                    style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                if (selected != null) {
                    val cursorX = x(selected.timeMs)
                    drawLine(cursorColor, Offset(cursorX, 0f), Offset(cursorX, size.height), 1.dp.toPx())
                    selected.value?.let { value ->
                        val center = Offset(cursorX, y(value))
                        drawCircle(surface, 6.dp.toPx(), center)
                        drawCircle(lineColor, 4.dp.toPx(), center)
                    }
                }
            }
            Column(
                modifier = Modifier.height(120.dp).width(44.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                AxisLabel(format(axis.top))
                AxisLabel(format((axis.top + axis.bottom) / 2))
                AxisLabel(format(axis.bottom))
            }
        }
    }
}

private fun timeAt(x: Float, width: Int, totalMs: Long): Long =
    (x / width.coerceAtLeast(1) * totalMs).toLong().coerceIn(0L, totalMs)

@Composable
fun AxisLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = modifier,
    )
}

data class ChartBar(val label: String, val valueLabel: String, val value: Double, val description: String)

/** Columns from zero; tapping one selects it, and only that one is labelled with its value. */
@Composable
fun BarChart(bars: List<ChartBar>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    val barColor = ChartSeries.PACE.color
    val max = bars.maxOfOrNull { it.value }?.takeIf { it > 0.0 } ?: 1.0
    Row(
        modifier = Modifier.fillMaxWidth().height(170.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        bars.forEachIndexed { index, bar ->
            val selected = index == selectedIndex
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics(mergeDescendants = true) { contentDescription = bar.description }
                    .pointerInput(index) { detectTapGestures { onSelect(index) } },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (selected) {
                            Text(
                                text = bar.valueLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        // 120 dp leaves room for the value above the tallest column.
                        val barHeight = (120 * bar.value / max).dp
                        if (bar.value > 0.0) {
                            Box(
                                Modifier
                                    .width(22.dp)
                                    .height(maxOf(barHeight, 2.dp))
                                    .background(
                                        barColor.copy(alpha = if (selected) 1f else 0.45f),
                                        RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp),
                                    ),
                            )
                        }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant),
                )
                Text(
                    text = bar.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** Zones are an ordered scale already named on each row, so one hue is enough. */
@Composable
fun ZoneBars(times: List<ZoneTime>) {
    val total = times.sumOf { it.timeMs }
    if (total <= 0L) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        times.forEach { (zone, timeMs) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.width(64.dp)) {
                    Text(text = "Z${zone.index}", style = MaterialTheme.typography.titleSmall)
                    AxisLabel("${zone.low}–${zone.high}")
                }
                Box(modifier = Modifier.weight(1f).height(12.dp)) {
                    val fraction = timeMs.toFloat() / total
                    if (timeMs > 0L) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction.coerceAtLeast(0.01f))
                                .fillMaxHeight()
                                .background(
                                    ChartSeries.HEART_RATE.color,
                                    RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp),
                                ),
                        )
                    }
                }
                Text(
                    text = "${formatActiveTime(timeMs)} · ${Math.round(timeMs * 100.0 / total)} %",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
