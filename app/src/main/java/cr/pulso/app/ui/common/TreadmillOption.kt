package cr.pulso.app.ui.common

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import cr.pulso.app.core.model.Treadmill

/** Switch to run without GPS, taking the distance from the belt speed. */
@Composable
fun TreadmillOption(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    speedText: String,
    onSpeedTextChange: (String) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
) {
    OutlinedSectionCard(modifier = modifier) {
        SwitchRow(
            title = "Correr en cinta",
            checked = enabled,
            onCheckedChange = onEnabledChange,
            description = description,
        )
        if (enabled) {
            val valid = Treadmill.parse(speedText) != null
            PulsoTextField(
                value = speedText,
                onValueChange = onSpeedTextChange,
                label = "Velocidad inicial (km/h)",
                placeholder = Treadmill.format(Treadmill.DEFAULT_SPEED_KMH),
                supportingText = if (valid) {
                    "Puedes cambiarla durante el entrenamiento."
                } else {
                    "Usa un número entre 1 y 25 (ej. 9,5)."
                },
                isError = !valid,
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
