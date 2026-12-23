package cr.pulso.app.cadence

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import cr.pulso.app.data.hasActivityRecognitionPermission

interface StepSampler {
    /** Reports the wall-clock time of every step on the main thread. False when unavailable. */
    fun start(onStep: (timeMs: Long) -> Unit): Boolean
    fun stop()
}

class SensorStepSampler(context: Context) : StepSampler {

    private val appContext = context.applicationContext
    private var listener: SensorEventListener? = null

    override fun start(onStep: (timeMs: Long) -> Unit): Boolean {
        stop()
        if (!hasActivityRecognitionPermission(appContext)) return false
        val manager = sensorManager(appContext) ?: return false
        val sensor = stepDetector(manager) ?: return false
        val newListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (listener === this) onStep(wallTimeMs(event.timestamp))
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        listener = newListener
        val registered = try {
            manager.registerListener(
                newListener,
                sensor,
                SensorManager.SENSOR_DELAY_NORMAL,
                0,
                Handler(Looper.getMainLooper()),
            )
        } catch (_: SecurityException) {
            false
        }
        if (!registered) listener = null
        return registered
    }

    override fun stop() {
        val active = listener ?: return
        listener = null
        sensorManager(appContext)?.unregisterListener(active)
    }

    /** Sensor timestamps are nanoseconds since boot, and events may arrive late in small batches. */
    private fun wallTimeMs(eventNanos: Long): Long {
        val ageMs = (SystemClock.elapsedRealtimeNanos() - eventNanos) / 1_000_000L
        val now = System.currentTimeMillis()
        return if (ageMs in 0L..MAX_EVENT_AGE_MS) now - ageMs else now
    }

    private companion object {
        const val MAX_EVENT_AGE_MS = 30_000L
    }
}

fun hasStepDetector(context: Context): Boolean =
    sensorManager(context)?.let { stepDetector(it) } != null

private fun sensorManager(context: Context): SensorManager? =
    context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

/** Prefers the wake-up variant, which keeps delivering with the screen locked. */
private fun stepDetector(manager: SensorManager): Sensor? =
    manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR, true)
        ?: manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
