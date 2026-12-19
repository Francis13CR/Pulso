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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * App-scoped persistence for the selected band. Lives outside the BandScreen
 * composition so leaving the screen mid-connection still saves the chosen device,
 * and uses a generation token so «Olvidar banda» / a newer selection cannot be
 * overwritten by a late coroutine or a late Connected event.
 */
private object BandSelectionPersistence {
    private val generation = AtomicLong(0L)

    fun persistSelection(
        scope: CoroutineScope,
        repository: SettingsRepository,
        address: String,
        deviceName: String?,
    ) {
        val targetAddress = address.trim()
        if (targetAddress.isEmpty()) return
        val token = generation.incrementAndGet()
        scope.launch {
            runCatching {
                repository.update { s ->
                    if (generation.get() != token) return@update s
                    val scannedName = deviceName?.trim()?.takeIf {
                        it.isNotEmpty() && !it.equals(targetAddress, ignoreCase = true)
                    }
                    val sameAddressName = s.bandName?.takeIf {
                        s.bandAddress.equals(targetAddress, ignoreCase = true)
                    }
                    s.copy(
                        bandAddress = targetAddress,
                        bandName = scannedName ?: sameAddressName,
                    )
                }
            }
        }
    }

    fun updateConnectedName(
        scope: CoroutineScope,
        repository: SettingsRepository,
        address: String,
        connectedName: String?,
    ) {
        val targetAddress = address.trim()
        if (targetAddress.isEmpty()) return
        val resolvedName = connectedName?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals(targetAddress, ignoreCase = true)
        } ?: return
        val token = generation.get()
        scope.launch {
            runCatching {
                repository.update { s ->
                    if (generation.get() != token) return@update s
                    if (!s.bandAddress.equals(targetAddress, ignoreCase = true)) return@update s
                    s.copy(bandName = resolvedName)
                }
            }
        }
    }

    fun forget(
        scope: CoroutineScope,
        repository: SettingsRepository,
    ) {
        generation.incrementAndGet()
        scope.launch {
            runCatching {
                repository.update { it.copy(bandAddress = null, bandName = null) }
            }
        }
    }
}

@Composable
fun BandScreen(
    bandManager: BandManager,
    settingsRepository: SettingsRepository,
    appScope: CoroutineScope,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val connection by bandManager.connection.collectAsStateWithLifecycle(
        initialValue = BandConnectionState.Disconnected,
    )
    val devices by bandManager.scannedDevices.collectAsStateWithLifecycle(
        initialValue = emptyList(),
    )
    val bandInfo by bandManager.bandInfo.collectAsStateWithLifecycle(
        initialValue = null,
    )
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = AppSettings(),
    )

    var latestHr by remember { mutableStateOf<Int?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(bandManager) {
        bandManager.hrSamples.collect { sample -> latestHr = sample.bpm }
    }
    LaunchedEffect(connection) {
        if (connection !is BandConnectionState.Connected) {
            latestHr = null
        }
        val current = connection
        if (current is BandConnectionState.Connected) {
            // Enrich the already-saved band with the GATT-resolved name when it matches.
            BandSelectionPersistence.updateConnectedName(
                scope = appScope,
                repository = settingsRepository,
                address = current.address,
                connectedName = current.name,
            )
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
        message = null
        // Save immediately via appScope so leaving the screen mid-connection keeps the band.
        BandSelectionPersistence.persistSelection(
            scope = appScope,
            repository = settingsRepository,
            address = device.address,
            deviceName = device.name,
        )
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
                if (connection is BandConnectionState.Connected) {
                    bandInfo?.batteryPercent?.let { battery ->
                        Text(
                            text = "Batería de la banda: $battery %",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (battery <= 20) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                    val details = listOfNotNull(
                        bandInfo?.manufacturer?.takeIf { it.isNotBlank() },
                        bandInfo?.model?.takeIf { it.isNotBlank() },
                        bandInfo?.firmware?.takeIf { it.isNotBlank() }?.let { "Firmware $it" },
                    )
                    if (details.isNotEmpty()) {
                        Text(
                            text = details.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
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
                    message = null
                    runCatching { bandManager.disconnect() }
                    BandSelectionPersistence.forget(appScope, settingsRepository)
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
