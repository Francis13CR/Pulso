package cr.pulso.app.core.model

import java.util.Locale

/** Belt speed helpers. Speeds are in km/h with one decimal, as treadmills show them. */
object Treadmill {
    const val MIN_SPEED_KMH = 1.0
    const val MAX_SPEED_KMH = 25.0
    const val DEFAULT_SPEED_KMH = 9.0

    fun normalize(speedKmh: Double): Double =
        (Math.round(speedKmh * 10.0) / 10.0).coerceIn(MIN_SPEED_KMH, MAX_SPEED_KMH)

    fun paceSecPerKm(speedKmh: Double): Int = Math.round(3_600.0 / speedKmh).toInt()

    fun speedForPace(target: GoalTarget.Pace): Double =
        normalize(3_600.0 / ((target.lowSecPerKm + target.highSecPerKm) / 2.0))

    /** Accepts a decimal comma or point; null when it is not a usable belt speed. */
    fun parse(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()
            ?.takeIf { it in MIN_SPEED_KMH..MAX_SPEED_KMH }
            ?.let(::normalize)

    fun format(speedKmh: Double): String =
        String.format(Locale.US, "%.1f", speedKmh).replace('.', ',')
}
