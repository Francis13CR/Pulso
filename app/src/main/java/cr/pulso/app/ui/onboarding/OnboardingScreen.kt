package cr.pulso.app.ui.onboarding

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.ble.BandConnectionState
import cr.pulso.app.ble.BandManager
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.data.SettingsRepository
import cr.pulso.app.data.bluetoothPermissions
import cr.pulso.app.data.hasBluetoothPermissions
import cr.pulso.app.data.hasLocationPermission
import cr.pulso.app.data.hasNotificationPermission
import cr.pulso.app.data.hasPreciseLocationPermission
import cr.pulso.app.data.locationPermissions
import cr.pulso.app.data.notificationPermissions
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.common.hasPermanentlyDenied
import cr.pulso.app.ui.common.isIgnoringBatteryOptimizations
import cr.pulso.app.ui.common.openAppDetailsSettings
import cr.pulso.app.ui.common.openBatteryOptimizationSettings
import cr.pulso.app.ui.common.rememberResumeTick
import kotlinx.coroutines.launch

private data class OnboardingPermissions(
    val bluetooth: Boolean,
    val location: Boolean,
    val notifications: Boolean,
    val batteryExempt: Boolean,
)

@Composable
fun OnboardingScreen(
    appName: String,
    settingsRepository: SettingsRepository,
    bandManager: BandManager,
    onOpenBand: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = AppSettings(),
    )
    val bandConnection by bandManager.connection.collectAsStateWithLifecycle(
        initialValue = BandConnectionState.Disconnected,
    )

    val resumeTick = rememberResumeTick()
    var localTick by remember { mutableIntStateOf(0) }
    val permissions = remember(resumeTick, localTick) {
        OnboardingPermissions(
            bluetooth = hasBluetoothPermissions(context),
            location = hasPreciseLocationPermission(context),
            notifications = hasNotificationPermission(context),
            batteryExempt = isIgnoringBatteryOptimizations(context),
        )
    }
    val coarseLocationOnly = remember(resumeTick, localTick) {
        !hasPreciseLocationPermission(context) && hasLocationPermission(context)
    }

    var feedback by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var locationPermanentlyDenied by remember { mutableStateOf(false) }

    val bluetoothLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        localTick++
        if (result.isNotEmpty() && result.values.all { it }) {
            feedback = null
        } else {
            feedback = "No se concedió el permiso de dispositivos cercanos. Puedes reintentarlo o continuar."
        }
    }
    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        localTick++
        val fineGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            hasPreciseLocationPermission(context)
        if (fineGranted) {
            feedback = null
            locationPermanentlyDenied = false
        } else {
            val coarseGranted = result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
                hasLocationPermission(context)
            feedback = if (coarseGranted) {
                "Se concedió ubicación aproximada, pero se necesita ubicación precisa para grabar tu ruta. " +
                    "Puedes reintentarlo o activarla en Ajustes."
            } else {
                "No se concedió el permiso de ubicación. Puedes reintentarlo o continuar."
            }
            locationPermanentlyDenied = hasPermanentlyDenied(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
        }
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        localTick++
        if (result.values.all { it }) {
            feedback = null
        } else {
            feedback = "No se concedió el permiso de notificaciones. Puedes reintentarlo o continuar."
        }
    }

    val notificationNeedsPermission = notificationPermissions().isNotEmpty()
    val bandStatusText = when {
        bandConnection is BandConnectionState.Connected -> {
            val connected = bandConnection as BandConnectionState.Connected
            "Conectada: ${connected.name?.takeIf { it.isNotBlank() } ?: connected.address}"
        }
        !settings.bandAddress.isNullOrBlank() -> {
            "Banda guardada: ${settings.bandName?.takeIf { it.isNotBlank() } ?: settings.bandAddress}"
        }
        else -> "Opcional · sin conectar"
    }

    Scaffold(
        topBar = { PulsoTopBar(title = appName) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Bienvenido a $appName",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Para entrenar con avisos en vivo necesitamos algunos permisos. " +
                    "Puedes concederlos ahora o más tarde; igual podrás empezar y completarlos " +
                    "desde Inicio o Ajustes.",
                style = MaterialTheme.typography.bodyLarge,
            )

            OnboardingPermissionCard(
                title = "Dispositivos cercanos",
                description = "Para conectarse a la banda de frecuencia cardíaca por Bluetooth.",
                granted = permissions.bluetooth,
                buttonText = "Permitir dispositivos cercanos",
                onRequest = { bluetoothLauncher.launch(bluetoothPermissions()) },
            )

            OnboardingPermissionCard(
                title = "Ubicación precisa",
                description = "Para grabar tu ruta con GPS durante el entrenamiento (solo en uso).",
                granted = permissions.location,
                statusText = if (!permissions.location && coarseLocationOnly) "Aproximada" else null,
                note = when {
                    permissions.location -> null
                    coarseLocationOnly && locationPermanentlyDenied ->
                        "La ubicación aproximada no basta para grabar la ruta. El permiso preciso fue " +
                            "denegado; actívalo en Ajustes del sistema."
                    coarseLocationOnly ->
                        "La ubicación aproximada no basta para grabar la ruta. Activa la ubicación precisa " +
                            "en el diálogo del sistema."
                    locationPermanentlyDenied ->
                        "El permiso de ubicación precisa fue denegado. Actívalo en Ajustes del sistema."
                    else -> null
                },
                buttonText = "Permitir ubicación precisa",
                onRequest = {
                    if (locationPermanentlyDenied) {
                        openAppDetailsSettings(context)
                    } else {
                        locationLauncher.launch(locationPermissions())
                    }
                },
            )

            OnboardingPermissionCard(
                title = "Notificaciones",
                description = "Para mostrar el estado del entrenamiento en curso y sus controles.",
                granted = permissions.notifications,
                statusText = if (!notificationNeedsPermission) "Concedido" else null,
                note = if (!notificationNeedsPermission) {
                    "No requiere permiso en esta versión de Android."
                } else {
                    null
                },
                buttonText = "Permitir notificaciones",
                buttonEnabled = notificationNeedsPermission && !permissions.notifications,
                onRequest = {
                    val perms = notificationPermissions()
                    if (perms.isNotEmpty()) notificationLauncher.launch(perms)
                },
            )

            OnboardingPermissionCard(
                title = "Batería (recomendado)",
                description = "Exime a $appName de la optimización de batería para que el sistema " +
                    "no interrumpa el entrenamiento con la pantalla bloqueada.",
                granted = permissions.batteryExempt,
                grantedText = "Eximida",
                pendingText = "Pendiente",
                buttonText = "Eximir batería (recomendado)",
                buttonEnabled = true,
                onRequest = { openBatteryOptimizationSettings(context) },
            )

            OutlinedSectionCard {
                Text(
                    text = "Banda de frecuencia cardíaca",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Puedes conectarla ahora o hacerlo más tarde desde Banda o Ajustes.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = bandStatusText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (bandConnection is BandConnectionState.Connected) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                SecondaryButton(
                    text = "Conectar banda",
                    onClick = onOpenBand,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val currentFeedback = feedback
            if (currentFeedback != null) {
                Text(
                    text = currentFeedback,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            PrimaryButton(
                text = "Empezar",
                onClick = {
                    if (!saving) {
                        saving = true
                        scope.launch {
                            try {
                                settingsRepository.update { it.copy(onboardingDone = true) }
                            } catch (_: Exception) {
                                // Never block the user on a settings write failure; Home opens anyway.
                            } finally {
                                saving = false
                                onDone()
                            }
                        }
                    }
                },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun OnboardingPermissionCard(
    title: String,
    description: String,
    granted: Boolean,
    buttonText: String,
    onRequest: () -> Unit,
    statusText: String? = null,
    grantedText: String = "Concedido",
    pendingText: String = "Pendiente",
    note: String? = null,
    buttonEnabled: Boolean = !granted,
) {
    OutlinedSectionCard {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Estado:",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = statusText ?: if (granted) grantedText else pendingText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (granted) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
        if (!note.isNullOrBlank()) {
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SecondaryButton(
            text = buttonText,
            onClick = onRequest,
            enabled = buttonEnabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
