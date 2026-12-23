package cr.pulso.app.ui.summary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.AppContainer
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.CalorieEstimator
import cr.pulso.app.core.model.FreeGoalsResult
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.HrCheckStatus
import cr.pulso.app.core.model.RangeStats
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.StepResult
import cr.pulso.app.core.model.StepSpec
import cr.pulso.app.core.model.UploadStatus
import cr.pulso.app.core.model.extraSegment
import cr.pulso.app.data.SessionDetail
import cr.pulso.app.data.SessionRepository
import cr.pulso.app.data.SessionUploader
import cr.pulso.app.data.db.SessionEntity
import cr.pulso.app.export.TcxExport
import cr.pulso.app.export.TcxShare
import cr.pulso.app.strava.UploadOutcome
import cr.pulso.app.strava.stravaConfigured
import cr.pulso.app.strava.stravaHasCredentials
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.common.formatActiveTime
import cr.pulso.app.ui.common.formatDistanceKm
import cr.pulso.app.ui.common.formatPace
import cr.pulso.app.ui.common.formatSessionDateTime
import cr.pulso.app.ui.common.openExternalUrl
import cr.pulso.app.workout.StepLabels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

sealed interface SessionDetailUiState {
    data object Loading : SessionDetailUiState
    data object NotFound : SessionDetailUiState
    data class Error(val message: String) : SessionDetailUiState
    data class Loaded(val detail: SessionDetail) : SessionDetailUiState
}

internal enum class SessionDetailLoadAction {
    LOADED,
    RETRY,
    NOT_FOUND,
}

/**
 * Decides what to do with a detail load attempt. Right after a workout ends the
 * ActiveRun screen navigates to Summary before the service commits the finished row,
 * so an unfinished session (or a row not created yet) is retried briefly instead of
 * flashing an empty "resumen no disponible" / uploadable summary.
 */
internal object SessionDetailLoadPolicy {
    const val MAX_PENDING_ATTEMPTS = 40
    const val RETRY_DELAY_MS = 250L

    fun decide(detail: SessionDetail?, attempt: Int): SessionDetailLoadAction = when {
        detail == null -> if (attempt < MAX_PENDING_ATTEMPTS) {
            SessionDetailLoadAction.RETRY
        } else {
            SessionDetailLoadAction.NOT_FOUND
        }
        detail.summary == null && detail.session.status != SessionStatus.FINISHED.name ->
            if (attempt < MAX_PENDING_ATTEMPTS) {
                SessionDetailLoadAction.RETRY
            } else {
                SessionDetailLoadAction.LOADED
            }
        else -> SessionDetailLoadAction.LOADED
    }
}

internal fun SessionDetail.hasSummaryForActions(): Boolean = summary != null

/**
 * Loads a session detail and refreshes it whenever the finished session row changes
 * (e.g. upload state transitions from the application-scoped uploader). Returns the
 * current state plus a retry/reload trigger.
 */
@Composable
fun rememberSessionDetailState(
    repository: SessionRepository,
    sessionId: String,
): Pair<SessionDetailUiState, () -> Unit> {
    var state by remember(sessionId) { mutableStateOf<SessionDetailUiState>(SessionDetailUiState.Loading) }
    var reloadTick by remember(sessionId) { mutableIntStateOf(0) }
    val historyFlow = remember(repository) { repository.observeHistory() }
    val history by historyFlow.collectAsStateWithLifecycle<List<SessionEntity>?>(initialValue = null)
    val ready = history != null
    val row = history?.firstOrNull { it.id == sessionId }

    LaunchedEffect(sessionId, ready, row, reloadTick) {
        if (!ready) return@LaunchedEffect
        if (state !is SessionDetailUiState.Loaded) {
            state = SessionDetailUiState.Loading
        }
        var attempt = 0
        while (true) {
            val detail = try {
                withContext(Dispatchers.IO) {
                    repository.getSessionDetail(sessionId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = SessionDetailUiState.Error(e.message ?: "No se pudo cargar la sesión.")
                return@LaunchedEffect
            }
            when (SessionDetailLoadPolicy.decide(detail, attempt)) {
                SessionDetailLoadAction.LOADED -> {
                    state = if (detail == null) {
                        SessionDetailUiState.NotFound
                    } else {
                        SessionDetailUiState.Loaded(detail)
                    }
                    return@LaunchedEffect
                }
                SessionDetailLoadAction.NOT_FOUND -> {
                    state = SessionDetailUiState.NotFound
                    return@LaunchedEffect
                }
                SessionDetailLoadAction.RETRY -> {
                    if (state !is SessionDetailUiState.Loading) {
                        state = SessionDetailUiState.Loading
                    }
                    attempt++
                    delay(SessionDetailLoadPolicy.RETRY_DELAY_MS)
                }
            }
        }
    }
    return state to { reloadTick++ }
}

@Composable
fun SessionSummaryContent(
    detail: SessionDetail,
    container: AppContainer,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = detail.summary
    val session = detail.session
    val context = LocalContext.current
    val settingsRepository = container.settingsRepository
    val settingsFlow = remember(settingsRepository) { settingsRepository.settings }
    val settings by settingsFlow.collectAsStateWithLifecycle<AppSettings?>(initialValue = null)
    val uploader = container.sessionUploader
    val scope = rememberCoroutineScope()
    val sessionId = session.id
    var uploading by remember(sessionId) { mutableStateOf(false) }
    var exporting by remember(sessionId) { mutableStateOf(false) }
    var actionMessage by remember(sessionId) { mutableStateOf<String?>(null) }
    var errorDismissed by remember(sessionId) { mutableStateOf(false) }
    val uploadStatus = parseUploadStatus(session.uploadStatus)
    val dbUploadError = session.uploadError?.takeIf { it.isNotBlank() }
    var stalenessNowMs by remember(sessionId) { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(uploadStatus, dbUploadError) {
        errorDismissed = false
    }
    // While a persisted UPLOADING state is showing (no local upload running), keep
    // checking time so an abandoned upload becomes retryable without leaving the screen.
    LaunchedEffect(uploadStatus, uploading) {
        stalenessNowMs = System.currentTimeMillis()
        if (uploadStatus == UploadStatus.UPLOADING && !uploading) {
            while (true) {
                delay(5_000L)
                stalenessNowMs = System.currentTimeMillis()
            }
        }
    }
    val uploadInProgressStale = uploadStatus == UploadStatus.UPLOADING &&
        SessionUploader.isUploadInProgressStale(
            status = uploadStatus,
            lastUpdatedAtMs = session.lastUpdatedAtMs,
            nowMs = stalenessNowMs,
        )

    val canUseSummaryActions = detail.hasSummaryForActions()

    val startUpload: (Boolean) -> Unit = { allowReupload ->
        if (canUseSummaryActions && !uploading) {
            uploading = true
            actionMessage = null
            errorDismissed = false
            // Application-scoped: leaving the screen must not cancel the upload or
            // strand the session in UPLOADING. The DB row update refreshes the UI via
            // the history flow observed by the screen.
            container.appScope.launch {
                val outcome = uploader.upload(sessionId, allowReupload = allowReupload)
                withContext(Dispatchers.Main) {
                    uploading = false
                    actionMessage = when (outcome) {
                        is UploadOutcome.Error -> outcome.message
                        is UploadOutcome.Timeout -> SessionUploader.TIMEOUT_MESSAGE
                        is UploadOutcome.Success -> null
                    }
                }
            }
        }
    }

    val startExport: () -> Unit = {
        if (canUseSummaryActions && !exporting) {
            exporting = true
            actionMessage = null
            scope.launch {
                val result = TcxExport.resolveTcxFile(
                    sessionRepository = container.sessionRepository,
                    detail = detail,
                    filesDir = context.applicationContext.filesDir,
                    settings = container.settingsRepository.current(),
                )
                val file = result.getOrNull()
                if (file == null) {
                    exporting = false
                    actionMessage = result.exceptionOrNull()?.message
                        ?: "No se pudo generar el archivo TCX."
                } else {
                    val shareResult = TcxShare.share(context, file)
                    exporting = false
                    shareResult.onFailure { error ->
                        actionMessage = error.message ?: "No se pudo compartir el archivo TCX."
                    }
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HeaderCard(detail, summary)

        if (summary == null) {
            OutlinedSectionCard {
                Text(
                    text = "El resumen de este entrenamiento no está disponible.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            SectionTitle("Totales")
            TotalsCard(summary, settings)

            if (summary.mode == SessionMode.FREE) {
                SectionTitle("Objetivos")
                FreeGoalsCard(summary.freeGoals)
            } else {
                SectionTitle("Pasos")
                StepsCard(summary, detail.plan.steps)
                RoutineComparisonSection(detail, summary, container.sessionRepository)
            }

            SessionAnalysisSection(detail, summary, container.sessionRepository, settings?.zones)

            SectionTitle("Splits por km")
            SplitsCard(summary)
        }

        if (canUseSummaryActions) {
            SectionTitle("Strava")
            StravaCard(
                detail = detail,
                settings = settings,
                uploadStatus = uploadStatus,
                uploading = uploading,
                uploadInProgressStale = uploadInProgressStale,
                errorDismissed = errorDismissed,
                onDismissError = { errorDismissed = true },
                onUpload = { startUpload(false) },
                onReupload = { startUpload(true) },
                onOpenSettings = onOpenSettings,
                onOpenActivity = { activityId ->
                    openExternalUrl(context, container.stravaClient.activityUrl(activityId))
                        .onFailure { error ->
                            actionMessage = error.message ?: "No se pudo abrir Strava."
                        }
                },
            )

            SectionTitle("Archivo TCX")
            OutlinedSectionCard {
                Text(
                    text = "Comparte el archivo TCX de esta sesión o súbelo manualmente a Strava.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SecondaryButton(
                    text = if (exporting) "Preparando TCX…" else "Exportar/compartir TCX",
                    onClick = { if (!exporting) startExport() },
                    enabled = !exporting,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val currentSettings = settings
            if (currentSettings != null) {
                SectionTitle("Análisis con IA")
                TrainingAnalysisSection(
                    detail = detail,
                    container = container,
                    settings = currentSettings,
                    onOpenSettings = onOpenSettings,
                )
            }
        }

        val localNotice = actionMessage
        if (!localNotice.isNullOrBlank() &&
            !(uploadStatus == UploadStatus.FAILED && localNotice == dbUploadError)
        ) {
            Text(
                text = localNotice,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private fun parseUploadStatus(raw: String): UploadStatus =
    runCatching { UploadStatus.valueOf(raw) }.getOrDefault(UploadStatus.NOT_UPLOADED)

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun HeaderCard(detail: SessionDetail, summary: SessionSummary?) {
    val title = summary?.title?.takeIf { it.isNotBlank() } ?: detail.session.title
    val startedAtMs = summary?.startedAtMs?.takeIf { it > 0L }
        ?: detail.session.startedAtMs.takeIf { it > 0L }
        ?: detail.session.endedAtMs
        ?: detail.session.lastUpdatedAtMs
    val mode = summary?.mode ?: detail.plan.mode
    val treadmill = detail.plan.treadmillSpeedKmh != null
    val modeLabel = when {
        mode == SessionMode.INTERVAL -> if (treadmill) "Intervalos en cinta" else "Intervalos"
        treadmill -> "Cinta"
        else -> "Corrida libre"
    }
    OutlinedSectionCard {
        Text(
            text = title.ifBlank { "Entrenamiento" },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = formatSessionDateTime(startedAtMs),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = modeLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun TotalsCard(summary: SessionSummary, settings: AppSettings?) {
    val calories = settings?.let {
        CalorieEstimator.estimate(summary.distanceMeters, summary.activeTimeMs, summary.avgHr, it)
    }
    OutlinedSectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MetricCell(
                label = "Tiempo activo",
                value = formatActiveTime(summary.activeTimeMs),
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = "Distancia",
                value = "${formatDistanceKm(summary.distanceMeters)} km",
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MetricCell(
                label = "Ritmo medio",
                value = "${formatPace(summary.avgPaceSecPerKm)} /km",
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = "FC media",
                value = summary.avgHr?.let { "$it bpm" } ?: "--",
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MetricCell(
                label = "FC máxima",
                value = summary.maxHr?.let { "$it bpm" } ?: "--",
                modifier = Modifier.weight(1f),
            )
            if (summary.pausedMs > 0L) {
                MetricCell(
                    label = "Tiempo en pausa",
                    value = formatActiveTime(summary.pausedMs),
                    modifier = Modifier.weight(1f),
                )
            } else {
                MetricCell(
                    label = "Estado",
                    value = if (summary.completedAllSteps) "Completo" else "Finalizado",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MetricCell(
                label = "Calorías (estimadas)",
                value = calories?.let { "$it kcal" } ?: "--",
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = "Cadencia media",
                value = summary.avgCadence?.let { "$it pasos/min" } ?: "--",
                modifier = Modifier.weight(1f),
            )
        }
        if (settings != null && settings.weightKg == null) {
            Text(
                text = "Agrega tu peso en Ajustes → Análisis con IA para estimar las calorías.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MetricCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

// ---------- Objetivos de corrida libre ----------

@Composable
private fun FreeGoalsCard(goals: FreeGoalsResult?) {
    OutlinedSectionCard {
        if (goals == null) {
            Text(
                text = "Sin objetivos configurados para esta corrida.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@OutlinedSectionCard
        }
        val hasAnyGoal = goals.distanceGoalMeters != null ||
            goals.paceStats != null ||
            goals.hrStats != null
        if (!hasAnyGoal) {
            Text(
                text = "Sin objetivos configurados para esta corrida.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@OutlinedSectionCard
        }
        goals.distanceGoalMeters?.let { meters ->
            Text(
                text = "Objetivo de distancia: ${formatDistanceKm(meters.toDouble())} km",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = if (goals.distanceGoalReached) "Cumplido" else "No cumplido",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = if (goals.distanceGoalReached) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
        goals.paceStats?.let { stats ->
            if (goals.distanceGoalMeters != null) HorizontalDivider()
            RangeStatsBlock(
                title = "Rango de ritmo",
                stats = stats,
                belowLabel = "Más rápido",
                aboveLabel = "Más lento",
            )
        }
        goals.hrStats?.let { stats ->
            if (goals.distanceGoalMeters != null || goals.paceStats != null) HorizontalDivider()
            RangeStatsBlock(
                title = "Rango de FC",
                stats = stats,
                belowLabel = "Por debajo",
                aboveLabel = "Por encima",
            )
        }
    }
}

@Composable
private fun RangeStatsBlock(
    title: String,
    stats: RangeStats,
    belowLabel: String,
    aboveLabel: String,
) {
    val totalMs = stats.belowLowMs + stats.inRangeMs + stats.aboveHighMs
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        RangeRow(
            label = "Dentro",
            ms = stats.inRangeMs,
            totalMs = totalMs,
            highlight = true,
        )
        RangeRow(label = belowLabel, ms = stats.belowLowMs, totalMs = totalMs)
        RangeRow(label = aboveLabel, ms = stats.aboveHighMs, totalMs = totalMs)
    }
}

@Composable
private fun RangeRow(
    label: String,
    ms: Long,
    totalMs: Long,
    highlight: Boolean = false,
) {
    val pct = rangePercentage(ms, totalMs)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = "${formatActiveTime(ms)} · $pct %",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (highlight) {
                MaterialTheme.colorScheme.tertiary
            } else {
                Color.Unspecified
            },
        )
    }
}

internal fun rangePercentage(ms: Long, totalMs: Long): Int {
    if (totalMs <= 0L || ms <= 0L) return 0
    return ((ms.toDouble() * 100.0) / totalMs.toDouble()).roundToInt()
}

// ---------- Pasos de intervalos ----------

@Composable
private fun StepsCard(summary: SessionSummary, specs: List<StepSpec>) {
    OutlinedSectionCard {
        if (summary.steps.isEmpty()) {
            Text(
                text = "Sin pasos registrados.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@OutlinedSectionCard
        }
        summary.steps.forEachIndexed { index, step ->
            val spec = specs.getOrNull(step.stepIndex)
            StepBlock(step = step, spec = spec)
            if (index < summary.steps.lastIndex) {
                HorizontalDivider()
            }
        }
        summary.extraSegment()?.let { extra ->
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = "Extra en modo libre", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Tiempo activo: ${formatActiveTime(extra.activeTimeMs)} · " +
                        "${formatDistanceKm(extra.distanceMeters)} km",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Ritmo medio: ${formatPace(extra.avgPaceSecPerKm)} /km",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun StepBlock(step: StepResult, spec: StepSpec?) {
    val statusText = if (step.skipped) "Saltado" else "Completado"
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = step.label.ifBlank { fallbackStepLabel(step.kind) },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (step.skipped) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.tertiary
                },
            )
        }
        StepLabels.targetText(spec?.target)?.let { targetText ->
            Text(
                text = "Objetivo: $targetText",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val timeLine = buildString {
            append("Tiempo activo: ")
            append(formatActiveTime(step.activeTimeMs))
            if (step.distanceMeters > 0.0) {
                append(" · ")
                append(formatDistanceKm(step.distanceMeters))
                append(" km")
            }
        }
        Text(text = timeLine, style = MaterialTheme.typography.bodyMedium)
        val metricsLine = buildString {
            append("Ritmo medio: ")
            append(formatPace(step.avgPaceSecPerKm))
            append(" /km")
            step.avgHr?.let {
                append(" · FC media: ")
                append(it)
                append(" bpm")
            }
        }
        Text(text = metricsLine, style = MaterialTheme.typography.bodyMedium)
        step.maxHr?.let { maxHr ->
            Text(text = "FC máxima: $maxHr bpm", style = MaterialTheme.typography.bodyMedium)
        }
        step.avgCadence?.let { cadence ->
            Text(
                text = "Cadencia media: $cadence pasos/min",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        val rep = step.repResult
        if (rep != null) {
            Text(
                text = "FC final: ${rep.endHr?.let { "$it bpm" } ?: "--"}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            rep.hrCheckStatus?.let { status ->
                Text(
                    text = "Control de FC: ${hrCheckLabel(status)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = when (status) {
                        HrCheckStatus.IN_RANGE -> MaterialTheme.colorScheme.tertiary
                        HrCheckStatus.BELOW, HrCheckStatus.ABOVE -> MaterialTheme.colorScheme.error
                        HrCheckStatus.NO_DATA -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        step.rangeStats?.let { stats ->
            val isPaceTarget = spec?.target is GoalTarget.Pace
            RangeStatsBlock(
                title = "Tiempo en rango",
                stats = stats,
                belowLabel = if (isPaceTarget) "Más rápido" else "Por debajo",
                aboveLabel = if (isPaceTarget) "Más lento" else "Por encima",
            )
        }
    }
}

private fun fallbackStepLabel(kind: BlockType): String = when (kind) {
    BlockType.WARMUP -> "Calentamiento"
    BlockType.WORK -> "Trabajo"
    BlockType.REST -> "Descanso"
    BlockType.COOLDOWN -> "Enfriamiento"
}

private fun hrCheckLabel(status: HrCheckStatus): String = when (status) {
    HrCheckStatus.IN_RANGE -> "Dentro"
    HrCheckStatus.BELOW -> "Por debajo"
    HrCheckStatus.ABOVE -> "Por encima"
    HrCheckStatus.NO_DATA -> "Sin dato"
}

// ---------- Splits ----------

@Composable
private fun SplitsCard(summary: SessionSummary) {
    OutlinedSectionCard {
        if (summary.splits.isEmpty()) {
            Text(
                text = "Sin splits por km (no se completó 1 km).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@OutlinedSectionCard
        }
        summary.splits.forEachIndexed { index, split ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Km ${split.kilometer}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    split.hrAtSplit?.let { hr ->
                        Text(
                            text = "FC: $hr bpm",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    split.avgCadence?.let { cadence ->
                        Text(
                            text = "Cadencia: $cadence pasos/min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = formatActiveTime(split.splitTimeMs),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${formatPace(split.splitPaceSecPerKm)} /km",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (index < summary.splits.lastIndex) HorizontalDivider()
        }
    }
}

// ---------- Tarjeta Strava ----------

@Composable
private fun StravaCard(
    detail: SessionDetail,
    settings: AppSettings?,
    uploadStatus: UploadStatus,
    uploading: Boolean,
    uploadInProgressStale: Boolean,
    errorDismissed: Boolean,
    onDismissError: () -> Unit,
    onUpload: () -> Unit,
    onReupload: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenActivity: (Long) -> Unit,
) {
    OutlinedSectionCard {
        when {
            settings == null -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(text = "Cargando estado de Strava…", style = MaterialTheme.typography.bodyMedium)
                }
            }
            !settings.stravaConfigured() -> {
                val hint = if (!settings.stravaHasCredentials()) {
                    "Configura Strava en Ajustes para subir tus entrenamientos."
                } else {
                    "Conecta Strava en Ajustes para subir tus entrenamientos."
                }
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SecondaryButton(
                    text = "Ir a Ajustes",
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            uploading -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Subiendo a Strava…",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            uploadStatus == UploadStatus.UPLOADING && !uploadInProgressStale -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Subiendo a Strava…",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            uploadStatus == UploadStatus.UPLOADING -> {
                Text(
                    text = "La subida anterior quedó a medias.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PrimaryButton(
                    text = "Reintentar subida",
                    onClick = onUpload,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            uploadStatus == UploadStatus.UPLOADED -> {
                Text(
                    text = "Subida a Strava",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                val activityId = detail.session.stravaActivityId
                if (activityId != null) {
                    PrimaryButton(
                        text = "Ver en Strava",
                        onClick = { onOpenActivity(activityId) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        text = "La actividad figura como subida, pero no hay un enlace disponible.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "Si borraste la actividad anterior en Strava, puedes subirla de nuevo; " +
                        "si sigue allá, Strava la marcará como duplicada.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SecondaryButton(
                    text = "Volver a subir",
                    onClick = onReupload,
                    enabled = !uploading,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            uploadStatus == UploadStatus.FAILED -> {
                val errorText = detail.session.uploadError?.takeIf { it.isNotBlank() }
                    ?: "No se pudo subir a Strava."
                if (!errorDismissed) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = errorText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        TextButton(onClick = onDismissError) {
                            Text(text = "Ocultar")
                        }
                    }
                }
                PrimaryButton(
                    text = "Reintentar",
                    onClick = onUpload,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            else -> {
                Text(
                    text = "Este entrenamiento aún no se subió a Strava.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PrimaryButton(
                    text = "Subir a Strava",
                    onClick = onUpload,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
