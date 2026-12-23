package cr.pulso.app.analysis

import cr.pulso.app.data.SessionRepository
import cr.pulso.app.data.db.SessionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

data class TimedDistance(val timeMs: Long, val distanceMeters: Double)

data class BestMark(val distanceMeters: Int, val timeMs: Long, val sessionId: String, val startedAtMs: Long)

object BestEfforts {

    val DISTANCES = listOf(1_000, 5_000, 10_000)

    /** Fastest stretch of [meters] anywhere in the run, by clock time, so pauses count. */
    fun fastest(track: List<TimedDistance>, meters: Int): Long? {
        var best: Long? = null
        var start = 0
        for (end in track.indices) {
            val from = track[end].distanceMeters - meters
            if (from < track.first().distanceMeters) continue
            while (start + 1 <= end && track[start + 1].distanceMeters <= from) start++
            val a = track[start]
            val b = track[minOf(start + 1, track.lastIndex)]
            val span = b.distanceMeters - a.distanceMeters
            val fraction = if (span > 0.0) ((from - a.distanceMeters) / span).coerceIn(0.0, 1.0) else 0.0
            val startMs = a.timeMs + (b.timeMs - a.timeMs) * fraction
            val elapsed = Math.round(track[end].timeMs - startMs)
            if (elapsed > 0L && (best == null || elapsed < best)) best = elapsed
        }
        return best
    }
}

/**
 * Best marks over the whole history. Scanning every track is slow and finished runs never change,
 * so each run's result is kept in a disposable cache file.
 */
class BestEffortsStore(
    private val repository: SessionRepository,
    private val cacheFile: File,
) {
    @Serializable
    private data class Cached(val sessions: Map<String, Map<Int, Long>> = emptyMap())

    /** Treadmill runs are left out: their distance is not measured. */
    suspend fun bestMarks(sessions: List<SessionEntity>): Map<Int, BestMark> = withContext(Dispatchers.IO) {
        val candidates = sessions.filter {
            it.treadmillSpeedKmh == null && it.distanceMeters >= BestEfforts.DISTANCES.first()
        }
        val cached = read()
        val efforts = candidates.associate { session ->
            session.id to (cached[session.id] ?: compute(session.id))
        }
        if (efforts != cached) write(efforts)
        BestEfforts.DISTANCES.mapNotNull { distance ->
            candidates.mapNotNull { session ->
                efforts.getValue(session.id)[distance]?.let {
                    BestMark(distance, it, session.id, session.startedAtMs)
                }
            }.minByOrNull { it.timeMs }?.let { distance to it }
        }.toMap()
    }

    private suspend fun compute(sessionId: String): Map<Int, Long> {
        val track = repository.getTimedDistances(sessionId)
        return BestEfforts.DISTANCES
            .mapNotNull { meters -> BestEfforts.fastest(track, meters)?.let { meters to it } }
            .toMap()
    }

    private fun read(): Map<String, Map<Int, Long>> =
        runCatching { Json.decodeFromString<Cached>(cacheFile.readText()).sessions }.getOrDefault(emptyMap())

    private fun write(efforts: Map<String, Map<Int, Long>>) {
        runCatching { cacheFile.writeText(Json.encodeToString(Cached(efforts))) }
    }
}
