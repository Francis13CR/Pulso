package cr.pulso.app.session

import cr.pulso.app.cadence.CadenceTotals
import cr.pulso.app.core.model.KilometerSplit
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.StepResult
import kotlinx.serialization.Serializable

@Serializable
data class EngineCheckpoint(
    val sessionId: String,
    val status: SessionStatus,
    val startedAtMs: Long,
    val activeTimeMs: Long,
    val pausedMs: Long,
    val pausedAtMs: Long?,
    val lastWallMs: Long,
    val stepIndex: Int,
    val stepActiveMs: Long,
    val stepStartDistanceMeters: Double,
    val stepHrSum: Long,
    val stepHrCount: Int,
    val stepHrMax: Int?,
    val stepBelowLowMs: Long,
    val stepInRangeMs: Long,
    val stepAboveHighMs: Long,
    val completedSteps: List<StepResult>,
    val splits: List<KilometerSplit>,
    val distanceMeters: Double,
    val distanceGoalReached: Boolean,
    val freePaceBelowLowMs: Long,
    val freePaceInRangeMs: Long,
    val freePaceAboveHighMs: Long,
    val freeHrBelowLowMs: Long,
    val freeHrInRangeMs: Long,
    val freeHrAboveHighMs: Long,
    val sessionHrSum: Long,
    val sessionHrCount: Int,
    val sessionHrMax: Int?,
    val skippedAny: Boolean,
    val finishedByCompletion: Boolean,
    val gpsHasFix: Boolean,
    val sessionCadence: CadenceTotals = CadenceTotals(),
    val stepCadence: CadenceTotals = CadenceTotals(),
    val splitCadence: CadenceTotals = CadenceTotals(),
    val autoPaused: Boolean = false,
    val treadmillSpeedKmh: Double? = null,
    val treadmillBlockSpeeds: Map<String, Double> = emptyMap(),
)
