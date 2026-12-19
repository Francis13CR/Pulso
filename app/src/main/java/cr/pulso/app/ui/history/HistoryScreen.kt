package cr.pulso.app.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.AppContainer
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.UploadStatus
import cr.pulso.app.data.db.SessionEntity
import cr.pulso.app.export.TcxExport
import cr.pulso.app.ui.common.ConfirmDialog
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.formatActiveTime
import cr.pulso.app.ui.common.formatDistanceKm
import cr.pulso.app.ui.common.formatPace
import cr.pulso.app.ui.common.formatSessionDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    Scaffold(
        topBar = { PulsoTopBar(title = "Historial", onBack = onBack) },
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
                items(items = sessions, key = { it.id }) { session ->
                    HistorySessionCard(
                        session = session,
                        onClick = { onOpenSession(session.id) },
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
private fun HistorySessionCard(
    session: SessionEntity,
    onClick: () -> Unit,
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
    val modeLabel = if (session.mode == SessionMode.INTERVAL.name) "Intervalos" else "Corrida libre"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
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
            }
            Text(
                text = metricsLine,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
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
