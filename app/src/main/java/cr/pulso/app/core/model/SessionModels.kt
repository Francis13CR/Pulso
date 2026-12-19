package cr.pulso.app.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class SessionMode { FREE, INTERVAL }

@Serializable
enum class SessionStatus { RUNNING, PAUSED, FINISHED }

@Serializable
enum class UploadStatus { NOT_UPLOADED, UPLOADING, UPLOADED, FAILED }

@Serializable
data class SessionPlan(
    val sessionId: String,
    val mode: SessionMode,
    val title: String,
    val steps: List<StepSpec> = emptyList(),
    val freeGoals: FreeRunGoals? = null,
)

@Serializable
data class ActiveStep(
    val index: Int,
    val total: Int,
    val kind: BlockType,
    val repetition: Int,
    val repetitions: Int,
    val measure: Measure,
    val value: Int,
    val target: GoalTarget?,
    val remainingMs: Long?,
    val remainingMeters: Double?,
    val label: String,
    val nextLabel: String?,
)

@Serializable
data class SessionSnapshot(
    val sessionId: String,
    val mode: SessionMode,
    val status: SessionStatus,
    val title: String,
    val startedAtMs: Long,
    val activeTimeMs: Long,
    val distanceMeters: Double,
    val currentPaceSecPerKm: Int?,
    val hrBpm: Int?,
    val activeStep: ActiveStep?,
    val freeGoals: FreeRunGoals?,
    val distanceGoalReached: Boolean,
    val gpsHasFix: Boolean,
    val completedSteps: Int,
)

@Serializable
data class TrackPointRecord(
    val timeMs: Long,
    val latitude: Double,
    val longitude: Double,
    val elevationM: Double?,
    val accuracyM: Float,
    val distanceMeters: Double,
    val activeTimeMs: Long,
    val heartRate: Int?,
    val stepIndex: Int?,
)
