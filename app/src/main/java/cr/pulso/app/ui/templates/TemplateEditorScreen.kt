package cr.pulso.app.ui.templates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.AppContainer
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.TargetType
import cr.pulso.app.core.model.WorkoutTemplate
import cr.pulso.app.ui.common.HrZoneChips
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.PulsoTextField
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.common.SwitchRow
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val DraftJson = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
}

private val TemplateDraftSaver: Saver<TemplateDraft, String> = Saver(
    save = { draft -> runCatching { DraftJson.encodeToString(draft) }.getOrNull() },
    restore = { encoded ->
        runCatching { DraftJson.decodeFromString<TemplateDraft>(encoded) }.getOrNull()
    },
)

@Composable
fun TemplateEditorScreen(
    container: AppContainer,
    templateId: Long?,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val repository = container.templateRepository
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = AppSettings(),
    )
    val zones = remember(settings.zones) { settings.zones.sortedBy { it.index } }
    var draft by rememberSaveable(templateId, stateSaver = TemplateDraftSaver) {
        mutableStateOf(
            if (templateId == null) {
                TemplateDraft(blocks = listOf(BlockDraft()))
            } else {
                TemplateDraft()
            },
        )
    }
    var loaded by rememberSaveable(templateId) { mutableStateOf(templateId == null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    var showErrors by rememberSaveable(templateId) { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(templateId, loadAttempt) {
        if (templateId == null) {
            loaded = true
            return@LaunchedEffect
        }
        if (loaded) return@LaunchedEffect
        loadError = null
        runCatching { repository.getTemplate(templateId) }
            .onSuccess { template ->
                if (template == null) {
                    loadError = "No se encontró la plantilla solicitada."
                } else {
                    draft = templateToDraft(template)
                    loaded = true
                }
            }
            .onFailure { error ->
                loadError = "No se pudo cargar la plantilla: " +
                    (error.message ?: "error desconocido")
            }
    }

    val buildResult = remember(draft) { buildTemplate(draft.name, draft.blocks) }

    fun updateBlock(index: Int, updated: BlockDraft) {
        val blocks = draft.blocks.toMutableList()
        if (index !in blocks.indices) return
        blocks[index] = updated
        draft = draft.copy(blocks = blocks)
        saveError = null
    }

    fun addBlock() {
        draft = draft.copy(blocks = draft.blocks + BlockDraft())
        saveError = null
    }

    fun removeBlock(index: Int) {
        draft = draft.copy(blocks = draft.blocks.filterIndexed { i, _ -> i != index })
        saveError = null
    }

    fun moveBlock(index: Int, delta: Int) {
        val target = index + delta
        if (index !in draft.blocks.indices || target !in draft.blocks.indices) return
        val blocks = draft.blocks.toMutableList()
        val item = blocks.removeAt(index)
        blocks.add(target, item)
        draft = draft.copy(blocks = blocks)
        saveError = null
    }

    fun save() {
        if (saving || !loaded) return
        showErrors = true
        saveError = null
        val result = buildTemplate(draft.name, draft.blocks)
        if (!result.isValid) return
        saving = true
        val template = WorkoutTemplate(
            id = templateId ?: 0L,
            name = draft.name.trim(),
            blocks = result.blocks,
        )
        scope.launch {
            val resultSave = runCatching { repository.saveTemplate(template) }
            saving = false
            resultSave
                .onSuccess { onSaved() }
                .onFailure { error ->
                    saveError = "No se pudo guardar la plantilla: " +
                        (error.message ?: "error desconocido")
                }
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        topBar = {
            PulsoTopBar(
                title = if (templateId == null) "Nueva plantilla" else "Editar plantilla",
                onBack = onBack,
            )
        },
        bottomBar = {
            if (loaded) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        saveError?.let { error ->
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        PrimaryButton(
                            text = if (saving) "Guardando…" else "Guardar",
                            onClick = { save() },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val currentLoadError = loadError
            if (!loaded) {
                if (currentLoadError != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = currentLoadError,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryButton(
                                text = "Reintentar",
                                onClick = { loadAttempt++ },
                                modifier = Modifier.weight(1f),
                            )
                            PrimaryButton(
                                text = "Volver",
                                onClick = onBack,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                } else {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PulsoTextField(
                        value = draft.name,
                        onValueChange = {
                            draft = draft.copy(name = it)
                            saveError = null
                        },
                        label = "Nombre de la plantilla",
                        placeholder = "Ej. VO2 4×3 min",
                        supportingText = if (showErrors) validateTemplateName(draft.name) else null,
                        isError = showErrors && validateTemplateName(draft.name) != null,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (showErrors && buildResult.errors.isNotEmpty()) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Revisa los datos antes de guardar",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                buildResult.errors.forEach { error ->
                                    Text(
                                        text = "• $error",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Bloques (${draft.blocks.size})",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            text = "Orden: arriba → abajo",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (draft.blocks.isEmpty()) {
                        OutlinedSectionCard {
                            Text(
                                text = "No hay bloques. Agrega al menos uno.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    draft.blocks.forEachIndexed { index, block ->
                        BlockEditorCard(
                            index = index,
                            total = draft.blocks.size,
                            block = block,
                            zones = zones,
                            showErrors = showErrors,
                            onUpdate = { updated -> updateBlock(index, updated) },
                            onMoveUp = { moveBlock(index, -1) },
                            onMoveDown = { moveBlock(index, 1) },
                            onRemove = { removeBlock(index) },
                        )
                    }

                    SecondaryButton(
                        text = "Agregar bloque",
                        onClick = { addBlock() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "El descanso se intercala entre repeticiones y no se ejecuta después de la última.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun BlockEditorCard(
    index: Int,
    total: Int,
    block: BlockDraft,
    zones: List<HrZone>,
    showErrors: Boolean,
    onUpdate: (BlockDraft) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    OutlinedSectionCard {
        Text(
            text = "Bloque ${index + 1}",
            style = MaterialTheme.typography.titleLarge,
        )

        DropdownField(
            label = "Tipo",
            selectedText = blockTypeLabel(block.type),
            options = BlockType.values().map { it to blockTypeLabel(it) },
            onSelect = { newType ->
                val keepHrCheck = newType == BlockType.WORK && block.hrCheckEnabled
                val next = block.copy(
                    type = newType,
                    hrCheckEnabled = keepHrCheck,
                    hrCheckLowText = if (newType == BlockType.WORK) block.hrCheckLowText else "",
                    hrCheckHighText = if (newType == BlockType.WORK) block.hrCheckHighText else "",
                )
                if (next != block) onUpdate(next)
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            text = "Medida",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = block.measure == Measure.TIME,
                onClick = {
                    if (block.measure != Measure.TIME) {
                        onUpdate(block.copy(measure = Measure.TIME, valueText = ""))
                    }
                },
                label = { Text("Tiempo") },
            )
            FilterChip(
                selected = block.measure == Measure.DISTANCE,
                onClick = {
                    if (block.measure != Measure.DISTANCE) {
                        onUpdate(block.copy(measure = Measure.DISTANCE, valueText = ""))
                    }
                },
                label = { Text("Distancia") },
            )
        }

        val valueError = when (block.measure) {
            Measure.TIME ->
                if (parseTimeInput(block.valueText) == null) {
                    "Tiempo inválido (usa m:ss o h:mm:ss)."
                } else {
                    null
                }
            Measure.DISTANCE ->
                if (parseDistanceInput(block.valueText, block.distanceUnit) == null) {
                    "Distancia inválida (mayor que 0)."
                } else {
                    null
                }
        }
        if (block.measure == Measure.TIME) {
            PulsoTextField(
                value = block.valueText,
                onValueChange = { onUpdate(block.copy(valueText = it)) },
                label = "Duración",
                placeholder = "3:00",
                supportingText = if (showErrors && valueError != null) {
                    valueError
                } else {
                    "Formato m:ss o h:mm:ss (ej. 3:00 o 12:00)."
                },
                isError = showErrors && valueError != null,
                keyboardType = KeyboardType.Text,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            PulsoTextField(
                value = block.valueText,
                onValueChange = { onUpdate(block.copy(valueText = it)) },
                label = "Distancia",
                placeholder = if (block.distanceUnit == DistanceUnit.METERS) "20" else "2.5",
                supportingText = if (showErrors && valueError != null) {
                    valueError
                } else {
                    "Mayor que 0; se admiten decimales en km."
                },
                isError = showErrors && valueError != null,
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.fillMaxWidth(),
            )
            UnitToggle(
                selected = block.distanceUnit,
                onSelect = { onUpdate(block.copy(distanceUnit = it)) },
            )
        }

        Text(
            text = "Repeticiones",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val repeatsError = if (parseRepeatsInput(block.repeatsText) == null) {
            "Entero mayor o igual a 1."
        } else {
            null
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SecondaryButton(
                text = "−",
                onClick = {
                    val current = parseRepeatsInput(block.repeatsText) ?: 1
                    onUpdate(block.copy(repeatsText = (current - 1).coerceAtLeast(1).toString()))
                },
                modifier = Modifier.width(64.dp),
            )
            PulsoTextField(
                value = block.repeatsText,
                onValueChange = { onUpdate(block.copy(repeatsText = it)) },
                label = "Repeticiones",
                isError = showErrors && repeatsError != null,
                supportingText = if (showErrors) repeatsError else null,
                keyboardType = KeyboardType.Number,
                modifier = Modifier.weight(1f),
            )
            SecondaryButton(
                text = "+",
                onClick = {
                    val current = parseRepeatsInput(block.repeatsText) ?: 1
                    onUpdate(block.copy(repeatsText = (current + 1).toString()))
                },
                modifier = Modifier.width(64.dp),
            )
        }

        SwitchRow(
            title = "Descanso entre repeticiones",
            checked = block.restEnabled,
            onCheckedChange = { checked -> onUpdate(block.copy(restEnabled = checked)) },
            description = "Se intercala entre repeticiones; no se ejecuta después de la última.",
        )
        if (block.restEnabled) {
            Text(
                text = "Medida del descanso",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = block.restMeasure == Measure.TIME,
                    onClick = {
                        if (block.restMeasure != Measure.TIME) {
                            onUpdate(block.copy(restMeasure = Measure.TIME, restValueText = ""))
                        }
                    },
                    label = { Text("Tiempo") },
                )
                FilterChip(
                    selected = block.restMeasure == Measure.DISTANCE,
                    onClick = {
                        if (block.restMeasure != Measure.DISTANCE) {
                            onUpdate(block.copy(restMeasure = Measure.DISTANCE, restValueText = ""))
                        }
                    },
                    label = { Text("Distancia") },
                )
            }
            val restError = when (block.restMeasure) {
                Measure.TIME ->
                    if (parseTimeInput(block.restValueText) == null) {
                        "Tiempo de descanso inválido (usa m:ss o h:mm:ss)."
                    } else {
                        null
                    }
                Measure.DISTANCE ->
                    if (parseDistanceInput(block.restValueText, block.restDistanceUnit) == null) {
                        "Distancia de descanso inválida (mayor que 0)."
                    } else {
                        null
                    }
            }
            if (block.restMeasure == Measure.TIME) {
                PulsoTextField(
                    value = block.restValueText,
                    onValueChange = { onUpdate(block.copy(restValueText = it)) },
                    label = "Duración del descanso",
                    placeholder = "2:00",
                    supportingText = if (showErrors) restError else null,
                    isError = showErrors && restError != null,
                    keyboardType = KeyboardType.Text,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                PulsoTextField(
                    value = block.restValueText,
                    onValueChange = { onUpdate(block.copy(restValueText = it)) },
                    label = "Distancia del descanso",
                    placeholder = if (block.restDistanceUnit == DistanceUnit.METERS) "200" else "0.2",
                    supportingText = if (showErrors) restError else null,
                    isError = showErrors && restError != null,
                    keyboardType = KeyboardType.Decimal,
                    modifier = Modifier.fillMaxWidth(),
                )
                UnitToggle(
                    selected = block.restDistanceUnit,
                    onSelect = { onUpdate(block.copy(restDistanceUnit = it)) },
                )
            }
        }

        DropdownField(
            label = "Objetivo",
            selectedText = targetTypeLabel(block.targetType),
            options = TargetType.values().map { it to targetTypeLabel(it) },
            onSelect = { newType ->
                if (newType != block.targetType) {
                    onUpdate(
                        block.copy(
                            targetType = newType,
                            targetLowText = "",
                            targetHighText = "",
                        ),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        when (block.targetType) {
            TargetType.NONE -> Unit
            TargetType.PACE -> {
                val low = parsePaceInput(block.targetLowText)
                val high = parsePaceInput(block.targetHighText)
                val lowError = if (low == null) "Ritmo inválido (m:ss)." else null
                val highError = if (high == null) "Ritmo inválido (m:ss)." else null
                val rangeError = if (low != null && high != null && low >= high) {
                    "El ritmo rápido debe ser menor que el ritmo lento."
                } else {
                    null
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PulsoTextField(
                        value = block.targetLowText,
                        onValueChange = { onUpdate(block.copy(targetLowText = it)) },
                        label = "Ritmo rápido",
                        placeholder = "5:50",
                        isError = showErrors && (lowError != null || rangeError != null),
                        supportingText = if (showErrors) lowError else null,
                        modifier = Modifier.weight(1f),
                    )
                    PulsoTextField(
                        value = block.targetHighText,
                        onValueChange = { onUpdate(block.copy(targetHighText = it)) },
                        label = "Ritmo lento",
                        placeholder = "6:05",
                        isError = showErrors && (highError != null || rangeError != null),
                        supportingText = if (showErrors) highError else null,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (showErrors && rangeError != null) {
                    Text(
                        text = rangeError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            TargetType.HR -> {
                val low = parseIntInput(block.targetLowText)?.takeIf { it in 40..250 }
                val high = parseIntInput(block.targetHighText)?.takeIf { it in 40..250 }
                val lowError = when {
                    block.targetLowText.isBlank() -> "Ingresa la FC mínima (40–250 bpm)."
                    low == null -> "FC mínima inválida (40–250 bpm)."
                    else -> null
                }
                val highError = when {
                    block.targetHighText.isBlank() -> "Ingresa la FC máxima (40–250 bpm)."
                    high == null -> "FC máxima inválida (40–250 bpm)."
                    else -> null
                }
                val rangeError = if (low != null && high != null && low >= high) {
                    "La FC mínima debe ser menor que la máxima."
                } else {
                    null
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PulsoTextField(
                        value = block.targetLowText,
                        onValueChange = { onUpdate(block.copy(targetLowText = it)) },
                        label = "FC mínima (bpm)",
                        placeholder = "140",
                        isError = showErrors && (lowError != null || rangeError != null),
                        supportingText = if (showErrors) lowError else null,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                    )
                    PulsoTextField(
                        value = block.targetHighText,
                        onValueChange = { onUpdate(block.copy(targetHighText = it)) },
                        label = "FC máxima (bpm)",
                        placeholder = "152",
                        isError = showErrors && (highError != null || rangeError != null),
                        supportingText = if (showErrors) highError else null,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                    )
                }
                HrZoneChips(
                    zones = zones,
                    selectedLow = low,
                    selectedHigh = high,
                    onSelect = { zone ->
                        onUpdate(
                            block.copy(
                                targetLowText = zone.low.toString(),
                                targetHighText = zone.high.toString(),
                            ),
                        )
                    },
                )
                if (showErrors && rangeError != null) {
                    Text(
                        text = rangeError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            TargetType.RPE -> {
                val low = parseRpeInput(block.targetLowText)
                val high = parseRpeInput(block.targetHighText)
                val lowError = if (low == null) "RPE mínimo inválido (1–10)." else null
                val highError = if (high == null) "RPE máximo inválido (1–10)." else null
                val rangeError = if (low != null && high != null && low > high) {
                    "El RPE mínimo no puede ser mayor que el máximo."
                } else {
                    null
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PulsoTextField(
                        value = block.targetLowText,
                        onValueChange = { onUpdate(block.copy(targetLowText = it)) },
                        label = "RPE mínimo (1–10)",
                        placeholder = "7",
                        isError = showErrors && (lowError != null || rangeError != null),
                        supportingText = if (showErrors) lowError else null,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                    )
                    PulsoTextField(
                        value = block.targetHighText,
                        onValueChange = { onUpdate(block.copy(targetHighText = it)) },
                        label = "RPE máximo (1–10)",
                        placeholder = "8",
                        isError = showErrors && (highError != null || rangeError != null),
                        supportingText = if (showErrors) highError else null,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (showErrors && rangeError != null) {
                    Text(
                        text = rangeError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        if (block.type == BlockType.WORK) {
            SwitchRow(
                title = "Control de FC al final",
                checked = block.hrCheckEnabled,
                onCheckedChange = { checked -> onUpdate(block.copy(hrCheckEnabled = checked)) },
                description = "Evalúa la última FC al terminar cada repetición (solo trabajo).",
            )
            if (block.hrCheckEnabled) {
                val low = parseIntInput(block.hrCheckLowText)?.takeIf { it in 40..250 }
                val high = parseIntInput(block.hrCheckHighText)?.takeIf { it in 40..250 }
                val lowError = when {
                    block.hrCheckLowText.isBlank() -> "Ingresa la FC mínima de control (40–250 bpm)."
                    low == null -> "FC mínima de control inválida (40–250 bpm)."
                    else -> null
                }
                val highError = when {
                    block.hrCheckHighText.isBlank() -> "Ingresa la FC máxima de control (40–250 bpm)."
                    high == null -> "FC máxima de control inválida (40–250 bpm)."
                    else -> null
                }
                val rangeError = if (low != null && high != null && low >= high) {
                    "La FC mínima de control debe ser menor que la máxima."
                } else {
                    null
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PulsoTextField(
                        value = block.hrCheckLowText,
                        onValueChange = { onUpdate(block.copy(hrCheckLowText = it)) },
                        label = "FC mínima de control",
                        placeholder = "180",
                        isError = showErrors && (lowError != null || rangeError != null),
                        supportingText = if (showErrors) lowError else null,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                    )
                    PulsoTextField(
                        value = block.hrCheckHighText,
                        onValueChange = { onUpdate(block.copy(hrCheckHighText = it)) },
                        label = "FC máxima de control",
                        placeholder = "186",
                        isError = showErrors && (highError != null || rangeError != null),
                        supportingText = if (showErrors) highError else null,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                    )
                }
                HrZoneChips(
                    zones = zones,
                    selectedLow = low,
                    selectedHigh = high,
                    onSelect = { zone ->
                        onUpdate(
                            block.copy(
                                hrCheckLowText = zone.low.toString(),
                                hrCheckHighText = zone.high.toString(),
                            ),
                        )
                    },
                )
                if (showErrors && rangeError != null) {
                    Text(
                        text = rangeError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        } else if (block.hrCheckEnabled) {
            Text(
                text = "El control de FC solo se permite en bloques de trabajo.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(
                onClick = {
                    onUpdate(
                        block.copy(
                            hrCheckEnabled = false,
                            hrCheckLowText = "",
                            hrCheckHighText = "",
                        ),
                    )
                },
            ) {
                Text("Quitar control de FC", style = MaterialTheme.typography.labelLarge)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SecondaryButton(
                text = "Subir",
                onClick = onMoveUp,
                enabled = index > 0,
                modifier = Modifier.weight(1f),
            )
            SecondaryButton(
                text = "Bajar",
                onClick = onMoveDown,
                enabled = index < total - 1,
                modifier = Modifier.weight(1f),
            )
            SecondaryButton(
                text = "Quitar",
                onClick = onRemove,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun <T> DropdownField(
    label: String,
    selectedText: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box {
            SecondaryButton(
                text = "$selectedText ▾",
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                options.forEach { (value, text) ->
                    DropdownMenuItem(
                        text = { Text(text = text, style = MaterialTheme.typography.bodyLarge) },
                        onClick = {
                            expanded = false
                            onSelect(value)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun UnitToggle(
    selected: DistanceUnit,
    onSelect: (DistanceUnit) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Unidad:",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FilterChip(
            selected = selected == DistanceUnit.METERS,
            onClick = { onSelect(DistanceUnit.METERS) },
            label = { Text("m") },
        )
        FilterChip(
            selected = selected == DistanceUnit.KILOMETERS,
            onClick = { onSelect(DistanceUnit.KILOMETERS) },
            label = { Text("km") },
        )
    }
}

private fun blockTypeLabel(type: BlockType): String = when (type) {
    BlockType.WARMUP -> "Calentamiento"
    BlockType.WORK -> "Trabajo"
    BlockType.REST -> "Descanso"
    BlockType.COOLDOWN -> "Enfriamiento"
}

private fun targetTypeLabel(type: TargetType): String = when (type) {
    TargetType.NONE -> "Ninguno"
    TargetType.PACE -> "Ritmo"
    TargetType.HR -> "FC"
    TargetType.RPE -> "RPE"
}
