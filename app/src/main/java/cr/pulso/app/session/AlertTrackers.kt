package cr.pulso.app.session

internal class RangeAlertTracker(
    private val lowBound: Int,
    private val highBound: Int,
    private val hysteresis: Int,
    private val confirmMs: Long,
    private val repeatMs: Long,
) {
    enum class Side { LOW, HIGH }

    data class Alert(val side: Side, val repeat: Boolean, val value: Int)

    private var latched: Side? = null
    private var confirmSide: Side? = null
    private var confirmStartMs: Long? = null

    fun resetLatchAndConfirm() {
        latched = null
        confirmSide = null
        confirmStartMs = null
    }

    fun evaluate(value: Int?, nowMs: Long, previousAlertMs: Long?): Alert? {
        if (value == null) {
            confirmSide = null
            confirmStartMs = null
            return null
        }

        val currentLatched = latched
        if (currentLatched != null) {
            val cleared = when (currentLatched) {
                Side.LOW -> value >= lowBound + hysteresis
                Side.HIGH -> value <= highBound - hysteresis
            }
            if (!cleared) {
                val outSide = sideOf(value)
                if (outSide == currentLatched && repeatMs > 0 && previousAlertMs != null) {
                    val sinceLast = nowMs - previousAlertMs
                    if (sinceLast >= repeatMs && sinceLast >= MIN_GAP_MS) {
                        return Alert(currentLatched, repeat = true, value = value)
                    }
                }
                return null
            }
            latched = null
        }

        val side = sideOf(value)
        if (side == null) {
            confirmSide = null
            confirmStartMs = null
            return null
        }
        if (confirmSide != side || confirmStartMs == null) {
            confirmSide = side
            confirmStartMs = nowMs
        }
        val start = confirmStartMs!!
        if (nowMs - start >= confirmMs) {
            if (previousAlertMs == null || nowMs - previousAlertMs >= MIN_GAP_MS) {
                latched = side
                confirmSide = null
                confirmStartMs = null
                return Alert(side, repeat = false, value = value)
            }
        }
        return null
    }

    private fun sideOf(value: Int): Side? = when {
        value < lowBound -> Side.LOW
        value > highBound -> Side.HIGH
        else -> null
    }

    companion object {
        const val MIN_GAP_MS = 20_000L
    }
}
