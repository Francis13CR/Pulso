package cr.pulso.app.location

class TrackProcessor(
    private val windowMs: Long = 15_000,
    private val minPaceSpanMs: Long = 8_000,
    private val minPaceDistanceM: Double = 20.0,
    private val maxAccuracyM: Double = 30.0,
    private val maxSpeedMps: Double = 12.0,
    private val gapReanchorMs: Long = 20_000,
    private val staleFixMs: Long = 5_000
) {

    data class Outcome(
        val accepted: Boolean,
        val distanceDeltaMeters: Double,
        val totalDistanceMeters: Double,
        val smoothedPaceSecPerKm: Int?
    )

    private data class Anchor(val timeMs: Long, val distanceMeters: Double)

    private val windowAnchors = ArrayDeque<Anchor>()

    var totalDistanceMeters: Double = 0.0
        private set

    var hasFix: Boolean = false
        private set

    private var lastLat: Double = 0.0
    private var lastLon: Double = 0.0
    private var lastAcceptedFixMs: Long = 0L

    fun addFix(nowMs: Long, lat: Double, lon: Double, accuracyM: Float): Outcome {
        if (!accuracyM.isFinite() || accuracyM > maxAccuracyM || !lat.isFinite() || !lon.isFinite()) {
            return Outcome(false, 0.0, totalDistanceMeters, smoothedPace(nowMs))
        }

        if (!hasFix) {
            anchor(nowMs, lat, lon)
            return Outcome(true, 0.0, totalDistanceMeters, smoothedPace(nowMs))
        }

        val dtMs = nowMs - lastAcceptedFixMs
        if (dtMs > gapReanchorMs) {
            anchor(nowMs, lat, lon)
            return Outcome(true, 0.0, totalDistanceMeters, smoothedPace(nowMs))
        }
        if (dtMs <= 0L) {
            return Outcome(false, 0.0, totalDistanceMeters, smoothedPace(nowMs))
        }

        val delta = Geo.haversineMeters(lastLat, lastLon, lat, lon)
        val speedMps = delta / (dtMs / 1000.0)
        if (speedMps > maxSpeedMps) {
            return Outcome(false, 0.0, totalDistanceMeters, smoothedPace(nowMs))
        }

        totalDistanceMeters += delta
        lastLat = lat
        lastLon = lon
        lastAcceptedFixMs = nowMs
        windowAnchors.addLast(Anchor(nowMs, totalDistanceMeters))
        pruneWindow(nowMs)
        return Outcome(true, delta, totalDistanceMeters, smoothedPace(nowMs))
    }

    fun smoothedPace(nowMs: Long): Int? {
        if (!hasFix) return null
        if (nowMs - lastAcceptedFixMs > staleFixMs) return null

        pruneWindow(nowMs)
        val base = windowAnchors.firstOrNull() ?: return null
        val elapsedMs = lastAcceptedFixMs - base.timeMs
        val distanceMeters = totalDistanceMeters - base.distanceMeters
        if (elapsedMs < minPaceSpanMs || distanceMeters < minPaceDistanceM) return null

        return Math.round(elapsedMs.toDouble() / distanceMeters).toInt()
    }

    fun resetAnchor() {
        hasFix = false
        windowAnchors.clear()
    }

    fun reset() {
        totalDistanceMeters = 0.0
        resetAnchor()
    }

    private fun anchor(nowMs: Long, lat: Double, lon: Double) {
        hasFix = true
        lastLat = lat
        lastLon = lon
        lastAcceptedFixMs = nowMs
        windowAnchors.clear()
        windowAnchors.addLast(Anchor(nowMs, totalDistanceMeters))
    }

    private fun pruneWindow(nowMs: Long) {
        val cutoffMs = nowMs - windowMs
        while (windowAnchors.size > 1 && windowAnchors.elementAt(1).timeMs <= cutoffMs) {
            windowAnchors.removeFirst()
        }
    }
}
