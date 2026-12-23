package cr.pulso.app.ui.free

import kotlinx.coroutines.launch
import cr.pulso.app.ui.common.TreadmillOption
import cr.pulso.app.core.model.Treadmill
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.AppContainer
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.FreeRunGoals
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.session.WorkoutService
import cr.pulso.app.ui.common.HrZoneChips
import cr.pulso.app.ui.common.LocationPermissionNotice
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.PulsoTextField
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.common.SwitchRow
import cr.pulso.app.ui.common.rememberLocationPermissionGate
import cr.pulso.app.ui.templates.DistanceUnit
import cr.pulso.app.ui.templates.formatDistanceInput
import cr.pulso.app.ui.templates.formatPaceInput
import cr.pulso.app.ui.templates.parseDistanceInput
import cr.pulso.app.ui.templates.parseIntInput
import cr.pulso.app.ui.templates.parsePaceInput
import java.util.UUID

private data class ActiveGoal(val label: String, val onClear: () -> Unit)

@Composable
fun FreeRunSetupScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onStarted: () -> Unit,
) {
    val context = LocalContext.current
    val gate = rememberLocationPermissionGate()
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = AppSettings(),
    )
    val zones = remember(settings.zones) { settings.zones.sortedBy { it.index } }

    var distanceEnabled by rememberSaveable { mutableStateOf(false) }
    var distanceText by rememberSaveable { mutableStateOf("") }
    var paceEnabled by rememberSaveable { mutableStateOf(false) }
    var paceFastText by rememberSaveable { mutableStateOf("") }
    var paceSlowText by rememberSaveable { mutableStateOf("") }
    var hrEnabled by rememberSaveable { mutableStateOf(false) }
    var hrLowText by rememberSaveable { mutableStateOf("") }
    var hrHighText by rememberSaveable { mutableStateOf("") }
    var treadmill by rememberSaveable { mutableStateOf(false) }
    var speedInput by rememberSaveable { mutableStateOf<String?>(null) }
    val speedText = speedInput ?: Treadmill.format(settings.treadmillSpeedKmh)
    val speedKmh = if (treadmill) Treadmill.parse(speedText) else null
    val speedError = if (treadmill && speedKmh == null) "Velocidad de la cinta inválida." else null
    var startError by remember { mutableStateOf<String?>(null) }

    fun clearDistance() {
        distanceEnabled = false
        distanceText = ""
    }

    fun clearPace() {
        paceEnabled = false
        paceFastText = ""
        paceSlowText = ""
    }

    fun clearHr() {
        hrEnabled = false
        hrLowText = ""
        hrHighText = ""
    }

    // ----- Validation -----
    val distanceMeters = if (distanceEnabled) {
        parseDistanceInput(distanceText, DistanceUnit.KILOMETERS)
    } else {
        null
    }
    val distanceError = when {
        !distanceEnabled -> null
        distanceText.isBlank() -> "Ingresa la distancia objetivo en km (ej. 5)."
        distanceMeters == null -> "Distancia inválida: usa un número mayor que 0 (ej. 5 o 5.5)."
        else -> null
    }

    val paceFastSec = if (paceEnabled) parsePaceInput(paceFastText) else null
    val paceSlowSec = if (paceEnabled) parsePaceInput(paceSlowText) else null
    val paceFastError = when {
        !paceEnabled -> null
        paceFastText.isBlank() -> "Ingresa el ritmo rápido (ej. 5:50)."
        paceFastSec == null -> "Ritmo rápido inválido (usa m:ss, ej. 5:50)."
        else -> null
    }
    val paceSlowError = when {
        !paceEnabled -> null
        paceSlowText.isBlank() -> "Ingresa el ritmo lento (ej. 6:05)."
        paceSlowSec == null -> "Ritmo lento inválido (usa m:ss, ej. 6:05)."
        else -> null
    }
    val paceRangeError = if (
        paceEnabled && paceFastSec != null && paceSlowSec != null && paceFastSec >= paceSlowSec
    ) {
        "El ritmo rápido debe ser menor que el ritmo lento."
    } else {
        null
    }
    val paceError = paceFastError ?: paceSlowError ?: paceRangeError

    val hrLowValue = if (hrEnabled) parseIntInput(hrLowText) else null
    val hrHighValue = if (hrEnabled) parseIntInput(hrHighText) else null
    val validHrLow = hrLowValue?.takeIf { it in 40..250 }
    val validHrHigh = hrHighValue?.takeIf { it in 40..250 }
    val hrLowError = when {
        !hrEnabled -> null
        hrLowText.isBlank() -> "Ingresa la FC mínima (40–250 bpm)."
        validHrLow == null -> "FC mínima inválida (40–250 bpm)."
        else -> null
    }
    val hrHighError = when {
        !hrEnabled -> null
        hrHighText.isBlank() -> "Ingresa la FC máxima (40–250 bpm)."
        validHrHigh == null -> "FC máxima inválida (40–250 bpm)."
        else -> null
    }
    val hrRangeError = if (
        hrEnabled && validHrLow != null && validHrHigh != null && validHrLow >= validHrHigh
    ) {
        "La FC mínima debe ser menor que la FC máxima."
    } else {
        null
    }
    val hrError = hrLowError ?: hrHighError ?: hrRangeError

    val allErrors = listOfNotNull(distanceError, paceError, hrError, speedError)
    val canStart = allErrors.isEmpty()

    val activeGoals = buildList {
        if (distanceEnabled && distanceMeters != null && distanceError == null) {
            add(
                ActiveGoal(
                    label = "Distancia: ${formatDistanceInput(distanceMeters, DistanceUnit.KILOMETERS)} km",
                    onClear = { clearDistance() },
                ),
            )
        }
        if (paceEnabled && paceFastSec != null && paceSlowSec != null && paceError == null) {
            add(
                ActiveGoal(
                    label = "Ritmo: ${formatPaceInput(paceFastSec)}–${formatPaceInput(paceSlowSec)} /km",
                    onClear = { clearPace() },
                ),
            )
        }
        if (hrEnabled && validHrLow != null && validHrHigh != null && hrError == null) {
            add(
                ActiveGoal(
                    label = "FC: $validHrLow–$validHrHigh bpm",
                    onClear = { clearHr() },
                ),
            )
        }
    }

    Scaffold(
        topBar = { PulsoTopBar(title = "Correr libre", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Objetivos opcionales de la corrida",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "Activa solo los que quieras. Si no eliges ninguno, la corrida libre solo registra.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            TreadmillOption(
                enabled = treadmill,
                onEnabledChange = { treadmill = it },
                speedText = speedText,
                onSpeedTextChange = { speedInput = it },
                description = "Sin GPS: la distancia sale de la velocidad de la cinta y la corriges al finalizar.",
            )

            if (activeGoals.isNotEmpty()) {
                OutlinedSectionCard {
                    Text(
                        text = "Objetivos activos",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    activeGoals.forEach { goal ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = goal.label,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = goal.onClear) {
                                Text("Quitar", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            // ----- Distancia -----
            OutlinedSectionCard {
                SwitchRow(
                    title = "Distancia objetivo",
                    checked = distanceEnabled,
                    onCheckedChange = { checked ->
                        distanceEnabled = checked
                        if (!checked) distanceText = ""
                    },
                    description = "Opcional. Kilómetros con decimales (mayor que 0).",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SecondaryButton(
                        text = "5 km",
                        onClick = {
                            distanceText = "5"
                            distanceEnabled = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                    SecondaryButton(
                        text = "10 km",
                        onClick = {
                            distanceText = "10"
                            distanceEnabled = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (distanceEnabled) {
                    PulsoTextField(
                        value = distanceText,
                        onValueChange = { distanceText = it },
                        label = "Distancia (km)",
                        placeholder = "5",
                        supportingText = distanceError ?: "Mayor que 0; se permiten decimales.",
                        isError = distanceError != null,
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { clearDistance() }) {
                        Text("Quitar objetivo", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // ----- Ritmo -----
            OutlinedSectionCard {
                SwitchRow(
                    title = "Ritmo objetivo",
                    checked = paceEnabled,
                    onCheckedChange = { checked ->
                        paceEnabled = checked
                        if (!checked) {
                            paceFastText = ""
                            paceSlowText = ""
                        }
                    },
                    description = "Rango de ritmo en min/km: rápido – lento.",
                )
                if (paceEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PulsoTextField(
                            value = paceFastText,
                            onValueChange = { paceFastText = it },
                            label = "Ritmo rápido",
                            placeholder = "5:50",
                            isError = paceFastError != null || paceRangeError != null,
                            keyboardType = KeyboardType.Text,
                            modifier = Modifier.weight(1f),
                        )
                        PulsoTextField(
                            value = paceSlowText,
                            onValueChange = { paceSlowText = it },
                            label = "Ritmo lento",
                            placeholder = "6:05",
                            isError = paceSlowError != null || paceRangeError != null,
                            keyboardType = KeyboardType.Text,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = paceError ?: "Formato m:ss por km. El rápido debe ser menor que el lento.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (paceError != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    TextButton(onClick = { clearPace() }) {
                        Text("Quitar objetivo", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // ----- FC -----
            OutlinedSectionCard {
                SwitchRow(
                    title = "FC objetivo",
                    checked = hrEnabled,
                    onCheckedChange = { checked ->
                        hrEnabled = checked
                        if (!checked) {
                            hrLowText = ""
                            hrHighText = ""
                        }
                    },
                    description = "Rango de frecuencia cardíaca en bpm (40–250).",
                )
                if (hrEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PulsoTextField(
                            value = hrLowText,
                            onValueChange = { hrLowText = it },
                            label = "FC mínima (bpm)",
                            placeholder = "140",
                            isError = hrLowError != null || hrRangeError != null,
                            keyboardType = KeyboardType.Number,
                            modifier = Modifier.weight(1f),
                        )
                        PulsoTextField(
                            value = hrHighText,
                            onValueChange = { hrHighText = it },
                            label = "FC máxima (bpm)",
                            placeholder = "152",
                            isError = hrHighError != null || hrRangeError != null,
                            keyboardType = KeyboardType.Number,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = hrError ?: "40–250 bpm. La mínima debe ser menor que la máxima.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hrError != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                HrZoneChips(
                    zones = zones,
                    selectedLow = hrLowValue,
                    selectedHigh = hrHighValue,
                    onSelect = { zone ->
                        hrLowText = zone.low.toString()
                        hrHighText = zone.high.toString()
                        hrEnabled = true
                    },
                )
                if (hrEnabled) {
                    TextButton(onClick = { clearHr() }) {
                        Text("Quitar objetivo", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            if (!gate.fineGranted) {
                LocationPermissionNotice(gate = gate)
            }

            startError?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (!canStart) {
                Text(
                    text = "Corrige los campos marcados para poder iniciar.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            PrimaryButton(
                text = "Iniciar",
                onClick = {
                    startError = null
                    val paceTarget = if (paceEnabled && paceFastSec != null && paceSlowSec != null) {
                        GoalTarget.Pace(paceFastSec, paceSlowSec)
                    } else {
                        null
                    }
                    val hrTarget = if (hrEnabled && validHrLow != null && validHrHigh != null) {
                        GoalTarget.HeartRate(validHrLow, validHrHigh)
                    } else {
                        null
                    }
                    val plan = buildFreeRunPlan(
                        distanceMeters = if (distanceEnabled) distanceMeters else null,
                        pace = paceTarget,
                        hr = hrTarget,
                        treadmillSpeedKmh = speedKmh,
                    )
                    speedKmh?.let { speed ->
                        container.appScope.launch {
                            runCatching {
                                container.settingsRepository.update { it.copy(treadmillSpeedKmh = speed) }
                            }
                        }
                    }
                    gate.requestOrStart {
                        runCatching { WorkoutService.start(context, plan) }
                            .onSuccess { onStarted() }
                            .onFailure { error ->
                                startError = "No se pudo iniciar la corrida: " +
                                    (error.message ?: "error desconocido")
                            }
                    }
                },
                enabled = canStart,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

internal fun buildFreeRunPlan(
    distanceMeters: Int?,
    pace: GoalTarget.Pace?,
    hr: GoalTarget.HeartRate?,
    treadmillSpeedKmh: Double? = null,
): SessionPlan {
    val hasGoals = distanceMeters != null || pace != null || hr != null
    return SessionPlan(
        sessionId = UUID.randomUUID().toString(),
        mode = SessionMode.FREE,
        title = if (treadmillSpeedKmh != null) "Corrida en cinta" else "Corrida libre",
        steps = emptyList(),
        freeGoals = if (hasGoals) {
            FreeRunGoals(
                distanceMeters = distanceMeters,
                pace = pace,
                hr = hr,
            )
        } else {
            null
        },
        treadmillSpeedKmh = treadmillSpeedKmh,
    )
}
