package cr.pulso.app.ui.templates

import androidx.compose.runtime.saveable.rememberSaveable
import cr.pulso.app.ui.common.TreadmillOption
import cr.pulso.app.core.model.Treadmill
import cr.pulso.app.core.model.AppSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.AppContainer
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.WorkoutTemplate
import cr.pulso.app.session.WorkoutService
import cr.pulso.app.ui.common.ConfirmDialog
import cr.pulso.app.ui.common.LocationPermissionNotice
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.common.TonalButton
import cr.pulso.app.ui.common.rememberLocationPermissionGate
import cr.pulso.app.workout.WorkoutFlattener
import cr.pulso.app.workout.WorkoutValidator
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun TemplatesScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onNew: () -> Unit,
    onEdit: (Long) -> Unit,
    onStarted: () -> Unit,
) {
    val context = LocalContext.current
    val repository = container.templateRepository
    val templatesFlow = remember(repository) {
        repository.observeTemplates().map<List<WorkoutTemplate>, List<WorkoutTemplate>?> { it }
    }
    val templates by templatesFlow.collectAsStateWithLifecycle(initialValue = null)
    val gate = rememberLocationPermissionGate()
    val scope = rememberCoroutineScope()

    val settingsFlow = remember(container) { container.settingsRepository.settings }
    val settings by settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
    var treadmill by rememberSaveable { mutableStateOf(false) }
    var speedInput by rememberSaveable { mutableStateOf<String?>(null) }
    val speedText = speedInput ?: Treadmill.format(settings.treadmillSpeedKmh)

    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<WorkoutTemplate?>(null) }

    fun startTemplate(template: WorkoutTemplate) {
        val validationErrors = WorkoutValidator.validate(template.blocks)
        if (validationErrors.isNotEmpty()) {
            errorMessage = "La plantilla no es válida: ${validationErrors.joinToString("; ")}"
            return
        }
        val speedKmh = if (treadmill) Treadmill.parse(speedText) else null
        if (treadmill && speedKmh == null) {
            errorMessage = "Corrige la velocidad de la cinta para poder iniciar."
            return
        }
        errorMessage = null
        speedKmh?.let { speed ->
            container.appScope.launch {
                runCatching { container.settingsRepository.update { it.copy(treadmillSpeedKmh = speed) } }
            }
        }
        val plan = SessionPlan(
            sessionId = UUID.randomUUID().toString(),
            mode = SessionMode.INTERVAL,
            title = template.name,
            steps = WorkoutFlattener.flatten(template.blocks),
            freeGoals = null,
            treadmillSpeedKmh = speedKmh,
        )
        gate.requestOrStart {
            runCatching { WorkoutService.start(context, plan) }
                .onSuccess { onStarted() }
                .onFailure { error ->
                    errorMessage = "No se pudo iniciar el entrenamiento: " +
                        (error.message ?: "error desconocido")
                }
        }
    }

    fun duplicateTemplate(template: WorkoutTemplate) {
        errorMessage = null
        scope.launch {
            runCatching { repository.duplicateTemplate(template.id) }
                .onSuccess { newId ->
                    if (newId == null) {
                        errorMessage = "No se encontró la plantilla original para duplicar."
                    }
                }
                .onFailure { error ->
                    errorMessage = "No se pudo duplicar la plantilla: " +
                        (error.message ?: "error desconocido")
                }
        }
    }

    Scaffold(
        topBar = { PulsoTopBar(title = "Intervalos", onBack = onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Text(text = "+", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Nueva plantilla", style = MaterialTheme.typography.labelLarge)
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val list = templates
            if (list == null) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "header") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Plantillas de intervalos",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Text(
                                text = "Elige una plantilla para iniciar, o créala y edítala a tu medida.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    item(key = "treadmill") {
                        TreadmillOption(
                            enabled = treadmill,
                            onEnabledChange = { treadmill = it },
                            speedText = speedText,
                            onSpeedTextChange = { speedInput = it },
                            description = "Sin GPS. Cada serie con ritmo objetivo propone su velocidad, y se " +
                                "recuerda la que uses en cada bloque.",
                        )
                    }
                    if (!gate.fineGranted) {
                        item(key = "location") {
                            LocationPermissionNotice(gate = gate)
                        }
                    }
                    errorMessage?.let { error ->
                        item(key = "error") {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    if (list.isEmpty()) {
                        item(key = "empty") {
                            OutlinedSectionCard {
                                Text(
                                    text = "No hay plantillas todavía.",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "Toca «Nueva plantilla» para crear tu primera rutina de intervalos.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        items(items = list, key = { it.id }) { template ->
                            TemplateCard(
                                template = template,
                                onStart = { startTemplate(template) },
                                onEdit = { onEdit(template.id) },
                                onDuplicate = { duplicateTemplate(template) },
                                onDelete = { pendingDelete = template },
                            )
                        }
                    }
                }
            }
        }
    }

    val toDelete = pendingDelete
    if (toDelete != null) {
        ConfirmDialog(
            title = "Borrar plantilla",
            message = "¿Borrar «${toDelete.name}»? Esta acción no se puede deshacer.",
            confirmText = "Borrar",
            dismissText = "Cancelar",
            onConfirm = {
                pendingDelete = null
                errorMessage = null
                scope.launch {
                    runCatching { repository.deleteTemplate(toDelete.id) }
                        .onFailure { error ->
                            errorMessage = "No se pudo borrar la plantilla: " +
                                (error.message ?: "error desconocido")
                        }
                }
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun TemplateCard(
    template: WorkoutTemplate,
    onStart: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    OutlinedSectionCard {
        Text(
            text = template.name,
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = templateSummary(template),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PrimaryButton(
                text = "Iniciar",
                onClick = onStart,
                modifier = Modifier.weight(1f),
            )
            TonalButton(
                text = "Editar",
                onClick = onEdit,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SecondaryButton(
                text = "Duplicar",
                onClick = onDuplicate,
                modifier = Modifier.weight(1f),
            )
            SecondaryButton(
                text = "Borrar",
                onClick = onDelete,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
