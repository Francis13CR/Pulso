package cr.pulso.app.ui.band

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.ble.BandConnectionState
import cr.pulso.app.ble.BandDevice
import cr.pulso.app.ble.BandManager
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.data.SettingsRepository
import cr.pulso.app.data.bluetoothPermissions
import cr.pulso.app.data.hasBluetoothPermissions
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SecondaryButton
import kotlinx.coroutines.launch

@Composable
fun BandScreen(
    bandManager: BandManager,
    settingsRepository: SettingsRepository,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val connection by bandManager.connection.collectAsStateWithLifecycle(
        initialValue = BandConnectionState.Disconnected,
    )
    val devices by bandManager.scannedDevices.collectAsStateWithLifecycle(
        initialValue = emptyList(),
    )
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = AppSettings(),
    )

    var latestHr by remember { mutableStateOf<Int?>(null) }
    var selectedDevice by remember { mutableStateOf<BandDevice?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(bandManager) {
        bandManager.hrSamples.collect { sample -> latestHr = sample.bpm }
    }
    LaunchedEffect(connection) {
        if (connection !is BandConnectionState.Connected) {
            latestHr = null
        }
    }

    // Persist the chosen/connected device once the GATT connection is fully ready.
    LaunchedEffect(connection) {
        when (val current = connection) {
            is BandConnectionState.Connected -> {
                val pending = selectedDevice
                val pendingMatches = pending != null &&
                    pending.address.equals(current.address, ignoreCase = true)
                val saved = runCatching { settingsRepository.current() }.getOrNull()
                val savedMatches = saved?.bandAddress?.equals(current.address, ignoreCase = true) == true
                if (pendingMatches || savedMatches) {
                    val resolvedName = current.name?.takeIf { it.isNotBlank() }
                        ?: pending?.name?.takeIf { it.isNotBlank() }
                    val persisted = runCatching {
                        settingsRepository.update { s ->
                            val existingName = s.bandName?.takeIf {
                                s.bandAddress.equals(current.address, ignoreCase = true)
                            }
                            val name = resolvedName
                                ?.takeIf { !it.equals(current.address, ignoreCase = true) }
                                ?: existingName
                            s.copy(bandAddress = current.address, bandName = name)
                        }
                    }
                    if (pendingMatches) selectedDevice = null
                    if (persisted.isFailure) {
                        message = "No se pudo guardar la banda seleccionada."
                    }
                }
            }
            is BandConnectionState.Error -> {
                selectedDevice = null
            }
            else -> Unit
        }
    }

    // Always stop an in-progress scan when leaving this screen.
    DisposableEffect(bandManager) {
        onDispose {
            runCatching { bandManager.stopScan() }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (hasBluetoothPermissions(context)) {
            message = null
            runCatching { bandManager.startScan() }
        } else if (result.isNotEmpty() && result.values.any { it }) {
            message = "Falta conceder todos los permisos de dispositivos cercanos para buscar la banda."
        } else {
            message = "No se concedió el permiso de dispositivos cercanos. No se puede buscar la banda."
        }
    }

    fun startSearch() {
        if (hasBluetoothPermissions(context)) {
            message = null
            runCatching { bandManager.startScan() }
        } else {
            permissionLauncher.launch(bluetoothPermissions())
        }
    }

    fun connectTo(device: BandDevice) {
        selectedDevice = device
        message = null
        runCatching { bandManager.connect(device.address) }
            .onFailure { message = it.message ?: "No se pudo conectar con la banda." }
    }

    Scaffold(
        topBar = { PulsoTopBar(title = "Banda", onBack = onBack) },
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
            OutlinedSectionCard {
                Text(
                    text = "La banda acepta una sola conexión; cierra otras apps (Strava, Wahoo, Coospo).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedSectionCard {
                val statusTitle: String
                val statusDetail: String
                when (val current = connection) {
                    BandConnectionState.Disconnected -> {
                        statusTitle = "Desconectada"
                        statusDetail = if (!settings.bandAddress.isNullOrBlank()) {
                            val name = settings.bandName?.takeIf { it.isNotBlank() }
                            if (name != null) "Banda guardada: $name (${settings.bandAddress})" else
                                "Banda guardada: ${settings.bandAddress}"
                        } else {
                            "Sin banda seleccionada."
                        }
                    }
                    BandConnectionState.Scanning -> {
                        statusTitle = "Buscando…"
                        statusDetail = "Buscando bandas de frecuencia cardíaca cercanas."
                    }
                    is BandConnectionState.Connecting -> {
                        statusTitle = "Conectando a ${current.address}…"
                        statusDetail = "Estableciendo conexión con la banda."
                    }
                    is BandConnectionState.Connected -> {
                        statusTitle = "Conectada"
                        statusDetail = current.name?.takeIf { it.isNotBlank() } ?: current.address
                    }
                    is BandConnectionState.Error -> {
                        statusTitle = "Error"
                        statusDetail = current.message
                    }
                }
                Text(text = statusTitle, style = MaterialTheme.typography.titleLarge)
                Text(
                    text = statusDetail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (connection is BandConnectionState.Error) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                val hrText = if (connection is BandConnectionState.Connected && latestHr != null) {
                    "FC $latestHr bpm"
                } else {
                    "FC --"
                }
                Text(
                    text = hrText,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (connection is BandConnectionState.Scanning) {
                SecondaryButton(
                    text = "Detener búsqueda",
                    onClick = { runCatching { bandManager.stopScan() } },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                PrimaryButton(
                    text = "Buscar banda",
                    onClick = { startSearch() },
                    enabled = connection !is BandConnectionState.Connected &&
                        connection !is BandConnectionState.Connecting,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val currentMessage = message
            if (currentMessage != null) {
                Text(
                    text = currentMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (connection is BandConnectionState.Scanning && devices.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(text = "Buscando bandas…", style = MaterialTheme.typography.bodyLarge)
                }
            }

            val showDevices = devices.isNotEmpty() &&
                connection !is BandConnectionState.Connected &&
                connection !is BandConnectionState.Connecting
            if (showDevices) {
                Text(
                    text = "Bandas encontradas (toca para conectar)",
                    style = MaterialTheme.typography.titleMedium,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    devices.forEach { device ->
                        DeviceRow(device = device, onClick = { connectTo(device) })
                    }
                }
            }

            val savedAddress = settings.bandAddress
            if (!savedAddress.isNullOrBlank()) {
                Text(
                    text = "Banda guardada: ${settings.bandName?.takeIf { it.isNotBlank() } ?: savedAddress}" +
                        if (!settings.bandName.isNullOrBlank()) " · $savedAddress" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val canDisconnect = connection is BandConnectionState.Connected ||
                connection is BandConnectionState.Connecting
            if (canDisconnect) {
                SecondaryButton(
                    text = "Desconectar",
                    onClick = {
                        selectedDevice = null
                        message = null
                        runCatching { bandManager.disconnect() }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val canForget = !settings.bandAddress.isNullOrBlank() || canDisconnect
            SecondaryButton(
                text = "Olvidar banda",
                onClick = {
                    selectedDevice = null
                    message = null
                    scope.launch {
                        runCatching { bandManager.disconnect() }
                        runCatching {
                            settingsRepository.update { it.copy(bandAddress = null, bandName = null) }
                        }
                    }
                },
                enabled = canForget,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun DeviceRow(
    device: BandDevice,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = device.address,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "RSSI ${device.rssi} dBm",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
