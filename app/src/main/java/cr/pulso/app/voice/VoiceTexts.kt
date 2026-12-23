package cr.pulso.app.voice

import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.StepSpec
import cr.pulso.app.workout.StepLabels
import java.util.Locale
import kotlin.math.abs

object VoiceTexts {

    fun speakDuration(ms: Long): String {
        val totalSeconds = if (ms <= 0) 0L else ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        val parts = mutableListOf<String>()
        if (hours > 0) parts += if (hours == 1L) "1 hora" else "$hours horas"
        if (minutes > 0) parts += if (minutes == 1L) "1 minuto" else "$minutes minutos"
        if (seconds > 0) parts += if (seconds == 1L) "1 segundo" else "$seconds segundos"
        return if (parts.isEmpty()) "0 segundos" else parts.joinToString(" ")
    }

    /**
     * Pace spelled out in words. Written as "5:00", speech engines read it as a time of day
     * ("cinco de la mañana").
     */
    fun speakPace(secPerKm: Int): String = "${speakMinutesSeconds(secPerKm)} por kilómetro"

    fun speakPaceRange(fastSec: Int, slowSec: Int): String =
        "entre ${speakMinutesSeconds(fastSec)} y ${speakMinutesSeconds(slowSec)} por kilómetro"

    private fun speakMinutesSeconds(seconds: Int): String =
        speakDuration(seconds.coerceAtLeast(0) * 1000L)

    fun speakDistance(meters: Int): String {
        val clamped = meters.coerceAtLeast(0)
        if (clamped < 1000) {
            return if (clamped == 1) "1 metro" else "$clamped metros"
        }
        val km = clamped / 1000
        val hundredths = (clamped % 1000) / 10
        if (hundredths == 0) {
            return if (km == 1) "1 kilómetro" else "$km kilómetros"
        }
        val fraction = String.format(Locale.ROOT, "%02d", hundredths).trimEnd('0')
        return "$km coma $fraction kilómetros"
    }

    fun hrHigh(bpm: Int, high: Int): String =
        "Frecuencia alta: $bpm, por encima de $high. Baja el ritmo."

    fun hrLow(bpm: Int, low: Int): String =
        "Frecuencia baja: $bpm, por debajo de $low. Sube el ritmo."

    fun hrRepeatHigh(bpm: Int): String =
        "Sigue alta: $bpm. Baja el ritmo."

    fun hrRepeatLow(bpm: Int): String =
        "Sigue baja: $bpm. Sube el ritmo."

    fun paceFast(paceSec: Int, fastSec: Int, slowSec: Int): String =
        "Vas rápido: ${speakPace(paceSec)}. Baja a ${speakPaceRange(fastSec, slowSec)}."

    fun paceSlow(paceSec: Int, fastSec: Int, slowSec: Int): String =
        "Vas lento: ${speakPace(paceSec)}. Sube a ${speakPaceRange(fastSec, slowSec)}."

    fun paceRepeatFast(paceSec: Int): String =
        "Sigue rápido: ${speakPace(paceSec)}. Baja el ritmo."

    fun paceRepeatSlow(paceSec: Int): String =
        "Sigue lento: ${speakPace(paceSec)}. Sube el ritmo."

    fun cadenceLow(spm: Int, minimum: Int): String =
        "Cadencia baja: $spm pasos por minuto, por debajo de $minimum. Da pasos más cortos y rápidos."

    fun cadenceRepeatLow(spm: Int): String =
        "Cadencia sigue baja: $spm pasos por minuto."

    fun goalReached(distanceMeters: Int): String =
        "Objetivo cumplido: ${speakDistance(distanceMeters)}."

    fun split(
        km: Int,
        splitTimeMs: Long,
        splitPaceSecPerKm: Int?,
        hrBpm: Int?,
        cadenceSpm: Int? = null,
    ): String {
        val parts = mutableListOf(speakDistance(km * 1000))
        // For a 1 km split the time and the pace are the same number: say it only once.
        val sameAsPace = splitPaceSecPerKm != null &&
            abs(splitTimeMs / 1000L - splitPaceSecPerKm) <= 1L
        if (!sameAsPace) parts += speakDuration(splitTimeMs)
        if (splitPaceSecPerKm != null) parts += "ritmo ${speakPace(splitPaceSecPerKm)}"
        if (hrBpm != null) parts += "FC $hrBpm"
        if (cadenceSpm != null) parts += "cadencia $cadenceSpm"
        return parts.joinToString(", ") + "."
    }

    fun stepStart(step: StepSpec): String {
        val base = "${StepLabels.label(step)}, ${measureText(step)}"
        val target = when (val target = step.target) {
            null -> ""
            is GoalTarget.Pace ->
                ", ritmo ${speakPaceRange(target.lowSecPerKm, target.highSecPerKm)}"
            is GoalTarget.HeartRate ->
                " a ${target.lowBpm} a ${target.highBpm} pulsaciones"
            is GoalTarget.Rpe -> ", RPE ${target.low} a ${target.high}"
        }
        return "$base$target."
    }

    fun restStart(step: StepSpec): String =
        "Descanso, ${measureText(step)}."

    fun stepResult(
        stepLabel: String,
        avgPaceSecPerKm: Int?,
        endHr: Int?,
        hrCheckLow: Int?,
        hrCheckHigh: Int?,
        nextCueText: String?,
    ): String {
        val details = mutableListOf<String>()
        if (avgPaceSecPerKm != null) details += "ritmo ${speakPace(avgPaceSecPerKm)}"
        if (endHr != null) details += "FC $endHr"
        if (hrCheckLow != null && hrCheckHigh != null) {
            details += when {
                endHr == null -> "sin dato de FC"
                endHr < hrCheckLow -> "por debajo de $hrCheckLow a $hrCheckHigh"
                endHr > hrCheckHigh -> "por encima de $hrCheckLow a $hrCheckHigh"
                else -> "dentro de $hrCheckLow a $hrCheckHigh"
            }
        }
        val sentence = if (details.isEmpty()) {
            "$stepLabel lista."
        } else {
            "$stepLabel lista: ${details.joinToString(", ")}."
        }
        val next = nextCueText?.trim()?.takeIf { it.isNotEmpty() } ?: return sentence
        val normalizedNext = if (next.endsWith(".")) next else "$next."
        return "$sentence $normalizedNext"
    }

    fun treadmillSpeed(speedKmh: Double): String {
        val tenths = Math.round(speedKmh * 10.0)
        val decimals = if (tenths % 10L == 0L) "" else " coma ${tenths % 10L}"
        return "Cinta a ${tenths / 10L}$decimals kilómetros por hora."
    }

    fun sessionComplete(): String = "Entrenamiento completado. Sigues en modo libre hasta que finalices."

    fun autoPaused(): String = "Pausa automática."

    fun autoResumed(): String = "Reanudado."

    fun bandLost(): String = "Se perdió la banda."

    fun bandReconnected(): String = "Banda reconectada."

    private fun measureText(step: StepSpec): String = when (step.measure) {
        Measure.TIME -> speakDuration(step.value * 1000L)
        Measure.DISTANCE -> speakDistance(step.value)
    }
}
