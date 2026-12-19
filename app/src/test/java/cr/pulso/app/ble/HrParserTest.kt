package cr.pulso.app.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HrParserTest {

    @Test
    fun parsesEightBitSample() {
        assertEquals(72, HrParser.parse(byteArrayOf(0x06, 72)))
    }

    @Test
    fun parsesSixteenBitLittleEndianSample() {
        assertEquals(190, HrParser.parse(byteArrayOf(0x07, 0xBE.toByte(), 0x00)))
    }

    @Test
    fun acceptsUpperBoundaryAndUnsignedBytes() {
        assertEquals(250, HrParser.parse(byteArrayOf(0x06, 250.toByte())))
        assertEquals(200, HrParser.parse(byteArrayOf(0x06, 0xC8.toByte())))
        assertEquals(250, HrParser.parse(byteArrayOf(0x07, 250.toByte(), 0x00)))
    }

    @Test
    fun rejectsSixteenBitValueAbove250() {
        assertNull(HrParser.parse(byteArrayOf(0x07, 0x2C, 0x01)))
        assertNull(HrParser.parse(byteArrayOf(0x07, 0xFB.toByte(), 0x00)))
    }

    @Test
    fun rejectsEmptyAndShortBuffers() {
        assertNull(HrParser.parse(byteArrayOf()))
        assertNull(HrParser.parse(byteArrayOf(0x06)))
        assertNull(HrParser.parse(byteArrayOf(0x07, 0xBE.toByte())))
        assertNull(HrParser.parse(byteArrayOf(0x01, 0x10)))
    }

    @Test
    fun rejectsZeroValues() {
        assertNull(HrParser.parse(byteArrayOf(0x06, 0x00)))
        assertNull(HrParser.parse(byteArrayOf(0x07, 0x00, 0x00)))
    }
}
