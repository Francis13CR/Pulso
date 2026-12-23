package cr.pulso.app.session

import cr.pulso.app.core.model.AlertConfig
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.FreeRunGoals
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionSnapshot
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.StepSpec
import cr.pulso.app.core.model.TrackPointRecord
import cr.pulso.app.core.model.WorkoutBlock
import cr.pulso.app.core.model.TargetType
import cr.pulso.app.workout.WorkoutFlattener
import kotlin.math.PI

class SessionHarness(
    val plan: SessionPlan,
    val config: AlertConfig = AlertConfig(),
    var busy: Boolean = false,
) : SessionListener {
    val voices = mutableListOf<VoiceCue>()
    val vibrations = mutableListOf<VibrateKind>()
    val beeps = mutableListOf<BeepKind>()
    val trackPoints = mutableListOf<TrackPointRecord>()
    val states = mutableListOf<SessionSnapshot>()
    val summaries = mutableListOf<SessionSummary>()

    override fun onVoice(cue: VoiceCue) {
        voices += cue
    }

    override fun onVibrate(kind: VibrateKind) {
        vibrations += kind
    }

    override fun onBeep(kind: BeepKind) {
        beeps += kind
    }

    override fun onTrackPoint(point: TrackPointRecord) {
        trackPoints += point
    }

    override fun onStateChanged(snapshot: SessionSnapshot) {
        states += snapshot
    }

    override fun onFinished(summary: SessionSummary) {
        summaries += summary
    }

    fun newEngine(checkpoint: EngineCheckpoint? = null): SessionEngine =
        SessionEngine(plan, config, this, { busy }, checkpoint)
}

object Gps {
    const val EARTH_RADIUS = 6_371_000.0
    const val START_LAT = 10.0
    const val START_LON = 0.0

    fun latAt(meters: Double): Double = START_LAT + Math.toDegrees(meters / EARTH_RADIUS)

    fun longitudeAt(lat: Double, meters: Double): Double {
        val metersPerDegree = PI * EARTH_RADIUS * Math.cos(Math.toRadians(lat)) / 180.0
        return START_LON + meters / metersPerDegree
    }
}

fun SessionEngine.fixAt(
    seconds: Int,
    meters: Double,
    accuracy: Float = 5f,
    elevation: Double? = null,
    longitude: Double = Gps.START_LON,
) {
    onLocation(seconds * 1_000L, Gps.latAt(meters), longitude, elevation, accuracy)
}

object Plans {
    fun free(
        goals: FreeRunGoals? = null,
        id: String = "free-1",
        title: String = "Correr libre",
    ) = SessionPlan(id, SessionMode.FREE, title, emptyList(), goals)

    fun freeHr(low: Int = 140, high: Int = 152): SessionPlan =
        free(FreeRunGoals(hr = GoalTarget.HeartRate(low, high)))

    fun freePace(fast: Int = 350, slow: Int = 365): SessionPlan =
        free(FreeRunGoals(pace = GoalTarget.Pace(fast, slow)))

    fun freeDistance(goalMeters: Int): SessionPlan =
        free(FreeRunGoals(distanceMeters = goalMeters))

    fun step(
        kind: BlockType = BlockType.WORK,
        measure: Measure = Measure.TIME,
        value: Int,
        repetition: Int = 1,
        repetitions: Int = 1,
        blockIndex: Int = 0,
        target: GoalTarget? = null,
        hrCheckLow: Int? = null,
        hrCheckHigh: Int? = null,
    ) = StepSpec(
        blockIndex = blockIndex,
        repetition = repetition,
        repetitions = repetitions,
        kind = kind,
        measure = measure,
        value = value,
        target = target,
        hrCheckLow = hrCheckLow,
        hrCheckHigh = hrCheckHigh,
    )

    fun interval(
        steps: List<StepSpec>,
        id: String = "int-1",
        title: String = "Intervalos",
    ) = SessionPlan(id, SessionMode.INTERVAL, title, steps)

    fun vo2(): SessionPlan {
        val blocks = listOf(
            WorkoutBlock(
                order = 0,
                type = BlockType.WARMUP,
                measure = Measure.TIME,
                value = 12 * 60,
            ),
            WorkoutBlock(
                order = 1,
                type = BlockType.WORK,
                measure = Measure.TIME,
                value = 3 * 60,
                repeats = 4,
                restEnabled = true,
                restMeasure = Measure.TIME,
                restValue = 2 * 60,
                targetType = TargetType.PACE,
                targetLow = 350,
                targetHigh = 365,
                hrCheckLow = 180,
                hrCheckHigh = 186,
            ),
            WorkoutBlock(
                order = 2,
                type = BlockType.COOLDOWN,
                measure = Measure.TIME,
                value = 8 * 60,
            ),
        )
        val steps = WorkoutFlattener.flatten(blocks)
        return SessionPlan("vo2-1", SessionMode.INTERVAL, "VO2 4x3", steps, null)
    }
}
