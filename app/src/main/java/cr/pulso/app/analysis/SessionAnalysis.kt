package cr.pulso.app.analysis

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.StepSpec
import cr.pulso.app.core.model.TrackPointRecord
import cr.pulso.app.core.model.Zones
import cr.pulso.app.workout.StepLabels
import kotlin.math.abs

/** One plotted value; null leaves a gap instead of inventing data. */
data class ChartPoint(val timeMs: Long, val value: Double?)

data class SessionCharts(
    val totalMs: Long,
    val heartRate: List<ChartPoint>,
    /** Seconds per kilometre. */
    val pace: List<ChartPoint>,
    val cadence: List<ChartPoint>,
    /** Active-time ranges of the work intervals. */
    val workRanges: List<LongRange>,
)

/** Heart rate at the end of an interval and one minute into the following recovery. */
data class HeartRecovery(val afterLabel: String, val startBpm: Int, val afterBpm: Int) {
    val dropBpm: Int get() = startBpm - afterBpm
}

data class HrTime(val bpm: Int, val timeMs: Long)

data class ZoneTime(val zone: HrZone, val timeMs: Long)

object SessionAnalysis {

    private const val BUCKETS = 120
    private const val MIN_BUCKET_MS = 5_000L
    private const val MIN_PACE_WINDOW_MS = 20_000L

    // Slower than this is standing or shuffling: a pace there says nothing.
    private const val MIN_PACE_SPEED_MPS = 0.8

    private const val RECOVERY_MS = 60_000L
    private const val RECOVERY_WINDOW_MS = 5_000L
    private const val PEAK_WINDOW_MS = 10_000L
    private const val PAUSE_TOLERANCE_MS = 3_000L

    fun charts(points: List<TrackPointRecord>, steps: List<StepSpec>): SessionCharts? {
        val totalMs = points.lastOrNull()?.activeTimeMs ?: return null
        if (points.size < 2 || totalMs < MIN_BUCKET_MS * 2) return null
        val bucketMs = maxOf(MIN_BUCKET_MS, (totalMs + BUCKETS - 1) / BUCKETS)
        val count = ((totalMs + bucketMs - 1) / bucketMs).toInt()
        val buckets = points.groupBy { (it.activeTimeMs / bucketMs).toInt().coerceIn(0, count - 1) }
        val centers = List(count) { index -> minOf(totalMs, index * bucketMs + bucketMs / 2) }

        fun averaged(value: (TrackPointRecord) -> Int?): List<ChartPoint> = centers.mapIndexed { index, center ->
            val values = buckets[index].orEmpty().mapNotNull(value)
            ChartPoint(center, if (values.isEmpty()) null else values.average())
        }

        val halfWindow = maxOf(MIN_PACE_WINDOW_MS, bucketMs) / 2
        val distance = DistanceAtTime(points)
        val pace = centers.mapIndexed { index, center ->
            val from = maxOf(points.first().activeTimeMs, center - halfWindow)
            val to = minOf(totalMs, center + halfWindow)
            val meters = distance.at(to) - distance.at(from)
            val seconds = (to - from) / 1_000.0
            val moving = seconds > 0.0 && meters / seconds >= MIN_PACE_SPEED_MPS
            ChartPoint(center, if (moving && buckets[index] != null) seconds / meters * 1_000.0 else null)
        }
        return SessionCharts(
            totalMs = totalMs,
            heartRate = averaged { it.heartRate },
            pace = pace,
            cadence = averaged { it.cadence },
            workRanges = workRanges(points, steps),
        )
    }

    private fun workRanges(points: List<TrackPointRecord>, steps: List<StepSpec>): List<LongRange> =
        steps.indices.filter { steps[it].kind == BlockType.WORK }.mapNotNull { index ->
            val times = points.filter { it.stepIndex == index }.map { it.activeTimeMs }
            if (times.isEmpty()) null else times.first()..times.last()
        }

    /** Linear interpolation of distance over active time; queries may come in any order. */
    private class DistanceAtTime(private val points: List<TrackPointRecord>) {
        fun at(timeMs: Long): Double {
            val found = points.binarySearchBy(timeMs) { it.activeTimeMs }
            if (found >= 0) return points[found].distanceMeters
            val after = -found - 1
            if (after == 0) return points.first().distanceMeters
            if (after == points.size) return points.last().distanceMeters
            val a = points[after - 1]
            val b = points[after]
            val fraction = (timeMs - a.activeTimeMs).toDouble() / (b.activeTimeMs - a.activeTimeMs)
            return a.distanceMeters + (b.distanceMeters - a.distanceMeters) * fraction
        }
    }

    /**
     * For every recovery right after a work interval: the highest heart rate around the change and
     * the one a minute later. Recoveries shorter than a minute, or paused meanwhile, are left out.
     */
    fun recoveries(points: List<TrackPointRecord>, steps: List<StepSpec>): List<HeartRecovery> =
        (1..steps.lastIndex).mapNotNull { index ->
            val easy = steps[index].kind == BlockType.REST || steps[index].kind == BlockType.COOLDOWN
            if (!easy || steps[index - 1].kind != BlockType.WORK) return@mapNotNull null
            val rest = points.filter { it.stepIndex == index }
            val first = rest.firstOrNull() ?: return@mapNotNull null
            val peak = points
                .filter { abs(it.timeMs - first.timeMs) <= PEAK_WINDOW_MS }
                .mapNotNull { it.heartRate }
                .maxOrNull() ?: return@mapNotNull null
            val minuteLater = rest.filter {
                abs(it.timeMs - first.timeMs - RECOVERY_MS) <= RECOVERY_WINDOW_MS && it.heartRate != null
            }
            val last = minuteLater.lastOrNull() ?: return@mapNotNull null
            val pausedMs = (last.timeMs - first.timeMs) - (last.activeTimeMs - first.activeTimeMs)
            if (pausedMs > PAUSE_TOLERANCE_MS) return@mapNotNull null
            HeartRecovery(
                afterLabel = StepLabels.label(steps[index - 1]),
                startBpm = peak,
                afterBpm = Math.round(minuteLater.mapNotNull { it.heartRate }.average()).toInt(),
            )
        }

    fun zoneTimes(histogram: List<HrTime>, zones: List<HrZone>): List<ZoneTime> {
        val byZone = histogram.groupBy { Zones.zoneFor(zones, it.bpm) }
        return zones.sortedBy { it.index }.map { zone ->
            ZoneTime(zone, byZone[zone.index].orEmpty().sumOf { it.timeMs })
        }
    }
}
