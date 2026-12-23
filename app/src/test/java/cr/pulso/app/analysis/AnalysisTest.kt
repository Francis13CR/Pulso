package cr.pulso.app.analysis

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.StepResult
import cr.pulso.app.core.model.TrackPointRecord
import cr.pulso.app.data.db.SessionEntity
import cr.pulso.app.session.Plans
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AnalysisTest {

    private fun point(
        second: Int,
        meters: Double,
        hr: Int? = 150,
        step: Int? = null,
        activeMs: Long = second * 1_000L,
    ) = TrackPointRecord(
        timeMs = second * 1_000L, latitude = 10.0, longitude = -84.0, elevationM = null, accuracyM = 5f,
        distanceMeters = meters, activeTimeMs = activeMs, heartRate = hr, stepIndex = step, cadence = null,
    )

    @Test
    fun chartsFollowPaceAndHeartRateAndLeaveGapsWithoutData() {
        val points = (0..1_200).map { s ->
            point(s, if (s <= 600) s * 3.0 else 1_800 + (s - 600) * 4.0, hr = if (s < 300) null else 150)
        }
        val charts = SessionAnalysis.charts(points, emptyList())!!
        assertTrue(charts.heartRate.first().value == null)
        assertEquals(150.0, charts.heartRate.last().value!!, 0.01)
        assertEquals(1_000 / 3.0, charts.pace.first { it.timeMs > 200_000 }.value!!, 1.0)
        assertEquals(250.0, charts.pace.first { it.timeMs > 900_000 }.value!!, 1.0)
        assertTrue(charts.cadence.all { it.value == null })
        assertTrue(charts.pace.size <= 121)
    }

    @Test
    fun standingStillHasNoPaceAndTooShortSessionsHaveNoCharts() {
        val still = (0..300).map { point(it, 100.0) }
        assertTrue(SessionAnalysis.charts(still, emptyList())!!.pace.all { it.value == null })
        assertNull(SessionAnalysis.charts((0..5).map { point(it, it * 3.0) }, emptyList()))
        assertNull(SessionAnalysis.charts(emptyList(), emptyList()))
    }

    private val steps = listOf(
        Plans.step(BlockType.WORK, value = 60),
        Plans.step(BlockType.REST, value = 90, blockIndex = 1),
    )

    /** 60 s of work up to 180 bpm, then 0.5 bpm less every second. */
    private fun intervalPoints(rest: Int = 90, pauseAt: Int? = null) = (0 until 60 + rest).map { s ->
        val paused = if (pauseAt != null && s >= pauseAt) 30 else 0
        point(
            second = s + paused, meters = s * 3.0,
            hr = if (s < 60) 121 + s else 180 - (s - 60) / 2,
            step = if (s < 60) 0 else 1, activeMs = s * 1_000L,
        )
    }

    @Test
    fun recoveryIsTheDropOneMinuteIntoTheRest() {
        val recovery = SessionAnalysis.recoveries(intervalPoints(), steps).single()
        assertEquals(180, recovery.startBpm)
        assertEquals(30.0, recovery.dropBpm.toDouble(), 1.0)
        assertEquals(listOf(0L..59_000L), SessionAnalysis.charts(intervalPoints(), steps)!!.workRanges)
    }

    @Test
    fun recoveryNeedsAFullMinuteWithoutPauses() {
        assertTrue(SessionAnalysis.recoveries(intervalPoints(rest = 40), steps).isEmpty())
        assertTrue(SessionAnalysis.recoveries(intervalPoints(pauseAt = 80), steps).isEmpty())
        assertTrue(SessionAnalysis.recoveries(emptyList(), steps).isEmpty())
        assertTrue(SessionAnalysis.recoveries(intervalPoints(), emptyList()).isEmpty())
    }

    @Test
    fun zoneTimesAddUpEveryHeartRate() {
        val zones = listOf(HrZone(1, 100, 129), HrZone(2, 130, 149), HrZone(3, 150, 180))
        val times = SessionAnalysis.zoneTimes(
            listOf(HrTime(120, 10), HrTime(130, 20), HrTime(149, 5), HrTime(160, 7)), zones,
        )
        assertEquals(listOf(10L, 25L, 7L), times.map { it.timeMs })
    }

    @Test
    fun bestEffortFindsTheFastestStretchAndCountsPauses() {
        // 1 km at 5:00, 1 km at 4:00, 1 km at 6:00.
        val track = buildList {
            for (s in 0..300) add(TimedDistance(s * 1_000L, s * 1_000 / 300.0))
            for (s in 1..240) add(TimedDistance((300 + s) * 1_000L, 1_000 + s * 1_000 / 240.0))
            for (s in 1..360) add(TimedDistance((540 + s) * 1_000L, 2_000 + s * 1_000 / 360.0))
        }
        assertEquals(240_000.0, BestEfforts.fastest(track, 1_000)!!.toDouble(), 5.0)
        assertNull(BestEfforts.fastest(track, 5_000))
        assertNull(BestEfforts.fastest(emptyList(), 1_000))
        val paused = track.map { if (it.timeMs > 420_000) it.copy(timeMs = it.timeMs + 60_000) else it }
        // Half of the first km plus the half before the pause.
        assertEquals(270_000.0, BestEfforts.fastest(paused, 1_000)!!.toDouble(), 5.0)
    }

    private fun session(id: String, date: LocalDate, meters: Double, zone: ZoneId) = SessionEntity(
        id = id, mode = "FREE", title = "t", status = "FINISHED",
        startedAtMs = date.atTime(23, 30).atZone(zone).toInstant().toEpochMilli(), endedAtMs = 1L,
        activeTimeMs = 1_000L, pausedMs = 0L, distanceMeters = meters, avgPaceSecPerKm = null, avgHr = null,
        maxHr = null, freeGoalsJson = null, goalsResultJson = null, splitsJson = null, checkpointJson = null,
        summaryJson = null, completedAllSteps = true, uploadStatus = "NOT_UPLOADED", stravaActivityId = null,
        uploadError = null, tcxPath = null, lastUpdatedAtMs = 0L,
    )

    @Test
    fun weeksGoFromMondayToSundayInLocalTime() {
        val zone = ZoneId.of("America/Costa_Rica")
        val sunday = LocalDate.of(2026, 12, 20)
        val now = LocalDate.of(2026, 12, 23).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val weeks = Progress.weekly(
            listOf(
                session("domingo", sunday, 5_000.0, zone),
                session("lunes", sunday.plusDays(1), 3_000.0, zone),
                session("vieja", sunday.minusDays(200), 9_000.0, zone),
            ),
            now, zone,
        )
        assertEquals(8, weeks.size)
        assertEquals(LocalDate.of(2026, 12, 21), weeks.last().monday)
        assertEquals(listOf("lunes"), weeks.last().sessionIds)
        assertEquals(listOf("domingo"), weeks[6].sessionIds)
        assertEquals(8_000.0, weeks.sumOf { it.distanceMeters }, 0.001)
    }

    private fun result(index: Int, meters: Double, kind: BlockType = BlockType.WORK, skipped: Boolean = false) =
        StepResult(
            stepIndex = index, kind = kind, label = "Serie", skipped = skipped, activeTimeMs = 180_000L,
            distanceMeters = meters, avgPaceSecPerKm = (180_000 / meters).toInt(), avgHr = 170, maxHr = 180,
            rangeStats = null, repResult = null,
        )

    private fun summary(steps: List<StepResult>) = SessionSummary(
        sessionId = "s", mode = SessionMode.INTERVAL, title = "t", startedAtMs = 0L, endedAtMs = 1L,
        activeTimeMs = 1L, pausedMs = 0L, distanceMeters = 0.0, avgPaceSecPerKm = null, avgHr = null, maxHr = null,
        freeGoals = null, steps = steps, splits = emptyList(), completedAllSteps = true, finishedByCompletion = true,
    )

    @Test
    fun comparesOnlyCompletedWorkIntervalsOfTheSameRoutine() {
        val vo2 = Plans.vo2()
        assertTrue(RoutineComparison.isSameRoutine(vo2, vo2.copy(sessionId = "otra", title = "Otro nombre")))
        assertFalse(RoutineComparison.isSameRoutine(vo2, Plans.interval(vo2.steps.dropLast(1))))
        assertFalse(RoutineComparison.isSameRoutine(Plans.free(), Plans.free()))
        val free: SessionPlan = Plans.free()
        assertFalse(RoutineComparison.isSameRoutine(vo2, free))

        val pairs = RoutineComparison.pairs(
            summary(listOf(result(0, 600.0), result(1, 100.0, BlockType.REST), result(2, 500.0), result(4, 1.0, skipped = true))),
            summary(listOf(result(0, 500.0), result(2, 500.0, skipped = true))),
        )
        assertEquals(listOf(0, 2), pairs.map { it.current.stepIndex })
        assertNotNull(pairs[0].previous)
        assertNull(pairs[1].previous)
        assertEquals(327, RoutineComparison.averagePace(pairs.map { it.current }))
    }
}
