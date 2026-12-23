package cr.pulso.app.location

/**
 * Decides how long the runner has been standing still. Stillness needs evidence: with no recent
 * GPS fix (tunnel, bad reception) nothing is concluded, so losing the signal never looks like a stop.
 */
class StillnessDetector(
    private val movingSpeedMps: Float = 0.7f,
    private val minDisplacementM: Double = 8.0,
    private val maxAccuracyM: Float = 30f,
    private val maxSpeedAccuracyMps: Float = 1.5f,
    private val staleFixMs: Long = 10_000L,
    private val stepWindowMs: Long = 5_000L,
    private val movingSteps: Int = 6,
) {
    private var lastFixMs: Long? = null
    private var evidenceSinceMs: Long = 0L
    private var lastMovementMs: Long = 0L
    private var referenceLat: Double = 0.0
    private var referenceLon: Double = 0.0
    private var fastFixes: Int = 0
    private val stepTimes = ArrayDeque<Long>()

    /** Starts counting again from [nowMs], e.g. after resuming or on a new interval step. */
    fun restart(nowMs: Long) {
        lastMovementMs = maxOf(lastMovementMs, nowMs)
        fastFixes = 0
        stepTimes.clear()
    }

    fun onStep(timeMs: Long) {
        stepTimes.addLast(timeMs)
        while (stepTimes.first() < timeMs - stepWindowMs) stepTimes.removeFirst()
        if (stepTimes.size >= movingSteps) lastMovementMs = maxOf(lastMovementMs, timeMs)
    }

    fun onFix(
        nowMs: Long,
        lat: Double,
        lon: Double,
        accuracyM: Float,
        speedMps: Float?,
        speedAccuracyMps: Float?,
    ) {
        if (!accuracyM.isFinite() || accuracyM > maxAccuracyM || !lat.isFinite() || !lon.isFinite()) return
        val previous = lastFixMs
        lastFixMs = nowMs
        if (previous == null || nowMs - previous > staleFixMs) {
            evidenceSinceMs = nowMs
            fastFixes = 0
            referenceLat = lat
            referenceLon = lon
            return
        }
        val speedUsable = speedMps != null && speedMps.isFinite() &&
            (speedAccuracyMps == null || speedAccuracyMps <= maxSpeedAccuracyMps)
        val moving = if (speedUsable) {
            // A single odd reading while standing must not count as movement.
            fastFixes = if (speedMps!! >= movingSpeedMps) fastFixes + 1 else 0
            fastFixes >= 2
        } else {
            Geo.haversineMeters(referenceLat, referenceLon, lat, lon) >= maxOf(minDisplacementM, accuracyM.toDouble())
        }
        if (moving) {
            lastMovementMs = maxOf(lastMovementMs, nowMs)
            referenceLat = lat
            referenceLon = lon
        }
    }

    fun stillForMs(nowMs: Long): Long {
        val fix = lastFixMs ?: return 0L
        if (nowMs - fix > staleFixMs) return 0L
        return (nowMs - maxOf(lastMovementMs, evidenceSinceMs)).coerceAtLeast(0L)
    }

    fun movedAfter(timeMs: Long): Boolean = lastMovementMs > timeMs
}
