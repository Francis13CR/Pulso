package cr.pulso.app.ui.home

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.ble.BandConnectionState
import cr.pulso.app.ble.BandManager
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.UploadStatus
import cr.pulso.app.data.SessionRepository
import cr.pulso.app.data.SettingsRepository
import cr.pulso.app.data.db.SessionEntity
import cr.pulso.app.data.hasLocationPermission
import cr.pulso.app.data.hasPreciseLocationPermission
import cr.pulso.app.data.locationPermissions
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.common.StatusCard
import cr.pulso.app.ui.common.TonalButton
import cr.pulso.app.ui.common.formatActiveTime
import cr.pulso.app.ui.common.formatDistanceKm
import cr.pulso.app.ui.common.formatPace
import cr.pulso.app.ui.common.formatSessionDateTime
import cr.pulso.app.ui.common.hasPermanentlyDenied
import cr.pulso.app.ui.common.openAppDetailsSettings
import cr.pulso.app.ui.common.rememberResumeTick
import cr.pulso.app.ui.common.rememberWorkoutServiceState

@Composable
fun HomeScreen(
    appName: String,
    settingsRepository: SettingsRepository,
    sessionRepository: SessionRepository,
    bandManager: BandManager,
    onOpenBand: () -> Unit,
    onOpenSettings: () -> Unit,
    onFreeRun: () -> Unit,
    onIntervals: () -> Unit,
    onHistory: () -> Unit,
    onProgress: () -> Unit,
    onOpenSession: (String) -> Unit,
    onResumeActive: () -> Unit,
) {
    val context = LocalContext.current
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = AppSettings(),
    )
    val bandConnection by bandManager.connection.collectAsStateWithLifecycle(
        initialValue = BandConnectionState.Disconnected,
    )
    val historyFlow = remember(sessionRepository) { sessionRepository.observeHistory() }
    val history by historyFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val serviceState = rememberWorkoutServiceState()
    val runState by serviceState.collectAsStateWithLifecycle()

    val resumeTick = rememberResumeTick()
    var localTick by remember { mutableIntStateOf(0) }
    val locationGranted = remember(resumeTick, localTick) { hasPreciseLocationPermission(context) }
    val coarseLocationOnly = remember(resumeTick, localTick) {
        !hasPreciseLocationPermission(context) && hasLocationPermission(context)
    }
    var locationDeniedNote by remember { mutableStateOf(false) }
    var locationPermanentlyDenied by remember { mutableStateOf(false) }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        localTick++
        val fineGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            hasPreciseLocationPermission(context)
        if (fineGranted) {
            locationDeniedNote = false
            locationPermanentlyDenied = false
        } else {
            locationDeniedNote = true
            locationPermanentlyDenied = hasPermanentlyDenied(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
        }
    }

    Scaffold(
        topBar = { PulsoTopBar(title = appName) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val snapshot = runState?.snapshot
            if (snapshot != null && snapshot.status != SessionStatus.FINISHED) {
                item(key = "active-run") {
                    val statusLabel = if (snapshot.status == SessionStatus.PAUSED) "Pausado" else "En curso"
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onResumeActive),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Volver al entrenamiento",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "${snapshot.title} · $statusLabel",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "Tiempo activo: ${formatActiveTime(snapshot.activeTimeMs)}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }

            item(key = "band-card") {
                val bandTitle: String
                val bandSubtitle: String
                val bandContainer: Color
                val bandContent: Color
                when (val connection = bandConnection) {
                    is BandConnectionState.Connected -> {
                        bandTitle = "Banda conectada"
                        bandSubtitle = connection.name?.takeIf { it.isNotBlank() } ?: connection.address
                        bandContainer = MaterialTheme.colorScheme.primaryContainer
                        bandContent = MaterialTheme.colorScheme.onPrimaryContainer
                    }
                    BandConnectionState.Disconnected -> {
                        bandTitle = "Banda desconectada"
                        bandSubtitle = if (!settings.bandAddress.isNullOrBlank()) {
                            val name = settings.bandName?.takeIf { it.isNotBlank() }
                            if (name != null) "Guardada: $name" else "Guardada: ${settings.bandAddress}"
                        } else {
                            "Sin conectar. Toca para buscar tu banda."
                        }
                        bandContainer = MaterialTheme.colorScheme.surfaceVariant
                        bandContent = MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    BandConnectionState.Scanning -> {
                        bandTitle = "Buscando banda…"
                        bandSubtitle = "Buscando dispositivos cercanos."
                        bandContainer = MaterialTheme.colorScheme.surfaceVariant
                        bandContent = MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    is BandConnectionState.Connecting -> {
                        bandTitle = "Conectando a la banda…"
                        bandSubtitle = connection.address
                        bandContainer = MaterialTheme.colorScheme.surfaceVariant
                        bandContent = MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    is BandConnectionState.Error -> {
                        bandTitle = "Error de banda"
                        bandSubtitle = connection.message
                        bandContainer = MaterialTheme.colorScheme.errorContainer
                        bandContent = MaterialTheme.colorScheme.onErrorContainer
                    }
                }
                StatusCard(
                    title = bandTitle,
                    subtitle = bandSubtitle,
                    onClick = onOpenBand,
                    containerColor = bandContainer,
                    contentColor = bandContent,
                )
            }

            item(key = "location-card") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusCard(
                        title = when {
                            locationGranted -> "Ubicación lista"
                            coarseLocationOnly -> "Ubicación aproximada"
                            else -> "Ubicación sin permiso"
                        },
                        subtitle = when {
                            locationGranted -> "Permiso de GPS concedido para grabar tu ruta."
                            coarseLocationOnly ->
                                "La ubicación aproximada no basta para grabar tu ruta. Toca para permitir la precisa."
                            else -> "Toca para permitir el acceso a la ubicación."
                        },
                        onClick = {
                            if (locationGranted || locationPermanentlyDenied) {
                                openAppDetailsSettings(context)
                            } else {
                                locationLauncher.launch(locationPermissions())
                            }
                        },
                        containerColor = if (locationGranted) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                        contentColor = if (locationGranted) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        },
                    )
                    if (!locationGranted && (locationDeniedNote || coarseLocationOnly)) {
                        Text(
                            text = if (coarseLocationOnly) {
                                "Se concedió ubicación aproximada, pero se necesita ubicación precisa para " +
                                    "grabar la ruta. Puedes reintentar desde la tarjeta o activarla en los ajustes."
                            } else {
                                "No se concedió el permiso de ubicación. Puedes reintentar desde la " +
                                    "tarjeta o activarlo en los ajustes del sistema."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        if (locationPermanentlyDenied) {
                            TextButton(
                                onClick = { openAppDetailsSettings(context) },
                                modifier = Modifier.padding(horizontal = 4.dp),
                            ) {
                                Text(
                                    text = "Abrir ajustes del sistema",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "actions") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(
                        text = "Correr libre",
                        onClick = onFreeRun,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TonalButton(
                        text = "Intervalos",
                        onClick = onIntervals,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryButton(
                            text = "Historial",
                            onClick = onHistory,
                            modifier = Modifier.weight(1f),
                        )
                        SecondaryButton(
                            text = "Progreso",
                            onClick = onProgress,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    SecondaryButton(
                        text = "Ajustes",
                        onClick = onOpenSettings,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item(key = "recent-header") {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Entrenamientos recientes",
                    style = MaterialTheme.typography.titleLarge,
                )
            }

            if (history.isEmpty()) {
                item(key = "history-empty") {
                    Text(
                        text = "Aún no hay entrenamientos. Cuando termines una corrida aparecerá aquí.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(
                    items = history.take(5),
                    key = { it.id },
                ) { session ->
                    RecentSessionCard(
                        session = session,
                        onClick = { onOpenSession(session.id) },
                    )
                }
            }

            item(key = "bottom-space") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun RecentSessionCard(
    session: SessionEntity,
    onClick: () -> Unit,
) {
    val dateMs = session.startedAtMs.takeIf { it > 0L }
        ?: session.endedAtMs
        ?: session.lastUpdatedAtMs
    val uploadStatus = runCatching { UploadStatus.valueOf(session.uploadStatus) }.getOrNull()
    val uploadLabel = when (uploadStatus) {
        UploadStatus.UPLOADED -> "En Strava"
        UploadStatus.UPLOADING -> "Subiendo a Strava"
        UploadStatus.FAILED -> "Subida fallida"
        UploadStatus.NOT_UPLOADED, null -> null
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (uploadLabel != null) {
                    Text(
                        text = uploadLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uploadStatus == UploadStatus.UPLOADED) {
                            MaterialTheme.colorScheme.tertiary
                        } else if (uploadStatus == UploadStatus.FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            Text(
                text = formatSessionDateTime(dateMs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = buildString {
                    append(formatDistanceKm(session.distanceMeters))
                    append(" km · ")
                    append(formatActiveTime(session.activeTimeMs))
                    val pace = session.avgPaceSecPerKm
                    if (pace != null && pace > 0) {
                        append(" · ")
                        append(formatPace(pace))
                        append(" /km")
                    }
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
