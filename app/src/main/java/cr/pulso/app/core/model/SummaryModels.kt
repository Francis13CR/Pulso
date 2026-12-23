package cr.pulso.app.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class HrCheckStatus { IN_RANGE, BELOW, ABOVE, NO_DATA }

@Serializable
data class RangeStats(
    val belowLowMs: Long,
    val inRangeMs: Long,
    val aboveHighMs: Long,
)

@Serializable
data class RepResult(
    val avgPaceSecPerKm: Int?,
    val endHr: Int?,
    val hrCheckStatus: HrCheckStatus?,
)

@Serializable
data class StepResult(
    val stepIndex: Int,
    val kind: BlockType,
    val label: String,
    val skipped: Boolean,
    val activeTimeMs: Long,
    val distanceMeters: Double,
    val avgPaceSecPerKm: Int?,
    val avgHr: Int?,
    val maxHr: Int?,
    val rangeStats: RangeStats?,
    val repResult: RepResult?,
    val avgCadence: Int? = null,
)

@Serializable
data class FreeGoalsResult(
    val distanceGoalMeters: Int?,
    val distanceGoalReached: Boolean,
    val paceStats: RangeStats?,
    val hrStats: RangeStats?,
)

@Serializable
data class KilometerSplit(
    val kilometer: Int,
    val splitTimeMs: Long,
    val splitPaceSecPerKm: Int?,
    val hrAtSplit: Int?,
    val avgCadence: Int? = null,
)

@Serializable
data class SessionSummary(
    val sessionId: String,
    val mode: SessionMode,
    val title: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val activeTimeMs: Long,
    val pausedMs: Long,
    val distanceMeters: Double,
    val avgPaceSecPerKm: Int?,
    val avgHr: Int?,
    val maxHr: Int?,
    val freeGoals: FreeGoalsResult?,
    val steps: List<StepResult>,
    val splits: List<KilometerSplit>,
    val completedAllSteps: Boolean,
    val finishedByCompletion: Boolean,
    val avgCadence: Int? = null,
    val treadmill: Boolean = false,
)

/** What was recorded after the last planned step, while the session continued as a free run. */
data class ExtraSegment(
    val activeTimeMs: Long,
    val distanceMeters: Double,
    val avgPaceSecPerKm: Int?,
)

fun SessionSummary.extraSegment(): ExtraSegment? {
    if (mode != SessionMode.INTERVAL || steps.isEmpty()) return null
    val timeMs = activeTimeMs - steps.sumOf { it.activeTimeMs }
    if (timeMs < 1_000L) return null
    val meters = (distanceMeters - steps.sumOf { it.distanceMeters }).coerceAtLeast(0.0)
    return ExtraSegment(
        activeTimeMs = timeMs,
        distanceMeters = meters,
        avgPaceSecPerKm = if (meters >= 1.0) Math.round(timeMs / meters).toInt() else null,
    )
}
