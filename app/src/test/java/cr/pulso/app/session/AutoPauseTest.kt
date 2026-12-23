package cr.pulso.app.session

import cr.pulso.app.core.model.AlertConfig
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoPauseTest {

    private val config = AlertConfig(autoPauseEnabled = true)
    private var meters = 0.0

    private fun SessionEngine.second(s: Int, speed: Double, accuracy: Float = 5f, withSpeed: Boolean = true) {
        meters += speed
        onLocation(
            s * 1_000L, Gps.latAt(meters), Gps.START_LON, null, accuracy,
            speedMps = if (withSpeed) speed.toFloat() else null,
            speedAccuracyMps = if (withSpeed) 0.3f else null,
        )
        onTick(s * 1_000L)
    }

    private fun started(plan: SessionPlan = Plans.free(), config: AlertConfig = this.config): Pair<SessionHarness, SessionEngine> {
        val harness = SessionHarness(plan, config)
        return harness to harness.newEngine().also { it.start(0L) }
    }

    private fun SessionHarness.pauseCues() = voices.count { it.kind == CueKind.AUTO_PAUSE }

    @Test
    fun pausesAfterTwentySecondsStillAndResumesWhenRunningAgain() {
        val (harness, engine) = started()
        for (s in 1..60) engine.second(s, 3.0)
        for (s in 61..79) engine.second(s, 0.0)
        assertEquals(SessionStatus.RUNNING, engine.snapshot.status)
        for (s in 80..82) engine.second(s, 0.0)
        assertEquals(SessionStatus.PAUSED, engine.snapshot.status)
        assertTrue(engine.snapshot.autoPaused)
        assertEquals(1, harness.pauseCues())

        val frozen = engine.snapshot.activeTimeMs
        for (s in 83..200) engine.second(s, 0.0)
        assertEquals(frozen, engine.snapshot.activeTimeMs)

        val distanceBefore = engine.snapshot.distanceMeters
        for (s in 201..230) engine.second(s, 3.0)
        assertEquals(SessionStatus.RUNNING, engine.snapshot.status)
        assertFalse(engine.snapshot.autoPaused)
        assertEquals(2, harness.pauseCues())
        assertEquals(distanceBefore + 90.0, engine.snapshot.distanceMeters, 12.0)
        assertTrue(engine.snapshot.activeTimeMs in frozen + 25_000L..frozen + 30_000L)
    }

    @Test
    fun aSingleSpeedSpikeNeitherAvoidsThePauseNorResumes() {
        val (_, engine) = started()
        for (s in 1..30) engine.second(s, 3.0)
        for (s in 31..60) {
            engine.onLocation(
                s * 1_000L, Gps.latAt(meters), Gps.START_LON, null, 5f,
                speedMps = if (s % 10 == 0) 1.5f else 0f, speedAccuracyMps = 0.3f,
            )
            engine.onTick(s * 1_000L)
        }
        assertTrue(engine.snapshot.autoPaused)
    }

    @Test
    fun walkingIsNotStandingStill() {
        val (_, engine) = started()
        for (s in 1..120) engine.second(s, 1.2)
        assertEquals(SessionStatus.RUNNING, engine.snapshot.status)
    }

    @Test
    fun displacementDecidesWhenTheGpsReportsNoSpeed() {
        val (_, engine) = started()
        for (s in 1..60) engine.second(s, 3.0, withSpeed = false)
        assertEquals(SessionStatus.RUNNING, engine.snapshot.status)
        for (s in 61..95) engine.second(s, 0.0, withSpeed = false)
        assertTrue(engine.snapshot.autoPaused)
    }

    @Test
    fun losingTheGpsNeverPauses() {
        val (_, engine) = started()
        for (s in 1..30) engine.second(s, 3.0)
        for (s in 31..200) engine.onTick(s * 1_000L)
        assertEquals(SessionStatus.RUNNING, engine.snapshot.status)
        for (s in 201..260) engine.second(s, 0.0, accuracy = 80f)
        assertEquals(SessionStatus.RUNNING, engine.snapshot.status)
    }

    @Test
    fun runningStepsKeepItGoingUnderABadGpsPosition() {
        val (_, engine) = started()
        for (s in 1..90) {
            repeat(3) { engine.onStep(s * 1_000L + it * 300L) }
            engine.second(s, if (s < 20) 3.0 else 0.0)
        }
        assertEquals(SessionStatus.RUNNING, engine.snapshot.status)
    }

    @Test
    fun restsNeverPauseAndTheNextIntervalStartsCounting() {
        val plan = Plans.interval(
            listOf(
                Plans.step(BlockType.WORK, value = 30),
                Plans.step(BlockType.REST, value = 60, blockIndex = 1),
                Plans.step(BlockType.WORK, value = 60, blockIndex = 2),
            ),
        )
        val (_, engine) = started(plan)
        for (s in 1..30) engine.second(s, 3.0)
        for (s in 31..105) engine.second(s, 0.0)
        assertEquals(SessionStatus.RUNNING, engine.snapshot.status)
        for (s in 106..115) engine.second(s, 0.0)
        assertTrue(engine.snapshot.autoPaused)
    }

    @Test
    fun manualPauseIsNotResumedByMoving() {
        val (_, engine) = started()
        for (s in 1..30) engine.second(s, 3.0)
        engine.pause(30_000L)
        for (s in 31..60) engine.second(s, 3.0)
        assertEquals(SessionStatus.PAUSED, engine.snapshot.status)
        assertFalse(engine.snapshot.autoPaused)
    }

    @Test
    fun resumingByHandWhileStillGivesAnotherTwentySeconds() {
        val (_, engine) = started()
        for (s in 1..55) engine.second(s, 0.0)
        assertTrue(engine.snapshot.autoPaused)
        engine.resume(55_000L)
        for (s in 56..74) engine.second(s, 0.0)
        assertEquals(SessionStatus.RUNNING, engine.snapshot.status)
        for (s in 75..80) engine.second(s, 0.0)
        assertTrue(engine.snapshot.autoPaused)
    }

    @Test
    fun offByDefaultInTheEngineAndOnTreadmill() {
        val (_, off) = started(config = AlertConfig())
        for (s in 1..60) off.second(s, 0.0)
        assertEquals(SessionStatus.RUNNING, off.snapshot.status)
        val (_, treadmill) = started(Plans.free().copy(treadmillSpeedKmh = 10.0))
        for (s in 1..60) treadmill.onTick(s * 1_000L)
        assertEquals(SessionStatus.RUNNING, treadmill.snapshot.status)
    }

    @Test
    fun aRestoredAutomaticPauseStillResumesByItself() {
        val (harness, engine) = started()
        for (s in 1..30) engine.second(s, 0.0)
        val restored = harness.newEngine(engine.checkpoint(31_000L))
        assertTrue(restored.snapshot.autoPaused)
        for (s in 60..75) restored.second(s, 3.0)
        assertEquals(SessionStatus.RUNNING, restored.snapshot.status)
    }

    @Test
    fun beepsInTheLastThreeSecondsOfEveryTimedStep() {
        val plan = Plans.interval(
            listOf(Plans.step(value = 10), Plans.step(BlockType.REST, value = 5, blockIndex = 1)),
        )
        val (harness, engine) = started(plan, AlertConfig(stepCountdownEnabled = true))
        for (tick in 1..40) engine.onTick(tick * 250L)
        val step = listOf(BeepKind.SHORT, BeepKind.SHORT, BeepKind.SHORT, BeepKind.LONG)
        assertEquals(step, harness.beeps)
        for (tick in 41..60) engine.onTick(tick * 250L)
        assertEquals(step + step, harness.beeps)
    }

    @Test
    fun beepsBeforeADistanceStepEndsUsingTheCurrentPace() {
        val plan = Plans.interval(listOf(Plans.step(measure = Measure.DISTANCE, value = 200)))
        val (harness, engine) = started(plan, AlertConfig(stepCountdownEnabled = true))
        var firstBeepAt: Double? = null
        for (s in 1..80) {
            engine.second(s, 3.0)
            if (firstBeepAt == null && harness.beeps.isNotEmpty()) firstBeepAt = engine.snapshot.distanceMeters
        }
        assertEquals(1, harness.beeps.count { it == BeepKind.LONG })
        assertTrue("$firstBeepAt", firstBeepAt!! in 188.0..199.0)
        assertTrue(harness.beeps.count { it == BeepKind.SHORT } in 2..3)
    }

    @Test
    fun noBeepsWhenDisabled() {
        val (harness, engine) = started(Plans.interval(listOf(Plans.step(value = 5))), AlertConfig())
        for (tick in 1..30) engine.onTick(tick * 250L)
        assertTrue(harness.beeps.isEmpty())
    }
}
