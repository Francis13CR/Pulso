package cr.pulso.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cr.pulso.app.AppContainer
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.strava.StravaConnectionManager
import cr.pulso.app.strava.stravaConnected
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.PulsoTextField
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.common.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun StravaSettingsSection(
    container: AppContainer,
    settings: AppSettings,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember(container) {
        StravaConnectionManager(
            context = context.applicationContext,
            settingsRepository = container.settingsRepository,
            stravaAuth = container.stravaAuth,
        )
    }
    var clientId by remember { mutableStateOf(settings.stravaClientId.orEmpty()) }
    var clientSecret by remember { mutableStateOf(settings.stravaClientSecret.orEmpty()) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }

    LaunchedEffect(settings.stravaClientId) {
        val persisted = settings.stravaClientId.orEmpty()
        if (clientId.trim() != persisted) clientId = persisted
    }
    LaunchedEffect(settings.stravaClientSecret) {
        val persisted = settings.stravaClientSecret.orEmpty()
        if (clientSecret.trim() != persisted) clientSecret = persisted
    }

    val connected = settings.stravaConnected()

    OutlinedSectionCard {
        Text(
            text = "Crea una app en strava.com/settings/api con dominio de callback " +
                "localhost y scope activity:write, y pega aquí tus credenciales.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PulsoTextField(
            value = clientId,
            onValueChange = { clientId = it; message = null },
            label = "Client ID",
            modifier = Modifier.fillMaxWidth(),
            enabled = !connecting,
            keyboardType = KeyboardType.Text,
        )
        PulsoTextField(
            value = clientSecret,
            onValueChange = { clientSecret = it; message = null },
            label = "Client Secret",
            modifier = Modifier.fillMaxWidth(),
            enabled = !connecting,
            visualTransformation = PasswordVisualTransformation(),
            keyboardType = KeyboardType.Password,
        )
        PrimaryButton(
            text = "Guardar Strava",
            onClick = {
                if (connecting) return@PrimaryButton
                scope.launch {
                    val trimmedId = clientId.trim()
                    val trimmedSecret = clientSecret.trim()
                    val result = runCatching {
                        container.settingsRepository.update {
                            it.copy(
                                stravaClientId = trimmedId.ifEmpty { null },
                                stravaClientSecret = trimmedSecret.ifEmpty { null },
                            )
                        }
                    }
                    result.onSuccess {
                        clientId = trimmedId
                        clientSecret = trimmedSecret
                        messageIsError = false
                        message = "Credenciales de Strava guardadas"
                    }.onFailure { error ->
                        messageIsError = true
                        message = "No se pudieron guardar las credenciales: " +
                            (error.message ?: "error desconocido")
                    }
                }
            },
            enabled = !connecting,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "Estado: ${if (connected) "Conectado" else "Sin conectar"}",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (connected) {
                MaterialTheme.colorScheme.tertiary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        SwitchRow(
            title = "Subir automáticamente",
            checked = settings.autoUploadStrava,
            onCheckedChange = { value ->
                scope.launch {
                    runCatching { container.settingsRepository.update { it.copy(autoUploadStrava = value) } }
                }
            },
            description = "Con Strava conectado, sube cada entrenamiento al terminarlo. Sin internet, " +
                "espera a que vuelva. No sube los de menos de 2 minutos o 200 m.",
        )
        if (connecting) {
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
                    text = "Esperando autorización en el navegador…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SecondaryButton(
            text = if (connecting) "Conectando…" else "Conectar Strava",
            onClick = {
                if (connecting) return@SecondaryButton
                val trimmedId = clientId.trim()
                val trimmedSecret = clientSecret.trim()
                if (trimmedId.isEmpty() || trimmedSecret.isEmpty()) {
                    messageIsError = true
                    message = "Ingresa Client ID y Client Secret de Strava."
                    return@SecondaryButton
                }
                connecting = true
                messageIsError = false
                message = null
                // Application-scoped so completing authorization in the browser still
                // saves tokens even if the user leaves Settings meanwhile.
                container.appScope.launch {
                    val result = manager.connect(trimmedId, trimmedSecret)
                    withContext(Dispatchers.Main) {
                        connecting = false
                        result.onSuccess {
                            clientId = trimmedId
                            clientSecret = trimmedSecret
                            messageIsError = false
                            message = "Strava conectado."
                        }.onFailure { error ->
                            messageIsError = true
                            message = error.message ?: "No se pudo conectar Strava."
                        }
                    }
                }
            },
            enabled = !connecting,
            modifier = Modifier.fillMaxWidth(),
        )
        SecondaryButton(
            text = "Desconectar",
            onClick = {
                scope.launch {
                    val result = manager.disconnect()
                    result.onSuccess {
                        messageIsError = false
                        message = "Strava desconectado."
                    }.onFailure { error ->
                        messageIsError = true
                        message = error.message ?: "No se pudo desconectar Strava."
                    }
                }
            },
            enabled = connected && !connecting,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "Dominio de callback: localhost · Scope: activity:write",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
