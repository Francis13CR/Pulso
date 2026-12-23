package cr.pulso.app.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ToneSynthTest {

    @Test
    fun oneBeatLastsExactlyOneStep() {
        for (spm in 150..190 step 5) {
            val beat = ToneSynth.metronomeBeat(spm)
            val spmPlayed = 60.0 * ToneSynth.SAMPLE_RATE / beat.size
            assertEquals(spm.toDouble(), spmPlayed, 0.01)
            assertTrue("suena al principio", beat.take(1_000).any { abs(it.toInt()) > 5_000 })
            assertTrue("el resto es silencio", beat.drop(1_200).all { it.toInt() == 0 })
        }
    }

    @Test
    fun tonesStartAndEndSilentSoTheyDoNotPop() {
        val tone = ToneSynth.tone(880.0, 130, 0.7)
        assertEquals(0, tone.first().toInt())
        assertEquals(0, tone.last().toInt())
        assertTrue(tone.maxOf { abs(it.toInt()) } in 20_000..23_000)
    }
}
