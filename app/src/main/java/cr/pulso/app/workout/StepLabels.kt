package cr.pulso.app.workout

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.StepSpec
import java.util.Locale

object StepLabels {

    fun label(step: StepSpec): String = when (step.kind) {
        BlockType.WARMUP -> "Calentamiento"
        BlockType.WORK ->
            if (step.repetitions > 1) "Serie ${step.repetition} de ${step.repetitions}" else "Trabajo"
        BlockType.REST ->
            if (step.repetitions > 1) "Descanso ${step.repetition} de ${step.repetitions}" else "Descanso"
        BlockType.COOLDOWN -> "Enfriamiento"
    }

    fun targetText(target: GoalTarget?): String? = when (target) {
        null -> null
        is GoalTarget.Pace ->
            "${formatPace(target.lowSecPerKm)}–${formatPace(target.highSecPerKm)} /km"
        is GoalTarget.HeartRate -> "${target.lowBpm}–${target.highBpm} bpm"
        is GoalTarget.Rpe -> "RPE ${target.low}–${target.high}"
    }

    private fun formatPace(secPerKm: Int): String {
        val minutes = secPerKm / 60
        val seconds = secPerKm % 60
        return String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}
