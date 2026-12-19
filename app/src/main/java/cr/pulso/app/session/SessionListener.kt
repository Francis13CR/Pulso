package cr.pulso.app.session

import cr.pulso.app.core.model.SessionSnapshot
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.TrackPointRecord

enum class CuePriority { HIGH, NORMAL }

enum class CueKind {
    STEP_START,
    STEP_RESULT,
    GOAL,
    SPLIT,
    RANGE,
    RANGE_REPEAT,
    SESSION_COMPLETE,
    BAND_LOST,
    BAND_RECONNECTED,
}

enum class VibrateKind { HIGH, LOW, STEP, GOAL, COMPLETE, SENSOR }

data class VoiceCue(val text: String, val priority: CuePriority, val kind: CueKind)

interface SessionListener {
    fun onVoice(cue: VoiceCue)
    fun onVibrate(kind: VibrateKind)
    fun onTrackPoint(point: TrackPointRecord)
    fun onStateChanged(snapshot: SessionSnapshot)
    fun onFinished(summary: SessionSummary)
}
