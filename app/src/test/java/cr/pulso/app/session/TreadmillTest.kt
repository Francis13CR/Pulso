package cr.pulso.app.session

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.FreeRunGoals
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.Treadmill
import cr.pulso.app.voice.VoiceTexts
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TreadmillTest {

    private fun SessionEngine.tick(seconds: IntRange) = seconds.forEach { onTick(it * 1_000L) }

    private fun freePlan(speed: Double, goals: FreeRunGoals? = null) =
        Plans.free(goals).copy(treadmillSpeedKmh = speed)

    @Test
    fun distanceComesFromTheBeltSpeedAndPointsHaveNoPosition() {
        val h = SessionHarness(freePlan(12.0))
        val e = h.newEngine()
        e.start(0)
        for (s in 1..300) {
            e.onHr(s * 1_000L, 150)
            e.onTick(s * 1_000L)
            e.onTick(s * 1_000L + 250)
        }
        e.finish(300_250)

        val summary = h.summaries.single()
        assertEquals(1_000.8, summary.distanceMeters, 0.5)
        assertEquals(300, summary.avgPaceSecPerKm)
        assertTrue(summary.treadmill)
        assertEquals(1, summary.splits.size)
        assertEquals(300, h.states.last { it.currentPaceSecPerKm != null }.currentPaceSecPerKm)
        // One point per second, whatever the tick rate is.
        assertTrue("puntos: ${h.trackPoints.size}", h.trackPoints.size in 300..302)
        assertTrue(h.trackPoints.all { it.latitude == null && it.longitude == null })
        assertEquals(150, h.trackPoints.last().heartRate)
    }

    @Test
    fun outdoorRunsAreUnaffected() {
        val h = SessionHarness(Plans.free())
        val e = h.newEngine()
        e.start(0)
        e.tick(1..60)
        e.adjustTreadmillSpeed(60_000, 1.0)
        e.finish(60_000)
        assertEquals(0.0, h.summaries.single().distanceMeters, 0.0)
        assertTrue(h.trackPoints.isEmpty())
        assertNull(e.snapshot.treadmillSpeedKmh)
    }

    @Test
    fun changingTheSpeedOnlyAffectsWhatFollowsAndIsClamped() {
        val h = SessionHarness(freePlan(10.0))
        val e = h.newEngine()
        e.start(0)
        e.tick(1..360)
        e.adjustTreadmillSpeed(360_000, 5.0)
        e.tick(361..600)
        assertEquals(2_000.0, e.snapshot.distanceMeters, 0.01)
        assertEquals(15.0, e.snapshot.treadmillSpeedKmh!!, 0.0)
        e.adjustTreadmillSpeed(600_000, 100.0)
        assertEquals(Treadmill.MAX_SPEED_KMH, e.snapshot.treadmillSpeedKmh!!, 0.0)
        e.adjustTreadmillSpeed(600_000, -100.0)
        assertEquals(Treadmill.MIN_SPEED_KMH, e.snapshot.treadmillSpeedKmh!!, 0.0)
    }

    @Test
    fun noDistanceIsAddedWhilePaused() {
        val h = SessionHarness(freePlan(10.0))
        val e = h.newEngine()
        e.start(0)
        e.tick(1..36)
        e.pause(36_000)
        e.adjustTreadmillSpeed(40_000, 1.0)
        e.resume(100_000)
        assertEquals(100.0, e.snapshot.distanceMeters, 0.01)
        assertEquals(11.0, e.snapshot.treadmillSpeedKmh!!, 0.0)
    }

    @Test
    fun eachIntervalUsesItsTargetOrTheSpeedLastUsedInThatBlock() {
        val steps = listOf(
            Plans.step(kind = BlockType.WARMUP, value = 10, blockIndex = 0),
            Plans.step(value = 10, blockIndex = 1, target = GoalTarget.Pace(290, 310)),
            Plans.step(kind = BlockType.REST, value = 10, blockIndex = 1),
            Plans.step(value = 10, blockIndex = 1, target = GoalTarget.Pace(290, 310)),
            Plans.step(kind = BlockType.REST, value = 10, blockIndex = 1),
        )
        val h = SessionHarness(Plans.interval(steps).copy(treadmillSpeedKmh = 8.0))
        val e = h.newEngine()
        e.start(0)
        assertEquals(8.0, e.snapshot.treadmillSpeedKmh!!, 0.0)
        e.tick(1..10)
        assertEquals(12.0, e.snapshot.treadmillSpeedKmh!!, 0.0)
        assertTrue(h.voices.last().text.endsWith(VoiceTexts.treadmillSpeed(12.0)))
        e.adjustTreadmillSpeed(11_000, 0.5)
        e.tick(12..20)
        e.adjustTreadmillSpeed(20_000, -6.5)
        assertEquals(6.0, e.snapshot.treadmillSpeedKmh!!, 0.0)
        e.tick(21..30)
        assertEquals(12.5, e.snapshot.treadmillSpeedKmh!!, 0.0)
        e.tick(31..40)
        assertEquals(6.0, e.snapshot.treadmillSpeedKmh!!, 0.0)
    }

    @Test
    fun speedSurvivesARestore() {
        val h = SessionHarness(freePlan(10.0))
        val e = h.newEngine()
        e.start(0)
        e.tick(1..36)
        e.adjustTreadmillSpeed(36_000, 2.0)
        val saved = Json.decodeFromString<EngineCheckpoint>(Json.encodeToString(e.checkpoint(36_000)))
        val restored = h.newEngine(saved)
        restored.onTick(500_000)
        restored.onTick(503_000)
        assertEquals(110.0, restored.snapshot.distanceMeters, 0.01)
        assertEquals(12.0, restored.snapshot.treadmillSpeedKmh!!, 0.0)
    }

    @Test
    fun calibrationScalesDistanceAndRecomputesEverythingDerived() {
        val h = SessionHarness(freePlan(12.0, FreeRunGoals(distanceMeters = 2_100)))
        val e = h.newEngine()
        e.start(0)
        e.tick(1..600)
        e.finish(600_000)
        val summary = h.summaries.single()
        assertEquals(2, summary.splits.size)

        val result = TreadmillCalibration.apply(summary, h.trackPoints, 2_500.0)!!
        assertEquals(1.25, result.factor, 0.0001)
        assertEquals(2_500.0, result.summary.distanceMeters, 0.0)
        assertEquals(240, result.summary.avgPaceSecPerKm)
        assertEquals(600_000L, result.summary.activeTimeMs)
        assertEquals(listOf(240, 240), result.summary.splits.map { it.splitPaceSecPerKm })
        assertTrue(result.summary.freeGoals!!.distanceGoalReached)
        assertEquals(2_500.0, result.points.last().distanceMeters, 5.0)

        val exact = TreadmillCalibration.apply(summary, h.trackPoints, 3_000.0)!!
        assertEquals(3, exact.summary.splits.size)
        val shorter = TreadmillCalibration.apply(summary, h.trackPoints, 900.0)!!
        assertTrue(shorter.summary.splits.isEmpty())
    }

    @Test
    fun calibrationScalesIntervalsAndRejectsUnusableDistances() {
        val plan = Plans.interval(listOf(Plans.step(value = 60), Plans.step(value = 60)))
        val h = SessionHarness(plan.copy(treadmillSpeedKmh = 10.0))
        val e = h.newEngine()
        e.start(0)
        e.tick(1..120)
        e.finish(120_000)
        val summary = h.summaries.single()

        val result = TreadmillCalibration.apply(summary, h.trackPoints, summary.distanceMeters * 1.2)
        assertNotNull(result)
        assertEquals(200.0, result!!.summary.steps[0].distanceMeters, 0.1)
        assertEquals(300, result.summary.steps[0].avgPaceSecPerKm)
        assertEquals(300, result.summary.steps[0].repResult!!.avgPaceSecPerKm)
        assertNull(TreadmillCalibration.apply(summary, h.trackPoints, 0.0))
        assertNull(TreadmillCalibration.apply(summary, h.trackPoints, Double.NaN))
    }

    @Test
    fun parsesSpeedsWithCommaOrPoint() {
        assertEquals(9.5, Treadmill.parse("9,5")!!, 0.0)
        assertEquals(9.5, Treadmill.parse(" 9.5 ")!!, 0.0)
        assertNull(Treadmill.parse("0,5"))
        assertNull(Treadmill.parse("30"))
        assertNull(Treadmill.parse(""))
        assertEquals("10,0", Treadmill.format(10.0))
        assertEquals("Cinta a 12 coma 5 kilómetros por hora.", VoiceTexts.treadmillSpeed(12.5))
        assertEquals("Cinta a 12 kilómetros por hora.", VoiceTexts.treadmillSpeed(12.0))
    }
}
