package cr.pulso.app.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cr.pulso.app.AppContainer
import cr.pulso.app.export.TcxExport
import cr.pulso.app.ui.common.ConfirmDialog
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.summary.SessionDetailUiState
import cr.pulso.app.ui.summary.SessionSummaryContent
import cr.pulso.app.ui.summary.rememberSessionDetailState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SessionDetailScreen(
    sessionId: String,
    container: AppContainer,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
    val repository = container.sessionRepository
    val (state, reload) = rememberSessionDetailState(repository, sessionId)
    val scope = rememberCoroutineScope()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { PulsoTopBar(title = "Detalle de sesión", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        when (val current = state) {
            SessionDetailUiState.Loading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            SessionDetailUiState.NotFound -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "No se encontró la sesión.",
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(12.dp))
                SecondaryButton(
                    text = "Volver",
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is SessionDetailUiState.Error -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "No se pudo cargar la sesión: ${current.message}",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(12.dp))
                SecondaryButton(
                    text = "Reintentar",
                    onClick = reload,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is SessionDetailUiState.Loaded -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SessionSummaryContent(
                    detail = current.detail,
                    container = container,
                    onOpenSettings = onOpenSettings,
                )
                deleteError?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                SecondaryButton(
                    text = if (deleting) "Borrando…" else "Borrar sesión",
                    onClick = {
                        deleteError = null
                        if (!deleting) showDeleteDialog = true
                    },
                    enabled = !deleting,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showDeleteDialog) {
        ConfirmDialog(
            title = "¿Borrar sesión?",
            message = "Se eliminará esta sesión y su archivo TCX. Esta acción no se puede deshacer.",
            confirmText = "Borrar",
            dismissText = "Cancelar",
            onConfirm = {
                showDeleteDialog = false
                if (!deleting) {
                    deleting = true
                    scope.launch {
                        val result = try {
                            val detail = withContext(Dispatchers.IO) {
                                repository.getSessionDetail(sessionId)
                            }
                            repository.deleteSession(sessionId)
                            TcxExport.deleteExportedFile(
                                filesDir = context.applicationContext.filesDir,
                                tcxPath = detail?.session?.tcxPath,
                                sessionId = sessionId,
                            )
                            Result.success(Unit)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure<Unit>(e)
                        }
                        deleting = false
                        result.onSuccess {
                            onDeleted()
                        }.onFailure { error ->
                            deleteError = "No se pudo borrar la sesión: " +
                                (error.message ?: "error desconocido")
                        }
                    }
                }
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
}
