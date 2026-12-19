package cr.pulso.app.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class BlockType { WARMUP, WORK, REST, COOLDOWN }

@Serializable
enum class Measure { TIME, DISTANCE }

@Serializable
enum class TargetType { NONE, PACE, HR, RPE }

@Serializable
sealed interface GoalTarget {
    @Serializable
    data class Pace(val lowSecPerKm: Int, val highSecPerKm: Int) : GoalTarget

    @Serializable
    data class HeartRate(val lowBpm: Int, val highBpm: Int) : GoalTarget

    @Serializable
    data class Rpe(val low: Int, val high: Int) : GoalTarget
}

object GoalTargets {
    fun of(block: WorkoutBlock): GoalTarget? = when (block.targetType) {
        TargetType.NONE -> null
        TargetType.PACE -> GoalTarget.Pace(block.targetLow, block.targetHigh)
        TargetType.HR -> GoalTarget.HeartRate(block.targetLow, block.targetHigh)
        TargetType.RPE -> GoalTarget.Rpe(block.targetLow, block.targetHigh)
    }
}

@Serializable
data class WorkoutBlock(
    val id: Long = 0,
    val order: Int,
    val type: BlockType,
    val measure: Measure,
    val value: Int,
    val repeats: Int = 1,
    val restEnabled: Boolean = false,
    val restMeasure: Measure = Measure.TIME,
    val restValue: Int = 0,
    val targetType: TargetType = TargetType.NONE,
    val targetLow: Int = 0,
    val targetHigh: Int = 0,
    val hrCheckLow: Int? = null,
    val hrCheckHigh: Int? = null,
)

@Serializable
data class WorkoutTemplate(
    val id: Long = 0,
    val name: String,
    val blocks: List<WorkoutBlock>,
)

@Serializable
data class FreeRunGoals(
    val distanceMeters: Int? = null,
    val pace: GoalTarget.Pace? = null,
    val hr: GoalTarget.HeartRate? = null,
)

@Serializable
data class StepSpec(
    val blockIndex: Int,
    val repetition: Int,
    val repetitions: Int,
    val kind: BlockType,
    val measure: Measure,
    val value: Int,
    val target: GoalTarget?,
    val hrCheckLow: Int? = null,
    val hrCheckHigh: Int? = null,
)
