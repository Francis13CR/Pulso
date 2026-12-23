package cr.pulso.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

fun hasLocationPermission(context: Context): Boolean =
    isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
        isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION)

/** Precise location: only ACCESS_FINE_LOCATION counts (approximate/coarse-only is not enough for GPS tracking). */
fun hasPreciseLocationPermission(context: Context): Boolean =
    isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION)

fun hasBluetoothPermissions(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        isGranted(context, Manifest.permission.BLUETOOTH_SCAN) &&
            isGranted(context, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION)
    }

fun hasNotificationPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        isGranted(context, Manifest.permission.POST_NOTIFICATIONS)
    } else {
        true
    }

/** Needed by the step detector since Android 10; older versions grant it at install time. */
fun hasActivityRecognitionPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        isGranted(context, Manifest.permission.ACTIVITY_RECOGNITION)
    } else {
        true
    }

fun activityRecognitionPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        arrayOf(Manifest.permission.ACTIVITY_RECOGNITION)
    } else {
        emptyArray()
    }

fun locationPermissions(): Array<String> = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

fun bluetoothPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

fun notificationPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(Manifest.permission.POST_NOTIFICATIONS)
    } else {
        emptyArray()
    }

fun requiredRunPermissions(@Suppress("UNUSED_PARAMETER") context: Context): List<String> {
    val permissions = buildList {
        addAll(locationPermissions())
        addAll(bluetoothPermissions())
        addAll(notificationPermissions())
    }
    return permissions.distinct()
}

private fun isGranted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
