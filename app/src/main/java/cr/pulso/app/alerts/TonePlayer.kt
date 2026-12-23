package cr.pulso.app.alerts

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import cr.pulso.app.session.BeepKind
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

interface TonePlayer {
    fun beep(kind: BeepKind)

    /** Clicks once per step at [spm]; null silences it. Calling it again with the same value is free. */
    fun setMetronome(spm: Int?)
    fun release()
}

/** Pure sample generation, so timing can be tested without audio hardware. */
internal object ToneSynth {
    const val SAMPLE_RATE = 44_100
    private const val FADE_MS = 4

    fun tone(frequencyHz: Double, durationMs: Int, volume: Double): ShortArray {
        val frames = SAMPLE_RATE * durationMs / 1000
        val fade = SAMPLE_RATE * FADE_MS / 1000
        return ShortArray(frames) { i ->
            // Short fades avoid the pop of a tone cut at a random phase.
            val envelope = minOf(1.0, i / fade.toDouble(), (frames - 1 - i) / fade.toDouble())
            (sin(2.0 * PI * frequencyHz * i / SAMPLE_RATE) * envelope * volume * Short.MAX_VALUE).roundToInt().toShort()
        }
    }

    /** One beat: a click followed by silence. Looped by the audio hardware, so it never drifts. */
    fun metronomeBeat(spm: Int): ShortArray {
        val beat = ShortArray((SAMPLE_RATE * 60.0 / spm).roundToInt())
        tone(1_500.0, 25, 0.5).copyInto(beat)
        return beat
    }
}

class AndroidTonePlayer : TonePlayer {

    // Same usage as the spoken cues: plays over the music without taking audio focus from it.
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val beeps = mutableMapOf<BeepKind, AudioTrack?>()
    private var metronome: AudioTrack? = null
    private var metronomeSpm: Int? = null
    private var released = false

    override fun beep(kind: BeepKind) {
        if (released) return
        val track = beeps.getOrPut(kind) {
            createTrack(
                when (kind) {
                    BeepKind.SHORT -> ToneSynth.tone(880.0, 130, 0.7)
                    BeepKind.LONG -> ToneSynth.tone(1_320.0, 500, 0.7)
                },
            )
        } ?: return
        runCatching {
            if (track.playState != AudioTrack.PLAYSTATE_STOPPED) track.stop()
            track.reloadStaticData()
            track.play()
        }.onFailure { Log.w(TAG, "No se pudo reproducir el pitido", it) }
    }

    override fun setMetronome(spm: Int?) {
        if (released || spm == metronomeSpm) return
        metronomeSpm = spm
        metronome?.let(::dispose)
        metronome = null
        if (spm == null) return
        val beat = ToneSynth.metronomeBeat(spm)
        val track = createTrack(beat) ?: return
        runCatching {
            track.setLoopPoints(0, beat.size, -1)
            track.play()
        }.onFailure { Log.w(TAG, "No se pudo iniciar el metrónomo", it) }
        metronome = track
    }

    override fun release() {
        if (released) return
        released = true
        metronome?.let(::dispose)
        metronome = null
        beeps.values.filterNotNull().forEach(::dispose)
        beeps.clear()
    }

    private fun createTrack(samples: ShortArray): AudioTrack? = try {
        AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(ToneSynth.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
            .also { it.write(samples, 0, samples.size) }
    } catch (e: Exception) {
        Log.w(TAG, "No se pudo preparar el sonido", e)
        null
    }

    private fun dispose(track: AudioTrack) {
        runCatching { track.stop() }
        runCatching { track.release() }
    }

    private companion object {
        const val TAG = "TonePlayer"
    }
}
