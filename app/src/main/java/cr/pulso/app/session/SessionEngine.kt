package cr.pulso.app.session

import cr.pulso.app.cadence.CadenceTotals
import cr.pulso.app.cadence.CadenceTracker
import cr.pulso.app.core.model.ActiveStep
import cr.pulso.app.core.model.AlertConfig
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.FreeGoalsResult
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.HrCheckStatus
import cr.pulso.app.core.model.KilometerSplit
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.RangeStats
import cr.pulso.app.core.model.RepResult
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionSnapshot
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.StepResult
import cr.pulso.app.core.model.StepSpec
import cr.pulso.app.core.model.TrackPointRecord
import cr.pulso.app.core.model.Treadmill
import cr.pulso.app.location.StillnessDetector
import cr.pulso.app.location.TrackProcessor
import cr.pulso.app.voice.VoiceTexts
import cr.pulso.app.workout.StepLabels

class SessionEngine(
    val plan: SessionPlan,
    private val config: AlertConfig,
    private val listener: SessionListener,
    private val speechBusy: () -> Boolean = { false },
    checkpoint: EngineCheckpoint? = null,
) {
    private val steps = plan.steps
    private val trackProcessor = TrackProcessor()
    private val cadenceTracker = CadenceTracker()

    private val stillness = StillnessDetector()

    private var status: SessionStatus = SessionStatus.RUNNING
    private var autoPaused: Boolean = false
    /** Last second already beeped in the current step. */
    private var lastCountdownSec: Int = Int.MAX_VALUE
    private var started: Boolean = false
    private var summaryDelivered: Boolean = false
    private var startedAtMs: Long = 0L
    private var endedAtMs: Long = 0L
    private var activeTimeMs: Long = 0L
    private var pausedMs: Long = 0L
    private var pausedAtMs: Long? = null
    private var lastEvalWallMs: Long = 0L
    private var logicalNowMs: Long = 0L
    private var restoredPendingBase: Boolean = false

    private var distanceMeters: Double = 0.0
    private var gpsHasFix: Boolean = false

    private var stepIndex: Int = -1
    private var stepActiveMs: Long = 0L
    private var stepStartDistanceMeters: Double = 0.0
    private var stepHrSum: Long = 0L
    private var stepHrCount: Int = 0
    private var stepHrMax: Int? = null
    private var stepBelowLowMs: Long = 0L
    private var stepInRangeMs: Long = 0L
    private var stepAboveHighMs: Long = 0L
    private val completedSteps = mutableListOf<StepResult>()
    private val splits = mutableListOf<KilometerSplit>()

    private var distanceGoalReached: Boolean = false
    private var freePaceBelowMs: Long = 0L
    private var freePaceInRangeMs: Long = 0L
    private var freePaceAboveMs: Long = 0L
    private var freeHrBelowMs: Long = 0L
    private var freeHrInRangeMs: Long = 0L
    private var freeHrAboveMs: Long = 0L

    private var sessionHrSum: Long = 0L
    private var sessionHrCount: Int = 0
    private var sessionHrMax: Int? = null
    private var sessionCadence = CadenceTotals()
    private var stepCadence = CadenceTotals()
    private var splitCadence = CadenceTotals()
    /** Current belt speed; null outdoors, where distance and pace come from GPS. */
    private var treadmillSpeedKmh: Double? = plan.treadmillSpeedKmh?.let(Treadmill::normalize)
    private val treadmillBlockSpeeds = mutableMapOf<String, Double>()
    private var lastTreadmillPointMs: Long? = null
    private var skippedAny: Boolean = false
    private var finishedByCompletion: Boolean = false

    private var bandLost: Boolean = false
    private var lastHrBpm: Int? = null
    private var lastHrTimeMs: Long? = null
    private var hrAlert: RangeAlertTracker? = null
    private var paceAlert: RangeAlertTracker? = null
    private var cadenceAlert: RangeAlertTracker? = null
    private var hrLastAlertAtMs: Long? = null
    private var paceLastAlertAtMs: Long? = null
    private var cadenceLastAlertAtMs: Long? = null
    private var lastHighCueAtMs: Long? = null

    private val pendingCues = mutableListOf<PendingCue>()
    private lateinit var currentSnapshot: SessionSnapshot

    private data class PendingCue(val cue: VoiceCue, val vibrate: VibrateKind?)

    init {
        if (checkpoint != null) {
            restoreFrom(checkpoint)
        } else {
            status = SessionStatus.RUNNING
            stepIndex = if (plan.mode == SessionMode.INTERVAL && steps.isNotEmpty()) 0 else -1
        }
        currentSnapshot = buildSnapshot(logicalNowMs)
    }

    val snapshot: SessionSnapshot
        get() = currentSnapshot

    /**
     * True once every planned step is done (or skipped). The session then keeps recording as a
     * free run, with no active step (stepIndex is one past the last one), until it is finished.
     */
    private val planCompleted: Boolean
        get() = plan.mode == SessionMode.INTERVAL && steps.isNotEmpty() && stepIndex >= steps.size

    private fun restoreFrom(cp: EngineCheckpoint) {
        started = true
        status = cp.status
        summaryDelivered = cp.status == SessionStatus.FINISHED
        startedAtMs = cp.startedAtMs
        endedAtMs = if (cp.status == SessionStatus.FINISHED) cp.lastWallMs else 0L
        activeTimeMs = cp.activeTimeMs
        pausedMs = cp.pausedMs
        pausedAtMs = cp.pausedAtMs
        autoPaused = cp.autoPaused && cp.status == SessionStatus.PAUSED
        lastEvalWallMs = cp.lastWallMs
        logicalNowMs = cp.lastWallMs
        restoredPendingBase = cp.status == SessionStatus.RUNNING
        distanceMeters = cp.distanceMeters
        gpsHasFix = cp.gpsHasFix
        stepIndex = if (plan.mode == SessionMode.INTERVAL) cp.stepIndex else -1
        stepActiveMs = cp.stepActiveMs
        stepStartDistanceMeters = cp.stepStartDistanceMeters
        stepHrSum = cp.stepHrSum
        stepHrCount = cp.stepHrCount
        stepHrMax = cp.stepHrMax
        stepBelowLowMs = cp.stepBelowLowMs
        stepInRangeMs = cp.stepInRangeMs
        stepAboveHighMs = cp.stepAboveHighMs
        completedSteps.addAll(cp.completedSteps)
        splits.addAll(cp.splits)
        distanceGoalReached = cp.distanceGoalReached
        freePaceBelowMs = cp.freePaceBelowLowMs
        freePaceInRangeMs = cp.freePaceInRangeMs
        freePaceAboveMs = cp.freePaceAboveHighMs
        freeHrBelowMs = cp.freeHrBelowLowMs
        freeHrInRangeMs = cp.freeHrInRangeMs
        freeHrAboveMs = cp.freeHrAboveHighMs
        sessionHrSum = cp.sessionHrSum
        sessionHrCount = cp.sessionHrCount
        sessionHrMax = cp.sessionHrMax
        skippedAny = cp.skippedAny
        finishedByCompletion = cp.finishedByCompletion
        sessionCadence = cp.sessionCadence
        stepCadence = cp.stepCadence
        splitCadence = cp.splitCadence
        if (plan.treadmillSpeedKmh != null) {
            treadmillSpeedKmh = cp.treadmillSpeedKmh ?: treadmillSpeedKmh
            treadmillBlockSpeeds.putAll(cp.treadmillBlockSpeeds)
        }
        resetAlertTrackers()
    }

    // ---------- Public API ----------

    fun start(nowMs: Long) {
        if (started) return
        started = true
        status = SessionStatus.RUNNING
        startedAtMs = nowMs
        lastEvalWallMs = nowMs
        logicalNowMs = nowMs
        restoredPendingBase = false
        stillness.restart(nowMs)
        if (plan.mode == SessionMode.INTERVAL && steps.isNotEmpty()) {
            stepIndex = 0
            queueStepStartCue(steps[0])
            treadmillSpeedKmh = treadmillSpeedFor(steps[0])
        }
        flushCues(nowMs)
        publishState()
    }

    fun onHr(nowMs: Long, bpm: Int) {
        if (!started || status != SessionStatus.RUNNING) return
        beginRunningEvaluation(nowMs)
        if (bpm in 1..250) {
            lastHrBpm = bpm
            lastHrTimeMs = nowMs
            sessionHrSum += bpm
            sessionHrCount++
            sessionHrMax = maxOf(sessionHrMax ?: bpm, bpm)
            if (plan.mode == SessionMode.INTERVAL && stepIndex in steps.indices) {
                stepHrSum += bpm
                stepHrCount++
                stepHrMax = maxOf(stepHrMax ?: bpm, bpm)
            }
        }
        evaluateAlerts(nowMs)
        evaluateStepBoundary(nowMs)
        completeEvaluation(nowMs)
    }

    /** Records one step; it is evaluated with the next tick, sensor or location update. */
    fun onStep(timeMs: Long) {
        if (!started || (status != SessionStatus.RUNNING && !autoPaused)) return
        stillness.onStep(timeMs)
        if (autoPaused) resumeIfMoving(timeMs) else cadenceTracker.addStep(timeMs)
    }

    fun onLocation(
        nowMs: Long,
        latitude: Double,
        longitude: Double,
        elevationM: Double?,
        accuracyM: Float,
        speedMps: Float? = null,
        speedAccuracyMps: Float? = null,
    ) {
        if (!started || (status != SessionStatus.RUNNING && !autoPaused)) return
        stillness.onFix(nowMs, latitude, longitude, accuracyM, speedMps, speedAccuracyMps)
        if (autoPaused && !resumeIfMoving(nowMs)) return
        beginRunningEvaluation(nowMs)
        val outcome = trackProcessor.addFix(
            nowMs,
            latitude,
            longitude,
            accuracyM,
            speedMps,
            speedAccuracyMps,
        )
        if (outcome.accepted) {
            gpsHasFix = true
            distanceMeters += outcome.distanceDeltaMeters
            listener.onTrackPoint(
                TrackPointRecord(
                    timeMs = nowMs,
                    latitude = latitude,
                    longitude = longitude,
                    elevationM = elevationM,
                    accuracyM = accuracyM,
                    distanceMeters = distanceMeters,
                    activeTimeMs = activeTimeMs,
                    heartRate = freshHrAt(nowMs),
                    stepIndex = currentStepIndexOrNull(),
                    cadence = cadenceTracker.cadenceAt(nowMs),
                ),
            )
            recordSplits(nowMs)
            evaluateDistanceGoal(nowMs)
        }
        evaluateAlerts(nowMs)
        evaluateStepBoundary(nowMs)
        completeEvaluation(nowMs)
    }

    fun onTick(nowMs: Long) {
        if (!started || status != SessionStatus.RUNNING) return
        beginRunningEvaluation(nowMs)
        recordTreadmillProgress(nowMs)
        evaluateAlerts(nowMs)
        evaluateStepBoundary(nowMs)
        evaluateStepCountdown(nowMs)
        evaluateAutoPause(nowMs)
        completeEvaluation(nowMs)
    }

    /** Changes the belt speed from now on; ignored outdoors. */
    fun adjustTreadmillSpeed(nowMs: Long, deltaKmh: Double) {
        if (!started || status == SessionStatus.FINISHED || treadmillSpeedKmh == null) return
        if (status == SessionStatus.RUNNING) beginRunningEvaluation(nowMs)
        val speed = Treadmill.normalize((treadmillSpeedKmh ?: return) + deltaKmh)
        treadmillSpeedKmh = speed
        steps.getOrNull(stepIndex)?.let { treadmillBlockSpeeds[treadmillKey(it)] = speed }
        publishState()
    }

    fun pause(nowMs: Long) {
        if (!started || status != SessionStatus.RUNNING) return
        beginRunningEvaluation(nowMs)
        status = SessionStatus.PAUSED
        autoPaused = false
        pausedAtMs = nowMs
        resetAlertTrackers()
        lastHrBpm = null
        lastHrTimeMs = null
        trackProcessor.resetAnchor()
        cadenceTracker.reset()
        publishState()
    }

    fun resume(nowMs: Long) {
        if (!started || status != SessionStatus.PAUSED) return
        val pausedAt = pausedAtMs
        if (pausedAt != null) pausedMs += maxOf(0L, nowMs - pausedAt)
        pausedAtMs = null
        autoPaused = false
        stillness.restart(nowMs)
        status = SessionStatus.RUNNING
        lastEvalWallMs = nowMs
        logicalNowMs = nowMs
        restoredPendingBase = false
        resetAlertTrackers()
        trackProcessor.resetAnchor()
        cadenceTracker.reset()
        publishState()
    }

    fun skip(nowMs: Long) {
        if (!started || status != SessionStatus.RUNNING) return
        if (plan.mode != SessionMode.INTERVAL || stepIndex !in steps.indices) return
        beginRunningEvaluation(nowMs)
        val result = buildStepResult(skipped = true, nowMs = nowMs)
        completedSteps += result
        skippedAny = true
        if (stepIndex == steps.lastIndex) {
            continueAsFreeRun(byCompletion = false)
        } else {
            val nextStep = steps[stepIndex + 1]
            queueStepStartCue(nextStep)
            resetForNextStep(stepIndex + 1)
        }
        completeEvaluation(nowMs)
    }

    fun finish(nowMs: Long) {
        if (!started || status == SessionStatus.FINISHED) return
        if (status == SessionStatus.RUNNING) {
            beginRunningEvaluation(nowMs)
            recordTreadmillProgress(nowMs)
        } else {
            logicalNowMs = nowMs
            val pausedAt = pausedAtMs
            if (pausedAt != null) pausedMs += maxOf(0L, nowMs - pausedAt)
            pausedAtMs = null
        }
        if (plan.mode == SessionMode.INTERVAL && stepIndex in steps.indices) {
            completedSteps += buildStepResult(skipped = false, nowMs = nowMs)
        }
        status = SessionStatus.FINISHED
        autoPaused = false
        endedAtMs = nowMs
        if (!planCompleted) finishedByCompletion = false
        completeEvaluation(nowMs)
    }

    fun onBandLost(nowMs: Long) {
        if (!started || status == SessionStatus.FINISHED || bandLost) return
        if (status == SessionStatus.RUNNING) {
            beginRunningEvaluation(nowMs)
        } else {
            logicalNowMs = nowMs
        }
        bandLost = true
        lastHrBpm = null
        lastHrTimeMs = null
        hrAlert?.resetLatchAndConfirm()
        queueCue(
            VoiceCue(VoiceTexts.bandLost(), CuePriority.HIGH, CueKind.BAND_LOST),
            VibrateKind.SENSOR,
        )
        completeEvaluation(nowMs)
    }

    fun onBandReconnected(nowMs: Long) {
        if (!started || status == SessionStatus.FINISHED || !bandLost) return
        if (status == SessionStatus.RUNNING) {
            beginRunningEvaluation(nowMs)
        } else {
            logicalNowMs = nowMs
        }
        bandLost = false
        queueCue(
            VoiceCue(VoiceTexts.bandReconnected(), CuePriority.HIGH, CueKind.BAND_RECONNECTED),
            VibrateKind.SENSOR,
        )
        completeEvaluation(nowMs)
    }

    fun checkpoint(nowMs: Long): EngineCheckpoint {
        if (started && status == SessionStatus.RUNNING) {
            val delta = beginRunningEvaluation(nowMs)
            if (delta > 0) publishState() else currentSnapshot = buildSnapshot(logicalNowMs)
        } else {
            logicalNowMs = nowMs
        }
        return buildCheckpoint(nowMs)
    }

    // ---------- Evaluation core ----------

    private fun beginRunningEvaluation(nowMs: Long): Long {
        logicalNowMs = nowMs
        if (restoredPendingBase) {
            lastEvalWallMs = nowMs
            restoredPendingBase = false
            return 0L
        }
        val delta = maxOf(0L, nowMs - lastEvalWallMs)
        if (delta > 0L) creditActive(delta, nowMs)
        lastEvalWallMs = maxOf(lastEvalWallMs, nowMs)
        return delta
    }

    private fun creditActive(deltaMs: Long, nowMs: Long) {
        activeTimeMs += deltaMs
        treadmillSpeedKmh?.let { distanceMeters += it / 3_600.0 * deltaMs }
        val hr = freshHrAt(nowMs)
        val pace = currentPace(nowMs)
        cadenceTracker.cadenceAt(nowMs)?.let { spm ->
            sessionCadence = sessionCadence.plus(spm, deltaMs)
            stepCadence = stepCadence.plus(spm, deltaMs)
            splitCadence = splitCadence.plus(spm, deltaMs)
        }
        if (plan.mode == SessionMode.INTERVAL) {
            stepActiveMs += deltaMs
            when (val target = steps.getOrNull(stepIndex)?.target) {
                is GoalTarget.HeartRate ->
                    addRangeBucket(hr, target.lowBpm, target.highBpm, deltaMs, free = false)
                is GoalTarget.Pace ->
                    addPaceBucket(pace, target.lowSecPerKm, target.highSecPerKm, deltaMs, free = false)
                else -> Unit
            }
        } else {
            val goals = plan.freeGoals
            val hrGoal = goals?.hr
            if (hrGoal != null) {
                addRangeBucket(hr, hrGoal.lowBpm, hrGoal.highBpm, deltaMs, free = true)
            }
            val paceGoal = goals?.pace
            if (paceGoal != null) {
                addPaceBucket(pace, paceGoal.lowSecPerKm, paceGoal.highSecPerKm, deltaMs, free = true)
            }
        }
    }

    private fun addRangeBucket(value: Int?, low: Int, high: Int, deltaMs: Long, free: Boolean) {
        if (value == null) return
        val below = value < low
        val above = value > high
        if (free) {
            when {
                below -> freeHrBelowMs += deltaMs
                above -> freeHrAboveMs += deltaMs
                else -> freeHrInRangeMs += deltaMs
            }
        } else {
            when {
                below -> stepBelowLowMs += deltaMs
                above -> stepAboveHighMs += deltaMs
                else -> stepInRangeMs += deltaMs
            }
        }
    }

    private fun addPaceBucket(pace: Int?, low: Int, high: Int, deltaMs: Long, free: Boolean) {
        if (pace == null) return
        val below = pace < low
        val above = pace > high
        if (free) {
            when {
                below -> freePaceBelowMs += deltaMs
                above -> freePaceAboveMs += deltaMs
                else -> freePaceInRangeMs += deltaMs
            }
        } else {
            when {
                below -> stepBelowLowMs += deltaMs
                above -> stepAboveHighMs += deltaMs
                else -> stepInRangeMs += deltaMs
            }
        }
    }

    private fun currentPace(nowMs: Long): Int? =
        treadmillSpeedKmh?.let(Treadmill::paceSecPerKm) ?: trackProcessor.smoothedPace(nowMs)

    /** What GPS fixes trigger outdoors: one track point per second, splits and distance goal. */
    private fun recordTreadmillProgress(nowMs: Long) {
        if (treadmillSpeedKmh == null) return
        val last = lastTreadmillPointMs
        if (last == null || nowMs - last >= TREADMILL_POINT_INTERVAL_MS || nowMs < last) {
            lastTreadmillPointMs = nowMs
            listener.onTrackPoint(
                TrackPointRecord(
                    timeMs = nowMs,
                    latitude = null,
                    longitude = null,
                    elevationM = null,
                    accuracyM = 0f,
                    distanceMeters = distanceMeters,
                    activeTimeMs = activeTimeMs,
                    heartRate = freshHrAt(nowMs),
                    stepIndex = currentStepIndexOrNull(),
                    cadence = cadenceTracker.cadenceAt(nowMs),
                ),
            )
        }
        recordSplits(nowMs)
        evaluateDistanceGoal(nowMs)
    }

    /** The speed last set in the same block, else the one its pace target implies, else unchanged. */
    private fun treadmillSpeedFor(step: StepSpec): Double? {
        val current = treadmillSpeedKmh ?: return null
        return treadmillBlockSpeeds[treadmillKey(step)]
            ?: (step.target as? GoalTarget.Pace)?.let(Treadmill::speedForPace)
            ?: current
    }

    private fun treadmillKey(step: StepSpec): String = "${step.blockIndex}:${step.kind}"

    /** Standing still is expected in a rest, and a treadmill has no GPS to tell. */
    private fun evaluateAutoPause(nowMs: Long) {
        if (!config.autoPauseEnabled || treadmillSpeedKmh != null) return
        if (status != SessionStatus.RUNNING) return
        if (steps.getOrNull(stepIndex)?.kind == BlockType.REST) return
        if (stillness.stillForMs(nowMs) < AUTO_PAUSE_MS) return
        pause(nowMs)
        autoPaused = true
        queueCue(VoiceCue(VoiceTexts.autoPaused(), CuePriority.HIGH, CueKind.AUTO_PAUSE), VibrateKind.SENSOR)
    }

    private fun resumeIfMoving(nowMs: Long): Boolean {
        val pausedAt = pausedAtMs ?: return false
        if (!stillness.movedAfter(pausedAt)) return false
        resume(maxOf(nowMs, pausedAt))
        queueCue(VoiceCue(VoiceTexts.autoResumed(), CuePriority.HIGH, CueKind.AUTO_PAUSE), VibrateKind.SENSOR)
        completeEvaluation(nowMs)
        return true
    }

    /** Beeps at 3, 2 and 1 s from the end; for distance steps the time left comes from the pace. */
    private fun evaluateStepCountdown(nowMs: Long) {
        if (!config.stepCountdownEnabled || status != SessionStatus.RUNNING) return
        val step = steps.getOrNull(stepIndex) ?: return
        val remainingMs = when (step.measure) {
            Measure.TIME -> step.value * 1_000.0 - stepActiveMs
            Measure.DISTANCE -> {
                val pace = currentPace(nowMs) ?: return
                // Seconds per kilometre are also milliseconds per metre.
                (step.value - (distanceMeters - stepStartDistanceMeters)) * pace
            }
        }
        val seconds = Math.ceil(remainingMs / 1_000.0).toInt()
        if (seconds !in 1..STEP_COUNTDOWN_SEC || seconds >= lastCountdownSec) return
        lastCountdownSec = seconds
        listener.onBeep(BeepKind.SHORT)
    }

    private fun freshHrAt(nowMs: Long): Int? {
        val bpm = lastHrBpm ?: return null
        val time = lastHrTimeMs ?: return null
        return if (nowMs - time <= HR_STALE_MS) bpm else null
    }

    private fun evaluateAlerts(nowMs: Long) {
        val hrTarget: GoalTarget.HeartRate?
        val paceTarget: GoalTarget.Pace?
        if (plan.mode == SessionMode.INTERVAL) {
            val target = steps.getOrNull(stepIndex)?.target
            hrTarget = target as? GoalTarget.HeartRate
            paceTarget = target as? GoalTarget.Pace
        } else {
            hrTarget = plan.freeGoals?.hr
            paceTarget = plan.freeGoals?.pace
        }
        if (hrTarget != null) evaluateHrAlert(hrTarget, nowMs) else hrAlert = null
        if (paceTarget != null) evaluatePaceAlert(paceTarget, nowMs) else paceAlert = null
        evaluateCadenceAlert(nowMs)
    }

    /** Warm-up, rests and cool-down are meant to be easy, so only work and free running count. */
    private fun evaluateCadenceAlert(nowMs: Long) {
        val minimum = config.minCadenceSpm
        val step = steps.getOrNull(stepIndex)
        if (minimum == null || (step != null && step.kind != BlockType.WORK)) {
            cadenceAlert = null
            return
        }
        val tracker = cadenceAlert ?: RangeAlertTracker(
            lowBound = minimum,
            highBound = Int.MAX_VALUE,
            hysteresis = CADENCE_HYSTERESIS,
            confirmMs = CADENCE_CONFIRM_MS,
            repeatMs = config.repeatIntervalMs,
        ).also { cadenceAlert = it }
        // Below this the user is walking on purpose, not running with a low cadence.
        val cadence = cadenceTracker.cadenceAt(nowMs)?.takeIf { it >= MIN_RUNNING_CADENCE }
        val event = tracker.evaluate(cadence, nowMs, cadenceLastAlertAtMs) ?: return
        cadenceLastAlertAtMs = nowMs
        val text = if (event.repeat) {
            VoiceTexts.cadenceRepeatLow(event.value)
        } else {
            VoiceTexts.cadenceLow(event.value, minimum)
        }
        val kind = if (event.repeat) CueKind.RANGE_REPEAT else CueKind.RANGE
        queueCue(VoiceCue(text, CuePriority.NORMAL, kind), VibrateKind.LOW)
    }

    private fun evaluateHrAlert(target: GoalTarget.HeartRate, nowMs: Long) {
        var tracker = hrAlert
        if (tracker == null) {
            tracker = RangeAlertTracker(
                lowBound = target.lowBpm,
                highBound = target.highBpm,
                hysteresis = HR_HYSTERESIS,
                confirmMs = HR_CONFIRM_MS,
                repeatMs = config.repeatIntervalMs,
            )
            hrAlert = tracker
        }
        val event = tracker.evaluate(freshHrAt(nowMs), nowMs, hrLastAlertAtMs) ?: return
        hrLastAlertAtMs = nowMs
        val bpm = event.value
        val kind = if (event.repeat) CueKind.RANGE_REPEAT else CueKind.RANGE
        val text = when (event.side) {
            RangeAlertTracker.Side.LOW ->
                if (event.repeat) VoiceTexts.hrRepeatLow(bpm) else VoiceTexts.hrLow(bpm, target.lowBpm)
            RangeAlertTracker.Side.HIGH ->
                if (event.repeat) VoiceTexts.hrRepeatHigh(bpm) else VoiceTexts.hrHigh(bpm, target.highBpm)
        }
        val vibrate = if (event.side == RangeAlertTracker.Side.HIGH) VibrateKind.HIGH else VibrateKind.LOW
        queueCue(VoiceCue(text, CuePriority.NORMAL, kind), vibrate)
    }

    private fun evaluatePaceAlert(target: GoalTarget.Pace, nowMs: Long) {
        var tracker = paceAlert
        if (tracker == null) {
            tracker = RangeAlertTracker(
                lowBound = target.lowSecPerKm,
                highBound = target.highSecPerKm,
                hysteresis = PACE_HYSTERESIS,
                confirmMs = PACE_CONFIRM_MS,
                repeatMs = config.repeatIntervalMs,
            )
            paceAlert = tracker
        }
        val pace = currentPace(nowMs)
        val event = tracker.evaluate(pace, nowMs, paceLastAlertAtMs) ?: return
        paceLastAlertAtMs = nowMs
        val value = event.value
        val kind = if (event.repeat) CueKind.RANGE_REPEAT else CueKind.RANGE
        val text = when (event.side) {
            RangeAlertTracker.Side.LOW ->
                if (event.repeat) VoiceTexts.paceRepeatFast(value)
                else VoiceTexts.paceFast(value, target.lowSecPerKm, target.highSecPerKm)
            RangeAlertTracker.Side.HIGH ->
                if (event.repeat) VoiceTexts.paceRepeatSlow(value)
                else VoiceTexts.paceSlow(value, target.lowSecPerKm, target.highSecPerKm)
        }
        // Pace < low means too fast -> HIGH vibration; pace > high (slow) -> LOW vibration.
        val vibrate = if (event.side == RangeAlertTracker.Side.LOW) VibrateKind.HIGH else VibrateKind.LOW
        queueCue(VoiceCue(text, CuePriority.NORMAL, kind), vibrate)
    }

    private fun recordSplits(nowMs: Long) {
        // Summing many small belt advances can leave 1999.9999 m where 2 km were covered.
        val kmNow = ((distanceMeters + SPLIT_EPSILON_METERS) / 1000.0).toInt()
        val lastKm = splits.lastOrNull()?.kilometer ?: 0
        if (kmNow <= lastKm) return
        val hr = freshHrAt(nowMs)
        val cadence = splitCadence.averageSpm
        splitCadence = CadenceTotals()
        var cumulativeSplitTime = splits.sumOf { it.splitTimeMs }
        var lastRecorded: KilometerSplit? = null
        for (km in (lastKm + 1)..kmNow) {
            val splitTime = (activeTimeMs - cumulativeSplitTime).coerceAtLeast(0L)
            cumulativeSplitTime += splitTime
            val pace = Math.round(splitTime / 1000.0).toInt()
            val split = KilometerSplit(
                kilometer = km,
                splitTimeMs = splitTime,
                splitPaceSecPerKm = pace,
                hrAtSplit = hr,
                avgCadence = cadence,
            )
            splits += split
            lastRecorded = split
        }
        val last = lastRecorded ?: return
        if (config.kmSplitsEnabled) {
            val text = VoiceTexts.split(
                last.kilometer,
                last.splitTimeMs,
                last.splitPaceSecPerKm,
                last.hrAtSplit,
                last.avgCadence,
            )
            queueCue(VoiceCue(text, CuePriority.NORMAL, CueKind.SPLIT), vibrate = null)
        }
    }

    private fun evaluateDistanceGoal(nowMs: Long) {
        if (plan.mode != SessionMode.FREE) return
        val goalMeters = plan.freeGoals?.distanceMeters ?: return
        if (distanceGoalReached) return
        if (distanceMeters >= goalMeters.toDouble()) {
            distanceGoalReached = true
            queueCue(
                VoiceCue(VoiceTexts.goalReached(goalMeters), CuePriority.HIGH, CueKind.GOAL),
                VibrateKind.GOAL,
            )
        }
    }

    private fun evaluateStepBoundary(nowMs: Long) {
        if (status != SessionStatus.RUNNING) return
        if (plan.mode != SessionMode.INTERVAL) return
        if (stepIndex !in steps.indices) return
        val step = steps[stepIndex]
        val stepDistance = (distanceMeters - stepStartDistanceMeters).coerceAtLeast(0.0)
        val reached = when (step.measure) {
            Measure.TIME -> stepActiveMs >= step.value * 1000L
            Measure.DISTANCE -> stepDistance >= step.value.toDouble()
        }
        if (!reached) return
        if (config.stepCountdownEnabled) listener.onBeep(BeepKind.LONG)

        val result = buildStepResult(skipped = false, nowMs = nowMs)
        completedSteps += result
        if (stepIndex == steps.lastIndex) {
            if (step.kind == BlockType.WORK) {
                queueStepResultCue(step, result, nextStep = null)
            }
            continueAsFreeRun(byCompletion = true)
            return
        }

        val nextStep = steps[stepIndex + 1]
        if (step.kind == BlockType.WORK) {
            queueStepResultCue(step, result, nextStep = nextStep)
        } else {
            queueStepStartCue(nextStep)
        }
        resetForNextStep(stepIndex + 1)
    }

    private fun continueAsFreeRun(byCompletion: Boolean) {
        queueSessionCompleteCue()
        finishedByCompletion = byCompletion
        resetForNextStep(steps.size)
    }

    private fun completeEvaluation(nowMs: Long) {
        flushCues(nowMs)
        if (status == SessionStatus.FINISHED && !summaryDelivered) {
            val summary = buildSummary()
            publishState()
            summaryDelivered = true
            listener.onFinished(summary)
        } else {
            publishState()
        }
    }

    private fun resetForNextStep(nextIndex: Int) {
        stepIndex = nextIndex
        lastCountdownSec = Int.MAX_VALUE
        stillness.restart(logicalNowMs)
        steps.getOrNull(nextIndex)?.let { treadmillSpeedKmh = treadmillSpeedFor(it) }
        stepActiveMs = 0L
        stepStartDistanceMeters = distanceMeters
        stepHrSum = 0L
        stepHrCount = 0
        stepHrMax = null
        stepCadence = CadenceTotals()
        stepBelowLowMs = 0L
        stepInRangeMs = 0L
        stepAboveHighMs = 0L
        resetAlertTrackers()
    }

    private fun resetAlertTrackers() {
        hrAlert = null
        paceAlert = null
        cadenceAlert = null
    }

    // ---------- Step results / cues ----------

    private fun buildStepResult(skipped: Boolean, nowMs: Long): StepResult {
        val step = steps[stepIndex]
        val stepDistance = (distanceMeters - stepStartDistanceMeters).coerceAtLeast(0.0)
        val avgPace = if (stepDistance > 0.0) {
            Math.round(stepActiveMs.toDouble() / stepDistance).toInt()
        } else {
            null
        }
        val endHr = freshHrAt(nowMs)
        val avgHr = if (stepHrCount > 0) {
            Math.round(stepHrSum.toDouble() / stepHrCount).toInt()
        } else {
            null
        }
        val maxHr = if (stepHrCount > 0) stepHrMax else null
        val rangeStats = if (step.target is GoalTarget.Pace || step.target is GoalTarget.HeartRate) {
            RangeStats(
                belowLowMs = stepBelowLowMs,
                inRangeMs = stepInRangeMs,
                aboveHighMs = stepAboveHighMs,
            )
        } else {
            null
        }
        val repResult = if (step.kind == BlockType.WORK) {
            RepResult(
                avgPaceSecPerKm = avgPace,
                endHr = endHr,
                hrCheckStatus = hrCheckStatus(step, endHr),
            )
        } else {
            null
        }
        return StepResult(
            stepIndex = stepIndex,
            kind = step.kind,
            label = StepLabels.label(step),
            skipped = skipped,
            activeTimeMs = stepActiveMs,
            distanceMeters = stepDistance,
            avgPaceSecPerKm = avgPace,
            avgHr = avgHr,
            maxHr = maxHr,
            rangeStats = rangeStats,
            repResult = repResult,
            avgCadence = stepCadence.averageSpm,
        )
    }

    private fun hrCheckStatus(step: StepSpec, endHr: Int?): HrCheckStatus? {
        val low = step.hrCheckLow
        val high = step.hrCheckHigh
        if (low == null && high == null) return null
        if (endHr == null) return HrCheckStatus.NO_DATA
        if (low != null && endHr < low) return HrCheckStatus.BELOW
        if (high != null && endHr > high) return HrCheckStatus.ABOVE
        return HrCheckStatus.IN_RANGE
    }

    private fun queueStepResultCue(step: StepSpec, result: StepResult, nextStep: StepSpec?) {
        val nextCueText = nextStep?.let { startText(it) }
        val text = VoiceTexts.stepResult(
            stepLabel = StepLabels.label(step),
            avgPaceSecPerKm = result.avgPaceSecPerKm,
            endHr = result.repResult?.endHr,
            hrCheckLow = step.hrCheckLow,
            hrCheckHigh = step.hrCheckHigh,
            nextCueText = nextCueText,
        )
        queueCue(VoiceCue(text, CuePriority.HIGH, CueKind.STEP_RESULT), VibrateKind.STEP)
    }

    private fun queueStepStartCue(step: StepSpec) {
        queueCue(
            VoiceCue(startText(step), CuePriority.HIGH, CueKind.STEP_START),
            VibrateKind.STEP,
        )
    }

    private fun queueSessionCompleteCue() {
        queueCue(
            VoiceCue(VoiceTexts.sessionComplete(), CuePriority.HIGH, CueKind.SESSION_COMPLETE),
            VibrateKind.COMPLETE,
        )
    }

    private fun startText(step: StepSpec): String {
        val text = if (step.kind == BlockType.REST) VoiceTexts.restStart(step) else VoiceTexts.stepStart(step)
        val speed = treadmillSpeedFor(step)?.takeIf { it != treadmillSpeedKmh } ?: return text
        return "$text ${VoiceTexts.treadmillSpeed(speed)}"
    }

    private fun queueCue(cue: VoiceCue, vibrate: VibrateKind?) {
        pendingCues += PendingCue(cue, vibrate)
    }

    private fun flushCues(nowMs: Long) {
        if (pendingCues.isEmpty()) return
        val cues = pendingCues.toList()
        pendingCues.clear()
        val highInThisTick = cues.any { it.cue.priority == CuePriority.HIGH }
        for (pending in cues) {
            val cue = pending.cue
            if (cue.priority == CuePriority.HIGH) {
                if (config.voiceEnabled) listener.onVoice(cue)
                lastHighCueAtMs = nowMs
                if (config.vibrationEnabled) pending.vibrate?.let { listener.onVibrate(it) }
            } else {
                val lastHigh = lastHighCueAtMs
                val speechAllowed = !highInThisTick &&
                    (lastHigh == null || nowMs - lastHigh >= HIGH_SUPPRESSION_MS) &&
                    !speechBusy()
                if (config.voiceEnabled && speechAllowed) listener.onVoice(cue)
                if (config.vibrationEnabled) pending.vibrate?.let { listener.onVibrate(it) }
            }
        }
    }

    // ---------- Snapshot / summary / checkpoint ----------

    private fun buildSnapshot(nowMs: Long): SessionSnapshot {
        val running = status == SessionStatus.RUNNING
        val activeStep = if (plan.mode == SessionMode.INTERVAL && stepIndex in steps.indices) {
            val step = steps[stepIndex]
            val stepDistance = (distanceMeters - stepStartDistanceMeters).coerceAtLeast(0.0)
            val remainingMs = if (step.measure == Measure.TIME) {
                (step.value * 1000L - stepActiveMs).coerceAtLeast(0L)
            } else {
                null
            }
            val remainingMeters = if (step.measure == Measure.DISTANCE) {
                (step.value.toDouble() - stepDistance).coerceAtLeast(0.0)
            } else {
                null
            }
            ActiveStep(
                index = stepIndex,
                total = steps.size,
                kind = step.kind,
                repetition = step.repetition,
                repetitions = step.repetitions,
                measure = step.measure,
                value = step.value,
                target = step.target,
                remainingMs = remainingMs,
                remainingMeters = remainingMeters,
                label = StepLabels.label(step),
                nextLabel = steps.getOrNull(stepIndex + 1)?.let { StepLabels.label(it) },
            )
        } else {
            null
        }
        return SessionSnapshot(
            sessionId = plan.sessionId,
            mode = plan.mode,
            status = status,
            title = plan.title,
            startedAtMs = startedAtMs,
            activeTimeMs = activeTimeMs,
            distanceMeters = distanceMeters,
            currentPaceSecPerKm = if (running) currentPace(nowMs) else null,
            hrBpm = if (running) freshHrAt(nowMs) else null,
            activeStep = activeStep,
            freeGoals = plan.freeGoals,
            distanceGoalReached = distanceGoalReached,
            gpsHasFix = gpsHasFix,
            completedSteps = completedSteps.size,
            planCompleted = planCompleted,
            extraTimeMs = if (planCompleted) stepActiveMs else 0L,
            extraDistanceMeters = if (planCompleted) {
                (distanceMeters - stepStartDistanceMeters).coerceAtLeast(0.0)
            } else {
                0.0
            },
            cadenceSpm = if (running) cadenceTracker.cadenceAt(nowMs) else null,
            treadmillSpeedKmh = treadmillSpeedKmh,
            autoPaused = autoPaused,
        )
    }

    private fun buildSummary(): SessionSummary {
        val avgPace = if (distanceMeters > 0.0) {
            Math.round(activeTimeMs.toDouble() / distanceMeters).toInt()
        } else {
            null
        }
        val avgHr = if (sessionHrCount > 0) {
            Math.round(sessionHrSum.toDouble() / sessionHrCount).toInt()
        } else {
            null
        }
        val maxHr = if (sessionHrCount > 0) sessionHrMax else null
        val goals = plan.freeGoals
        val freeGoalsResult = if (plan.mode == SessionMode.FREE && goals != null) {
            FreeGoalsResult(
                distanceGoalMeters = goals.distanceMeters,
                distanceGoalReached = distanceGoalReached,
                paceStats = if (goals.pace != null) {
                    RangeStats(freePaceBelowMs, freePaceInRangeMs, freePaceAboveMs)
                } else {
                    null
                },
                hrStats = if (goals.hr != null) {
                    RangeStats(freeHrBelowMs, freeHrInRangeMs, freeHrAboveMs)
                } else {
                    null
                },
            )
        } else {
            null
        }
        return SessionSummary(
            sessionId = plan.sessionId,
            mode = plan.mode,
            title = plan.title,
            startedAtMs = startedAtMs,
            endedAtMs = endedAtMs,
            activeTimeMs = activeTimeMs,
            pausedMs = pausedMs,
            distanceMeters = distanceMeters,
            avgPaceSecPerKm = avgPace,
            avgHr = avgHr,
            maxHr = maxHr,
            freeGoals = freeGoalsResult,
            steps = completedSteps.toList(),
            splits = splits.toList(),
            completedAllSteps = plan.mode == SessionMode.INTERVAL && finishedByCompletion && !skippedAny,
            finishedByCompletion = finishedByCompletion,
            avgCadence = sessionCadence.averageSpm,
            treadmill = treadmillSpeedKmh != null,
        )
    }

    private fun buildCheckpoint(nowMs: Long): EngineCheckpoint = EngineCheckpoint(
        sessionId = plan.sessionId,
        status = status,
        startedAtMs = startedAtMs,
        activeTimeMs = activeTimeMs,
        pausedMs = pausedMs,
        pausedAtMs = pausedAtMs,
        lastWallMs = nowMs,
        stepIndex = stepIndex,
        stepActiveMs = stepActiveMs,
        stepStartDistanceMeters = stepStartDistanceMeters,
        stepHrSum = stepHrSum,
        stepHrCount = stepHrCount,
        stepHrMax = stepHrMax,
        stepBelowLowMs = stepBelowLowMs,
        stepInRangeMs = stepInRangeMs,
        stepAboveHighMs = stepAboveHighMs,
        completedSteps = completedSteps.toList(),
        splits = splits.toList(),
        distanceMeters = distanceMeters,
        distanceGoalReached = distanceGoalReached,
        freePaceBelowLowMs = freePaceBelowMs,
        freePaceInRangeMs = freePaceInRangeMs,
        freePaceAboveHighMs = freePaceAboveMs,
        freeHrBelowLowMs = freeHrBelowMs,
        freeHrInRangeMs = freeHrInRangeMs,
        freeHrAboveHighMs = freeHrAboveMs,
        sessionHrSum = sessionHrSum,
        sessionHrCount = sessionHrCount,
        sessionHrMax = sessionHrMax,
        skippedAny = skippedAny,
        finishedByCompletion = finishedByCompletion,
        gpsHasFix = gpsHasFix,
        sessionCadence = sessionCadence,
        stepCadence = stepCadence,
        splitCadence = splitCadence,
        autoPaused = autoPaused,
        treadmillSpeedKmh = treadmillSpeedKmh,
        treadmillBlockSpeeds = treadmillBlockSpeeds.toMap(),
    )

    private fun publishState() {
        val snap = buildSnapshot(logicalNowMs)
        currentSnapshot = snap
        listener.onStateChanged(snap)
    }

    private fun currentStepIndexOrNull(): Int? =
        if (plan.mode == SessionMode.INTERVAL && stepIndex in steps.indices) stepIndex else null

    companion object {
        const val HR_STALE_MS: Long = 5_000L
        const val HR_CONFIRM_MS: Long = 3_000L
        const val PACE_CONFIRM_MS: Long = 10_000L
        const val HR_HYSTERESIS: Int = 3
        const val PACE_HYSTERESIS: Int = 5
        const val CADENCE_CONFIRM_MS: Long = 10_000L
        const val CADENCE_HYSTERESIS: Int = 3
        const val MIN_RUNNING_CADENCE: Int = 130
        const val TREADMILL_POINT_INTERVAL_MS: Long = 1_000L
        const val SPLIT_EPSILON_METERS: Double = 0.001
        const val AUTO_PAUSE_MS: Long = 20_000L
        const val STEP_COUNTDOWN_SEC: Int = 3
        const val HIGH_SUPPRESSION_MS: Long = 3_000L
    }
}
