package cr.pulso.app.alerts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

interface Speaker {
    val isSpeaking: Boolean
    fun speak(text: String)
    fun stop()
    fun shutdown()
}

class AndroidSpeaker(context: Context) : Speaker {

    private val appContext = context.applicationContext
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private val lock = Any()

    // R1: if YouTube Music pauses instead of ducking, try alternative usage/content
    // attributes or a different focus strategy here (single place to change).
    private val speechAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
    )
        .setAudioAttributes(speechAttributes)
        .build()

    private val pendingIds = LinkedHashSet<String>()
    private val preInitQueue = ArrayDeque<QueuedUtterance>()
    private var nextId = 0L
    private var focusHeld = false
    private var ready = false
    private var available = true
    private var released = false
    private var timeoutGeneration = 0L

    private var tts: TextToSpeech? = try {
        TextToSpeech(appContext) { status -> handleInit(status) }
    } catch (_: Exception) {
        synchronized(lock) { available = false }
        null
    }

    override val isSpeaking: Boolean
        get() = synchronized(lock) { pendingIds.isNotEmpty() }

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            handleUtteranceStart(utteranceId)
        }

        override fun onDone(utteranceId: String?) {
            handleUtteranceFinished(utteranceId)
        }

        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        override fun onError(utteranceId: String?) {
            handleUtteranceFinished(utteranceId)
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            handleUtteranceFinished(utteranceId)
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {
            handleUtteranceFinished(utteranceId)
        }
    }

    override fun speak(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        synchronized(lock) {
            if (released || !available) return
            val id = (++nextId).toString()
            pendingIds.add(id)
            if (!ready) {
                if (preInitQueue.size >= MAX_PRE_INIT_QUEUE) {
                    val dropped = preInitQueue.removeFirst()
                    pendingIds.remove(dropped.id)
                }
                preInitQueue.addLast(QueuedUtterance(id, trimmed))
                scheduleTimeoutLocked()
                return
            }
            val engine = tts
            if (engine == null) {
                pendingIds.remove(id)
                return
            }
            val result = try {
                engine.speak(trimmed, TextToSpeech.QUEUE_ADD, null, id)
            } catch (_: Exception) {
                TextToSpeech.ERROR
            }
            if (result != TextToSpeech.SUCCESS) {
                pendingIds.remove(id)
            } else {
                scheduleTimeoutLocked()
            }
        }
    }

    override fun stop() {
        val engine: TextToSpeech?
        val abandon: Boolean
        synchronized(lock) {
            pendingIds.clear()
            preInitQueue.clear()
            timeoutGeneration++
            abandon = focusHeld
            focusHeld = false
            engine = tts
        }
        runCatching { engine?.stop() }
        if (abandon) abandonFocus()
    }

    override fun shutdown() {
        val engine: TextToSpeech?
        val abandon: Boolean
        synchronized(lock) {
            if (released) return
            released = true
            available = false
            ready = false
            pendingIds.clear()
            preInitQueue.clear()
            timeoutGeneration++
            abandon = focusHeld
            focusHeld = false
            engine = tts
            tts = null
        }
        runCatching { engine?.stop() }
        runCatching { engine?.shutdown() }
        if (abandon) abandonFocus()
    }

    private fun handleInit(status: Int) {
        val engine = synchronized(lock) {
            if (released) return
            tts
        } ?: return
        if (status != TextToSpeech.SUCCESS) {
            markUnavailable()
            return
        }
        val locale = selectSpanishLocale(engine)
        if (locale == null) {
            markUnavailable()
            return
        }
        val languageResult = runCatching { engine.setLanguage(locale) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (languageResult < TextToSpeech.LANG_AVAILABLE) {
            markUnavailable()
            return
        }
        runCatching { engine.setAudioAttributes(speechAttributes) }
        runCatching { engine.setSpeechRate(1.0f) }
        runCatching { engine.setOnUtteranceProgressListener(progressListener) }

        synchronized(lock) {
            if (released) return
            ready = true
            while (preInitQueue.isNotEmpty()) {
                val queued = preInitQueue.removeFirst()
                val result = try {
                    engine.speak(queued.text, TextToSpeech.QUEUE_ADD, null, queued.id)
                } catch (_: Exception) {
                    TextToSpeech.ERROR
                }
                if (result != TextToSpeech.SUCCESS) {
                    pendingIds.remove(queued.id)
                }
            }
            if (pendingIds.isNotEmpty()) scheduleTimeoutLocked()
        }
    }

    private fun selectSpanishLocale(engine: TextToSpeech): Locale? {
        val preferred = listOf(
            Locale.forLanguageTag("es-ES"),
            Locale.forLanguageTag("es-MX"),
        )
        for (candidate in preferred) {
            val result = runCatching { engine.isLanguageAvailable(candidate) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (result >= TextToSpeech.LANG_AVAILABLE) return candidate
        }
        val available = runCatching { engine.availableLanguages }.getOrNull().orEmpty()
        return available.firstOrNull { it.language == "es" }
            ?: Locale.getAvailableLocales().firstOrNull { candidate ->
                candidate.language == "es" &&
                    runCatching { engine.isLanguageAvailable(candidate) }
                        .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE
            }
    }

    private fun markUnavailable() {
        val abandon: Boolean
        synchronized(lock) {
            available = false
            ready = false
            pendingIds.clear()
            preInitQueue.clear()
            timeoutGeneration++
            abandon = focusHeld
            focusHeld = false
        }
        if (abandon) abandonFocus()
    }

    private fun handleUtteranceStart(utteranceId: String?) {
        if (utteranceId == null) return
        var shouldRequestFocus = false
        synchronized(lock) {
            if (released || !pendingIds.contains(utteranceId)) return
            if (!focusHeld) {
                shouldRequestFocus = true
                focusHeld = true
            }
            scheduleTimeoutLocked()
        }
        if (shouldRequestFocus) {
            val granted = runCatching {
                audioManager?.requestAudioFocus(focusRequest)
            }.getOrNull() == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!granted) {
                synchronized(lock) { focusHeld = false }
            }
        }
    }

    private fun handleUtteranceFinished(utteranceId: String?) {
        if (utteranceId == null) return
        var abandon = false
        synchronized(lock) {
            if (pendingIds.remove(utteranceId) && pendingIds.isEmpty()) {
                timeoutGeneration++
                abandon = focusHeld
                focusHeld = false
            }
        }
        if (abandon) abandonFocus()
    }

    private fun scheduleTimeoutLocked() {
        val generation = ++timeoutGeneration
        handler.postDelayed({ handleTimeout(generation) }, UTTERANCE_TIMEOUT_MS)
    }

    private fun handleTimeout(generation: Long) {
        val engine: TextToSpeech?
        val abandon: Boolean
        synchronized(lock) {
            if (generation != timeoutGeneration) return
            if (pendingIds.isEmpty()) return
            pendingIds.clear()
            preInitQueue.clear()
            timeoutGeneration++
            abandon = focusHeld
            focusHeld = false
            engine = tts
        }
        runCatching { engine?.stop() }
        if (abandon) abandonFocus()
    }

    private fun abandonFocus() {
        runCatching { audioManager?.abandonAudioFocusRequest(focusRequest) }
    }

    private data class QueuedUtterance(val id: String, val text: String)

    private companion object {
        const val MAX_PRE_INIT_QUEUE = 8
        const val UTTERANCE_TIMEOUT_MS = 20_000L
    }
}
