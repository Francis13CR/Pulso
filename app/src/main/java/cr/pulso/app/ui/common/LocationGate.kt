package cr.pulso.app.ui.common

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cr.pulso.app.cadence.hasStepDetector
import cr.pulso.app.data.activityRecognitionPermissions
import cr.pulso.app.data.hasActivityRecognitionPermission
import cr.pulso.app.data.hasLocationPermission
import cr.pulso.app.data.hasPreciseLocationPermission
import cr.pulso.app.data.locationPermissions

/**
 * State of the precise-location permission required before starting any run.
 * [requestOrStart] either starts immediately when fine location is already granted,
 * or opens the system permission request and runs the pending action only once fine
 * location is granted. Coarse-only is not accepted; permanently denied directs the
 * user to the app's system settings.
 *
 * The physical-activity permission (cadence) is asked for in the same step, but it is
 * optional: the run starts whatever the answer is.
 */
class LocationPermissionGate internal constructor(
    val fineGranted: Boolean,
    val coarseOnly: Boolean,
    val denied: Boolean,
    val permanentlyDenied: Boolean,
    val requestOrStart: (onGranted: () -> Unit) -> Unit,
    val openSettings: () -> Unit,
)

@Composable
fun rememberLocationPermissionGate(): LocationPermissionGate {
    val context = LocalContext.current
    val resumeTick = rememberResumeTick()
    var localTick by remember { mutableIntStateOf(0) }
    var denied by remember { mutableStateOf(false) }
    var permanentlyDenied by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val fineGranted = remember(resumeTick, localTick) { hasPreciseLocationPermission(context) }
    val coarseOnly = remember(resumeTick, localTick) {
        !hasPreciseLocationPermission(context) && hasLocationPermission(context)
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        localTick++
        val fine = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            hasPreciseLocationPermission(context)
        val action = pendingAction
        pendingAction = null
        if (fine) {
            denied = false
            permanentlyDenied = false
            action?.invoke()
        } else {
            denied = true
            permanentlyDenied = hasPermanentlyDenied(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
        }
    }

    val activityLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val action = pendingAction
        pendingAction = null
        action?.invoke()
    }

    fun missingActivityPermissions(): Array<String> =
        if (hasActivityRecognitionPermission(context) || !hasStepDetector(context)) {
            emptyArray()
        } else {
            activityRecognitionPermissions()
        }

    return LocationPermissionGate(
        fineGranted = fineGranted,
        coarseOnly = coarseOnly,
        denied = denied,
        permanentlyDenied = permanentlyDenied,
        requestOrStart = { onGranted ->
            when {
                fineGranted -> {
                    val missing = missingActivityPermissions()
                    if (missing.isEmpty()) {
                        onGranted()
                    } else {
                        pendingAction = onGranted
                        activityLauncher.launch(missing)
                    }
                }
                permanentlyDenied -> {
                    pendingAction = null
                    denied = true
                    openAppDetailsSettings(context)
                }
                else -> {
                    pendingAction = onGranted
                    denied = true
                    launcher.launch(locationPermissions() + missingActivityPermissions())
                }
            }
        },
        openSettings = { openAppDetailsSettings(context) },
    )
}

@Composable
fun LocationPermissionNotice(
    gate: LocationPermissionGate,
    modifier: Modifier = Modifier,
) {
    if (gate.fineGranted) return
    val message = when {
        gate.coarseOnly && gate.permanentlyDenied ->
            "Se concedió ubicación aproximada, pero se necesita ubicación precisa y el permiso " +
                "fue denegado. Actívalo en los ajustes del sistema para poder iniciar."
        gate.coarseOnly ->
            "La ubicación aproximada no basta para grabar tu ruta con GPS. Concede ubicación " +
                "precisa en el diálogo del sistema o en los ajustes."
        gate.permanentlyDenied ->
            "El permiso de ubicación precisa fue denegado. Actívalo en los ajustes del sistema " +
                "para poder iniciar."
        gate.denied ->
            "No se concedió el permiso de ubicación precisa. Se necesita para grabar tu ruta; " +
                "toca Iniciar para reintentar."
        else ->
            "Se necesita permiso de ubicación precisa para grabar tu ruta. Al tocar Iniciar se " +
                "solicitará el permiso."
    }
    val isError = gate.denied || gate.coarseOnly
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (gate.permanentlyDenied || gate.coarseOnly) {
            TextButton(onClick = gate.openSettings) {
                Text(
                    text = "Abrir ajustes del sistema",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}
