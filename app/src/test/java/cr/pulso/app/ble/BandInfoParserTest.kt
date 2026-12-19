package cr.pulso.app.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BandInfoParserTest {

    @Test
    fun parsesValidBatteryPercentages() {
        assertEquals(0, BandInfoParser.batteryPercent(byteArrayOf(0)))
        assertEquals(57, BandInfoParser.batteryPercent(byteArrayOf(57)))
        assertEquals(100, BandInfoParser.batteryPercent(byteArrayOf(100)))
        // Byte is signed in Kotlin: 200 & 0xFF = 200, which is outside 0..100.
        assertNull(BandInfoParser.batteryPercent(byteArrayOf(0xC8.toByte())))
        assertNull(BandInfoParser.batteryPercent(byteArrayOf(0xFF.toByte())))
        assertNull(BandInfoParser.batteryPercent(byteArrayOf()))
        assertNull(BandInfoParser.batteryPercent(null))
    }

    @Test
    fun parsesUtf8TextTrimmingBlanks() {
        assertEquals("COOSPO", BandInfoParser.text("COOSPO \u0000".toByteArray()))
        assertEquals("H808S", BandInfoParser.text(" H808S ".toByteArray()))
        assertEquals("Firmware 1.2", BandInfoParser.text("Firmware 1.2".toByteArray()))
        assertNull(BandInfoParser.text("   ".toByteArray()))
        assertNull(BandInfoParser.text(byteArrayOf()))
        assertNull(BandInfoParser.text(null))
    }
}
