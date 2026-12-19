package cr.pulso.app.alerts

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import cr.pulso.app.session.VibrateKind

interface Vibration {
    fun vibrate(kind: VibrateKind)
}

class AndroidVibration(context: Context) : Vibration {

    private val vibrator: Vibrator? = run {
        val app = context.applicationContext
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun vibrate(kind: VibrateKind) {
        val device = vibrator ?: return
        try {
            if (!device.hasVibrator()) return
            device.vibrate(VibrationEffect.createWaveform(patternFor(kind), -1))
        } catch (_: SecurityException) {
            // Device policy may restrict vibration.
        }
    }

    private fun patternFor(kind: VibrateKind): LongArray = when (kind) {
        VibrateKind.HIGH -> longArrayOf(0, 250, 120, 250)
        VibrateKind.LOW -> longArrayOf(0, 500)
        VibrateKind.STEP -> longArrayOf(0, 120)
        VibrateKind.GOAL -> longArrayOf(0, 150, 100, 150)
        VibrateKind.COMPLETE -> longArrayOf(0, 300, 150, 300)
        VibrateKind.SENSOR -> longArrayOf(0, 80, 80, 80)
    }
}
