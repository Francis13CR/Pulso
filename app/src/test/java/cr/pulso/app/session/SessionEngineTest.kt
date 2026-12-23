package cr.pulso.app.session

import cr.pulso.app.core.model.AlertConfig
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.FreeRunGoals
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.HrCheckStatus
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.RangeStats
import cr.pulso.app.core.model.RepResult
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionSnapshot
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.StepResult
import cr.pulso.app.core.model.TrackPointRecord
import cr.pulso.app.core.model.extraSegment
import cr.pulso.app.voice.VoiceTexts
import cr.pulso.app.workout.StepLabels
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionEngineTest {

    // ---------- HR range alerts ----------

    @Test
    fun hrHighRequiresThreeSecondsAndAlertsWithHighCueAndVibration() {
        val h = SessionHarness(Plans.freeHr(140, 152))
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        e.onTick(1_000)
        e.onTick(2_000)
        assertTrue(h.voices.isEmpty())
        e.onTick(3_000)

        val cue = h.voices.single()
        assertEquals(VoiceTexts.hrHigh(155, 152), cue.text)
        assertEquals(CuePriority.NORMAL, cue.priority)
        assertEquals(CueKind.RANGE, cue.kind)
        assertEquals(listOf(VibrateKind.HIGH), h.vibrations)
        assertEquals(155, e.snapshot.hrBpm)
    }

    @Test
    fun hrHighRepeatsAtConfiguredIntervalAndNeverWhenZero() {
        fun alertTimes(repeatMs: Long, maxSeconds: Int): List<Long> {
            val h = SessionHarness(Plans.freeHr(), AlertConfig(repeatIntervalMs = repeatMs))
            val e = h.newEngine()
            e.start(0)
            e.onHr(0, 155)
            val times = mutableListOf<Long>()
            for (s in 1..maxSeconds) {
                val before = h.voices.size
                e.onHr(s * 1_000L, 155)
                if (h.voices.size > before) times += s * 1_000L
            }
            return times
        }

        assertEquals(listOf(3_000L, 63_000L, 123_000L), alertTimes(60_000, 130))
        assertEquals(listOf(3_000L, 33_000L, 63_000L, 93_000L), alertTimes(30_000, 100))
        assertEquals(listOf(3_000L), alertTimes(0, 300))
        // Even with a tiny repeat interval the 20 s minimum gap per target wins.
        assertEquals(listOf(3_000L, 23_000L), alertTimes(10_000, 30))
    }

    @Test
    fun hrRepeatCueTextAndVibration() {
        val h = SessionHarness(Plans.freeHr())
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        var repeatCue: VoiceCue? = null
        for (s in 1..63) {
            val before = h.voices.size
            e.onHr(s * 1_000L, 155)
            if (h.voices.size > before && s == 63) repeatCue = h.voices.last()
        }

        assertEquals(VoiceTexts.hrRepeatHigh(155), repeatCue!!.text)
        assertEquals(CueKind.RANGE_REPEAT, repeatCue.kind)
        assertEquals(CuePriority.NORMAL, repeatCue.priority)
        assertEquals(listOf(VibrateKind.HIGH, VibrateKind.HIGH), h.vibrations)
    }

    @Test
    fun hrLowMirrorsHighWithLowVibrationAndRepeat() {
        val h = SessionHarness(Plans.freeHr())
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 137)
        for (s in 1..2) e.onHr(s * 1_000L, 137)
        assertTrue(h.voices.isEmpty())
        e.onHr(3_000, 137)
        assertEquals(VoiceTexts.hrLow(137, 140), h.voices[0].text)
        assertEquals(CueKind.RANGE, h.voices[0].kind)
        assertEquals(listOf(VibrateKind.LOW), h.vibrations)

        for (s in 4..63) e.onHr(s * 1_000L, 137)
        assertEquals(2, h.voices.size)
        assertEquals(VoiceTexts.hrRepeatLow(137), h.voices[1].text)
        assertEquals(CueKind.RANGE_REPEAT, h.voices[1].kind)
        assertEquals(listOf(VibrateKind.LOW, VibrateKind.LOW), h.vibrations)
    }

    @Test
    fun hrHysteresisRequiresRearmThresholdBeforeFreshConfirmation() {
        val h = SessionHarness(Plans.freeHr(), AlertConfig(repeatIntervalMs = 0))
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        for (s in 1..3) e.onHr(s * 1_000L, 155)
        assertEquals(1, h.voices.size)

        // 152 is in range but above max-3=149, so the high latch must stay armed.
        for (s in 4..10) e.onHr(s * 1_000L, 152)
        for (s in 11..15) e.onHr(s * 1_000L, 155)
        assertEquals(1, h.voices.size)

        // 148 <= 149 clears the latch; a fresh crossing requires a new 3 s confirmation.
        e.onHr(16_000, 148)
        for (s in 17..20) e.onHr(s * 1_000L, 145)
        for (s in 21..23) e.onHr(s * 1_000L, 155)
        assertEquals(1, h.voices.size)
        e.onHr(24_000, 155)
        assertEquals(2, h.voices.size)
        assertEquals(CueKind.RANGE, h.voices[1].kind)
    }

    @Test
    fun hrLowHysteresisRequiresLowPlusThreeToRearm() {
        val h = SessionHarness(Plans.freeHr(), AlertConfig(repeatIntervalMs = 0))
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 137)
        for (s in 1..3) e.onHr(s * 1_000L, 137)
        assertEquals(1, h.voices.size)

        // 142 is inside range but below min+3=143, so latch stays.
        for (s in 4..15) e.onHr(s * 1_000L, 142)
        for (s in 16..19) e.onHr(s * 1_000L, 137)
        assertEquals(1, h.voices.size)

        e.onHr(20_000, 143)
        for (s in 21..23) e.onHr(s * 1_000L, 137)
        assertEquals(1, h.voices.size)
        e.onHr(24_000, 137)
        assertEquals(2, h.voices.size)
        assertEquals(CueKind.RANGE, h.voices[1].kind)
    }

    @Test
    fun hrRecrossingWithin20SecondsIsSuppressedAndNeedsFreshConfirmation() {
        val h = SessionHarness(Plans.freeHr())
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        for (s in 1..3) e.onHr(s * 1_000L, 155)
        assertEquals(1, h.voices.size)

        e.onHr(4_000, 148)
        for (s in 5..22) e.onHr(s * 1_000L, 155)
        assertEquals(1, h.voices.size)

        e.onHr(23_000, 155)
        assertEquals(2, h.voices.size)
        assertEquals(CueKind.RANGE, h.voices[1].kind)
    }

    @Test
    fun staleHrDoesNotAlertAndIsHiddenFromSnapshot() {
        val h = SessionHarness(Plans.freeHr())
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        e.onTick(6_001)
        assertTrue(h.voices.isEmpty())
        assertNull(e.snapshot.hrBpm)

        e.onHr(6_002, 155)
        e.onTick(9_002)
        assertEquals(1, h.voices.size)
        assertEquals(VoiceTexts.hrHigh(155, 152), h.voices.single().text)
    }

    @Test
    fun hrStatsClassifyUsingPreEventMetricFreshAtEvaluationTime() {
        val plan = Plans.free(FreeRunGoals(hr = GoalTarget.HeartRate(140, 152)))
        val h = SessionHarness(plan, AlertConfig(repeatIntervalMs = 0))
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        e.onTick(1_000)
        e.onTick(2_000)
        e.onTick(3_000)
        e.onHr(4_000, 145)
        e.onTick(5_000)
        e.onHr(6_000, 138)
        e.onTick(7_000)
        e.finish(7_000)

        val summary = h.summaries.single()
        assertEquals(RangeStats(belowLowMs = 1_000, inRangeMs = 2_000, aboveHighMs = 4_000), summary.freeGoals!!.hrStats)
        assertEquals(7_000, summary.activeTimeMs)
        assertEquals(146, summary.avgHr)
        assertEquals(155, summary.maxHr)
    }

    // ---------- Pace range alerts ----------

    @Test
    fun paceFastRequiresTenSecondsOfContinuousSmoothedPace() {
        val h = SessionHarness(Plans.freePace(350, 365))
        val e = h.newEngine()
        e.start(0)
        for (s in 0..17) e.fixAt(s, 3.0 * s)
        assertTrue(h.voices.isEmpty())

        e.fixAt(18, 3.0 * 18)
        val cue = h.voices.single()
        assertEquals(VoiceTexts.paceFast(333, 350, 365), cue.text)
        assertEquals(CueKind.RANGE, cue.kind)
        assertEquals(CuePriority.NORMAL, cue.priority)
        assertEquals(listOf(VibrateKind.HIGH), h.vibrations)
        assertEquals(333, e.snapshot.currentPaceSecPerKm)
    }

    @Test
    fun paceSlowRequiresTenSecondsAndUsesLowVibration() {
        val h = SessionHarness(Plans.freePace(350, 365))
        val e = h.newEngine()
        e.start(0)
        for (s in 0..17) e.fixAt(s, 2.6 * s)
        assertTrue(h.voices.isEmpty())

        e.fixAt(18, 2.6 * 18)
        val cue = h.voices.single()
        assertEquals(VoiceTexts.paceSlow(385, 350, 365), cue.text)
        assertEquals(CueKind.RANGE, cue.kind)
        assertEquals(listOf(VibrateKind.LOW), h.vibrations)
        assertEquals(385, e.snapshot.currentPaceSecPerKm)
    }

    @Test
    fun paceFastHysteresisRequiresSlowDownToLowPlusFive() {
        val h = SessionHarness(Plans.freePace(350, 365), AlertConfig(repeatIntervalMs = 0))
        val e = h.newEngine()
        e.start(0)
        e.fixAt(0, 0.0)
        var second = 0
        var distance = 0.0
        fun drive(count: Int, speedMps: Double) {
            repeat(count) {
                second++
                distance += speedMps
                e.fixAt(second, distance)
            }
        }

        drive(18, 3.0)
        assertEquals(1, h.voices.size)

        // Pace ~351 is inside the range but < low+5=355, so the fast latch must stay.
        drive(20, 1000.0 / 351.0)
        val midPace = e.snapshot.currentPaceSecPerKm!!
        assertTrue(midPace in 350..354)
        drive(20, 3.0)
        assertEquals(1, h.voices.size)

        // Pace ~357 clears the fast latch.
        drive(20, 2.8)
        assertEquals(357, e.snapshot.currentPaceSecPerKm)

        var firstFastSecond: Int? = null
        while (second < 160 && h.voices.size == 1) {
            drive(1, 3.0)
            val pace = e.snapshot.currentPaceSecPerKm
            if (firstFastSecond == null && pace != null && pace < 350) firstFastSecond = second
        }
        assertNotNull(firstFastSecond)
        assertEquals(2, h.voices.size)
        assertEquals(firstFastSecond!! + 10, second)
        assertEquals(CueKind.RANGE, h.voices[1].kind)
    }

    @Test
    fun paceSlowHysteresisRequiresSpeedUpToHighMinusFive() {
        val h = SessionHarness(Plans.freePace(350, 365), AlertConfig(repeatIntervalMs = 0))
        val e = h.newEngine()
        e.start(0)
        e.fixAt(0, 0.0)
        var second = 0
        var distance = 0.0
        fun drive(count: Int, speedMps: Double) {
            repeat(count) {
                second++
                distance += speedMps
                e.fixAt(second, distance)
            }
        }

        drive(18, 2.6)
        assertEquals(1, h.voices.size)

        // Pace ~362 is in range but > high-5=360, so the slow latch must stay.
        drive(20, 1000.0 / 362.0)
        val midPace = e.snapshot.currentPaceSecPerKm!!
        assertTrue(midPace in 361..364)
        drive(20, 2.6)
        assertEquals(1, h.voices.size)

        // Pace ~357 <= 360 clears the slow latch.
        drive(20, 2.8)
        assertEquals(357, e.snapshot.currentPaceSecPerKm)

        var firstSlowSecond: Int? = null
        while (second < 160 && h.voices.size == 1) {
            drive(1, 2.6)
            val pace = e.snapshot.currentPaceSecPerKm
            if (firstSlowSecond == null && pace != null && pace > 365) firstSlowSecond = second
        }
        assertNotNull(firstSlowSecond)
        assertEquals(2, h.voices.size)
        assertEquals(firstSlowSecond!! + 10, second)
        assertEquals(CueKind.RANGE, h.voices[1].kind)
    }

    @Test
    fun paceRepeatCuesUseRepeatTextsAndKeepVibration() {
        val fast = SessionHarness(Plans.freePace(350, 365))
        val fastEngine = fast.newEngine()
        fastEngine.start(0)
        for (s in 0..78) fastEngine.fixAt(s, 3.0 * s)
        assertEquals(listOf(CueKind.RANGE, CueKind.RANGE_REPEAT), fast.voices.map { it.kind })
        assertEquals(VoiceTexts.paceRepeatFast(333), fast.voices[1].text)
        assertEquals(listOf(VibrateKind.HIGH, VibrateKind.HIGH), fast.vibrations)

        val slow = SessionHarness(Plans.freePace(350, 365), AlertConfig(repeatIntervalMs = 30_000))
        val slowEngine = slow.newEngine()
        slowEngine.start(0)
        for (s in 0..48) slowEngine.fixAt(s, 2.6 * s)
        assertEquals(listOf(CueKind.RANGE, CueKind.RANGE_REPEAT), slow.voices.map { it.kind })
        assertEquals(VoiceTexts.paceRepeatSlow(385), slow.voices[1].text)
        assertEquals(listOf(VibrateKind.LOW, VibrateKind.LOW), slow.vibrations)
    }

    @Test
    fun staleFixesHidePaceFromSnapshotAndPreventAlerts() {
        val h = SessionHarness(Plans.freePace(350, 365))
        val e = h.newEngine()
        e.start(0)
        for (s in 0..10) e.fixAt(s, 3.0 * s)
        // 10 s continuous fast pace has not yet elapsed (started when pace became valid at 8 s).
        for (t in 11..15) e.onTick(t * 1_000L)
        assertEquals(333, e.snapshot.currentPaceSecPerKm)
        assertTrue(h.voices.isEmpty())

        e.onTick(16_001)
        assertNull(e.snapshot.currentPaceSecPerKm)
        assertTrue(h.voices.isEmpty())
    }

    @Test
    fun paceStatsSplitAcrossBelowInAndAboveBuckets() {
        val plan = Plans.freePace(350, 365)
        val h = SessionHarness(plan, AlertConfig(repeatIntervalMs = 0))
        val e = h.newEngine()
        e.start(0)
        e.fixAt(0, 0.0)
        var second = 0
        var distance = 0.0
        fun drive(count: Int, speedMps: Double) {
            repeat(count) {
                second++
                distance += speedMps
                e.fixAt(second, distance)
            }
        }

        drive(1, 0.0) // anchor at 0
        drive(30, 3.0)
        drive(30, 2.8)
        drive(30, 2.4)
        e.finish(second * 1_000L)

        val stats = h.summaries.single().freeGoals!!.paceStats!!
        assertTrue(stats.belowLowMs > 0)
        assertTrue(stats.inRangeMs > 0)
        assertTrue(stats.aboveHighMs > 0)
        // First 8 s have no valid smoothed pace window.
        assertEquals(second * 1_000L - 8_000L, stats.belowLowMs + stats.inRangeMs + stats.aboveHighMs)
        assertEquals(83_000, stats.belowLowMs + stats.inRangeMs + stats.aboveHighMs)
    }

    @Test
    fun pauseAndResumeClearPaceFreshnessAndRestartConfirmation() {
        val h = SessionHarness(Plans.freePace(350, 365), AlertConfig(repeatIntervalMs = 0))
        val e = h.newEngine()
        e.start(0)
        for (s in 0..8) e.fixAt(s, 3.0 * s)
        assertEquals(333, e.snapshot.currentPaceSecPerKm)
        e.pause(8_500)
        assertEquals(SessionStatus.PAUSED, e.snapshot.status)
        assertNull(e.snapshot.currentPaceSecPerKm)
        e.onTick(12_000)
        assertTrue(h.voices.isEmpty())

        e.resume(20_000)
        assertNull(e.snapshot.currentPaceSecPerKm)
        var distance = 24.0
        for (s in 21..30) {
            distance += 3.0
            e.fixAt(s, distance)
            // First post-resume fix was at 21 s (anchor); pace valid 8 s later at 29 s.
            if (s < 29) {
                assertNull(e.snapshot.currentPaceSecPerKm)
            } else {
                assertEquals(333, e.snapshot.currentPaceSecPerKm)
            }
        }
        assertTrue(h.voices.isEmpty())
        for (s in 31..39) {
            distance += 3.0
            e.fixAt(s, distance)
        }
        // Valid at 29 s, alert 10 s of continuous fast pace later at 39 s.
        assertEquals(1, h.voices.size)
        assertEquals(CueKind.RANGE, h.voices.single().kind)
    }

    // ---------- Free goals and splits ----------

    @Test
    fun distanceGoalAnnouncedOnceAndSplitsRecordedWithKmVoices() {
        val h = SessionHarness(Plans.freeDistance(5_000))
        val e = h.newEngine()
        e.start(0)
        for (s in 0..1_000) e.fixAt(s, 5.0001 * s)

        assertTrue(e.snapshot.distanceGoalReached)
        assertEquals(SessionStatus.RUNNING, e.snapshot.status)
        val goalCues = h.voices.filter { it.kind == CueKind.GOAL }
        assertEquals(1, goalCues.size)
        assertEquals(VoiceTexts.goalReached(5_000), goalCues.single().text)
        assertEquals(CuePriority.HIGH, goalCues.single().priority)
        assertEquals(CueKind.GOAL, goalCues.single().kind)
        assertEquals(listOf(VibrateKind.GOAL), h.vibrations)

        // Splits 1..4 spoken; split 5 shares the tick with GOAL, so it is recorded but silent.
        val splitVoices = h.voices.filter { it.kind == CueKind.SPLIT }
        assertEquals(4, splitVoices.size)
        for ((i, cue) in splitVoices.withIndex()) {
            val km = i + 1
            assertEquals(VoiceTexts.split(km, 200_000, 200, null), cue.text)
            assertEquals(CuePriority.NORMAL, cue.priority)
        }
        assertEquals(5, h.voices.size)

        e.finish(1_000_000)
        val summary = h.summaries.single()
        assertEquals(1_000_000, summary.activeTimeMs)
        assertEquals(0, summary.pausedMs)
        assertEquals(5, summary.splits.size)
        assertEquals(listOf(1, 2, 3, 4, 5), summary.splits.map { it.kilometer })
        assertTrue(summary.splits.all { it.splitTimeMs == 200_000L })
        assertTrue(summary.splits.all { it.splitPaceSecPerKm == 200 })
        assertTrue(summary.splits.all { it.hrAtSplit == null })
        assertEquals(5_000, summary.freeGoals!!.distanceGoalMeters)
        assertTrue(summary.freeGoals!!.distanceGoalReached)
        assertNull(summary.freeGoals!!.paceStats)
        assertNull(summary.freeGoals!!.hrStats)
        assertTrue(summary.steps.isEmpty())
        assertFalse(summary.completedAllSteps)
        assertFalse(summary.finishedByCompletion)

        // Second finish is idempotent.
        e.finish(1_001_000)
        assertEquals(1, h.summaries.size)
        assertEquals(1_000_000, h.summaries.single().activeTimeMs)
    }

    @Test
    fun kmSplitSettingDisablesVoiceOnlyAndSplitsAreStillRecorded() {
        val h = SessionHarness(
            Plans.free(FreeRunGoals(distanceMeters = 2_000)),
            AlertConfig(kmSplitsEnabled = false),
        )
        val e = h.newEngine()
        e.start(0)
        for (s in 0..400) e.fixAt(s, 5.0001 * s)
        e.finish(400_000)

        val summary = h.summaries.single()
        assertEquals(listOf(1, 2), summary.splits.map { it.kilometer })
        assertEquals(listOf(CueKind.GOAL), h.voices.map { it.kind })
        assertTrue(h.voices.none { it.kind == CueKind.SPLIT })
    }

    @Test
    fun splitSpeechSuppressedWhenBusyButSplitStillRecorded() {
        val h = SessionHarness(Plans.free(), AlertConfig(kmSplitsEnabled = true))
        val e = h.newEngine()
        e.start(0)
        e.fixAt(0, 0.0)
        h.busy = true
        for (s in 1..200) e.fixAt(s, 5.0001 * s)
        assertTrue(h.voices.isEmpty())
        h.busy = false
        for (s in 201..400) e.fixAt(s, 5.0001 * s)
        assertEquals(1, h.voices.size)
        assertEquals(CueKind.SPLIT, h.voices.single().kind)
        assertEquals(VoiceTexts.split(2, 200_000, 200, null), h.voices.single().text)

        e.finish(400_000)
        assertEquals(listOf(1, 2), h.summaries.single().splits.map { it.kilometer })
    }

    @Test
    fun splitWithinThreeSecondsOfHighCueIsSilentButRecorded() {
        val h = SessionHarness(
            Plans.free(FreeRunGoals(distanceMeters = 990)),
            AlertConfig(kmSplitsEnabled = true),
        )
        val e = h.newEngine()
        e.start(0)
        e.fixAt(0, 0.0)
        for (s in 1..99) e.fixAt(s, 10.001 * s)
        assertEquals(listOf(CueKind.GOAL), h.voices.map { it.kind })
        assertTrue(e.snapshot.distanceGoalReached)

        // km 1 at 100 s is only 1 s after GOAL at 99 s: recorded, not spoken.
        for (s in 100..101) e.fixAt(s, 10.001 * s)
        assertEquals(1, h.voices.size)
        // km 2 at 200 s is well after the 3 s window and is spoken.
        for (s in 102..200) e.fixAt(s, 10.001 * s)
        assertEquals(2, h.voices.size)
        assertEquals(CueKind.SPLIT, h.voices[1].kind)
        assertEquals(VoiceTexts.split(2, 100_000, 100, null), h.voices[1].text)

        e.finish(200_000)
        val splits = h.summaries.single().splits
        assertEquals(listOf(1, 2), splits.map { it.kilometer })
    }

    @Test
    fun intervalSplitsDuringRestEmitSplitVoice() {
        val plan = Plans.interval(
            listOf(
                Plans.step(kind = BlockType.WARMUP, value = 5),
                Plans.step(kind = BlockType.REST, value = 200),
            ),
        )
        val h = SessionHarness(plan)
        val e = h.newEngine()
        e.start(0)
        for (s in 0..100) {
            e.fixAt(s, 10.001 * s)
            e.onTick(s * 1_000L)
        }

        val splitVoice = h.voices.single { it.kind == CueKind.SPLIT }
        assertEquals(VoiceTexts.split(1, 100_000, 100, null), splitVoice.text)
        assertEquals(CuePriority.NORMAL, splitVoice.priority)
        // Only the two step-start transitions vibrate; the split itself never vibrates.
        assertEquals(listOf(VibrateKind.STEP, VibrateKind.STEP), h.vibrations)

        e.finish(100_000)
        val summary = h.summaries.single()
        assertEquals(1, summary.splits.size)
        assertEquals(1, summary.splits[0].kilometer)
        assertEquals(2, summary.steps.size)
        assertEquals(BlockType.REST, summary.steps[1].kind)
    }

    @Test
    fun freeSkipIsNoOp() {
        val h = SessionHarness(Plans.free())
        val e = h.newEngine()
        e.start(0)
        e.onTick(1_000)
        val voices = h.voices.size
        val states = h.states.size
        e.skip(2_000)
        assertEquals(1_000, e.snapshot.activeTimeMs)
        assertEquals(voices, h.voices.size)
        assertEquals(states, h.states.size)
    }

    // ---------- Interval progression and skipping ----------

    @Test
    fun vo2ProgressionEmitsCombinedCuesAtExactBoundariesAndContinuesAsFreeRun() {
        val plan = Plans.vo2()
        val steps = plan.steps
        assertEquals(9, steps.size)
        val h = SessionHarness(plan, AlertConfig(kmSplitsEnabled = false))
        val e = h.newEngine()
        e.start(0)
        assertEquals(SessionStatus.RUNNING, e.snapshot.status)
        assertEquals(0, e.snapshot.completedSteps)
        assertEquals(VoiceTexts.stepStart(steps[0]), h.voices[0].text)
        assertEquals(CueKind.STEP_START, h.voices[0].kind)
        assertEquals(listOf(VibrateKind.STEP), h.vibrations)

        var meters = 0.0
        e.fixAt(0, 0.0)
        e.onHr(0, 183)
        for (s in 1..2_280) {
            meters += 2.8
            e.fixAt(s, meters)
            e.onTick(s * 1_000L)
            e.onHr(s * 1_000L, 183)

            when (s) {
                719 -> {
                    assertEquals(0, e.snapshot.activeStep!!.index)
                    assertEquals(1_000L, e.snapshot.activeStep!!.remainingMs)
                    assertEquals(0, e.snapshot.completedSteps)
                }
                720 -> {
                    assertEquals(1, e.snapshot.activeStep!!.index)
                    assertEquals(180_000L, e.snapshot.activeStep!!.remainingMs)
                    assertEquals(1, e.snapshot.completedSteps)
                    assertEquals(VoiceTexts.stepStart(steps[1]), h.voices.last().text)
                }
                899 -> {
                    assertEquals(1, e.snapshot.activeStep!!.index)
                    assertEquals(1_000L, e.snapshot.activeStep!!.remainingMs)
                }
                900 -> {
                    assertEquals(2, e.snapshot.activeStep!!.index)
                    assertEquals(120_000L, e.snapshot.activeStep!!.remainingMs)
                    assertEquals(2, e.snapshot.completedSteps)
                    assertEquals(CueKind.STEP_RESULT, h.voices.last().kind)
                }
                1_019 -> assertEquals(1_000L, e.snapshot.activeStep!!.remainingMs)
                1_020 -> {
                    assertEquals(3, e.snapshot.activeStep!!.index)
                    assertEquals(VoiceTexts.stepStart(steps[3]), h.voices.last().text)
                    assertEquals(3, e.snapshot.completedSteps)
                }
                1_799 -> {
                    assertEquals(7, e.snapshot.activeStep!!.index)
                    assertEquals(1_000L, e.snapshot.activeStep!!.remainingMs)
                }
                1_800 -> {
                    assertEquals(8, e.snapshot.activeStep!!.index)
                    assertEquals(480_000L, e.snapshot.activeStep!!.remainingMs)
                    assertEquals(8, e.snapshot.completedSteps)
                    assertEquals(CueKind.STEP_RESULT, h.voices.last().kind)
                }
                2_279 -> {
                    assertEquals(8, e.snapshot.activeStep!!.index)
                    assertEquals(1_000L, e.snapshot.activeStep!!.remainingMs)
                }
            }
        }

        // The plan is done but the session keeps recording until the user finishes it.
        assertEquals(SessionStatus.RUNNING, e.snapshot.status)
        assertTrue(e.snapshot.planCompleted)
        assertNull(e.snapshot.activeStep)
        assertEquals(9, e.snapshot.completedSteps)
        assertTrue(h.summaries.isEmpty())
        e.finish(2_280_000)
        assertEquals(SessionStatus.FINISHED, e.snapshot.status)
        assertEquals(1, h.summaries.size)
        assertEquals(
            listOf(
                CueKind.STEP_START,
                CueKind.STEP_START,
                CueKind.STEP_RESULT,
                CueKind.STEP_START,
                CueKind.STEP_RESULT,
                CueKind.STEP_START,
                CueKind.STEP_RESULT,
                CueKind.STEP_START,
                CueKind.STEP_RESULT,
                CueKind.SESSION_COMPLETE,
            ),
            h.voices.map { it.kind },
        )
        assertEquals(
            VoiceTexts.stepResult("Serie 1 de 4", 357, 183, 180, 186, VoiceTexts.restStart(steps[2])),
            h.voices[2].text,
        )
        assertEquals(
            VoiceTexts.stepResult("Serie 2 de 4", 357, 183, 180, 186, VoiceTexts.restStart(steps[4])),
            h.voices[4].text,
        )
        assertEquals(
            VoiceTexts.stepResult("Serie 3 de 4", 357, 183, 180, 186, VoiceTexts.restStart(steps[6])),
            h.voices[6].text,
        )
        assertEquals(
            VoiceTexts.stepResult("Serie 4 de 4", 357, 183, 180, 186, VoiceTexts.stepStart(steps[8])),
            h.voices[8].text,
        )
        assertEquals(VoiceTexts.sessionComplete(), h.voices[9].text)
        assertEquals(CuePriority.HIGH, h.voices[9].priority)
        assertEquals(CueKind.SESSION_COMPLETE, h.voices[9].kind)
        assertTrue(h.voices.all { it.priority == CuePriority.HIGH })
        assertEquals(
            listOf(
                VibrateKind.STEP, VibrateKind.STEP, VibrateKind.STEP, VibrateKind.STEP,
                VibrateKind.STEP, VibrateKind.STEP, VibrateKind.STEP, VibrateKind.STEP,
                VibrateKind.STEP, VibrateKind.COMPLETE,
            ),
            h.vibrations,
        )

        val summary = h.summaries.single()
        assertEquals("vo2-1", summary.sessionId)
        assertEquals(SessionMode.INTERVAL, summary.mode)
        assertEquals("VO2 4x3", summary.title)
        assertEquals(0, summary.startedAtMs)
        assertEquals(2_280_000, summary.endedAtMs)
        assertEquals(2_280_000, summary.activeTimeMs)
        assertEquals(0, summary.pausedMs)
        assertEquals(6_384.0, summary.distanceMeters, 1.0)
        assertEquals(357, summary.avgPaceSecPerKm)
        assertEquals(183, summary.avgHr)
        assertEquals(183, summary.maxHr)
        assertNull(summary.freeGoals)
        assertEquals(9, summary.steps.size)
        assertTrue(summary.completedAllSteps)
        assertTrue(summary.finishedByCompletion)
        assertEquals(6, summary.splits.size)
        assertTrue(summary.splits.all { it.kilometer in 1..6 })

        assertEquals(
            listOf(
                BlockType.WARMUP, BlockType.WORK, BlockType.REST,
                BlockType.WORK, BlockType.REST, BlockType.WORK,
                BlockType.REST, BlockType.WORK, BlockType.COOLDOWN,
            ),
            summary.steps.map { it.kind },
        )
        summary.steps.forEachIndexed { index, step ->
            assertEquals(index, step.stepIndex)
            assertEquals(StepLabels.label(steps[index]), step.label)
            assertFalse(step.skipped)
            if (step.kind == BlockType.WORK) {
                assertEquals(180_000, step.activeTimeMs)
                assertEquals(357, step.avgPaceSecPerKm)
                assertEquals(183, step.avgHr)
                assertEquals(183, step.maxHr)
                assertEquals(RangeStats(0, 180_000, 0), step.rangeStats)
                val rep = step.repResult!!
                assertEquals(357, rep.avgPaceSecPerKm)
                assertEquals(183, rep.endHr)
                assertEquals(HrCheckStatus.IN_RANGE, rep.hrCheckStatus)
            } else {
                assertNull(step.rangeStats)
                assertNull(step.repResult)
            }
        }

        assertNull(summary.extraSegment())

        // Any input after finishing is a no-op.
        val statesAfterFinish = h.states.size
        val voicesAfterFinish = h.voices.size
        e.onTick(2_281_000)
        e.onHr(2_282_000, 100)
        e.onLocation(2_283_000, Gps.latAt(10_000.0), Gps.START_LON, null, 5f)
        e.pause(2_284_000)
        e.resume(2_285_000)
        e.skip(2_286_000)
        e.finish(2_287_000)
        e.onBandLost(2_288_000)
        e.onBandReconnected(2_289_000)
        assertEquals(1, h.summaries.size)
        assertEquals(statesAfterFinish, h.states.size)
        assertEquals(voicesAfterFinish, h.voices.size)
        assertEquals(2_280_000, e.snapshot.activeTimeMs)
    }

    @Test
    fun runningPastTheLastStepAddsExtraTimeAndDistanceUntilFinished() {
        val steps = listOf(
            Plans.step(kind = BlockType.WORK, value = 10, target = GoalTarget.HeartRate(140, 152)),
        )
        val plan = Plans.interval(steps)
        val h = SessionHarness(plan, AlertConfig(kmSplitsEnabled = false))
        val e = h.newEngine()
        e.start(0)
        e.fixAt(0, 0.0)
        for (s in 1..40) {
            e.fixAt(s, 3.0 * s)
            // Out of the step's range: must not alert once the plan is over.
            e.onHr(s * 1_000L, if (s <= 10) 145 else 170)
        }
        assertEquals(SessionStatus.RUNNING, e.snapshot.status)
        assertEquals(30_000L, e.snapshot.extraTimeMs)
        assertEquals(90.0, e.snapshot.extraDistanceMeters, 0.5)
        assertEquals(120.0, e.snapshot.distanceMeters, 0.5)
        assertTrue(h.voices.none { it.kind == CueKind.RANGE })
        assertEquals(1, h.voices.count { it.kind == CueKind.SESSION_COMPLETE })
        assertEquals(0, h.trackPoints.first().stepIndex)
        assertNull(h.trackPoints.last().stepIndex)

        // Surviving a process death keeps the free-run phase instead of restarting the plan.
        e.pause(40_000)
        val checkpoint = Json.decodeFromString<EngineCheckpoint>(Json.encodeToString(e.checkpoint(40_000)))
        val restoredHarness = SessionHarness(plan, AlertConfig(kmSplitsEnabled = false))
        val restored = restoredHarness.newEngine(checkpoint)
        assertTrue(restored.snapshot.planCompleted)
        assertEquals(e.snapshot, restored.snapshot)
        restored.resume(50_000)
        restored.onTick(55_000)
        restored.finish(55_000)

        val summary = restoredHarness.summaries.single()
        assertTrue(summary.finishedByCompletion)
        assertTrue(summary.completedAllSteps)
        assertEquals(1, summary.steps.size)
        assertEquals(45_000L, summary.activeTimeMs)
        val extra = summary.extraSegment()!!
        assertEquals(35_000L, extra.activeTimeMs)
        assertEquals(90.0, extra.distanceMeters, 0.5)
    }

    @Test
    fun skipNonLastStepsEmitNextStepCueAndMarkSkipped() {
        val steps = listOf(
            Plans.step(kind = BlockType.WARMUP, value = 10),
            Plans.step(kind = BlockType.REST, value = 10),
            Plans.step(kind = BlockType.WORK, value = 10, hrCheckLow = 180, hrCheckHigh = 186),
        )
        val h = SessionHarness(Plans.interval(steps), AlertConfig(kmSplitsEnabled = false))
        val e = h.newEngine()
        e.start(0)
        e.onTick(1_000)
        e.onTick(2_000)
        e.onTick(3_000)
        e.skip(3_000)

        assertEquals(1, e.snapshot.activeStep!!.index)
        assertEquals(1, e.snapshot.completedSteps)
        assertEquals(VoiceTexts.restStart(steps[1]), h.voices.last().text)
        assertEquals(CueKind.STEP_START, h.voices.last().kind)
        assertTrue(h.voices.none { it.kind == CueKind.STEP_RESULT })

        e.onTick(4_000)
        e.onTick(5_000)
        e.skip(5_000)
        assertEquals(2, e.snapshot.activeStep!!.index)
        assertEquals(2, e.snapshot.completedSteps)
        assertEquals(VoiceTexts.stepStart(steps[2]), h.voices.last().text)
        assertTrue(h.voices.none { it.kind == CueKind.STEP_RESULT })

        e.onTick(6_000)
        e.skip(6_000)
        assertEquals(SessionStatus.RUNNING, e.snapshot.status)
        assertTrue(e.snapshot.planCompleted)
        // Nothing left to skip.
        e.skip(6_000)
        assertEquals(3, e.snapshot.completedSteps)
        e.finish(6_000)
        assertEquals(SessionStatus.FINISHED, e.snapshot.status)
        assertEquals(CueKind.SESSION_COMPLETE, h.voices.last().kind)
        assertEquals(VoiceTexts.sessionComplete(), h.voices.last().text)
        assertTrue(h.voices.none { it.kind == CueKind.STEP_RESULT })

        val summary = h.summaries.single()
        assertEquals(3, summary.steps.size)
        assertTrue(summary.steps.all { it.skipped })
        assertEquals(listOf(3_000L, 2_000L, 1_000L), summary.steps.map { it.activeTimeMs })
        val lastRep = summary.steps[2].repResult!!
        assertNull(lastRep.endHr)
        assertEquals(HrCheckStatus.NO_DATA, lastRep.hrCheckStatus)
        assertFalse(summary.completedAllSteps)
        assertFalse(summary.finishedByCompletion)
        assertEquals(
            listOf(VibrateKind.STEP, VibrateKind.STEP, VibrateKind.STEP, VibrateKind.COMPLETE),
            h.vibrations,
        )
    }

    @Test
    fun rpeWorkStepNeverAlertsAndHasNullRangeStats() {
        val step = Plans.step(kind = BlockType.WORK, value = 30, target = GoalTarget.Rpe(7, 8))
        val h = SessionHarness(Plans.interval(listOf(step)), AlertConfig(kmSplitsEnabled = false))
        val e = h.newEngine()
        e.start(0)
        assertTrue(h.voices.single().text.contains("RPE 7 a 8"))
        for (s in 1..10) e.onHr(s * 1_000L, 200)
        assertTrue(h.voices.none { it.kind == CueKind.RANGE || it.kind == CueKind.RANGE_REPEAT })

        e.finish(10_000)
        val result = h.summaries.single().steps.single()
        assertNull(result.rangeStats)
        assertEquals(RepResult(avgPaceSecPerKm = null, endHr = 200, hrCheckStatus = null), result.repResult)
    }

    @Test
    fun hrTargetAlertsDuringStepResetsLatchButKeeps20sGapAcrossStepChange() {
        val steps = listOf(
            Plans.step(kind = BlockType.WORK, value = 10, repetition = 1, repetitions = 2, target = GoalTarget.HeartRate(140, 152)),
            Plans.step(kind = BlockType.WORK, value = 20, repetition = 2, repetitions = 2, target = GoalTarget.HeartRate(140, 152)),
        )
        val h = SessionHarness(Plans.interval(steps), AlertConfig(kmSplitsEnabled = false))
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        for (s in 1..3) e.onHr(s * 1_000L, 155)
        assertEquals(listOf(CueKind.STEP_START, CueKind.RANGE), h.voices.map { it.kind })

        for (s in 4..10) e.onHr(s * 1_000L, 155)
        assertEquals(CueKind.STEP_RESULT, h.voices.last().kind)
        assertEquals(3, h.voices.size)
        assertEquals(1, e.snapshot.activeStep!!.index)
        assertEquals(20_000L, e.snapshot.activeStep!!.remainingMs)

        // New step resets latch/confirmation, but the 20 s same-target gap from the
        // previous spoken alert at t=3 s still applies. Confirmation completes at 14 s
        // (11 s after the previous alert) and must stay silent until t=23 s.
        for (s in 11..22) {
            e.onHr(s * 1_000L, 155)
            if (s == 14) assertEquals(3, h.voices.size)
        }
        assertEquals(3, h.voices.size)

        e.onHr(23_000, 155)
        assertEquals(4, h.voices.size)
        assertEquals(CueKind.RANGE, h.voices[3].kind)
        assertEquals(VoiceTexts.hrHigh(155, 152), h.voices[3].text)
    }

    @Test
    fun pauseResumeWithin20sSuppressesHrAlertUntilGapElapsed() {
        val h = SessionHarness(Plans.freeHr())
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        for (s in 1..3) e.onHr(s * 1_000L, 155)
        assertEquals(1, h.voices.size)
        assertEquals(CueKind.RANGE, h.voices[0].kind)

        e.pause(4_000)
        e.resume(10_000)
        assertNull(e.snapshot.hrBpm)

        // Post-resume confirmation needs a fresh sample and 3 s; it completes at 14 s
        // (11 s after the previous spoken alert at 3 s) and must wait for the 20 s gap.
        for (s in 11..22) {
            e.onHr(s * 1_000L, 155)
            if (s == 14) assertEquals(1, h.voices.size)
        }
        assertEquals(1, h.voices.size)

        e.onHr(23_000, 155)
        assertEquals(2, h.voices.size)
        assertEquals(CueKind.RANGE, h.voices[1].kind)
        assertEquals(VoiceTexts.hrHigh(155, 152), h.voices[1].text)
    }

    @Test
    fun completingDistanceStepOnSameTickAsKmSplitKeepsStepCueAndRecordsSplit() {
        val steps = listOf(
            Plans.step(kind = BlockType.WORK, measure = Measure.DISTANCE, value = 1_000),
            Plans.step(kind = BlockType.COOLDOWN, measure = Measure.TIME, value = 10),
        )
        val h = SessionHarness(Plans.interval(steps), AlertConfig(kmSplitsEnabled = true))
        val e = h.newEngine()
        e.start(0)
        e.fixAt(0, 0.0)
        for (s in 1..100) e.fixAt(s, 10.001 * s)
        e.onTick(100_000)

        assertEquals(1, e.snapshot.activeStep!!.index)
        assertTrue(e.snapshot.activeStep!!.remainingMs == 10_000L)
        val resultCues = h.voices.filter { it.kind == CueKind.STEP_RESULT }
        assertEquals(1, resultCues.size)
        assertEquals(
            VoiceTexts.stepResult("Trabajo", 100, null, null, null, VoiceTexts.stepStart(steps[1])),
            resultCues.single().text,
        )
        // The split is recorded but its voice is suppressed by the same-tick HIGH cue.
        assertTrue(h.voices.none { it.kind == CueKind.SPLIT })
        for (s in 101..110) {
            e.fixAt(s, 10.001 * s)
            e.onTick(s * 1_000L)
        }
        assertTrue(e.snapshot.planCompleted)
        e.finish(110_000)
        assertEquals(SessionStatus.FINISHED, e.snapshot.status)
        val summary = h.summaries.single()
        assertEquals(1, summary.splits.size)
        assertEquals(1, summary.splits[0].kilometer)
        assertEquals(100_000, summary.splits[0].splitTimeMs)
    }

    // ---------- Pause, resume, band, finish ----------

    @Test
    fun pauseResumeMidIntervalPreservesRemainingTimeAndIgnoresInputsWhilePaused() {
        val step = Plans.step(kind = BlockType.WORK, value = 60, target = GoalTarget.HeartRate(140, 152))
        val h = SessionHarness(Plans.interval(listOf(step)), AlertConfig(kmSplitsEnabled = false))
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 145)
        e.onTick(10_000)
        assertEquals(10_000, e.snapshot.activeTimeMs)
        assertEquals(50_000L, e.snapshot.activeStep!!.remainingMs)

        e.pause(10_000)
        assertEquals(SessionStatus.PAUSED, e.snapshot.status)
        assertNull(e.snapshot.hrBpm)
        assertNull(e.snapshot.currentPaceSecPerKm)

        e.onTick(15_000)
        e.onHr(16_000, 170)
        e.fixAt(17, 100.0)
        assertEquals(10_000, e.snapshot.activeTimeMs)
        assertTrue(h.trackPoints.isEmpty())

        e.onBandLost(18_000)
        e.onBandLost(19_000)
        e.onBandReconnected(20_000)
        e.onBandReconnected(21_000)
        assertEquals(
            listOf(CueKind.STEP_START, CueKind.BAND_LOST, CueKind.BAND_RECONNECTED),
            h.voices.map { it.kind },
        )
        assertEquals(listOf(VibrateKind.STEP, VibrateKind.SENSOR, VibrateKind.SENSOR), h.vibrations)

        val voicesBeforeResume = h.voices.size
        e.resume(30_000)
        assertEquals(SessionStatus.RUNNING, e.snapshot.status)
        assertEquals(10_000, e.snapshot.activeTimeMs)
        assertEquals(50_000L, e.snapshot.activeStep!!.remainingMs)
        assertNull(e.snapshot.hrBpm)
        assertEquals(voicesBeforeResume, h.voices.size)

        e.onTick(31_000)
        assertEquals(11_000, e.snapshot.activeTimeMs)
        assertEquals(49_000L, e.snapshot.activeStep!!.remainingMs)
        e.onHr(31_000, 145)
        assertEquals(145, e.snapshot.hrBpm)

        e.finish(31_000)
        val summary = h.summaries.single()
        assertEquals(11_000, summary.activeTimeMs)
        assertEquals(20_000, summary.pausedMs)
        assertEquals(31_000, summary.endedAtMs)
        assertEquals(11_000, summary.steps.single().activeTimeMs)
        assertEquals(145, summary.avgHr)
        assertEquals(145, summary.maxHr)
    }

    @Test
    fun commandsThatDoNotApplyAreNoOps() {
        val step = Plans.step(kind = BlockType.WORK, value = 60)
        val h = SessionHarness(Plans.interval(listOf(step)), AlertConfig(kmSplitsEnabled = false))
        val e = h.newEngine()
        e.start(0)
        e.onTick(1_000)
        e.pause(2_000)
        assertEquals(2_000, e.snapshot.activeTimeMs)
        val voices = h.voices.size
        val states = h.states.size

        e.skip(3_000)
        e.pause(4_000)
        assertEquals(SessionStatus.PAUSED, e.snapshot.status)
        assertEquals(2_000, e.snapshot.activeTimeMs)
        assertEquals(voices, h.voices.size)
        assertEquals(states, h.states.size)

        e.resume(10_000)
        assertEquals(SessionStatus.RUNNING, e.snapshot.status)
        e.resume(11_000)
        assertEquals(SessionStatus.RUNNING, e.snapshot.status)
        e.onTick(12_000)
        assertEquals(4_000, e.snapshot.activeTimeMs)
        e.finish(12_000)
        val summary = h.summaries.single()
        assertEquals(8_000, summary.pausedMs)
        assertEquals(4_000, summary.activeTimeMs)
    }

    @Test
    fun manualFinishWhilePausedAccumulatesOpenPauseAndFinalizesCurrentStep() {
        val plan = Plans.interval(
            listOf(
                Plans.step(kind = BlockType.WORK, value = 60),
                Plans.step(kind = BlockType.WORK, value = 60, repetition = 2, repetitions = 2),
            ),
        )
        val h = SessionHarness(plan, AlertConfig(kmSplitsEnabled = false))
        val e = h.newEngine()
        e.start(0)
        e.onTick(5_000)
        e.pause(5_000)
        e.finish(12_000)

        assertEquals(SessionStatus.FINISHED, e.snapshot.status)
        val summary = h.summaries.single()
        assertEquals(12_000, summary.endedAtMs)
        assertEquals(5_000, summary.activeTimeMs)
        assertEquals(7_000, summary.pausedMs)
        assertEquals(1, summary.steps.size)
        assertFalse(summary.steps.single().skipped)
        assertEquals(5_000, summary.steps.single().activeTimeMs)
        assertFalse(summary.completedAllSteps)
        assertFalse(summary.finishedByCompletion)
        assertEquals(listOf(CueKind.STEP_START), h.voices.map { it.kind })

        e.finish(13_000)
        assertEquals(1, h.summaries.size)
        assertEquals(5_000, h.summaries.single().activeTimeMs)
    }

    @Test
    fun manualFinishFinalizesActiveStepAndLeavesLaterStepsOutOfSummary() {
        val plan = Plans.interval(
            listOf(
                Plans.step(kind = BlockType.WORK, value = 10, repetition = 1, repetitions = 3),
                Plans.step(kind = BlockType.WORK, value = 10, repetition = 2, repetitions = 3),
                Plans.step(kind = BlockType.WORK, value = 10, repetition = 3, repetitions = 3),
            ),
        )
        val h = SessionHarness(plan, AlertConfig(kmSplitsEnabled = false))
        val e = h.newEngine()
        e.start(0)
        e.onTick(5_000)
        e.finish(6_000)

        val summary = h.summaries.single()
        assertEquals(6_000, summary.activeTimeMs)
        assertEquals(1, summary.steps.size)
        assertEquals(0, summary.steps.single().stepIndex)
        assertEquals(6_000, summary.steps.single().activeTimeMs)
        assertNotNull(summary.steps.single().repResult)
        assertFalse(summary.completedAllSteps)
        assertFalse(summary.finishedByCompletion)
        assertEquals(listOf(CueKind.STEP_START), h.voices.map { it.kind })
    }

    @Test
    fun bandLossAndReconnectEmitOnceAndRequireFreshHrConfirmation() {
        val h = SessionHarness(Plans.freeHr(), AlertConfig(repeatIntervalMs = 0))
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        e.onTick(1_000)
        e.onTick(2_000)
        assertTrue(h.voices.isEmpty())

        e.onBandLost(2_500)
        assertNull(e.snapshot.hrBpm)
        assertEquals(CueKind.BAND_LOST, h.voices.single().kind)
        assertEquals(VoiceTexts.bandLost(), h.voices.single().text)
        assertEquals(CuePriority.HIGH, h.voices.single().priority)
        assertEquals(listOf(VibrateKind.SENSOR), h.vibrations)

        e.onBandLost(2_600)
        assertEquals(1, h.voices.size)
        e.onTick(3_000)
        e.onTick(4_000)
        assertTrue(h.voices.none { it.kind == CueKind.RANGE })

        e.onBandReconnected(5_000)
        assertEquals(CueKind.BAND_RECONNECTED, h.voices[1].kind)
        assertEquals(VoiceTexts.bandReconnected(), h.voices[1].text)
        assertEquals(CuePriority.HIGH, h.voices[1].priority)
        e.onBandReconnected(5_100)
        assertEquals(2, h.voices.size)
        assertEquals(listOf(VibrateKind.SENSOR, VibrateKind.SENSOR), h.vibrations)
        assertNull(e.snapshot.hrBpm)

        e.onTick(6_000)
        assertTrue(h.voices.none { it.kind == CueKind.RANGE })
        e.onHr(6_000, 155)
        for (s in 7..8) e.onHr(s * 1_000L, 155)
        assertTrue(h.voices.none { it.kind == CueKind.RANGE })
        e.onHr(9_000, 155)
        assertEquals(1, h.voices.count { it.kind == CueKind.RANGE })
    }

    @Test
    fun bandLossRetainsHrAlertGapAcrossReconnect() {
        val h = SessionHarness(Plans.freeHr())
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        for (s in 1..3) e.onHr(s * 1_000L, 155)
        assertEquals(1, h.voices.size)
        assertEquals(CueKind.RANGE, h.voices[0].kind)

        e.onBandLost(4_000)
        e.onBandReconnected(5_000)
        assertNull(e.snapshot.hrBpm)
        assertEquals(
            listOf(CueKind.RANGE, CueKind.BAND_LOST, CueKind.BAND_RECONNECTED),
            h.voices.map { it.kind },
        )

        for (s in 6..22) {
            e.onHr(s * 1_000L, 155)
            if (s == 9) assertEquals(3, h.voices.size)
        }
        assertEquals(3, h.voices.size)

        e.onHr(23_000, 155)
        assertEquals(4, h.voices.size)
        assertEquals(CueKind.RANGE, h.voices[3].kind)
        assertEquals(VoiceTexts.hrHigh(155, 152), h.voices[3].text)
    }

    // ---------- Voice / vibration configuration ----------

    @Test
    fun voiceDisabledStillVibratesAndCuesConceptuallyExist() {
        val step = Plans.step(kind = BlockType.WORK, value = 5, target = GoalTarget.HeartRate(140, 152))
        val h = SessionHarness(
            Plans.interval(listOf(step)),
            AlertConfig(voiceEnabled = false, vibrationEnabled = true, kmSplitsEnabled = false),
        )
        val e = h.newEngine()
        e.start(0)
        assertTrue(h.voices.isEmpty())
        assertEquals(listOf(VibrateKind.STEP), h.vibrations)

        e.onHr(0, 155)
        for (s in 1..3) e.onHr(s * 1_000L, 155)
        assertTrue(h.voices.isEmpty())
        assertTrue(VibrateKind.HIGH in h.vibrations)

        for (s in 4..5) e.onHr(s * 1_000L, 155)
        assertTrue(e.snapshot.planCompleted)
        assertTrue(h.voices.isEmpty())
        assertEquals(
            listOf(VibrateKind.STEP, VibrateKind.HIGH, VibrateKind.STEP, VibrateKind.COMPLETE),
            h.vibrations,
        )
    }

    @Test
    fun vibrationDisabledStillSpeaksHighAndRangeCues() {
        val h = SessionHarness(
            Plans.freeHr(),
            AlertConfig(voiceEnabled = true, vibrationEnabled = false),
        )
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        for (s in 1..3) e.onHr(s * 1_000L, 155)
        assertEquals(1, h.voices.size)
        assertEquals(CueKind.RANGE, h.voices.single().kind)
        assertTrue(h.vibrations.isEmpty())
    }

    @Test
    fun highCuesAlwaysSpeakEvenWhenBusy() {
        val step = Plans.step(kind = BlockType.WORK, value = 3)
        val h = SessionHarness(
            Plans.interval(listOf(step)),
            AlertConfig(kmSplitsEnabled = false),
            busy = true,
        )
        val e = h.newEngine()
        e.start(0)
        e.onTick(1_000)
        e.onTick(2_000)
        e.onTick(3_000)
        assertEquals(
            listOf(CueKind.STEP_START, CueKind.STEP_RESULT, CueKind.SESSION_COMPLETE),
            h.voices.map { it.kind },
        )
        assertEquals(
            listOf(VibrateKind.STEP, VibrateKind.STEP, VibrateKind.COMPLETE),
            h.vibrations,
        )
        assertEquals(VoiceTexts.stepStart(step), h.voices[0].text)
        assertEquals(VoiceTexts.stepResult("Trabajo", null, null, null, null, null), h.voices[1].text)
        assertEquals(VoiceTexts.sessionComplete(), h.voices[2].text)
    }

    @Test
    fun suppressedFirstRangeAlertStillLatchesAndCountsAsDelivered() {
        val h = SessionHarness(Plans.freeHr(), busy = true)
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        for (s in 1..62) e.onHr(s * 1_000L, 155)
        assertTrue(h.voices.isEmpty())

        h.busy = false
        e.onHr(63_000, 155)
        assertEquals(1, h.voices.size)
        assertEquals(CueKind.RANGE_REPEAT, h.voices.single().kind)
        assertEquals(VoiceTexts.hrRepeatHigh(155), h.voices.single().text)
    }

    @Test
    fun firstRangeAlertSuppressedBySameTickHighCueStillLatches() {
        val plan = Plans.free(FreeRunGoals(distanceMeters = 30, hr = GoalTarget.HeartRate(140, 152)))
        val h = SessionHarness(plan, AlertConfig(kmSplitsEnabled = false))
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 155)
        e.fixAt(0, 0.0)
        for (s in 1..3) e.fixAt(s, 10.001 * s)
        assertEquals(listOf(CueKind.GOAL), h.voices.map { it.kind })
        assertTrue(e.snapshot.distanceGoalReached)

        for (s in 4..10) e.onHr(s * 1_000L, 155)
        assertTrue(h.voices.none { it.kind == CueKind.RANGE || it.kind == CueKind.RANGE_REPEAT })
    }

    // ---------- Track points and GPS ----------

    @Test
    fun trackPointsOnlyForAcceptedFixesWithFreshHrAndNoDistanceAcrossPause() {
        val h = SessionHarness(Plans.free())
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 150)
        e.onLocation(0, Gps.latAt(0.0), Gps.START_LON, 1_200.0, 8f)
        e.onLocation(1_000, Gps.latAt(3.0), Gps.START_LON, 1_201.0, 5f)
        assertTrue(e.snapshot.gpsHasFix)
        assertEquals(2, h.trackPoints.size)
        val first = h.trackPoints[0]
        assertEquals(
            TrackPointRecord(
                timeMs = 0,
                latitude = Gps.START_LAT,
                longitude = Gps.START_LON,
                elevationM = 1_200.0,
                accuracyM = 8f,
                distanceMeters = 0.0,
                activeTimeMs = 0,
                heartRate = 150,
                stepIndex = null,
            ),
            first,
        )
        val second = h.trackPoints[1]
        assertEquals(1_000, second.timeMs)
        assertEquals(3.0, second.distanceMeters, 0.05)
        assertEquals(1_000, second.activeTimeMs)
        assertEquals(150, second.heartRate)
        assertEquals(1_201.0, second.elevationM)
        assertEquals(5f, second.accuracyM)

        // Rejected accuracy and rejected jump produce no track points.
        e.onLocation(2_000, Gps.latAt(6.0), Gps.START_LON, null, 50f)
        e.onLocation(3_000, Gps.latAt(100.0), Gps.START_LON, null, 5f)
        assertEquals(2, h.trackPoints.size)
        assertEquals(3_000, e.snapshot.activeTimeMs)

        e.pause(3_500)
        assertEquals(SessionStatus.PAUSED, e.snapshot.status)
        assertTrue(e.snapshot.gpsHasFix)
        assertNull(e.snapshot.currentPaceSecPerKm)
        val activeAtPause = e.snapshot.activeTimeMs
        e.onLocation(4_000, Gps.latAt(110.0), Gps.START_LON, null, 5f)
        assertEquals(2, h.trackPoints.size)
        assertEquals(activeAtPause, e.snapshot.activeTimeMs)

        e.resume(10_000)
        assertTrue(e.snapshot.gpsHasFix)
        assertNull(e.snapshot.currentPaceSecPerKm)
        e.onLocation(11_000, Gps.latAt(110.0), Gps.START_LON, 1_100.0, 4f)
        val afterResume = h.trackPoints.last()
        assertEquals(11_000, afterResume.timeMs)
        assertEquals(3.0, afterResume.distanceMeters, 0.05)
        assertEquals(activeAtPause + 1_000, afterResume.activeTimeMs)
        assertNull(afterResume.heartRate) // HR sample from t=0 is stale at 11 s
        assertNull(afterResume.stepIndex)

        // Pace stays null until the 8 s / 20 m post-resume window is valid.
        for (s in 12..18) {
            e.onLocation(s * 1_000L, Gps.latAt(110.0 + 3.0 * (s - 11)), Gps.START_LON, null, 5f)
        }
        assertNull(e.snapshot.currentPaceSecPerKm)
        e.onLocation(19_000, Gps.latAt(110.0 + 24.0), Gps.START_LON, null, 5f)
        assertEquals(333, e.snapshot.currentPaceSecPerKm)
        assertEquals(27.0, e.snapshot.distanceMeters, 0.1)
    }

    // ---------- Checkpoint / restore / serialization ----------

    @Test
    fun pausedCheckpointRoundTripRestoresIdenticallyAndContinuesToSameSummary() {
        val steps = listOf(
            Plans.step(kind = BlockType.WARMUP, value = 10),
            Plans.step(kind = BlockType.WORK, value = 20, repetition = 1, repetitions = 1, target = GoalTarget.Pace(350, 365), hrCheckLow = 140, hrCheckHigh = 150),
            Plans.step(kind = BlockType.REST, value = 10, repetition = 1, repetitions = 1),
            Plans.step(kind = BlockType.WORK, value = 20, repetition = 2, repetitions = 2, target = GoalTarget.HeartRate(140, 152)),
        )
        val plan = Plans.interval(steps, id = "cp-1", title = "Checkpoint")
        val config = AlertConfig(kmSplitsEnabled = false)

        fun runToEnd(engine: SessionEngine, fromWallSecond: Int, activeSecondsAtStart: Int) {
            var activeSeconds = activeSecondsAtStart
            for (wallSec in fromWallSecond..75) {
                activeSeconds++
                engine.onHr(wallSec * 1_000L, 145)
                engine.fixAt(wallSec, 2.8 * activeSeconds)
                engine.onTick(wallSec * 1_000L)
            }
            assertTrue(engine.snapshot.planCompleted)
            engine.finish(75_000)
        }

        val refHarness = SessionHarness(plan, config)
        val ref = refHarness.newEngine()
        ref.start(0)
        for (s in 1..5) {
            ref.onHr(s * 1_000L, 145)
            ref.fixAt(s, 2.8 * s)
            ref.onTick(s * 1_000L)
        }
        ref.pause(5_000)
        ref.resume(20_000)
        runToEnd(ref, 21, 5)
        val expectedSummary = refHarness.summaries.single()

        val cpHarness = SessionHarness(plan, config)
        val original = cpHarness.newEngine()
        original.start(0)
        for (s in 1..5) {
            original.onHr(s * 1_000L, 145)
            original.fixAt(s, 2.8 * s)
            original.onTick(s * 1_000L)
        }
        original.pause(5_000)
        val pausedSnapshot = original.snapshot
        assertEquals(SessionStatus.PAUSED, pausedSnapshot.status)
        assertEquals(5_000, pausedSnapshot.activeTimeMs)
        assertEquals(5_000L, pausedSnapshot.activeStep!!.remainingMs)

        val checkpoint = original.checkpoint(5_000)
        assertEquals(5_000, checkpoint.activeTimeMs)
        assertEquals(SessionStatus.PAUSED, checkpoint.status)
        val json = Json.encodeToString(checkpoint)
        val decodedCheckpoint = Json.decodeFromString<EngineCheckpoint>(json)
        assertEquals(checkpoint, decodedCheckpoint)

        // Snapshot and summary round-trip too.
        assertEquals(pausedSnapshot, Json.decodeFromString<SessionSnapshot>(Json.encodeToString(pausedSnapshot)))
        assertEquals(expectedSummary, Json.decodeFromString<SessionSummary>(Json.encodeToString(expectedSummary)))
        val pacedSnapshot = refHarness.states.first { it.activeStep?.target is GoalTarget.Pace }
        assertEquals(pacedSnapshot, Json.decodeFromString<SessionSnapshot>(Json.encodeToString(pacedSnapshot)))

        val restoredHarness = SessionHarness(plan, config)
        val restored = restoredHarness.newEngine(decodedCheckpoint)
        assertTrue(restoredHarness.voices.isEmpty())
        assertTrue(restoredHarness.summaries.isEmpty())
        assertTrue(restoredHarness.states.isEmpty())
        assertEquals(pausedSnapshot, restored.snapshot)
        assertEquals(5_000L, restored.snapshot.activeStep!!.remainingMs)

        restored.resume(20_000)
        runToEnd(restored, 21, 5)
        assertEquals(SessionStatus.FINISHED, restored.snapshot.status)
        assertEquals(1, restoredHarness.summaries.size)
        assertEquals(expectedSummary, restoredHarness.summaries.single())
    }

    @Test
    fun runningCheckpointRestoreDoesNotCreditDeadProcessGapOrReemitCues() {
        val step = Plans.step(kind = BlockType.WORK, value = 60)
        val plan = Plans.interval(listOf(step), id = "run-cp")
        val h = SessionHarness(plan, AlertConfig(kmSplitsEnabled = false))
        val e = h.newEngine()
        e.start(3_000)
        e.onTick(6_000)
        e.onHr(6_000, 150)
        val checkpoint = e.checkpoint(8_000)
        assertEquals(5_000, checkpoint.activeTimeMs)
        assertEquals(5_000, e.snapshot.activeTimeMs)
        assertEquals(SessionStatus.RUNNING, checkpoint.status)

        val decoded = Json.decodeFromString<EngineCheckpoint>(Json.encodeToString(checkpoint))
        val h2 = SessionHarness(plan, AlertConfig(kmSplitsEnabled = false))
        val restored = h2.newEngine(decoded)
        assertTrue(h2.voices.isEmpty())
        assertTrue(h2.summaries.isEmpty())
        assertTrue(h2.states.isEmpty())
        assertEquals(SessionStatus.RUNNING, restored.snapshot.status)
        assertEquals(3_000, restored.snapshot.startedAtMs)
        assertEquals(5_000, restored.snapshot.activeTimeMs)
        assertEquals(0, restored.snapshot.activeStep!!.index)
        assertEquals(55_000L, restored.snapshot.activeStep!!.remainingMs)
        assertNull(restored.snapshot.hrBpm)

        // Dead process gap between 8 s and 100 s must not be credited.
        restored.onTick(100_000)
        assertEquals(5_000, restored.snapshot.activeTimeMs)
        assertEquals(55_000L, restored.snapshot.activeStep!!.remainingMs)
        assertTrue(h2.voices.isEmpty())

        restored.onTick(101_000)
        assertEquals(6_000, restored.snapshot.activeTimeMs)
        assertEquals(54_000L, restored.snapshot.activeStep!!.remainingMs)
        assertTrue(h2.voices.isEmpty())

        restored.finish(101_000)
        val summary = h2.summaries.single()
        assertEquals(6_000, summary.activeTimeMs)
        assertEquals(1, summary.steps.size)
    }

    // ---------- HR stats, averages, invalid input ----------

    @Test
    fun invalidHrSamplesIgnoredAndAcceptedSamplesAveragedAndMaxed() {
        val h = SessionHarness(Plans.free())
        val e = h.newEngine()
        e.start(0)
        e.onHr(0, 0)
        e.onHr(0, 251)
        e.onHr(0, -5)
        assertNull(e.snapshot.hrBpm)
        e.onHr(0, 150)
        e.onHr(1_000, 170)
        e.onHr(2_000, 160)
        e.finish(2_000)

        val summary = h.summaries.single()
        assertEquals(160, summary.avgHr)
        assertEquals(170, summary.maxHr)
        assertEquals(2_000, summary.activeTimeMs)
    }

    // ---------- Cadence ----------

    /** Ticks once per second in [seconds], feeding steps at [spm] in between. */
    private fun SessionEngine.runAtCadence(seconds: IntRange, spm: Int, clock: StepClock) {
        for (s in seconds) {
            val now = s * 1_000L
            while (clock.nextMs <= now) {
                onStep(clock.nextMs)
                clock.nextMs += 60_000L / spm
            }
            onTick(now)
        }
    }

    private class StepClock(var nextMs: Long = 0L)

    @Test
    fun cadenceIsShownAveragedPerStepAndStoredInTrackPoints() {
        val h = SessionHarness(
            Plans.interval(
                listOf(
                    Plans.step(value = 30),
                    Plans.step(kind = BlockType.REST, value = 30),
                ),
            ),
        )
        val e = h.newEngine()
        val clock = StepClock()
        e.start(0)
        e.runAtCadence(1..30, 200, clock)
        assertEquals(200, e.snapshot.cadenceSpm)
        e.fixAt(30, 0.0)
        assertEquals(200, h.trackPoints.last().cadence)
        e.runAtCadence(31..60, 120, clock)
        e.finish(60_000)

        val summary = h.summaries.single()
        assertEquals(200, summary.steps[0].avgCadence)
        assertTrue(summary.steps[1].avgCadence!! in 120..140)
        assertTrue(summary.avgCadence!! in 155..175)
    }

    @Test
    fun cadenceIsNullWithoutStepsAndAfterPausing() {
        val h = SessionHarness(Plans.free())
        val e = h.newEngine()
        val clock = StepClock()
        e.start(0)
        e.onTick(5_000)
        assertNull(e.snapshot.cadenceSpm)
        clock.nextMs = 5_000
        e.runAtCadence(6..20, 150, clock)
        assertEquals(150, e.snapshot.cadenceSpm)
        e.pause(20_000)
        e.onStep(20_300)
        assertNull(e.snapshot.cadenceSpm)
        e.resume(21_000)
        e.onTick(22_000)
        assertNull(e.snapshot.cadenceSpm)
    }

    @Test
    fun lowCadenceAlertsWhileRunningButNotWhenWalkingOrDisabled() {
        fun voicesAt(spm: Int, minimum: Int?): List<String> {
            val h = SessionHarness(Plans.free(), AlertConfig(minCadenceSpm = minimum, repeatIntervalMs = 0))
            val e = h.newEngine()
            e.start(0)
            e.runAtCadence(1..40, spm, StepClock())
            return h.voices.map { it.text }
        }

        assertEquals(listOf(VoiceTexts.cadenceLow(150, 170)), voicesAt(150, 170))
        assertTrue(voicesAt(200, 170).isEmpty())
        assertTrue(voicesAt(100, 170).isEmpty())
        assertTrue(voicesAt(150, null).isEmpty())
    }

    @Test
    fun lowCadenceAlertIsSilentDuringRest() {
        val h = SessionHarness(
            Plans.interval(listOf(Plans.step(kind = BlockType.REST, value = 60))),
            AlertConfig(minCadenceSpm = 170),
        )
        val e = h.newEngine()
        e.start(0)
        h.voices.clear()
        e.runAtCadence(1..40, 150, StepClock())
        assertTrue(h.voices.isEmpty())
    }

    @Test
    fun cadenceAveragesSurviveARestore() {
        val h = SessionHarness(Plans.free())
        val e = h.newEngine()
        e.start(0)
        e.runAtCadence(1..30, 150, StepClock())
        val saved = Json.decodeFromString<EngineCheckpoint>(Json.encodeToString(e.checkpoint(30_000)))

        val restored = h.newEngine(saved)
        restored.onTick(60_000)
        restored.finish(61_000)
        assertEquals(150, h.summaries.single().avgCadence)
    }

    @Test
    fun kilometreSplitCarriesItsOwnCadence() {
        val h = SessionHarness(Plans.free())
        val e = h.newEngine()
        val clock = StepClock()
        e.start(0)
        for (s in 0..400) {
            e.runAtCadence(s..s, if (s <= 200) 150 else 200, clock)
            e.fixAt(s, s * 5.0)
        }
        val splitTexts = h.voices.filter { it.kind == CueKind.SPLIT }.map { it.text }
        assertTrue(splitTexts[0], splitTexts[0].endsWith("cadencia 150."))
        e.finish(401_000)
        val splits = h.summaries.single().splits
        assertEquals(150, splits[0].avgCadence)
        assertTrue(splits[1].avgCadence!! in 197..200)
    }
}
