package cr.pulso.app.analysis

import cr.pulso.app.data.db.SessionEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class WeekTotals(
    val monday: LocalDate,
    val sessionIds: List<String>,
    val distanceMeters: Double,
    val activeTimeMs: Long,
)

object Progress {
    const val WEEKS = 8

    /** The last [weeks] weeks (Monday to Sunday), oldest first and including empty ones. */
    fun weekly(
        sessions: List<SessionEntity>,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        weeks: Int = WEEKS,
    ): List<WeekTotals> {
        val current = mondayOf(nowMs, zone)
        val byWeek = sessions.filter { it.startedAtMs > 0L }.groupBy { mondayOf(it.startedAtMs, zone) }
        return (weeks - 1 downTo 0).map { back ->
            val monday = current.minusWeeks(back.toLong())
            val runs = byWeek[monday].orEmpty()
            WeekTotals(
                monday = monday,
                sessionIds = runs.map { it.id },
                distanceMeters = runs.sumOf { it.distanceMeters },
                activeTimeMs = runs.sumOf { it.activeTimeMs },
            )
        }
    }

    private fun mondayOf(timeMs: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(timeMs).atZone(zone).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
}
