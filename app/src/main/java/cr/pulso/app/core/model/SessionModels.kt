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
