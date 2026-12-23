package cr.pulso.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cr.pulso.app.AppContainer
import cr.pulso.app.ai.AiModel
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.DEFAULT_OPENCODE_GO_MODEL
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.PulsoTextField
import cr.pulso.app.ui.common.SecondaryButton
import kotlinx.coroutines.launch

private val FallbackModels: List<AiModel> = listOf(
    AiModel(DEFAULT_OPENCODE_GO_MODEL, "DeepSeek V4.1 Flash"),
    AiModel("deepseek-v4-pro", "DeepSeek V4 Pro"),
    AiModel("claude-haiku-5-5", "Claude Haiku 5.5"),
    AiModel("gpt-6-luna", "GPT-6 Luna"),
    AiModel("gemini-4-argon", "Gemini 4 Argon"),
    AiModel("kimi-k3", "Kimi K3"),
    AiModel("glm-5.4", "GLM 5.4"),
)

private val GenderOptions: List<Pair<String?, String>> = listOf(
    "male" to "Masculino",
    "female" to "Femenino",
    "other" to "Otro",
    "unspecified" to "Prefiero no decirlo",
    null to "Sin indicar",
)

private fun parseWeightText(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

private fun formatWeightInput(kg: Double?): String {
    if (kg == null) return ""
    return if (kg % 1.0 == 0.0) kg.toLong().toString() else kg.toString()
}

@Composable
internal fun AiSettingsSection(
    container: AppContainer,
    settings: AppSettings,
) {
    val scope = rememberCoroutineScope()
    var apiKey by remember { mutableStateOf(settings.aiApiKey.orEmpty()) }
    var selectedModel by remember {
        mutableStateOf(settings.aiModel.trim().ifEmpty { DEFAULT_OPENCODE_GO_MODEL })
    }
    var ageText by remember { mutableStateOf(settings.ageYears?.toString().orEmpty()) }
    var weightText by remember { mutableStateOf(formatWeightInput(settings.weightKg)) }
    var heightText by remember { mutableStateOf(settings.heightCm?.toString().orEmpty()) }
    var gender by remember { mutableStateOf(settings.gender) }
    var fetchedModels by remember { mutableStateOf<List<AiModel>>(emptyList()) }
    var dropdownExpanded by remember { mutableStateOf(false) }
    var genderExpanded by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }

    LaunchedEffect(settings.aiApiKey) {
        val persisted = settings.aiApiKey.orEmpty()
        if (apiKey.trim() != persisted) apiKey = persisted
    }
    LaunchedEffect(settings.aiModel) {
        val persisted = settings.aiModel.trim().ifEmpty { DEFAULT_OPENCODE_GO_MODEL }
        if (selectedModel != persisted) selectedModel = persisted
    }
    LaunchedEffect(settings.ageYears) {
        val persisted = settings.ageYears?.toString().orEmpty()
        if (ageText.trim() != persisted) ageText = persisted
    }
    LaunchedEffect(settings.weightKg) {
        if (parseWeightText(weightText) != settings.weightKg) {
            weightText = formatWeightInput(settings.weightKg)
        }
    }
    LaunchedEffect(settings.heightCm) {
        val persisted = settings.heightCm?.toString().orEmpty()
        if (heightText.trim() != persisted) heightText = persisted
    }
    LaunchedEffect(settings.gender) {
        if (gender != settings.gender) gender = settings.gender
    }

    val availableModels = remember(fetchedModels, selectedModel) {
        val base = if (fetchedModels.isNotEmpty()) fetchedModels else FallbackModels
        if (base.any { it.id == selectedModel }) {
            base
        } else {
            listOf(AiModel(selectedModel, selectedModel)) + base
        }
    }
    val currentModelName = availableModels
        .firstOrNull { it.id == selectedModel }
        ?.name
        ?: selectedModel
    val currentGenderLabel = GenderOptions
        .firstOrNull { it.first == gender }
        ?.second
        ?: "Sin indicar"

    OutlinedSectionCard {
        Text(
            text = "Consigue una API key en OpenCode Console (opencode.ai). Se guarda solo en " +
                "este teléfono; solo se envía el resumen cuando tocás Analizar.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PulsoTextField(
            value = apiKey,
            onValueChange = { apiKey = it; message = null },
            label = "API key de OpenCode Go",
            modifier = Modifier.fillMaxWidth(),
            enabled = !saving,
            visualTransformation = PasswordVisualTransformation(),
            keyboardType = KeyboardType.Password,
        )

        Text(
            text = "Modelo de IA",
            style = MaterialTheme.typography.titleMedium,
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            SecondaryButton(
                text = "$currentModelName · $selectedModel",
                onClick = {
                    if (!refreshing && !saving) dropdownExpanded = true
                },
                enabled = !refreshing && !saving,
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(
                expanded = dropdownExpanded,
                onDismissRequest = { dropdownExpanded = false },
            ) {
                availableModels.forEach { model ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(
                                    text = model.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                if (model.name != model.id) {
                                    Text(
                                        text = model.id,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                        onClick = {
                            selectedModel = model.id
                            dropdownExpanded = false
                            message = null
                        },
                    )
                }
            }
        }

        if (refreshing) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
                Text(
                    text = "Actualizando modelos…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SecondaryButton(
            text = if (refreshing) "Actualizando modelos…" else "Actualizar modelos",
            onClick = {
                if (refreshing || saving) return@SecondaryButton
                refreshing = true
                message = null
                val key = apiKey.trim().ifEmpty { null }
                scope.launch {
                    val result = container.openCodeGoClient.listModels(key)
                    refreshing = false
                    result.onSuccess { models ->
                        if (models.isNotEmpty()) {
                            fetchedModels = models
                            messageIsError = false
                            message = "Modelos actualizados (${models.size})."
                        } else {
                            messageIsError = true
                            message = "OpenCode Go no devolvió modelos de chat. " +
                                "Se muestran opciones predefinidas."
                        }
                    }.onFailure { error ->
                        messageIsError = true
                        message = error.message?.takeIf { it.isNotBlank() }
                            ?: "No se pudieron actualizar los modelos."
                    }
                }
            },
            enabled = !refreshing && !saving,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            text = "Perfil (opcional)",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = "Se usa para estimar las calorías y como contexto del análisis. Se guarda en este " +
                "teléfono y solo se envía si tocas Analizar. " +
                "Puedes dejar los campos vacíos.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PulsoTextField(
            value = ageText,
            onValueChange = { ageText = it; message = null },
            label = "Edad (años)",
            placeholder = "Ej. 42",
            modifier = Modifier.fillMaxWidth(),
            enabled = !saving,
            keyboardType = KeyboardType.Number,
        )
        PulsoTextField(
            value = weightText,
            onValueChange = { weightText = it; message = null },
            label = "Peso (kg)",
            placeholder = "Ej. 78",
            modifier = Modifier.fillMaxWidth(),
            enabled = !saving,
            keyboardType = KeyboardType.Decimal,
        )
        PulsoTextField(
            value = heightText,
            onValueChange = { heightText = it; message = null },
            label = "Altura (cm)",
            placeholder = "Ej. 175",
            modifier = Modifier.fillMaxWidth(),
            enabled = !saving,
            keyboardType = KeyboardType.Number,
        )
        Text(
            text = "Género",
            style = MaterialTheme.typography.bodyMedium,
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            SecondaryButton(
                text = currentGenderLabel,
                onClick = {
                    if (!refreshing && !saving) genderExpanded = true
                },
                enabled = !refreshing && !saving,
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(
                expanded = genderExpanded,
                onDismissRequest = { genderExpanded = false },
            ) {
                GenderOptions.forEach { (value, label) ->
                    DropdownMenuItem(
                        text = { Text(text = label) },
                        onClick = {
                            gender = value
                            genderExpanded = false
                            message = null
                        },
                    )
                }
            }
        }

        PrimaryButton(
            text = if (saving) "Guardando…" else "Guardar IA",
            onClick = {
                if (saving || refreshing) return@PrimaryButton
                val errors = mutableListOf<String>()
                val ageYears: Int? = if (ageText.isBlank()) {
                    null
                } else {
                    val parsed = ageText.trim().toIntOrNull()
                    if (parsed == null) {
                        errors += "Edad: ingresa un número entero en años."
                        null
                    } else if (parsed !in 10..120) {
                        errors += "Edad: debe estar entre 10 y 120 años."
                        null
                    } else {
                        parsed
                    }
                }
                val weightKg: Double? = if (weightText.isBlank()) {
                    null
                } else {
                    val parsed = weightText.trim().replace(',', '.').toDoubleOrNull()
                    if (parsed == null || parsed.isNaN() || parsed.isInfinite() || parsed <= 0.0) {
                        errors += "Peso: ingresa un número mayor que 0 (kg)."
                        null
                    } else {
                        parsed
                    }
                }
                val heightCm: Int? = if (heightText.isBlank()) {
                    null
                } else {
                    val parsed = heightText.trim().toIntOrNull()
                    if (parsed == null) {
                        errors += "Altura: ingresa un número entero en centímetros."
                        null
                    } else if (parsed <= 0) {
                        errors += "Altura: debe ser mayor que 0 cm."
                        null
                    } else {
                        parsed
                    }
                }
                if (errors.isNotEmpty()) {
                    messageIsError = true
                    message = errors.joinToString(" ")
                    return@PrimaryButton
                }
                val normalizedGender = gender?.takeIf { value ->
                    GenderOptions.any { it.first == value }
                }
                val trimmedKey = apiKey.trim()
                val model = selectedModel.trim().ifEmpty { DEFAULT_OPENCODE_GO_MODEL }
                saving = true
                message = null
                scope.launch {
                    val result = runCatching {
                        container.settingsRepository.update {
                            it.copy(
                                aiApiKey = trimmedKey.ifEmpty { null },
                                aiModel = model,
                                ageYears = ageYears,
                                weightKg = weightKg,
                                heightCm = heightCm,
                                gender = normalizedGender,
                            )
                        }
                    }
                    saving = false
                    result.onSuccess {
                        apiKey = trimmedKey
                        selectedModel = model
                        ageText = ageYears?.toString().orEmpty()
                        weightText = formatWeightInput(weightKg)
                        heightText = heightCm?.toString().orEmpty()
                        gender = normalizedGender
                        messageIsError = false
                        message = "Configuración de IA guardada"
                    }.onFailure { error ->
                        messageIsError = true
                        message = "No se pudo guardar la configuración de IA: " +
                            (error.message ?: "error desconocido")
                    }
                }
            },
            enabled = !saving && !refreshing,
            modifier = Modifier.fillMaxWidth(),
        )

        message?.let { current ->
            Text(
                text = current,
                style = MaterialTheme.typography.bodyMedium,
                color = if (messageIsError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
        }
    }
}
