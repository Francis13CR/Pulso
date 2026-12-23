package cr.pulso.app.ui.active

import cr.pulso.app.ui.templates.parseDistanceInput
import cr.pulso.app.ui.common.PulsoTextField
import cr.pulso.app.core.model.Treadmill
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.PaddingValues
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.AppContainer
import cr.pulso.app.ble.BandConnectionState
import cr.pulso.app.core.model.ActiveStep
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.FreeRunGoals
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionSnapshot
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.Zones
import cr.pulso.app.session.WorkoutService
import cr.pulso.app.ui.common.ConfirmDialog
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.common.TonalButton
import cr.pulso.app.ui.common.formatActiveTime
import cr.pulso.app.ui.common.formatDistanceKm
import cr.pulso.app.ui.common.formatPace
import cr.pulso.app.ui.common.rememberWorkoutServiceState
import cr.pulso.app.ui.theme.PulsoNumberHuge
import cr.pulso.app.ui.theme.PulsoNumberLarge
import cr.pulso.app.ui.theme.PulsoNumberMedium
import cr.pulso.app.ui.templates.DistanceUnit
import cr.pulso.app.ui.templates.formatDistanceInput
import cr.pulso.app.workout.StepLabels
import kotlinx.coroutines.delay

private const val EMPTY_STATE_GRACE_MS = 1_500L
private const val BIND_TIMEOUT_MS = 3_000L
private const val ACTION_DEBOUNCE_MS = 600L

/**
 * Live workout screen (screen 4). Observes the bound [WorkoutService] state; never
 * evaluates alerts or draws a map. Back leaves the session running and returns home.
 * An interval plan that reaches its end keeps recording as a free run; when the user finishes
 * the session it navigates once to Summary(sessionId). [finishConfirmRequested] carries the notification
 * «Finalizar» request so the same confirmation dialog is opened here.
 */
@Composable
fun ActiveRunScreen(
    container: AppContainer,
    finishConfirmRequested: Boolean,
    onFinishConfirmHandled: () -> Unit,
    onFinished: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var bindRetryKey by remember { mutableIntStateOf(0) }
    val serviceFlow = rememberWorkoutServiceState(retryKey = bindRetryKey)
    val runState by serviceFlow.collectAsStateWithLifecycle(initialValue = null)
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = AppSettings(),
    )

    val rawSnapshot = runState?.snapshot
    val activeSnapshot = rawSnapshot?.takeIf { it.status != SessionStatus.FINISHED }
    val finishedSnapshot = rawSnapshot?.takeIf { it.status == SessionStatus.FINISHED }

    var closingSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var navigatedSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var finishDialogVisible by rememberSaveable { mutableStateOf(false) }
    var emptyGraceElapsed by remember { mutableStateOf(false) }
    var bindTimedOut by remember { mutableStateOf(false) }

    val bound = runState != null
    val serviceStarting = runState?.starting == true

    // Never stay on the loading spinner forever if binding fails (e.g. bindService
    // returns false or the service never connects): expose a retryable error state.
    LaunchedEffect(bound, bindRetryKey) {
        if (bound) {
            bindTimedOut = false
            return@LaunchedEffect
        }
        bindTimedOut = false
        delay(BIND_TIMEOUT_MS)
        bindTimedOut = true
    }

    // While binding/starting/restoring (including a queued start waiting for the
    // previous session's finalization), don't flash "no active session" immediately.
    LaunchedEffect(bound, rawSnapshot?.sessionId, serviceStarting) {
        if (!bound || rawSnapshot != null || serviceStarting) {
            emptyGraceElapsed = false
            return@LaunchedEffect
        }
        emptyGraceElapsed = false
        delay(EMPTY_STATE_GRACE_MS)
        emptyGraceElapsed = true
    }

    // Remember the finished session even if the binding briefly reports null while
    // the service finishes shutting down, then navigate to Summary exactly once.
    LaunchedEffect(finishedSnapshot?.sessionId) {
        val finishedId = finishedSnapshot?.sessionId
        if (finishedId != null) {
            closingSessionId = finishedId
            finishDialogVisible = false
        }
    }

    val finishedTarget = finishedSnapshot?.sessionId ?: closingSessionId
    LaunchedEffect(finishedTarget) {
        val target = finishedTarget ?: return@LaunchedEffect
        if (navigatedSessionId != target) {
            navigatedSessionId = target
            onFinished(target)
        }
    }

    // Notification «Finalizar» launches MainActivity with EXTRA_OPEN_FINISH_CONFIRM.
    // Open the same confirmation dialog once the bound service reports an active run;
    // otherwise consume the request harmlessly (no dangling dialog on an empty screen).
    LaunchedEffect(
        finishConfirmRequested,
        runState != null,
        rawSnapshot?.sessionId,
        rawSnapshot?.status,
        serviceStarting,
        emptyGraceElapsed,
        bindTimedOut,
    ) {
        if (!finishConfirmRequested) return@LaunchedEffect
        if (runState == null) {
            if (bindTimedOut) onFinishConfirmHandled()
            return@LaunchedEffect
        }
        if (serviceStarting && rawSnapshot == null) return@LaunchedEffect
        when {
            rawSnapshot == null -> if (emptyGraceElapsed) onFinishConfirmHandled()
            rawSnapshot.status == SessionStatus.FINISHED -> onFinishConfirmHandled()
            else -> {
                finishDialogVisible = true
                onFinishConfirmHandled()
            }
        }
    }

    val isFinalizing = finishedTarget != null
    BackHandler(enabled = !isFinalizing) { onBack() }

    val lastActionAt = remember { mutableMapOf<String, Long>() }
    fun sendAction(action: String) {
        val now = SystemClock.elapsedRealtime()
        if (canSendAction(lastActionAt[action], now, ACTION_DEBOUNCE_MS)) {
            lastActionAt[action] = now
            WorkoutService.sendAction(context, action)
        }
    }

    val countdownSec = runState?.countdownSec
    if (countdownSec != null) {
        CountdownScreen(
            title = activeSnapshot?.title.orEmpty(),
            seconds = countdownSec,
            onCancel = {
                WorkoutService.sendAction(context, WorkoutService.ACTION_CANCEL_START)
                onBack()
            },
        )
        return
    }

    if (activeSnapshot != null) {
        ActiveRunContent(
            snapshot = activeSnapshot,
            restored = runState?.restored == true,
            bandConnection = runState?.bandConnection ?: BandConnectionState.Disconnected,
            bandConfigured = !settings.bandAddress.isNullOrBlank(),
            cadenceAvailable = runState?.cadenceAvailable == true,
            zones = settings.zones,
            showFinishDialog = finishDialogVisible,
            onShowFinishDialog = { finishDialogVisible = true },
            onDismissFinishDialog = { finishDialogVisible = false },
            onSendAction = { action -> sendAction(action) },
            onAdjustSpeed = { delta -> WorkoutService.adjustTreadmillSpeed(context, delta) },
            onConfirmFinish = { meters -> WorkoutService.confirmFinish(context, meters) },
            onBack = onBack,
        )
        return
    }

    when {
        isFinalizing -> ActiveRunMessageScreen(
            message = "Entrenamiento guardado",
            onBack = null,
            showProgress = true,
        )
        !bound && bindTimedOut -> ActiveRunMessageScreen(
            message = "No se pudo conectar con el entrenamiento",
            onBack = onBack,
            showProgress = false,
            actionText = "Reintentar",
            onAction = {
                bindTimedOut = false
                bindRetryKey++
            },
        )
        !bound || serviceStarting || !emptyGraceElapsed -> ActiveRunMessageScreen(
            message = "Cargando entrenamiento…",
            onBack = onBack,
            showProgress = true,
        )
        else -> ActiveRunMessageScreen(
            message = "No hay entrenamiento activo",
            onBack = onBack,
            showProgress = false,
            actionText = "Volver a inicio",
            onAction = onBack,
        )
    }
}

@Composable
private fun ActiveRunContent(
    snapshot: SessionSnapshot,
    restored: Boolean,
    bandConnection: BandConnectionState,
    bandConfigured: Boolean,
    cadenceAvailable: Boolean,
    zones: List<HrZone>,
    showFinishDialog: Boolean,
    onShowFinishDialog: () -> Unit,
    onDismissFinishDialog: () -> Unit,
    onSendAction: (String) -> Unit,
    onAdjustSpeed: (Double) -> Unit,
    onConfirmFinish: (Double?) -> Unit,
    onBack: () -> Unit,
) {
    val isPaused = snapshot.status == SessionStatus.PAUSED
    val isRunning = snapshot.status == SessionStatus.RUNNING
    val isInterval = snapshot.mode == SessionMode.INTERVAL

    Scaffold(
        topBar = {
            PulsoTopBar(
                title = snapshot.title.ifBlank { "Entrenamiento" },
                onBack = onBack,
            )
        },
        bottomBar = {
            ActiveRunControls(
                isRunning = isRunning,
                isPaused = isPaused,
                isInterval = isInterval,
                hasActiveStep = snapshot.activeStep != null,
                onPauseResume = {
                    onSendAction(
                        if (isPaused) WorkoutService.ACTION_RESUME else WorkoutService.ACTION_PAUSE,
                    )
                },
                onSkip = { onSendAction(WorkoutService.ACTION_SKIP) },
                onFinish = onShowFinishDialog,
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isPaused) {
                PausedBanner(automatic = snapshot.autoPaused)
            }
            if (restored) {
                Tag(
                    text = "Sesión restaurada",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            StatusWarnings(
                bandConnection = bandConnection,
                bandConfigured = bandConfigured,
                gpsHasFix = snapshot.gpsHasFix || snapshot.treadmillSpeedKmh != null,
            )
            HeartRateBlock(snapshot = snapshot, zones = zones)
            MetricsRow(snapshot = snapshot)
            snapshot.treadmillSpeedKmh?.let { speed ->
                TreadmillSpeedCard(speedKmh = speed, onAdjust = onAdjustSpeed)
            }
            if (cadenceAvailable) {
                CadenceRow(cadenceSpm = snapshot.cadenceSpm)
            }
            if (isInterval) {
                val step = snapshot.activeStep
                if (step != null) {
                    IntervalStepCard(step = step, hrBpm = snapshot.hrBpm)
                } else if (snapshot.planCompleted) {
                    PlanCompletedCard(snapshot = snapshot)
                }
            } else {
                FreeGoalsCard(goals = snapshot.freeGoals, snapshot = snapshot)
            }
        }
    }

    if (showFinishDialog && snapshot.treadmillSpeedKmh != null) {
        TreadmillFinishDialog(
            estimatedMeters = snapshot.distanceMeters,
            onConfirm = { meters ->
                onDismissFinishDialog()
                onConfirmFinish(meters)
            },
            onDismiss = onDismissFinishDialog,
        )
    } else if (showFinishDialog) {
        ConfirmDialog(
            title = "¿Finalizar y guardar el entrenamiento?",
            message = "Se guardará lo registrado hasta ahora.",
            confirmText = "Finalizar",
            dismissText = "Cancelar",
            onConfirm = {
                onDismissFinishDialog()
                onSendAction(WorkoutService.ACTION_CONFIRM_FINISH)
            },
            onDismiss = onDismissFinishDialog,
        )
    }
}

@Composable
private fun CountdownScreen(title: String, seconds: Int, onCancel: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = title.ifBlank { "Entrenamiento" },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Text(text = "$seconds", style = PulsoNumberHuge)
        Text(text = "Prepárate", style = MaterialTheme.typography.titleLarge)
        SecondaryButton(
            text = "Cancelar",
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ActiveRunControls(
    isRunning: Boolean,
    isPaused: Boolean,
    isInterval: Boolean,
    hasActiveStep: Boolean,
    onPauseResume: () -> Unit,
    onSkip: () -> Unit,
    onFinish: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrimaryButton(
                text = if (isPaused) "Reanudar" else "Pausar",
                onClick = onPauseResume,
                modifier = Modifier
                    .weight(1.2f)
                    .heightIn(min = 60.dp),
            )
            if (isInterval && hasActiveStep) {
                TonalButton(
                    text = "Saltar",
                    onClick = onSkip,
                    enabled = isRunning,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 60.dp),
                )
            }
            SecondaryButton(
                text = "Finalizar",
                onClick = onFinish,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 60.dp),
            )
        }
    }
}

@Composable
private fun PausedBanner(automatic: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    ) {
        Text(
            text = if (automatic) "PAUSA AUTOMÁTICA" else "PAUSADO",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun StatusWarnings(
    bandConnection: BandConnectionState,
    bandConfigured: Boolean,
    gpsHasFix: Boolean,
) {
    val bandMessage: String? = when (bandConnection) {
        is BandConnectionState.Connected -> null
        is BandConnectionState.Connecting -> "Conectando banda…"
        is BandConnectionState.Error -> "Banda desconectada"
        BandConnectionState.Disconnected, BandConnectionState.Scanning ->
            if (bandConfigured) "Banda desconectada" else "Sin banda"
    }
    if (bandMessage != null) {
        val (container, content) = when (bandConnection) {
            is BandConnectionState.Error -> MaterialTheme.colorScheme.errorContainer to
                MaterialTheme.colorScheme.onErrorContainer
            else -> MaterialTheme.colorScheme.surfaceVariant to
                MaterialTheme.colorScheme.onSurfaceVariant
        }
        Banner(text = bandMessage, containerColor = container, contentColor = content)
    }
    if (!gpsHasFix) {
        Banner(
            text = "Buscando GPS…",
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HeartRateBlock(snapshot: SessionSnapshot, zones: List<HrZone>) {
    val hr = snapshot.hrBpm
    val zone = hr?.let { Zones.zoneFor(zones, it) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = hr?.toString() ?: "--",
                style = PulsoNumberHuge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                softWrap = false,
            )
            Row(
                modifier = Modifier.padding(start = 8.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "bpm",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (zone != null) {
                    Tag(
                        text = "Z$zone",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
        }
        val hrGoal = snapshot.freeGoals?.hr
        if (hrGoal != null) {
            val status = hrGoalStatus(hr, hrGoal.lowBpm, hrGoal.highBpm)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Objetivo FC ${hrGoal.lowBpm}–${hrGoal.highBpm} bpm",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                StatusChip(status)
            }
        }
    }
}

@Composable
private fun MetricsRow(snapshot: SessionSnapshot) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MetricCard(
            title = "Ritmo",
            value = formatPace(snapshot.currentPaceSecPerKm),
            unit = "/km",
            modifier = Modifier.weight(1f),
        )
        MetricCard(
            title = "Distancia",
            value = formatDistanceKm(snapshot.distanceMeters),
            unit = "km",
            modifier = Modifier.weight(1f),
        )
        MetricCard(
            title = "Tiempo",
            value = formatActiveTime(snapshot.activeTimeMs),
            unit = null,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TreadmillSpeedCard(speedKmh: Double, onAdjust: (Double) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Velocidad de la cinta",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "${Treadmill.format(speedKmh)} km/h",
                style = PulsoNumberMedium,
                maxLines = 1,
                softWrap = false,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(-0.5 to "−0,5", -0.1 to "−0,1", 0.1 to "+0,1", 0.5 to "+0,5").forEach { (delta, label) ->
                    OutlinedButton(
                        onClick = { onAdjust(delta) },
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp),
                    ) {
                        Text(text = label, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun TreadmillFinishDialog(
    estimatedMeters: Double,
    onConfirm: (Double?) -> Unit,
    onDismiss: () -> Unit,
) {
    // The session keeps running behind the dialog, so the estimate shown is the one at opening.
    val initialText = rememberSaveable { formatDistanceKm(estimatedMeters) }
    var text by rememberSaveable { mutableStateOf(initialText) }
    val meters = parseDistanceInput(text, DistanceUnit.KILOMETERS)
    val unchanged = text.isBlank() || text == initialText
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "¿Finalizar y guardar el entrenamiento?",
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Escribe la distancia que marca la cinta para corregir ritmos y parciales, " +
                        "o deja la estimada.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                PulsoTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = "Distancia de la cinta (km)",
                    isError = !unchanged && meters == null,
                    supportingText = if (!unchanged && meters == null) "Usa un número mayor que 0 (ej. 5,2)." else null,
                    keyboardType = KeyboardType.Decimal,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(if (unchanged) null else meters?.toDouble()) },
                enabled = unchanged || meters != null,
            ) {
                Text(text = "Finalizar", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancelar", style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

@Composable
private fun CadenceRow(cadenceSpm: Int?) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Cadencia",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = cadenceSpm?.toString() ?: "--",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
            Text(
                text = "pasos/min",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MetricCard(
    title: String,
    value: String,
    unit: String?,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 98.dp)
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = value,
                style = if (value.length > 5) {
                    MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                } else {
                    PulsoNumberMedium
                },
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            if (unit != null) {
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun IntervalStepCard(step: ActiveStep, hrBpm: Int?) {
    val (container, content) = when (step.kind) {
        BlockType.REST -> MaterialTheme.colorScheme.secondaryContainer to
            MaterialTheme.colorScheme.onSecondaryContainer
        BlockType.WORK -> MaterialTheme.colorScheme.primaryContainer to
            MaterialTheme.colorScheme.onPrimaryContainer
        BlockType.WARMUP, BlockType.COOLDOWN -> MaterialTheme.colorScheme.tertiaryContainer to
            MaterialTheme.colorScheme.onTertiaryContainer
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = container,
            contentColor = content,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = step.label.ifBlank { defaultStepLabel(step.kind) },
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val remaining = when {
                step.remainingMs != null -> formatActiveTime(step.remainingMs)
                step.remainingMeters != null -> formatRemainingDistance(step.remainingMeters)
                else -> "—"
            }
            Text(
                text = remaining,
                style = PulsoNumberLarge,
                maxLines = 1,
                softWrap = false,
            )
            val target = step.target
            val targetText = StepLabels.targetText(target)
            if (targetText != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Objetivo: $targetText",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    if (target is GoalTarget.HeartRate) {
                        StatusChip(hrGoalStatus(hrBpm, target.lowBpm, target.highBpm))
                    }
                }
            }
            val nextLabel = step.nextLabel?.takeIf { it.isNotBlank() }
            if (nextLabel != null) {
                Text(
                    text = "Siguiente: $nextLabel",
                    style = MaterialTheme.typography.bodyLarge,
                    color = content.copy(alpha = 0.85f),
                )
            }
        }
    }
}

@Composable
private fun PlanCompletedCard(snapshot: SessionSnapshot) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Entrenamiento completado",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "+${formatDistanceKm(snapshot.extraDistanceMeters)} km · " +
                    formatActiveTime(snapshot.extraTimeMs),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Sigues en modo libre: todo se sigue sumando hasta que toques «Finalizar».",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

private fun defaultStepLabel(kind: BlockType): String = when (kind) {
    BlockType.WARMUP -> "Calentamiento"
    BlockType.WORK -> "Trabajo"
    BlockType.REST -> "Descanso"
    BlockType.COOLDOWN -> "Enfriamiento"
}

@Composable
private fun FreeGoalsCard(goals: FreeRunGoals?, snapshot: SessionSnapshot) {
    val distanceGoal = goals?.distanceMeters
    val paceGoal = goals?.pace
    val hrGoal = goals?.hr
    if (distanceGoal == null && paceGoal == null && hrGoal == null) {
        Text(
            text = "Sin objetivos: registrando libremente.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
        )
        return
    }
    OutlinedSectionCard {
        Text(
            text = "Objetivos",
            style = MaterialTheme.typography.titleMedium,
        )
        if (distanceGoal != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Distancia",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${formatDistanceKm(snapshot.distanceMeters)} / " +
                            "${formatDistanceInput(distanceGoal, DistanceUnit.KILOMETERS)} km",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (snapshot.distanceGoalReached) {
                    Tag(
                        text = "Objetivo cumplido",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        if (paceGoal != null) {
            GoalRow(
                title = "Ritmo",
                detail = StepLabels.targetText(paceGoal) ?: "—",
                status = paceGoalStatus(
                    paceSecPerKm = snapshot.currentPaceSecPerKm,
                    fastSecPerKm = paceGoal.lowSecPerKm,
                    slowSecPerKm = paceGoal.highSecPerKm,
                ),
            )
        }
        if (hrGoal != null) {
            GoalRow(
                title = "FC",
                detail = StepLabels.targetText(hrGoal) ?: "—",
                status = hrGoalStatus(snapshot.hrBpm, hrGoal.lowBpm, hrGoal.highBpm),
            )
        }
    }
}

@Composable
private fun GoalRow(
    title: String,
    detail: String,
    status: GoalStatus,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
        }
        StatusChip(status)
    }
}

@Composable
private fun StatusChip(status: GoalStatus) {
    val (container, content) = when {
        !status.hasData -> MaterialTheme.colorScheme.surfaceVariant to
            MaterialTheme.colorScheme.onSurfaceVariant
        status.inRange -> MaterialTheme.colorScheme.tertiaryContainer to
            MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.errorContainer to
            MaterialTheme.colorScheme.onErrorContainer
    }
    Tag(
        text = status.label,
        containerColor = container,
        contentColor = content,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
private fun Tag(
    text: String,
    containerColor: Color,
    contentColor: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = style,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun Banner(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun ActiveRunMessageScreen(
    message: String,
    onBack: (() -> Unit)?,
    showProgress: Boolean,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Scaffold(
        topBar = { PulsoTopBar(title = "Entrenamiento", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (showProgress) {
                    CircularProgressIndicator()
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                if (actionText != null && onAction != null) {
                    PrimaryButton(
                        text = actionText,
                        onClick = onAction,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
