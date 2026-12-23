package cr.pulso.app.ui.history

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.AppContainer
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.CalorieEstimator
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.UploadStatus
import cr.pulso.app.data.db.SessionEntity
import cr.pulso.app.export.DocumentCopy
import cr.pulso.app.export.FileShare
import cr.pulso.app.export.SessionJsonExport
import cr.pulso.app.export.TcxExport
import cr.pulso.app.ui.common.ConfirmDialog
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.common.formatActiveTime
import cr.pulso.app.ui.common.formatDistanceKm
import cr.pulso.app.ui.common.formatPace
import cr.pulso.app.ui.common.formatSessionDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun HistoryScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenSession: (String) -> Unit,
) {
    val context = LocalContext.current
    val repository = container.sessionRepository
    val historyFlow = remember(repository) { repository.observeHistory() }
    val history by historyFlow.collectAsStateWithLifecycle<List<SessionEntity>?>(initialValue = null)
    val scope = rememberCoroutineScope()
    var pendingDelete by remember { mutableStateOf<SessionEntity?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var infoNotice by remember { mutableStateOf<String?>(null) }
    val settingsFlow = remember(container) { container.settingsRepository.settings }
    val settings by settingsFlow.collectAsStateWithLifecycle<AppSettings?>(initialValue = null)

    var selecting by rememberSaveable { mutableStateOf(false) }
    var selectedRaw by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var exporting by remember { mutableStateOf(false) }
    // In list order, and without sessions that were deleted meanwhile.
    val selectedIds = history?.map { it.id }?.filter { it in selectedRaw } ?: selectedRaw

    fun stopSelecting() {
        selecting = false
        selectedRaw = emptyList()
    }

    fun toggle(id: String) {
        selectedRaw = if (id in selectedRaw) selectedRaw - id else selectedRaw + id
    }

    fun exportSelected(onReady: suspend (File) -> Result<Unit>) {
        val ids = selectedIds
        if (exporting || ids.isEmpty()) return
        exporting = true
        notice = null
        infoNotice = null
        scope.launch {
            try {
                SessionJsonExport.export(
                    sessionRepository = repository,
                    settings = container.settingsRepository.current(),
                    sessionIds = ids,
                    filesDir = context.applicationContext.filesDir,
                ).fold(
                    onSuccess = { file -> onReady(file) },
                    onFailure = { error -> Result.failure(error) },
                ).onSuccess {
                    stopSelecting()
                }.onFailure { error ->
                    notice = error.message ?: "No se pudo exportar."
                }
            } finally {
                exporting = false
            }
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(SessionJsonExport.MIME_TYPE),
    ) { uri ->
        if (uri != null) {
            exportSelected { file ->
                DocumentCopy.toDocument(context, file, uri).onSuccess { infoNotice = "JSON guardado." }
            }
        }
    }

    BackHandler(enabled = selecting) { stopSelecting() }

    Scaffold(
        topBar = {
            PulsoTopBar(
                title = when {
                    !selecting -> "Historial"
                    selectedIds.size == 1 -> "1 seleccionada"
                    else -> "${selectedIds.size} seleccionadas"
                },
                onBack = { if (selecting) stopSelecting() else onBack() },
                actions = {
                    val all = history.orEmpty().map { it.id }
                    if (selecting) {
                        val allSelected = selectedIds.size == all.size
                        TextButton(onClick = { selectedRaw = if (allSelected) emptyList() else all }) {
                            Text(if (allSelected) "Ninguna" else "Todas")
                        }
                    } else if (all.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                notice = null
                                infoNotice = null
                                selecting = true
                            },
                        ) {
                            Text("Seleccionar")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (selecting) {
                ExportBar(
                    enabled = selectedIds.isNotEmpty() && !exporting,
                    exporting = exporting,
                    onSave = { saveLauncher.launch("pulso-sesiones.json") },
                    onShare = {
                        exportSelected { file ->
                            FileShare.share(
                                context = context,
                                file = file,
                                mimeType = SessionJsonExport.MIME_TYPE,
                                label = "JSON",
                                chooserTitle = "Compartir JSON",
                            )
                        }
                    },
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val sessions = history
        when {
            sessions == null -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            sessions.isEmpty() -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Aún no hay entrenamientos. Cuando termines una corrida aparecerá aquí.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                notice?.let { message ->
                    item(key = "notice") {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                infoNotice?.let { message ->
                    item(key = "info-notice") {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
                items(items = sessions, key = { it.id }) { session ->
                    HistorySessionCard(
                        session = session,
                        calories = settings?.let {
                            CalorieEstimator.estimate(
                                session.distanceMeters,
                                session.activeTimeMs,
                                session.avgHr,
                                it,
                            )
                        },
                        selecting = selecting,
                        selected = session.id in selectedRaw,
                        onClick = {
                            if (selecting) toggle(session.id) else onOpenSession(session.id)
                        },
                        onLongClick = {
                            notice = null
                            infoNotice = null
                            selecting = true
                            toggle(session.id)
                        },
                        onDelete = {
                            notice = null
                            pendingDelete = session
                        },
                    )
                }
            }
        }
    }

    pendingDelete?.let { target ->
        ConfirmDialog(
            title = "¿Borrar sesión?",
            message = "Se eliminará «${target.title}» y su archivo TCX. Esta acción no se puede deshacer.",
            confirmText = "Borrar",
            dismissText = "Cancelar",
            onConfirm = {
                pendingDelete = null
                scope.launch {
                    val result = try {
                        val tcxPath = withContext(Dispatchers.IO) {
                            repository.getSessionDetail(target.id)?.session?.tcxPath
                        }
                        repository.deleteSession(target.id)
                        TcxExport.deleteExportedFile(
                            filesDir = context.applicationContext.filesDir,
                            tcxPath = tcxPath,
                            sessionId = target.id,
                        )
                        Result.success(Unit)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure<Unit>(e)
                    }
                    result.onFailure { error ->
                        notice = "No se pudo borrar la sesión: " +
                            (error.message ?: "error desconocido")
                    }
                }
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun ExportBar(
    enabled: Boolean,
    exporting: Boolean,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SecondaryButton(
                text = "Guardar JSON",
                onClick = onSave,
                enabled = enabled,
                modifier = Modifier.weight(1f),
            )
            PrimaryButton(
                text = if (exporting) "Exportando…" else "Compartir JSON",
                onClick = onShare,
                enabled = enabled,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistorySessionCard(
    session: SessionEntity,
    calories: Int?,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val dateMs = session.startedAtMs.takeIf { it > 0L }
        ?: session.endedAtMs
        ?: session.lastUpdatedAtMs
    val uploadStatus = runCatching { UploadStatus.valueOf(session.uploadStatus) }
        .getOrDefault(UploadStatus.NOT_UPLOADED)
    val uploadLabel = when (uploadStatus) {
        UploadStatus.UPLOADED -> "Subida"
        UploadStatus.UPLOADING -> "Subiendo…"
        UploadStatus.FAILED -> "Falló"
        UploadStatus.NOT_UPLOADED -> "Sin subir"
    }
    val uploadColor = when (uploadStatus) {
        UploadStatus.UPLOADED -> MaterialTheme.colorScheme.tertiary
        UploadStatus.FAILED -> MaterialTheme.colorScheme.error
        UploadStatus.UPLOADING -> MaterialTheme.colorScheme.primary
        UploadStatus.NOT_UPLOADED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val modeLabel = when {
        session.mode == SessionMode.INTERVAL.name ->
            if (session.treadmillSpeedKmh != null) "Intervalos en cinta" else "Intervalos"
        session.treadmillSpeedKmh != null -> "Cinta"
        else -> "Corrida libre"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { if (selecting) this.selected = selected }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                if (selecting) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = null,
                        modifier = Modifier.padding(top = 2.dp, end = 12.dp),
                    )
                }
                Text(
                    text = session.title.ifBlank { "Entrenamiento" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = uploadLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = uploadColor,
                    modifier = Modifier.padding(start = 8.dp, top = 4.dp),
                )
            }
            Text(
                text = "${formatSessionDateTime(dateMs)} · $modeLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val metricsLine = buildString {
                append(formatDistanceKm(session.distanceMeters))
                append(" km · ")
                append(formatActiveTime(session.activeTimeMs))
                val pace = session.avgPaceSecPerKm
                if (pace != null && pace > 0) {
                    append(" · ")
                    append(formatPace(pace))
                    append(" /km")
                }
                session.avgHr?.let { hr ->
                    append(" · FC media: ")
                    append(hr)
                    append(" bpm")
                }
                calories?.let { kcal ->
                    append(" · ")
                    append(kcal)
                    append(" kcal")
                }
            }
            Text(
                text = metricsLine,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (!selecting) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDelete) {
                        Text(
                            text = "Borrar",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}
