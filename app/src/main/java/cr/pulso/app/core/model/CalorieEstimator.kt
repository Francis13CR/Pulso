package cr.pulso.app.core.model

import java.util.Locale

/**
 * Estimated energy expenditure of a run. It is derived on demand from the stored totals and the
 * current runner profile, so sessions recorded before this existed get a value too.
 */
object CalorieEstimator {

    private const val KJ_PER_KCAL = 4.184
    private const val KCAL_PER_KG_KM = 1.036

    // The heart-rate equation was fitted on exercise intensities; below this it is meaningless.
    private const val MIN_EXERCISE_HR = 90

    fun estimate(summary: SessionSummary, settings: AppSettings): Int? =
        estimate(summary.distanceMeters, summary.activeTimeMs, summary.avgHr, settings)

    /** Null when the profile has no usable weight or there is nothing to estimate from. */
    fun estimate(
        distanceMeters: Double,
        activeTimeMs: Long,
        avgHr: Int?,
        settings: AppSettings,
    ): Int? {
        val weightKg = settings.weightKg?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val kcal = fromHeartRate(activeTimeMs, avgHr, weightKg, settings.ageYears, settings.gender)
            ?: (distanceMeters.coerceAtLeast(0.0) / 1000.0 * weightKg * KCAL_PER_KG_KM)
        return Math.round(kcal).toInt().takeIf { it > 0 }
    }

    /** Keytel et al. (2005): needs heart rate, weight, age and sex. */
    private fun fromHeartRate(
        activeTimeMs: Long,
        avgHr: Int?,
        weightKg: Double,
        ageYears: Int?,
        gender: String?,
    ): Double? {
        if (avgHr == null || avgHr < MIN_EXERCISE_HR || activeTimeMs <= 0L) return null
        val age = ageYears?.takeIf { it > 0 } ?: return null
        val kjPerMinute = when (gender?.trim()?.lowercase(Locale.ROOT)) {
            "male" -> -55.0969 + 0.6309 * avgHr + 0.1988 * weightKg + 0.2017 * age
            "female" -> -20.4022 + 0.4472 * avgHr - 0.1263 * weightKg + 0.074 * age
            else -> return null
        }
        return (kjPerMinute / KJ_PER_KCAL * (activeTimeMs / 60_000.0)).takeIf { it > 0.0 }
    }
}
