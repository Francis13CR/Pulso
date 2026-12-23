package cr.pulso.app.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import cr.pulso.app.data.hasLocationPermission

data class GpsFix(
    val timeMs: Long,
    val latitude: Double,
    val longitude: Double,
    val elevationM: Double?,
    val accuracyM: Float,
    val speedMps: Float? = null,
    val speedAccuracyMps: Float? = null,
)

interface LocationSampler {
    fun start(onFix: (GpsFix) -> Unit)
    fun stop()
}

class FusedLocationSampler(context: Context) : LocationSampler {

    private val appContext = context.applicationContext
    private val client: FusedLocationProviderClient? = try {
        LocationServices.getFusedLocationProviderClient(appContext)
    } catch (_: Exception) {
        null
    }
    private val lock = Any()
    private var callback: LocationCallback? = null

    @SuppressLint("MissingPermission")
    override fun start(onFix: (GpsFix) -> Unit) {
        if (!hasLocationPermission(appContext)) return
        val fused = client ?: return

        val previous: LocationCallback?
        synchronized(lock) {
            previous = callback
            callback = null
        }
        previous?.let { removeUpdates(fused, it) }

        val newCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val active = synchronized(lock) { callback === this }
                if (!active) return
                val location = result.lastLocation ?: result.locations.lastOrNull() ?: return
                onFix(location.toGpsFix())
            }
        }

        synchronized(lock) { callback = newCallback }

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(1_000L)
            .build()
        try {
            fused.requestLocationUpdates(request, newCallback, Looper.getMainLooper())
        } catch (_: SecurityException) {
            synchronized(lock) {
                if (callback === newCallback) callback = null
            }
        } catch (_: Exception) {
            synchronized(lock) {
                if (callback === newCallback) callback = null
            }
        }
    }

    override fun stop() {
        val active = synchronized(lock) {
            val current = callback
            callback = null
            current
        } ?: return
        client?.let { removeUpdates(it, active) }
    }

    private fun removeUpdates(fused: FusedLocationProviderClient, cb: LocationCallback) {
        try {
            fused.removeLocationUpdates(cb)
        } catch (_: Exception) {
            // Best effort; permission may have been revoked.
        }
    }

    private fun Location.toGpsFix(): GpsFix = GpsFix(
        timeMs = if (time > 0L) time else System.currentTimeMillis(),
        latitude = latitude,
        longitude = longitude,
        elevationM = if (hasAltitude()) altitude else null,
        accuracyM = accuracy,
        speedMps = if (hasSpeed()) speed else null,
        speedAccuracyMps = if (hasSpeedAccuracy()) speedAccuracyMetersPerSecond else null,
    )
}
