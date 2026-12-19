package cr.pulso.app.ui.active

import cr.pulso.app.ui.common.SpanishLocale
import cr.pulso.app.ui.common.formatDistanceKm
import kotlin.math.ceil

/**
 * Live guidance state for a target range on the active run screen. Ranges are a
 * guide, not a pass/fail verdict; the label is only informative.
 */
data class GoalStatus(
    val label: String,
    val inRange: Boolean,
    val hasData: Boolean,
)

private val NoGoalData = GoalStatus(label = "—", inRange = false, hasData = false)

fun hrGoalStatus(bpm: Int?, lowBpm: Int, highBpm: Int): GoalStatus = when {
    bpm == null -> NoGoalData
    bpm < lowBpm -> GoalStatus(label = "Bajo", inRange = false, hasData = true)
    bpm > highBpm -> GoalStatus(label = "Alto", inRange = false, hasData = true)
    else -> GoalStatus(label = "Dentro", inRange = true, hasData = true)
}

fun paceGoalStatus(paceSecPerKm: Int?, fastSecPerKm: Int, slowSecPerKm: Int): GoalStatus = when {
    paceSecPerKm == null || paceSecPerKm <= 0 -> NoGoalData
    // Lower seconds per km means a faster pace.
    paceSecPerKm < fastSecPerKm -> GoalStatus(label = "Rápido", inRange = false, hasData = true)
    paceSecPerKm > slowSecPerKm -> GoalStatus(label = "Lento", inRange = false, hasData = true)
    else -> GoalStatus(label = "Dentro", inRange = true, hasData = true)
}

fun formatRemainingDistance(meters: Double?): String {
    if (meters == null || !meters.isFinite()) return "—"
    val safe = meters.coerceAtLeast(0.0)
    return if (safe >= 1000.0) {
        "${formatDistanceKm(safe)} km"
    } else {
        String.format(SpanishLocale, "%.0f m", ceil(safe))
    }
}

/**
 * Simple per-action tap debounce so a double tap does not send two identical
 * service commands (especially important for «Saltar», which advances a step).
 */
fun canSendAction(lastSentAtMs: Long?, nowMs: Long, windowMs: Long): Boolean {
    if (lastSentAtMs == null) return true
    return nowMs - lastSentAtMs >= windowMs
}
