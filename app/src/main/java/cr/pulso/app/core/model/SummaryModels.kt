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
)
