package cr.pulso.app.location

class TrackProcessor(
    private val windowMs: Long = 15_000,
    private val minPaceSpanMs: Long = 8_000,
    private val minPaceDistanceM: Double = 20.0,
    private val maxAccuracyM: Double = 30.0,
    private val maxSpeedMps: Double = 12.0,
    private val gapReanchorMs: Long = 20_000,
    private val staleFixMs: Long = 5_000,
    private val maxSpeedAccuracyMps: Float = 1.5f,
    private val minSpeedSamples: Int = 5,
) {

    data class Outcome(
        val accepted: Boolean,
        val distanceDeltaMeters: Double,
        val totalDistanceMeters: Double,
        val smoothedPaceSecPerKm: Int?
    )

    private data class Anchor(val timeMs: Long, val distanceMeters: Double)

    private data class SpeedSample(val timeMs: Long, val speedMps: Double)

    private val windowAnchors = ArrayDeque<Anchor>()
    private val speedSamples = ArrayDeque<SpeedSample>()

    var totalDistanceMeters: Double = 0.0
        private set

    var hasFix: Boolean = false
        private set

    private var lastLat: Double = 0.0
    private var lastLon: Double = 0.0
    private var lastAcceptedFixMs: Long = 0L

    /**
     * [speedMps] is the speed reported by the GNSS receiver itself (Doppler), when available.
     * It is only used for the displayed pace; distance always comes from accepted positions.
     */
    fun addFix(
        nowMs: Long,
        lat: Double,
        lon: Double,
        accuracyM: Float,
        speedMps: Float? = null,
        speedAccuracyMps: Float? = null,
    ): Outcome {
        if (!accuracyM.isFinite() || accuracyM > maxAccuracyM || !lat.isFinite() || !lon.isFinite()) {
            return Outcome(false, 0.0, totalDistanceMeters, smoothedPace(nowMs))
        }

        if (!hasFix) {
            anchor(nowMs, lat, lon)
            addSpeedSample(nowMs, speedMps, speedAccuracyMps)
            return Outcome(true, 0.0, totalDistanceMeters, smoothedPace(nowMs))
        }

        val dtMs = nowMs - lastAcceptedFixMs
        if (dtMs > gapReanchorMs) {
            anchor(nowMs, lat, lon)
            addSpeedSample(nowMs, speedMps, speedAccuracyMps)
            return Outcome(true, 0.0, totalDistanceMeters, smoothedPace(nowMs))
        }
        if (dtMs <= 0L) {
            return Outcome(false, 0.0, totalDistanceMeters, smoothedPace(nowMs))
        }

        val delta = Geo.haversineMeters(lastLat, lastLon, lat, lon)
        val positionSpeedMps = delta / (dtMs / 1000.0)
        if (positionSpeedMps > maxSpeedMps) {
            return Outcome(false, 0.0, totalDistanceMeters, smoothedPace(nowMs))
        }

        totalDistanceMeters += delta
        lastLat = lat
        lastLon = lon
        lastAcceptedFixMs = nowMs
        windowAnchors.addLast(Anchor(nowMs, totalDistanceMeters))
        addSpeedSample(nowMs, speedMps, speedAccuracyMps)
        pruneWindow(nowMs)
        return Outcome(true, delta, totalDistanceMeters, smoothedPace(nowMs))
    }

    fun smoothedPace(nowMs: Long): Int? {
        if (!hasFix) return null
        if (nowMs - lastAcceptedFixMs > staleFixMs) return null

        pruneWindow(nowMs)
        val base = windowAnchors.firstOrNull() ?: return null
        if (hasEnoughSpeedSamples()) return paceFromSpeed()

        val elapsedMs = lastAcceptedFixMs - base.timeMs
        val distanceMeters = totalDistanceMeters - base.distanceMeters
        if (elapsedMs < minPaceSpanMs || distanceMeters < minPaceDistanceM) return null

        return Math.round(elapsedMs.toDouble() / distanceMeters).toInt()
    }

    /**
     * Positions can slide several metres within a few seconds when reception changes (e.g. taking
     * the phone out to unlock it), which position-only pace reads as a sudden sprint. The receiver
     * speed does not suffer from that, so it is preferred whenever it covers most of the window.
     */
    private fun hasEnoughSpeedSamples(): Boolean {
        if (speedSamples.size < minSpeedSamples) return false
        if (speedSamples.last().timeMs - speedSamples.first().timeMs < minPaceSpanMs) return false
        return speedSamples.size * 2 > windowAnchors.size
    }

    private fun paceFromSpeed(): Int? {
        val sorted = speedSamples.map { it.speedMps }.sorted()
        // Trimmed mean: a single odd reading must not move the displayed pace.
        val trim = sorted.size / 5
        val speed = sorted.subList(trim, sorted.size - trim).average()
        // Same "barely moving" cut-off as the position-based pace.
        val minSpeed = minPaceDistanceM / (windowMs / 1000.0)
        if (speed < minSpeed) return null
        return Math.round(1000.0 / speed).toInt()
    }

    private fun addSpeedSample(nowMs: Long, speedMps: Float?, speedAccuracyMps: Float?) {
        if (speedMps == null || !speedMps.isFinite() || speedMps < 0f || speedMps > maxSpeedMps) return
        if (speedAccuracyMps != null && speedAccuracyMps > maxSpeedAccuracyMps) return
        speedSamples.addLast(SpeedSample(nowMs, speedMps.toDouble()))
    }

    fun resetAnchor() {
        hasFix = false
        windowAnchors.clear()
        speedSamples.clear()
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
        speedSamples.clear()
        windowAnchors.addLast(Anchor(nowMs, totalDistanceMeters))
    }

    private fun pruneWindow(nowMs: Long) {
        val cutoffMs = nowMs - windowMs
        while (windowAnchors.size > 1 && windowAnchors.elementAt(1).timeMs <= cutoffMs) {
            windowAnchors.removeFirst()
        }
        while (speedSamples.isNotEmpty() && speedSamples.first().timeMs < cutoffMs) {
            speedSamples.removeFirst()
        }
    }
}
