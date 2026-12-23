package cr.pulso.app.cadence

import kotlinx.serialization.Serializable

/** Turns individual step events into steps per minute over a short sliding window. */
class CadenceTracker(
    private val windowMs: Long = 10_000L,
    private val staleMs: Long = 5_000L,
    private val maxStepGapMs: Long = 3_000L,
    private val minSpanMs: Long = 3_000L,
    private val minSteps: Int = 6,
) {
    private val stepTimes = ArrayDeque<Long>()

    fun addStep(timeMs: Long) {
        val last = stepTimes.lastOrNull()
        if (last != null) {
            if (timeMs <= last) return
            // The runner stopped: steps from before the stop must not dilute the new cadence.
            if (timeMs - last > maxStepGapMs) stepTimes.clear()
        }
        stepTimes.addLast(timeMs)
        while (stepTimes.first() < timeMs - windowMs) stepTimes.removeFirst()
    }

    /** Steps per minute (both feet), or null while there is no recent, plausible reading. */
    fun cadenceAt(nowMs: Long): Int? {
        val last = stepTimes.lastOrNull() ?: return null
        if (nowMs - last > staleMs || stepTimes.size < minSteps) return null
        val spanMs = last - stepTimes.first()
        if (spanMs < minSpanMs) return null
        val spm = Math.round((stepTimes.size - 1) * 60_000.0 / spanMs).toInt()
        return spm.takeIf { it in PLAUSIBLE_SPM }
    }

    fun reset() = stepTimes.clear()

    private companion object {
        val PLAUSIBLE_SPM = 40..250
    }
}

/** Time-weighted cadence accumulator; time without a reading (standing still) is not counted. */
@Serializable
data class CadenceTotals(val timeMs: Long = 0L, val spmMs: Long = 0L) {
    fun plus(spm: Int, deltaMs: Long): CadenceTotals =
        CadenceTotals(timeMs + deltaMs, spmMs + spm * deltaMs)

    val averageSpm: Int?
        get() = if (timeMs > 0L) Math.round(spmMs.toDouble() / timeMs).toInt() else null
}
