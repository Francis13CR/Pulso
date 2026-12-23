package cr.pulso.app.session

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import cr.pulso.app.AppContainer
import cr.pulso.app.PulsoApp
import cr.pulso.app.R
import cr.pulso.app.alerts.Speaker
import cr.pulso.app.alerts.TonePlayer
import cr.pulso.app.alerts.Vibration
import cr.pulso.app.ble.BandConnectionState
import cr.pulso.app.ble.BandEvent
import cr.pulso.app.cadence.StepSampler
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.CalorieEstimator
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionSnapshot
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.TrackPointRecord
import cr.pulso.app.core.model.toAlertConfig
import cr.pulso.app.data.ActiveSessionRecord
import cr.pulso.app.data.db.TrackPointEntity
import cr.pulso.app.data.hasBluetoothPermissions
import cr.pulso.app.data.hasLocationPermission
import cr.pulso.app.export.TcxWriter
import cr.pulso.app.location.LocationSampler
import cr.pulso.app.strava.AutoUpload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class ActiveRunState(
    val snapshot: SessionSnapshot? = null,
    val bandConnection: BandConnectionState = BandConnectionState.Disconnected,
    val restored: Boolean = false,
    val starting: Boolean = false,
    /** False when the phone has no step detector or its permission was not granted. */
    val cadenceAvailable: Boolean = false,
    /** Seconds left before the workout starts; null once it is running. */
    val countdownSec: Int? = null,
)

class WorkoutService : Service() {

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _runState = MutableStateFlow(ActiveRunState())
    val runState: StateFlow<ActiveRunState> = _runState.asStateFlow()

    private val container: AppContainer
        get() = (application as PulsoApp).container

    private var engine: SessionEngine? = null
    private var activeSessionId: String? = null
    private var sessionRestored: Boolean = false
    private var savedBandAddress: String? = null
    private var starting: Boolean = false
    private var restoring: Boolean = false
    private var pendingAction: String? = null
    private var pendingSpeedDeltaKmh: Double = 0.0

    private var bandConnection: BandConnectionState = BandConnectionState.Disconnected
    private var bandLost: Boolean = false
    private var foregroundActive: Boolean = false
    private var finalizationCompleted: Boolean = false
    private val finalizing = AtomicBoolean(false)
    private val startCoordinator = FinalizationStartCoordinator()

    private var speaker: Speaker? = null
    private var vibration: Vibration? = null
    private var tonePlayer: TonePlayer? = null
    private var metronomeJob: Job? = null
    private var metronomeSpm: Int? = null
    /** The engine exists but the workout has not started: countdown and creation of its row. */
    private var preparing: Boolean = false
    private var countdownCancelled: Boolean = false
    private var locationSampler: LocationSampler? = null
    private var stepSampler: StepSampler? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var tickerJob: Job? = null
    private var reconnectJob: Job? = null
    private var finalizationJob: Job? = null
    private val bandJobs = mutableListOf<Job>()

    private var nextTrackIdx: Int = 0
    /** Distance shown by the treadmill, typed when finishing; null keeps the estimate. */
    private var treadmillFinalMeters: Double? = null
    private val pendingTrackPoints = mutableListOf<TrackPointEntity>()
    private val trackPointMutex = Mutex()
    private val trackPointFlushJobs = mutableListOf<Job>()
    private var checkpointWriteInFlight: Boolean = false
    private var queuedCheckpoint: PendingCheckpoint? = null

    private var lastNotificationAtMs: Long = 0L
    private var lastNotifiedStatus: SessionStatus? = null

    private val engineListener = object : SessionListener {
        override fun onVoice(cue: VoiceCue) {
            if (!finalizing.get()) {
                runCatching { speaker?.speak(cue.text) }
            }
        }

        override fun onVibrate(kind: VibrateKind) {
            if (!finalizing.get()) {
                runCatching { vibration?.vibrate(kind) }
            }
        }

        override fun onBeep(kind: BeepKind) {
            if (!finalizing.get()) tonePlayer?.beep(kind)
        }

        override fun onTrackPoint(point: TrackPointRecord) {
            handleTrackPoint(point)
        }

        override fun onStateChanged(snapshot: SessionSnapshot) {
            handleStateChanged(snapshot)
        }

        override fun onFinished(summary: SessionSummary) {
            beginFinalization(summary)
        }
    }

    inner class LocalBinder : Binder() {
        fun service(): WorkoutService = this@WorkoutService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (val action = intent?.action) {
            ACTION_START -> handleStart(intent)
            null, ACTION_RESTORE -> handleRestore()
            ACTION_CONFIRM_FINISH -> {
                if (!finalizing.get()) {
                    treadmillFinalMeters = intent.getDoubleExtra(EXTRA_FINAL_DISTANCE_METERS, 0.0)
                        .takeIf { it > 0.0 }
                }
                handleAction(action)
            }
            ACTION_PAUSE, ACTION_RESUME, ACTION_SKIP, ACTION_CANCEL_START -> handleAction(action)
            ACTION_TREADMILL_SPEED -> {
                pendingSpeedDeltaKmh = intent.getDoubleExtra(EXTRA_SPEED_DELTA_KMH, 0.0)
                handleAction(action)
            }
            else -> {
                Log.w(TAG, "Acción desconocida: $action")
                if (engine == null) {
                    stopSelf()
                    START_NOT_STICKY
                } else {
                    START_STICKY
                }
            }
        }
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        tickerJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        bandJobs.forEach { it.cancel() }
        bandJobs.clear()
        try {
            locationSampler?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo detener el GPS al destruir el servicio", e)
        }
        locationSampler = null
        stopStepSampler()
        stepSampler = null
        try {
            speaker?.shutdown()
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo apagar el TTS al destruir el servicio", e)
        }
        speaker = null
        vibration = null
        releaseTones()
        if (!finalizationCompleted && engine != null) {
            try {
                container.bandManager.disconnect()
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo desconectar la banda al destruir el servicio", e)
            }
        }
        releaseWakeLock()
        if (foregroundActive) {
            stopForegroundCompat()
        }
        foregroundActive = false
        serviceScope.cancel()
        super.onDestroy()
    }

    // ---------- Start ----------

    private fun handleStart(intent: Intent): Int {
        val plan = intent.getStringExtra(EXTRA_PLAN_JSON)?.let { encoded ->
            runCatching { ServiceJson.decodeFromString<SessionPlan>(encoded) }.getOrNull()
        }
        if (plan == null) {
            Log.w(TAG, "Ignorando ACTION_START sin un plan válido")
            if (hasOngoingWork()) {
                // Never tear down an active/finalizing session because a malformed
                // start request arrived; just satisfy the foreground-start obligation.
                keepForegroundForOngoingWork()
                showStartRejectedMessage("No se pudo iniciar el entrenamiento.")
                return START_STICKY
            }
            showStartRejectedMessage("No se pudo iniciar el entrenamiento.")
            if (finalizationCompleted) {
                // The previous session already settled and the service is only waiting out its
                // final-notification delay: just stop cleanly, without re-entering the foreground.
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            enterForeground(WorkoutNotification.buildInitialNotification(this, getString(R.string.app_name)))
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }
        when (
            startCoordinator.requestStart(
                plan = plan,
                finalizing = finalizing.get(),
                finalizationCompleted = finalizationCompleted,
            )
        ) {
            FinalizationStartCoordinator.StartRequestResult.QUEUED -> {
                // The old session keeps its persistence, completion speech and final
                // notification; the queued workout starts as soon as it settles.
                _runState.update {
                    ActiveRunState(bandConnection = bandConnection, restored = false, starting = true)
                }
                keepForegroundForOngoingWork()
                Log.i(TAG, "Entrenamiento anterior en finalización; inicio en espera: ${plan.sessionId}")
                return START_STICKY
            }
            FinalizationStartCoordinator.StartRequestResult.START_NOW_AFTER_RESET -> {
                cancelFinalizationStopDelay()
                resetAfterFinalizationForNewStart()
            }
            FinalizationStartCoordinator.StartRequestResult.START_NOW -> Unit
        }
        if (engine != null || starting || restoring) {
            Log.i(TAG, "Ya hay un entrenamiento activo; se ignora el nuevo inicio")
            keepForegroundForOngoingWork(plan)
            showStartRejectedMessage("Ya hay un entrenamiento activo.")
            return START_STICKY
        }
        return launchStart(plan)
    }

    private fun hasOngoingWork(): Boolean =
        ((engine != null || finalizing.get()) && !finalizationCompleted) || starting || restoring

    private fun launchStart(plan: SessionPlan): Int {
        if (!enterForeground(WorkoutNotification.buildInitialNotification(this, plan.title))) {
            return START_NOT_STICKY
        }
        starting = true
        _runState.update { current ->
            current.copy(snapshot = null, restored = false, starting = true)
        }
        serviceScope.launch {
            try {
                val existing = try {
                    withContext(Dispatchers.IO) { container.sessionRepository.loadActiveSession() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "No se pudo comprobar si hay una sesión activa; no se inicia una nueva", e)
                    abortStart()
                    return@launch
                }
                if (existing != null) {
                    startRestoredSession(existing, readSettings())
                } else {
                    startNewSession(plan)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo iniciar el entrenamiento", e)
                abortStart()
            } finally {
                starting = false
            }
        }
        return START_STICKY
    }

    private fun keepForegroundForOngoingWork(fallbackPlan: SessionPlan? = null) {
        val activeEngine = engine
        val notification = when {
            activeEngine != null && finalizing.get() ->
                WorkoutNotification.buildFinalizingNotification(this, activeEngine.snapshot.title)
            activeEngine != null && activeEngine.snapshot.status != SessionStatus.FINISHED ->
                WorkoutNotification.buildActiveNotification(this, activeEngine.snapshot)
            activeEngine != null ->
                WorkoutNotification.buildFinalizingNotification(this, activeEngine.snapshot.title)
            restoring -> WorkoutNotification.buildRestoringNotification(this)
            else -> WorkoutNotification.buildInitialNotification(
                this,
                fallbackPlan?.title ?: getString(R.string.app_name),
            )
        }
        enterForeground(notification)
    }

    private fun showStartRejectedMessage(message: String) {
        runCatching {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }.onFailure { error ->
            Log.w(TAG, "No se pudo mostrar el aviso de inicio rechazado", error)
        }
    }

    private suspend fun startNewSession(plan: SessionPlan) {
        val settings = readSettings()
        // On the main thread: every engine call is serialized here.
        pendingTrackPoints.clear()
        nextTrackIdx = 0
        treadmillFinalMeters = null
        sessionRestored = false
        savedBandAddress = settings.bandAddress
        activeSessionId = plan.sessionId
        speaker = container.createSpeaker()
        vibration = container.createVibration()
        tonePlayer = container.createTonePlayer()
        locationSampler = container.createLocationSampler()
        stepSampler = container.createStepSampler()
        val newEngine = SessionEngine(
            plan = plan,
            config = settings.toAlertConfig(),
            listener = engineListener,
            speechBusy = { speaker?.isSpeaking == true },
        )
        engine = newEngine
        preparing = true
        countdownCancelled = false
        acquireWakeLock()
        // Sensors start with the countdown, so GPS and band are more likely to be ready at zero.
        startLocationSamplerIfPermitted()
        startStepSampler()
        startBandCollection()
        if (!runStartCountdown(settings.startCountdownSec)) {
            abortStart()
            return
        }
        // Only now is there something to save: cancelling or dying before leaves no trace.
        withContext(Dispatchers.IO) { container.sessionRepository.createSession(plan) }
        _runState.update { current ->
            current.copy(
                snapshot = newEngine.snapshot,
                bandConnection = bandConnection,
                restored = false,
                starting = false,
            )
        }
        startRuntimeLoops()
        startMetronome()
        val now = System.currentTimeMillis()
        preparing = false
        newEngine.start(now)
        updateActiveNotification(force = true)
        persistInitialCheckpoint(plan.sessionId, newEngine, now)
        runPendingAction()
    }

    /** False when the user cancelled it; nothing has been recorded at that point. */
    private suspend fun runStartCountdown(seconds: Int): Boolean {
        if (seconds <= 0) return true
        try {
            for (remaining in seconds downTo 1) {
                _runState.update {
                    it.copy(snapshot = engine?.snapshot, starting = false, countdownSec = remaining)
                }
                if (remaining <= SessionEngine.STEP_COUNTDOWN_SEC) tonePlayer?.beep(BeepKind.SHORT)
                repeat(COUNTDOWN_POLLS) {
                    delay(1_000L / COUNTDOWN_POLLS)
                    if (countdownCancelled) return false
                }
            }
            tonePlayer?.beep(BeepKind.LONG)
            return true
        } finally {
            _runState.update { it.copy(countdownSec = null) }
        }
    }

    private suspend fun startRestoredSession(record: ActiveSessionRecord, settings: AppSettings) {
        if (record.checkpoint.status == SessionStatus.FINISHED) {
            // Defensive: FINISHED checkpoints must never be restored.
            Log.w(TAG, "Se ignoró un punto de control FINISHED para ${record.sessionId}")
            stopForegroundCompat()
            stopSelf()
            return
        }
        pendingTrackPoints.clear()
        trackPointFlushJobs.clear()
        nextTrackIdx = (record.lastIdx ?: -1) + 1
        sessionRestored = true
        savedBandAddress = settings.bandAddress
        activeSessionId = record.sessionId
        speaker = container.createSpeaker()
        vibration = container.createVibration()
        tonePlayer = container.createTonePlayer()
        locationSampler = container.createLocationSampler()
        stepSampler = container.createStepSampler()
        val restoredEngine = SessionEngine(
            plan = record.plan,
            config = settings.toAlertConfig(),
            listener = engineListener,
            speechBusy = { speaker?.isSpeaking == true },
            checkpoint = record.checkpoint,
        )
        engine = restoredEngine
        acquireWakeLock()
        _runState.update { current ->
            current.copy(
                snapshot = restoredEngine.snapshot,
                bandConnection = bandConnection,
                restored = true,
                starting = false,
            )
        }
        startRuntimeLoops()
        startMetronome()
        if (restoredEngine.snapshot.status == SessionStatus.RUNNING || restoredEngine.snapshot.autoPaused) {
            startLocationSamplerIfPermitted()
            startStepSampler()
        }
        startBandCollection()
        updateActiveNotification(force = true)
        runPendingAction()
    }

    // ---------- Restore (START_STICKY / ACTION_RESTORE) ----------

    private fun handleRestore(): Int {
        if (!enterForeground(WorkoutNotification.buildRestoringNotification(this))) {
            return START_NOT_STICKY
        }
        if (engine != null) {
            updateActiveNotification(force = true)
            return START_STICKY
        }
        if (starting || restoring) return START_STICKY
        restoring = true
        serviceScope.launch {
            try {
                val record = try {
                    withContext(Dispatchers.IO) { container.sessionRepository.loadActiveSession() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "No se pudo leer la sesión activa para restaurar", e)
                    stopForegroundCompat()
                    stopSelf()
                    return@launch
                }
                if (record == null) {
                    Log.i(TAG, "No hay una sesión activa para restaurar")
                    stopForegroundCompat()
                    stopSelf()
                } else {
                    startRestoredSession(record, readSettings())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo restaurar el entrenamiento", e)
                abortStart()
            } finally {
                restoring = false
            }
        }
        // If there is no active session the service stops itself, which cancels any sticky restart.
        return START_STICKY
    }

    // ---------- Actions ----------

    private fun handleAction(action: String): Int {
        val activeEngine = engine
        if (activeEngine == null) {
            if (starting || restoring) {
                pendingAction = action
                return START_STICKY
            }
            Log.w(TAG, "Acción $action recibida sin un entrenamiento activo")
            stopSelf()
            return START_NOT_STICKY
        }
        if (finalizing.get()) return START_STICKY
        if (preparing) {
            if (action == ACTION_CANCEL_START) countdownCancelled = true else pendingAction = action
            return START_STICKY
        }

        val now = System.currentTimeMillis()
        when (action) {
            ACTION_PAUSE -> {
                if (activeEngine.snapshot.status == SessionStatus.RUNNING) {
                    activeEngine.pause(now)
                    persistCheckpointNow(activeEngine, now)
                    try {
                        locationSampler?.stop()
                    } catch (e: Exception) {
                        Log.w(TAG, "No se pudo detener el GPS al pausar", e)
                    }
                    stopStepSampler()
                    flushTrackPoints()
                    updateActiveNotification(force = true)
                }
            }
            ACTION_RESUME -> {
                if (activeEngine.snapshot.status == SessionStatus.PAUSED) {
                    activeEngine.resume(now)
                    persistCheckpointNow(activeEngine, now)
                    startLocationSamplerIfPermitted()
                    startStepSampler()
                    updateActiveNotification(force = true)
                }
            }
            ACTION_SKIP -> {
                if (activeEngine.snapshot.status == SessionStatus.RUNNING) {
                    activeEngine.skip(now)
                    updateActiveNotification(force = true)
                }
            }
            ACTION_TREADMILL_SPEED -> activeEngine.adjustTreadmillSpeed(now, pendingSpeedDeltaKmh)
            ACTION_CONFIRM_FINISH -> {
                if (activeEngine.snapshot.status != SessionStatus.FINISHED) {
                    activeEngine.finish(now)
                }
            }
        }
        return START_STICKY
    }

    private fun runPendingAction() {
        val action = pendingAction ?: return
        pendingAction = null
        when (action) {
            ACTION_PAUSE, ACTION_RESUME, ACTION_SKIP, ACTION_CONFIRM_FINISH -> handleAction(action)
        }
    }

    // ---------- Runtime loops / inputs ----------

    private fun startRuntimeLoops() {
        tickerJob?.cancel()
        tickerJob = serviceScope.launch {
            var lastCheckpointAt = SystemClock.elapsedRealtime()
            var lastFlushAt = SystemClock.elapsedRealtime()
            while (isActive && !finalizing.get()) {
                delay(TICK_INTERVAL_MS)
                if (finalizing.get()) break
                val activeEngine = engine ?: break
                val wallNow = System.currentTimeMillis()
                activeEngine.onTick(wallNow)
                if (finalizing.get()) break
                val elapsed = SystemClock.elapsedRealtime()
                if (elapsed - lastCheckpointAt >= CHECKPOINT_INTERVAL_MS) {
                    lastCheckpointAt = elapsed
                    val sessionId = activeSessionId ?: break
                    val checkpoint = activeEngine.checkpoint(wallNow)
                    val snapshot = activeEngine.snapshot
                    if (checkpoint.status != SessionStatus.FINISHED) {
                        persistCheckpointAsync(sessionId, checkpoint, snapshot)
                    }
                }
                if (elapsed - lastFlushAt >= TRACK_FLUSH_INTERVAL_MS) {
                    lastFlushAt = elapsed
                    flushTrackPoints()
                }
            }
        }
    }

    /** The metronome follows its setting, so it can be changed in the middle of a workout. */
    private fun startMetronome() {
        metronomeJob?.cancel()
        metronomeJob = container.settingsRepository.settings
            .map { it.metronomeSpm }
            .distinctUntilChanged()
            .onEach { spm ->
                metronomeSpm = spm
                updateMetronome()
            }
            .launchIn(serviceScope)
    }

    private fun updateMetronome() {
        val snapshot = engine?.snapshot
        val playing = !finalizing.get() && !preparing &&
            snapshot?.status == SessionStatus.RUNNING && snapshot.activeStep?.kind != BlockType.REST
        tonePlayer?.setMetronome(if (playing) metronomeSpm else null)
    }

    private fun releaseTones() {
        metronomeJob?.cancel()
        metronomeJob = null
        tonePlayer?.release()
        tonePlayer = null
    }

    private fun startLocationSamplerIfPermitted() {
        if (finalizing.get()) return
        if (engine?.plan?.treadmillSpeedKmh != null) return
        if (!hasLocationPermission(this)) {
            Log.w(TAG, "Sin permiso de ubicación; no se inician actualizaciones GPS")
            return
        }
        val sampler = locationSampler ?: return
        sampler.start { fix ->
            if (!finalizing.get()) {
                engine?.onLocation(
                    nowMs = fix.timeMs,
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    elevationM = fix.elevationM,
                    accuracyM = fix.accuracyM,
                    speedMps = fix.speedMps,
                    speedAccuracyMps = fix.speedAccuracyMps,
                )
            }
        }
    }

    /** Cadence is optional: without the sensor or its permission the workout runs as usual. */
    private fun startStepSampler() {
        if (finalizing.get()) return
        val available = try {
            stepSampler?.start { timeMs ->
                if (!finalizing.get()) engine?.onStep(timeMs)
            } == true
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo iniciar el sensor de pasos", e)
            false
        }
        _runState.update { it.copy(cadenceAvailable = available) }
    }

    private fun stopStepSampler() {
        try {
            stepSampler?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo detener el sensor de pasos", e)
        }
    }

    private fun startBandCollection() {
        bandJobs.forEach { it.cancel() }
        bandJobs.clear()
        val band = container.bandManager
        bandJobs += band.hrSamples.onEach { sample ->
            if (!finalizing.get()) {
                engine?.onHr(sample.timeMs, sample.bpm)
            }
        }.launchIn(serviceScope)
        bandJobs += band.events.onEach { event ->
            handleBandEvent(event)
        }.launchIn(serviceScope)
        bandJobs += band.connection.onEach { state ->
            updateBandConnection(state)
        }.launchIn(serviceScope)
        val address = savedBandAddress?.trim().orEmpty()
        if (address.isNotEmpty()) {
            band.connect(address)
        }
    }

    private fun handleBandEvent(event: BandEvent) {
        if (finalizing.get()) return
        when (event) {
            BandEvent.UnexpectedDisconnect -> {
                val activeEngine = engine ?: return
                if (activeEngine.snapshot.status == SessionStatus.FINISHED) return
                bandLost = true
                activeEngine.onBandLost(System.currentTimeMillis())
                scheduleReconnect()
            }
            BandEvent.Connected -> {
                if (bandLost) {
                    bandLost = false
                    reconnectJob?.cancel()
                    reconnectJob = null
                    engine?.onBandReconnected(System.currentTimeMillis())
                }
            }
            is BandEvent.Failure -> {
                Log.w(TAG, "Fallo de banda: ${event.message}")
            }
        }
    }

    private fun scheduleReconnect() {
        if (reconnectJob?.isActive == true) return
        val address = savedBandAddress?.trim().orEmpty()
        if (address.isEmpty()) return
        reconnectJob = serviceScope.launch {
            while (isActive && !finalizing.get()) {
                delay(RECONNECT_INTERVAL_MS)
                if (finalizing.get()) break
                val activeEngine = engine ?: break
                if (activeEngine.snapshot.status == SessionStatus.FINISHED) break
                val state = container.bandManager.connection.value
                if (state is BandConnectionState.Connected || state is BandConnectionState.Connecting) continue
                container.bandManager.connect(address)
            }
        }
    }

    private fun updateBandConnection(state: BandConnectionState) {
        bandConnection = state
        _runState.update { current -> current.copy(bandConnection = state) }
    }

    private fun handleStateChanged(snapshot: SessionSnapshot) {
        _runState.update { current ->
            current.copy(
                snapshot = snapshot,
                bandConnection = bandConnection,
                restored = sessionRestored,
                starting = false,
            )
        }
        updateMetronome()
        if (snapshot.status != SessionStatus.FINISHED) {
            updateActiveNotification(force = lastNotifiedStatus != snapshot.status)
        }
    }

    // ---------- Track points / checkpoints ----------

    private fun handleTrackPoint(point: TrackPointRecord) {
        if (finalizing.get()) return
        val sessionId = activeSessionId ?: return
        pendingTrackPoints += TrackPointEntity(
            sessionId = sessionId,
            idx = nextTrackIdx++,
            timeMs = point.timeMs,
            latitude = point.latitude,
            longitude = point.longitude,
            elevationM = point.elevationM,
            accuracyM = point.accuracyM,
            distanceMeters = point.distanceMeters,
            activeTimeMs = point.activeTimeMs,
            heartRate = point.heartRate,
            stepIndex = point.stepIndex,
            cadence = point.cadence,
        )
    }

    private fun flushTrackPoints() {
        if (pendingTrackPoints.isEmpty()) return
        val batch = pendingTrackPoints.toList()
        pendingTrackPoints.clear()
        trackPointFlushJobs.removeAll { it.isCompleted }
        val job = serviceScope.launch(Dispatchers.IO) {
            trackPointMutex.withLock {
                try {
                    container.sessionRepository.appendTrackPoints(batch)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "No se pudieron guardar ${batch.size} puntos de rastreo", e)
                }
            }
        }
        trackPointFlushJobs += job
    }

    private data class PendingCheckpoint(
        val sessionId: String,
        val checkpoint: EngineCheckpoint,
        val snapshot: SessionSnapshot,
    )

    private fun persistInitialCheckpoint(sessionId: String, activeEngine: SessionEngine, nowMs: Long) {
        val checkpoint = activeEngine.checkpoint(nowMs)
        persistCheckpointAsync(sessionId, checkpoint, activeEngine.snapshot)
    }

    private fun persistCheckpointNow(activeEngine: SessionEngine, nowMs: Long) {
        val sessionId = activeSessionId ?: return
        val checkpoint = activeEngine.checkpoint(nowMs)
        persistCheckpointAsync(sessionId, checkpoint, activeEngine.snapshot)
    }

    private fun persistCheckpointAsync(
        sessionId: String,
        checkpoint: EngineCheckpoint,
        snapshot: SessionSnapshot,
    ) {
        if (checkpoint.status == SessionStatus.FINISHED) return
        val pending = PendingCheckpoint(sessionId, checkpoint, snapshot)
        if (checkpointWriteInFlight) {
            queuedCheckpoint = pending
            return
        }
        writeCheckpointAsync(pending)
    }

    private fun writeCheckpointAsync(pending: PendingCheckpoint) {
        checkpointWriteInFlight = true
        serviceScope.launch(Dispatchers.IO) {
            try {
                container.sessionRepository.saveCheckpoint(
                    pending.sessionId,
                    pending.checkpoint,
                    pending.snapshot,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo guardar el punto de control de ${pending.sessionId}", e)
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    checkpointWriteInFlight = false
                    val next = queuedCheckpoint
                    queuedCheckpoint = null
                    if (next != null && serviceScope.isActive) {
                        writeCheckpointAsync(next)
                    }
                }
            }
        }
    }

    // ---------- Notifications ----------

    private fun enterForeground(notification: Notification): Boolean {
        return try {
            WorkoutNotification.createChannel(this)
            if (foregroundActive) {
                // The service is already in the foreground (e.g. a queued start taking over right
                // after finalization). Updating the existing foreground notification lets the new
                // session reuse that state without a fresh startForeground() call, which Android 12+
                // can reject when the app is in the background.
                NotificationManagerCompat.from(this).notify(NOTIF_ID_ACTIVE, notification)
            } else {
                ServiceCompat.startForeground(this, NOTIF_ID_ACTIVE, notification, foregroundServiceTypes())
                foregroundActive = true
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo pasar a primer plano", e)
            stopSelf()
            false
        }
    }

    /**
     * Android 14+ rejects a foreground service type whose runtime prerequisites are not granted
     * (e.g. connectedDevice needs a Bluetooth permission). Bluetooth is optional for a run, so
     * only request the connectedDevice type when Bluetooth is actually usable; both types are
     * declared in the manifest.
     */
    private fun foregroundServiceTypes(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var types = 0
        if (hasLocationPermission(this)) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        if (hasBluetoothPermissions(this)) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        }
        if (types == 0) {
            // Nothing granted: try location so enterForeground logs and stops the service cleanly.
            types = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        return types
    }

    private fun updateActiveNotification(force: Boolean) {
        if (finalizing.get() || !foregroundActive) return
        val activeEngine = engine ?: return
        val snapshot = activeEngine.snapshot
        if (snapshot.status == SessionStatus.FINISHED) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastNotificationAtMs < NOTIFICATION_MIN_INTERVAL_MS) return
        lastNotificationAtMs = now
        lastNotifiedStatus = snapshot.status
        try {
            NotificationManagerCompat.from(this).notify(
                NOTIF_ID_ACTIVE,
                WorkoutNotification.buildActiveNotification(this, snapshot),
            )
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo actualizar la notificación activa", e)
        }
    }

    private fun postFinalNotification(summary: SessionSummary) {
        try {
            NotificationManagerCompat.from(this).notify(
                NOTIF_ID_FINAL,
                WorkoutNotification.buildFinalNotification(this, summary, summary.sessionId),
            )
            lastNotificationAtMs = SystemClock.elapsedRealtime()
            lastNotifiedStatus = SessionStatus.FINISHED
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo mostrar la notificación final", e)
        }
    }

    private fun stopForegroundCompat() {
        foregroundActive = false
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
    }

    // ---------- Finalization ----------

    private fun beginFinalization(summary: SessionSummary) {
        if (!finalizing.compareAndSet(false, true)) return
        tickerJob?.cancel()
        tickerJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        bandJobs.forEach { it.cancel() }
        bandJobs.clear()
        try {
            locationSampler?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo detener el GPS al finalizar", e)
        }
        stopStepSampler()
        metronomeJob?.cancel()
        tonePlayer?.setMetronome(null)

        val pending = pendingTrackPoints.toList()
        pendingTrackPoints.clear()
        trackPointFlushJobs.removeAll { it.isCompleted }
        val flushJobs = trackPointFlushJobs.toList()
        trackPointFlushJobs.clear()

        finalizationJob?.cancel()
        finalizationJob = serviceScope.launch {
            val (savedSummary, tcxPath) =
                persistFinishedSession(summary.sessionId, summary, pending, flushJobs)
            finalizeRuntime(savedSummary, tcxPath)
        }
    }

    private fun cancelFinalizationStopDelay() {
        val job = finalizationJob ?: return
        finalizationJob = null
        job.cancel()
    }

    private fun resetAfterFinalizationForNewStart() {
        finalizationJob = null
        finalizing.set(false)
        finalizationCompleted = false
        startCoordinator.reset()
        engine = null
        activeSessionId = null
        sessionRestored = false
        savedBandAddress = null
        bandLost = false
        pendingAction = null
        starting = false
        restoring = false
        nextTrackIdx = 0
        pendingTrackPoints.clear()
        trackPointFlushJobs.clear()
        queuedCheckpoint = null
        lastNotifiedStatus = null
        lastNotificationAtMs = 0L
        _runState.value = ActiveRunState(
            bandConnection = bandConnection,
            restored = false,
            starting = false,
        )
    }

    private suspend fun persistFinishedSession(
        sessionId: String,
        measured: SessionSummary,
        pending: List<TrackPointEntity>,
        flushJobs: List<Job>,
    ): Pair<SessionSummary, String> = withContext(Dispatchers.IO) {
        val repository = container.sessionRepository

        try {
            flushJobs.joinAll()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Error esperando el volcado de puntos de rastreo", e)
        }
        if (pending.isNotEmpty()) {
            trackPointMutex.withLock {
                try {
                    repository.appendTrackPoints(pending)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "No se pudieron guardar los últimos ${pending.size} puntos de rastreo", e)
                }
            }
        }

        val storedPoints = try {
            repository.getTrackPoints(sessionId).map { it.toRecord() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "No se pudieron leer los puntos para el TCX de $sessionId", e)
            emptyList()
        }

        val calibrated = treadmillFinalMeters
            ?.takeIf { measured.treadmill }
            ?.let { TreadmillCalibration.apply(measured, storedPoints, it) }
        val summary = calibrated?.summary ?: measured
        val points = calibrated?.points ?: storedPoints

        val settings = readSettings()
        val tcxPath = writeTcxFile(
            sessionId = sessionId,
            summary = summary,
            points = points,
            caloriesKcal = CalorieEstimator.estimate(summary, settings),
        ) ?: ""

        try {
            val finished = repository.finishSession(
                sessionId = sessionId,
                summary = summary,
                steps = summary.steps,
                tcxPath = tcxPath,
                endedAtMs = summary.endedAtMs,
                trackDistanceFactor = calibrated?.factor ?: 1.0,
            )
            if (finished && AutoUpload.shouldUpload(settings, summary)) {
                AutoUpload.schedule(applicationContext, sessionId)
            }
            if (!finished) {
                Log.w(TAG, "La sesión $sessionId ya estaba finalizada o no existe")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo guardar la sesión finalizada $sessionId", e)
        }
        summary to tcxPath
    }

    private fun writeTcxFile(
        sessionId: String,
        summary: SessionSummary,
        points: List<TrackPointRecord>,
        caloriesKcal: Int?,
    ): String? {
        return try {
            val xml = TcxWriter.write(summary, points, caloriesKcal)
            val dir = File(filesDir, EXPORTS_DIR)
            if (!dir.exists() && !dir.mkdirs()) {
                Log.e(TAG, "No se pudo crear el directorio de exportaciones: ${dir.absolutePath}")
                return null
            }
            val target = File(dir, "$sessionId.tcx")
            val temp = File(dir, "$sessionId.tcx.tmp")
            temp.writeText(xml, Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            target.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo escribir el TCX de $sessionId", e)
            null
        }
    }

    private suspend fun finalizeRuntime(summary: SessionSummary, tcxPath: String) {
        Log.i(
            TAG,
            "Entrenamiento ${summary.sessionId} finalizado; TCX=${tcxPath.ifEmpty { "no disponible" }}",
        )
        try {
            container.bandManager.disconnect()
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo desconectar la banda al finalizar", e)
        }
        releaseWakeLock()
        awaitSpeechCompletion()
        postFinalNotification(summary)
        finalizationCompleted = true
        when (val next = startCoordinator.onFinalizationSettled()) {
            is FinalizationStartCoordinator.PostFinalizationAction.StartPending -> {
                finalizationJob = null
                Log.i(
                    TAG,
                    "Entrenamiento ${summary.sessionId} finalizado; se inicia el inicio en espera " +
                        next.plan.sessionId,
                )
                // Do not leave the foreground before handing over to the queued session: the
                // service may already be in the background (user left the app while the completion
                // speech played), and Android would reject a fresh startForeground() there.
                resetAfterFinalizationForNewStart()
                launchStart(next.plan)
                return
            }
            FinalizationStartCoordinator.PostFinalizationAction.StopAfterDelay -> Unit
        }
        stopForegroundCompat()
        delay(FINAL_STOP_DELAY_MS)
        stopSelf()
    }

    private suspend fun awaitSpeechCompletion() {
        val deadline = SystemClock.elapsedRealtime() + SPEECH_WAIT_MS
        while (speaker?.isSpeaking == true && SystemClock.elapsedRealtime() < deadline) {
            delay(SPEECH_WAIT_POLL_MS)
        }
        try {
            speaker?.shutdown()
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo apagar el TTS al finalizar", e)
        }
        speaker = null
        releaseTones()
    }

    private fun abortStart() {
        tickerJob?.cancel()
        tickerJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        bandJobs.forEach { it.cancel() }
        bandJobs.clear()
        try {
            locationSampler?.stop()
        } catch (_: Exception) {
            // Best effort.
        }
        locationSampler = null
        stopStepSampler()
        stepSampler = null
        releaseTones()
        preparing = false
        if (engine != null) {
            try {
                container.bandManager.disconnect()
            } catch (_: Exception) {
                // Best effort.
            }
        }
        try {
            speaker?.shutdown()
        } catch (_: Exception) {
            // Best effort.
        }
        speaker = null
        vibration = null
        releaseWakeLock()
        engine = null
        activeSessionId = null
        startCoordinator.reset()
        _runState.value = ActiveRunState(
            bandConnection = bandConnection,
            restored = false,
            starting = false,
        )
        stopForegroundCompat()
        stopSelf()
    }

    // ---------- Helpers ----------

    private suspend fun readSettings(): AppSettings = withContext(Dispatchers.IO) {
        try {
            container.settingsRepository.current()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "No se pudieron leer los ajustes; se usan valores por defecto", e)
            AppSettings()
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLock() {
        if (wakeLock != null) return
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val lock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            lock.setReferenceCounted(false)
            lock.acquire()
            wakeLock = lock
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo adquirir el wakelock", e)
        }
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        wakeLock = null
        try {
            if (lock.isHeld) lock.release()
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo liberar el wakelock", e)
        }
    }

    private fun TrackPointEntity.toRecord(): TrackPointRecord = TrackPointRecord(
        timeMs = timeMs,
        latitude = latitude,
        longitude = longitude,
        elevationM = elevationM,
        accuracyM = accuracyM,
        distanceMeters = distanceMeters,
        activeTimeMs = activeTimeMs,
        heartRate = heartRate,
        stepIndex = stepIndex,
        cadence = cadence,
    )

    companion object {
        const val ACTION_START = "cr.pulso.app.action.START"
        const val ACTION_PAUSE = "cr.pulso.app.action.PAUSE"
        const val ACTION_RESUME = "cr.pulso.app.action.RESUME"
        const val ACTION_SKIP = "cr.pulso.app.action.SKIP"
        const val ACTION_CONFIRM_FINISH = "cr.pulso.app.action.CONFIRM_FINISH"
        const val ACTION_RESTORE = "cr.pulso.app.action.RESTORE"
        const val ACTION_CANCEL_START = "cr.pulso.app.action.CANCEL_START"
        const val ACTION_TREADMILL_SPEED = "cr.pulso.app.action.TREADMILL_SPEED"
        const val EXTRA_SPEED_DELTA_KMH = "speed_delta_kmh"
        const val EXTRA_FINAL_DISTANCE_METERS = "final_distance_meters"
        const val EXTRA_PLAN_JSON = "plan_json"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_OPEN_FINISH_CONFIRM = "open_finish_confirm"
        const val EXTRA_OPEN_ACTIVE_RUN = "open_active_run"
        const val NOTIF_ID_ACTIVE = 1001
        const val NOTIF_ID_FINAL = 1002

        private const val TAG = "WorkoutService"
        private const val WAKE_LOCK_TAG = "pulso:workout"
        private const val EXPORTS_DIR = "exports"
        private const val COUNTDOWN_POLLS = 10
        private const val TICK_INTERVAL_MS = 250L
        private const val CHECKPOINT_INTERVAL_MS = 2_000L
        private const val TRACK_FLUSH_INTERVAL_MS = 3_000L
        private const val NOTIFICATION_MIN_INTERVAL_MS = 1_000L
        private const val RECONNECT_INTERVAL_MS = 5_000L
        private const val SPEECH_WAIT_MS = 5_000L
        private const val SPEECH_WAIT_POLL_MS = 100L
        private const val FINAL_STOP_DELAY_MS = 6_000L

        private val ServiceJson: Json = Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

        fun start(context: Context, plan: SessionPlan) {
            val intent = Intent(context, WorkoutService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_PLAN_JSON, ServiceJson.encodeToString(plan))
            ContextCompat.startForegroundService(context, intent)
        }

        fun sendAction(context: Context, action: String) {
            context.startService(Intent(context, WorkoutService::class.java).setAction(action))
        }

        /** [finalDistanceMeters] replaces the estimate of a treadmill workout. */
        fun confirmFinish(context: Context, finalDistanceMeters: Double?) {
            val intent = Intent(context, WorkoutService::class.java).setAction(ACTION_CONFIRM_FINISH)
            finalDistanceMeters?.let { intent.putExtra(EXTRA_FINAL_DISTANCE_METERS, it) }
            context.startService(intent)
        }

        fun adjustTreadmillSpeed(context: Context, deltaKmh: Double) {
            context.startService(
                Intent(context, WorkoutService::class.java)
                    .setAction(ACTION_TREADMILL_SPEED)
                    .putExtra(EXTRA_SPEED_DELTA_KMH, deltaKmh),
            )
        }
    }
}
