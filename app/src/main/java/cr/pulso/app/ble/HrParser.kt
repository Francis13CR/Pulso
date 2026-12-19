package cr.pulso.app.ble

object HrParser {

    fun parse(data: ByteArray): Int? {
        if (data.isEmpty()) return null
        val flags = data[0].toInt() and 0xFF
        val bpm = if (flags and 0x01 != 0) {
            if (data.size < 3) return null
            (data[1].toInt() and 0xFF) or ((data[2].toInt() and 0xFF) shl 8)
        } else {
            if (data.size < 2) return null
            data[1].toInt() and 0xFF
        }
        return if (bpm in 1..250) bpm else null
    }
}
