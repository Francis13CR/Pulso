package cr.pulso.app.ui.settings

import cr.pulso.app.data.hasActivityRecognitionPermission
import cr.pulso.app.data.activityRecognitionPermissions
import cr.pulso.app.cadence.hasStepDetector
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.AppContainer
import cr.pulso.app.BuildConfig
import cr.pulso.app.alerts.Speaker
import cr.pulso.app.ble.BandConnectionState
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.Zones
import cr.pulso.app.data.SettingsRepository
import cr.pulso.app.data.bluetoothPermissions
import cr.pulso.app.data.hasBluetoothPermissions
import cr.pulso.app.data.hasLocationPermission
import cr.pulso.app.data.hasNotificationPermission
import cr.pulso.app.data.hasPreciseLocationPermission
import cr.pulso.app.data.locationPermissions
import cr.pulso.app.data.notificationPermissions
import cr.pulso.app.ui.common.NumberField
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.PulsoTextField
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.common.SwitchRow
import cr.pulso.app.ui.common.hasPermanentlyDenied
import cr.pulso.app.ui.common.isIgnoringBatteryOptimizations
import cr.pulso.app.ui.common.openAppDetailsSettings
import cr.pulso.app.ui.common.openBatteryOptimizationSettings
import cr.pulso.app.ui.common.rememberResumeTick
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    appName: String,
    container: AppContainer,
    onBack: () -> Unit,
    onOpenBand: () -> Unit,
) {
    val settingsRepository = container.settingsRepository
    val settingsFlow = remember(settingsRepository) { settingsRepository.settings }
    val settings by settingsFlow.collectAsStateWithLifecycle<AppSettings?>(initialValue = null)

    Scaffold(
        topBar = { PulsoTopBar(title = "Ajustes", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val current = settings
        if (current == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SectionTitle("Zonas de FC")
                ZonesSection(container, current.zones)

                SectionTitle("Alertas")
                AlertsSection(container, current)

                SectionTitle("Durante el entrenamiento")
                WorkoutBehaviourSection(container, current)

                SectionTitle("Banda")
                BandSettingsSection(container, current, onOpenBand)

                SectionTitle("Strava")
                StravaSettingsSection(container, current)

                SectionTitle("Análisis con IA")
                AiSettingsSection(container, current)

                SectionTitle("Respaldo")
                BackupSection(container, current)

                SectionTitle("Batería y permisos")
                PermissionsSection(container)

                SectionTitle("Acerca de")
                AboutSection(appName)

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )
}

// ---------- Zonas de FC ----------

private data class ZoneFields(
    val index: Int,
    val low: String,
    val high: String,
)

@Composable
private fun ZonesSection(
    container: AppContainer,
    persistedZones: List<HrZone>,
) {
    val scope = rememberCoroutineScope()
    val canonical = remember(persistedZones) { persistedZones.sortedBy { it.index } }
    var fields by remember {
        mutableStateOf(canonical.map { ZoneFields(it.index, it.low.toString(), it.high.toString()) })
    }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(canonical) {
        fields = canonical.map { ZoneFields(it.index, it.low.toString(), it.high.toString()) }
        errors = emptyList()
    }

    fun updateField(index: Int, low: Boolean, value: String) {
        fields = fields.map { field ->
            if (field.index == index) {
                if (low) field.copy(low = value) else field.copy(high = value)
            } else {
                field
            }
        }
        errors = emptyList()
        message = null
    }

    OutlinedSectionCard {
        Text(
            text = "Zonas ascendentes, sin huecos ni superposiciones. " +
                "Los cambios no reescriben sesiones pasadas.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        fields.forEach { field ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Z${field.index}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.width(34.dp),
                )
                NumberField(
                    value = field.low,
                    onValueChange = { updateField(field.index, low = true, value = it) },
                    label = "Mín",
                    isError = errors.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                )
                Text(text = "–", style = MaterialTheme.typography.titleLarge)
                NumberField(
                    value = field.high,
                    onValueChange = { updateField(field.index, low = false, value = it) },
                    label = "Máx",
                    isError = errors.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        errors.forEach { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        message?.let { saved ->
            Text(
                text = saved,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
        PrimaryButton(
            text = "Guardar zonas",
            onClick = {
                val parseErrors = mutableListOf<String>()
                val zones = fields.map { field ->
                    val low = field.low.trim().toIntOrNull()
                    val high = field.high.trim().toIntOrNull()
                    if (low == null || high == null) {
                        parseErrors += "Z${field.index}: ingresa números enteros válidos en mínimo y máximo"
                    }
                    HrZone(index = field.index, low = low ?: 0, high = high ?: 0)
                }
                if (parseErrors.isNotEmpty()) {
                    errors = parseErrors
                    message = null
                } else {
                    val validationErrors = Zones.validate(zones)
                    if (validationErrors.isNotEmpty()) {
                        errors = validationErrors
                        message = null
                    } else {
                        scope.launch {
                            val result = runCatching { container.settingsRepository.setZones(zones) }
                            result.onSuccess {
                                errors = emptyList()
                                message = "Zonas guardadas"
                            }.onFailure { error ->
                                errors = listOf(
                                    "No se pudieron guardar las zonas: " +
                                        (error.message ?: "error desconocido"),
                                )
                                message = null
                            }
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------- Alertas ----------

private val RepeatOptions: List<Pair<Long, String>> = listOf(
    30_000L to "30 s",
    60_000L to "60 s",
    120_000L to "120 s",
    0L to "Nunca",
)

private val MinCadenceOptions: List<Pair<Int?, String>> =
    listOf(null to "Nunca") + listOf(155, 160, 165, 170, 175, 180).map { it to it.toString() }

@Composable
private fun AlertsSection(
    container: AppContainer,
    settings: AppSettings,
) {
    val scope = rememberCoroutineScope()
    val repository: SettingsRepository = container.settingsRepository

    var testSpeaker by remember { mutableStateOf<Speaker?>(null) }
    val latestSpeaker by rememberUpdatedState(testSpeaker)
    DisposableEffect(Unit) {
        onDispose {
            runCatching { latestSpeaker?.shutdown() }
        }
    }
    LaunchedEffect(testSpeaker) {
        val current = testSpeaker ?: return@LaunchedEffect
        delay(6_000L)
        if (testSpeaker === current) {
            runCatching { current.shutdown() }
            if (testSpeaker === current) testSpeaker = null
        }
    }

    OutlinedSectionCard {
        SwitchRow(
            title = "Voz",
            checked = settings.voiceEnabled,
            onCheckedChange = { value ->
                scope.launch {
                    runCatching { repository.update { it.copy(voiceEnabled = value) } }
                }
            },
            description = "Avisos hablados durante el entrenamiento.",
        )
        SwitchRow(
            title = "Vibración",
            checked = settings.vibrationEnabled,
            onCheckedChange = { value ->
                scope.launch {
                    runCatching { repository.update { it.copy(vibrationEnabled = value) } }
                }
            },
            description = "Patrones de vibración para los avisos.",
        )
        SwitchRow(
            title = "Avisos cada kilómetro",
            checked = settings.kmSplitsEnabled,
            onCheckedChange = { value ->
                scope.launch {
                    runCatching { repository.update { it.copy(kmSplitsEnabled = value) } }
                }
            },
            description = "Anuncia el parcial en cada kilómetro.",
        )
        Text(
            text = "Repetir aviso mientras siga fuera",
            style = MaterialTheme.typography.titleMedium,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RepeatOptions.forEach { (valueMs, label) ->
                FilterChip(
                    selected = settings.repeatIntervalMs == valueMs,
                    onClick = {
                        scope.launch {
                            runCatching {
                                repository.update { it.copy(repeatIntervalMs = valueMs) }
                            }
                        }
                    },
                    label = { Text(text = label) },
                )
            }
        }
        Text(
            text = "Avisar si la cadencia baja de",
            style = MaterialTheme.typography.titleMedium,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MinCadenceOptions.forEach { (spm, label) ->
                FilterChip(
                    selected = settings.minCadenceSpm == spm,
                    onClick = {
                        scope.launch {
                            runCatching { repository.update { it.copy(minCadenceSpm = spm) } }
                        }
                    },
                    label = { Text(text = label) },
                )
            }
        }
        Text(
            text = "En pasos por minuto. Avisa en corrida libre y en las series; no en " +
                "calentamiento, descansos ni enfriamiento, ni si vas caminando.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SecondaryButton(
            text = "Probar voz",
            onClick = {
                val previous = testSpeaker
                previous?.let { runCatching { it.shutdown() } }
                val speaker = runCatching { container.createSpeaker() }.getOrNull()
                if (speaker != null) {
                    testSpeaker = speaker
                    runCatching { speaker.speak("Prueba de voz de Pulso") }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "Si el dispositivo no tiene una voz en español instalada, la prueba será silenciosa.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------- Durante el entrenamiento ----------

private val StartCountdownOptions: List<Pair<Int, String>> =
    listOf(0 to "Sin cuenta", 3 to "3 s", 5 to "5 s", 10 to "10 s")

private val MetronomeOptions: List<Pair<Int?, String>> =
    listOf(null to "Apagado") + (150..190 step 5).map { it to it.toString() }

@Composable
private fun WorkoutBehaviourSection(container: AppContainer, settings: AppSettings) {
    val scope = rememberCoroutineScope()
    val repository: SettingsRepository = container.settingsRepository
    OutlinedSectionCard {
        Text(
            text = "Cuenta regresiva para empezar",
            style = MaterialTheme.typography.titleMedium,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StartCountdownOptions.forEach { (seconds, label) ->
                FilterChip(
                    selected = settings.startCountdownSec == seconds,
                    onClick = {
                        scope.launch {
                            runCatching { repository.update { it.copy(startCountdownSec = seconds) } }
                        }
                    },
                    label = { Text(text = label) },
                )
            }
        }
        SwitchRow(
            title = "Pitidos al final de cada paso",
            checked = settings.stepCountdownEnabled,
            onCheckedChange = { value ->
                scope.launch {
                    runCatching { repository.update { it.copy(stepCountdownEnabled = value) } }
                }
            },
            description = "Tres pitidos cortos y uno largo al terminar cada serie o descanso.",
        )
        SwitchRow(
            title = "Pausa automática",
            checked = settings.autoPauseEnabled,
            onCheckedChange = { value ->
                scope.launch {
                    runCatching { repository.update { it.copy(autoPauseEnabled = value) } }
                }
            },
            description = "Pausa si llevas más de 20 s sin moverte y sigue sola al retomar. No actúa en los descansos ni en cinta.",
        )
        Text(
            text = "Metrónomo",
            style = MaterialTheme.typography.titleMedium,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetronomeOptions.forEach { (spm, label) ->
                FilterChip(
                    selected = settings.metronomeSpm == spm,
                    onClick = {
                        scope.launch {
                            runCatching { repository.update { it.copy(metronomeSpm = spm) } }
                        }
                    },
                    label = { Text(text = label) },
                )
            }
        }
        Text(
            text = "En pasos por minuto. Suena mientras corres, encima de tu música, y se calla en pausas y descansos.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------- Banda ----------

@Composable
private fun BandSettingsSection(
    container: AppContainer,
    settings: AppSettings,
    onOpenBand: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val bandManager = remember(container) { container.bandManager }
    val connection by bandManager.connection.collectAsStateWithLifecycle(
        initialValue = BandConnectionState.Disconnected,
    )
    val savedAddress = settings.bandAddress
    val savedName = settings.bandName?.takeIf { it.isNotBlank() }
    val connectionLabel = when (val current = connection) {
        BandConnectionState.Disconnected -> "Desconectada"
        BandConnectionState.Scanning -> "Buscando…"
        is BandConnectionState.Connecting -> "Conectando a ${current.address}…"
        is BandConnectionState.Connected -> "Conectada (${current.name?.takeIf { it.isNotBlank() } ?: current.address})"
        is BandConnectionState.Error -> "Error: ${current.message}"
    }
    val canDisconnect = connection is BandConnectionState.Connected ||
        connection is BandConnectionState.Connecting
    val canForget = !savedAddress.isNullOrBlank() || canDisconnect

    OutlinedSectionCard {
        Text(
            text = if (!savedAddress.isNullOrBlank()) {
                "Banda guardada: ${savedName ?: savedAddress}"
            } else {
                "Banda guardada: ninguna"
            },
            style = MaterialTheme.typography.titleMedium,
        )
        if (!savedAddress.isNullOrBlank() && savedName != null) {
            Text(
                text = "Dirección: $savedAddress",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "Estado: $connectionLabel",
            style = MaterialTheme.typography.bodyMedium,
            color = if (connection is BandConnectionState.Error) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        SecondaryButton(
            text = "Buscar banda",
            onClick = onOpenBand,
            modifier = Modifier.fillMaxWidth(),
        )
        SecondaryButton(
            text = "Olvidar banda",
            onClick = {
                scope.launch {
                    runCatching { bandManager.disconnect() }
                    runCatching {
                        container.settingsRepository.update {
                            it.copy(bandAddress = null, bandName = null)
                        }
                    }
                }
            },
            enabled = canForget,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------- Batería y permisos ----------

@Composable
private fun PermissionsSection(container: AppContainer) {
    val context = LocalContext.current
    val resumeTick = rememberResumeTick()
    var localTick by remember { mutableIntStateOf(0) }
    val locationGranted = remember(resumeTick, localTick) { hasPreciseLocationPermission(context) }
    val coarseLocationOnly = remember(resumeTick, localTick) {
        !hasPreciseLocationPermission(context) && hasLocationPermission(context)
    }
    val bluetoothGranted = remember(resumeTick, localTick) { hasBluetoothPermissions(context) }
    val notificationsGranted = remember(resumeTick, localTick) { hasNotificationPermission(context) }
    val batteryExempt = remember(resumeTick, localTick) { isIgnoringBatteryOptimizations(context) }
    val notificationsNeeded = remember { notificationPermissions().isNotEmpty() }
    var locationPermanent by remember { mutableStateOf(false) }
    var bluetoothPermanent by remember { mutableStateOf(false) }
    var notificationsPermanent by remember { mutableStateOf(false) }
    val stepDetectorPresent = remember { hasStepDetector(context) }
    val activityGranted = remember(resumeTick, localTick) { hasActivityRecognitionPermission(context) }
    var activityPermanent by remember { mutableStateOf(false) }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        localTick++
        val fineGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            hasPreciseLocationPermission(context)
        if (fineGranted) {
            locationPermanent = false
        } else {
            locationPermanent = hasPermanentlyDenied(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
        }
    }
    val bluetoothLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        localTick++
        if (hasBluetoothPermissions(context)) {
            bluetoothPermanent = false
        } else {
            bluetoothPermanent = bluetoothPermissions().firstOrNull()?.let { permission ->
                hasPermanentlyDenied(context, permission)
            } ?: false
        }
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        localTick++
        if (hasNotificationPermission(context)) {
            notificationsPermanent = false
        } else {
            notificationsPermanent = notificationPermissions().firstOrNull()?.let { permission ->
                hasPermanentlyDenied(context, permission)
            } ?: false
        }
    }

    val activityLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        localTick++
        activityPermanent = !hasActivityRecognitionPermission(context) &&
            activityRecognitionPermissions().any { hasPermanentlyDenied(context, it) }
    }

    OutlinedSectionCard {
        PermissionRow(
            title = "Ubicación precisa",
            granted = locationGranted,
            status = when {
                locationGranted -> "Concedido"
                coarseLocationOnly -> "Aproximada (falta precisa)"
                else -> "Pendiente"
            },
            actionText = if (locationGranted || locationPermanent) "Ajustes" else "Permitir",
            onAction = {
                if (locationGranted || locationPermanent) {
                    openAppDetailsSettings(context)
                } else {
                    locationLauncher.launch(locationPermissions())
                }
            },
        )
        PermissionRow(
            title = "Dispositivos cercanos (Bluetooth)",
            granted = bluetoothGranted,
            status = if (bluetoothGranted) "Concedido" else "Pendiente",
            actionText = if (bluetoothGranted || bluetoothPermanent) "Ajustes" else "Permitir",
            onAction = {
                if (bluetoothGranted || bluetoothPermanent) {
                    openAppDetailsSettings(context)
                } else {
                    bluetoothLauncher.launch(bluetoothPermissions())
                }
            },
        )
        PermissionRow(
            title = "Actividad física (cadencia)",
            granted = stepDetectorPresent && activityGranted,
            status = when {
                !stepDetectorPresent -> "Este teléfono no tiene detector de pasos"
                activityGranted -> "Concedido"
                else -> "Pendiente"
            },
            actionEnabled = stepDetectorPresent,
            actionText = if (activityGranted || activityPermanent) "Ajustes" else "Permitir",
            onAction = {
                if (activityGranted || activityPermanent) {
                    openAppDetailsSettings(context)
                } else {
                    activityLauncher.launch(activityRecognitionPermissions())
                }
            },
        )
        PermissionRow(
            title = "Notificaciones",
            granted = notificationsGranted,
            status = if (!notificationsNeeded) {
                "Concedido (no requerido en esta versión)"
            } else if (notificationsGranted) {
                "Concedido"
            } else {
                "Pendiente"
            },
            actionEnabled = notificationsNeeded,
            actionText = if (notificationsGranted || notificationsPermanent) "Ajustes" else "Permitir",
            onAction = {
                if (notificationsGranted || notificationsPermanent) {
                    openAppDetailsSettings(context)
                } else {
                    val permissions = notificationPermissions()
                    if (permissions.isNotEmpty()) notificationLauncher.launch(permissions)
                }
            },
        )
        PermissionRow(
            title = "Optimización de batería",
            granted = batteryExempt,
            status = if (batteryExempt) "Eximida" else "Optimizada",
            actionText = if (batteryExempt) "Ajustes" else "Eximir",
            onAction = {
                if (batteryExempt) {
                    openAppDetailsSettings(context)
                } else {
                    openBatteryOptimizationSettings(context)
                }
            },
        )
        Text(
            text = "La exención de batería es recomendada para que el entrenamiento no se " +
                "interrumpa con la pantalla bloqueada.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    status: String,
    actionText: String,
    onAction: () -> Unit,
    actionEnabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = if (granted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
            )
        }
        OutlinedButton(
            onClick = onAction,
            enabled = actionEnabled,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            modifier = Modifier.heightIn(min = 44.dp),
        ) {
            Text(text = actionText, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

// ---------- Acerca de ----------

@Composable
private fun AboutSection(appName: String) {
    OutlinedSectionCard {
        Text(
            text = appName,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Versión ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = "Entrenamiento con banda de frecuencia cardíaca. Todos tus datos se guardan " +
                "solo en este dispositivo.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
