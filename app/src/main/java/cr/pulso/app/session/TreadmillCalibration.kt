package cr.pulso.app.session

import cr.pulso.app.core.model.KilometerSplit
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.TrackPointRecord

/**
 * Replaces the distance estimated from the belt speed with the one the treadmill showed, scaling
 * everything derived from it. Times, heart rate and cadence are measured, so they do not change.
 */
object TreadmillCalibration {

    data class Result(
        val summary: SessionSummary,
        val points: List<TrackPointRecord>,
        val factor: Double,
    )

    fun apply(summary: SessionSummary, points: List<TrackPointRecord>, finalMeters: Double): Result? {
        if (summary.distanceMeters <= 0.0 || !finalMeters.isFinite() || finalMeters <= 0.0) return null
        val factor = finalMeters / summary.distanceMeters
        val scaledPoints = points.map { it.copy(distanceMeters = it.distanceMeters * factor) }
        val scaledSummary = summary.copy(
            distanceMeters = finalMeters,
            avgPaceSecPerKm = pace(summary.activeTimeMs, finalMeters),
            steps = summary.steps.map { step ->
                val meters = step.distanceMeters * factor
                val stepPace = pace(step.activeTimeMs, meters)
                step.copy(
                    distanceMeters = meters,
                    avgPaceSecPerKm = stepPace,
                    repResult = step.repResult?.copy(avgPaceSecPerKm = stepPace),
                )
            },
            splits = splits(scaledPoints, summary.activeTimeMs, finalMeters),
            freeGoals = summary.freeGoals?.let { goals ->
                goals.copy(
                    distanceGoalReached = goals.distanceGoalMeters?.let { finalMeters >= it }
                        ?: goals.distanceGoalReached,
                )
            },
        )
        return Result(scaledSummary, scaledPoints, factor)
    }

    private fun pace(activeTimeMs: Long, meters: Double): Int? =
        if (meters > 0.0) Math.round(activeTimeMs / meters).toInt() else null

    /** Finds when each kilometre was completed, interpolating between consecutive points. */
    private fun splits(
        points: List<TrackPointRecord>,
        totalTimeMs: Long,
        totalMeters: Double,
    ): List<KilometerSplit> {
        val result = mutableListOf<KilometerSplit>()
        var previousMeters = 0.0
        var previousTimeMs = 0L
        var splitStartMs = 0L
        val cadences = mutableListOf<Int>()

        fun advanceTo(meters: Double, timeMs: Long, heartRate: Int?) {
            while ((result.size + 1) * 1_000.0 <= meters + EPSILON_METERS) {
                val boundary = (result.size + 1) * 1_000.0
                val span = meters - previousMeters
                val fraction = if (span > 0.0) {
                    ((boundary - previousMeters) / span).coerceIn(0.0, 1.0)
                } else {
                    1.0
                }
                val reachedMs = previousTimeMs + Math.round((timeMs - previousTimeMs) * fraction)
                val splitMs = (reachedMs - splitStartMs).coerceAtLeast(0L)
                result += KilometerSplit(
                    kilometer = result.size + 1,
                    splitTimeMs = splitMs,
                    splitPaceSecPerKm = Math.round(splitMs / 1_000.0).toInt(),
                    hrAtSplit = heartRate,
                    avgCadence = if (cadences.isEmpty()) null else Math.round(cadences.average()).toInt(),
                )
                splitStartMs = reachedMs
                cadences.clear()
            }
            previousMeters = meters
            previousTimeMs = timeMs
        }

        for (point in points) {
            point.cadence?.let { cadences += it }
            advanceTo(point.distanceMeters, point.activeTimeMs, point.heartRate)
        }
        advanceTo(totalMeters, totalTimeMs, points.lastOrNull()?.heartRate)
        return result
    }

    // Scaling 9999.9999 m must still count as the 10 km the user typed.
    private const val EPSILON_METERS = 0.001
}
