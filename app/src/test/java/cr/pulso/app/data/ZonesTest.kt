package cr.pulso.app.data

import cr.pulso.app.core.model.AlertConfig
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.DEFAULT_ZONES
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.Zones
import cr.pulso.app.core.model.toAlertConfig
import cr.pulso.app.core.model.zoneFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZonesTest {

    @Test
    fun defaultZonesAreValid() {
        assertTrue(Zones.validate(DEFAULT_ZONES).isEmpty())
    }

    @Test
    fun validateRejectsGap() {
        val gap = DEFAULT_ZONES.toMutableList()
        gap[1] = gap[1].copy(low = 141)
        assertTrue(Zones.validate(gap).isNotEmpty())
    }

    @Test
    fun validateRejectsOverlap() {
        val overlap = DEFAULT_ZONES.toMutableList()
        overlap[1] = overlap[1].copy(low = 139)
        assertTrue(Zones.validate(overlap).isNotEmpty())
    }

    @Test
    fun validateRejectsLowNotBelowHigh() {
        val equal = DEFAULT_ZONES.toMutableList()
        equal[0] = equal[0].copy(low = 120, high = 120)
        assertTrue(Zones.validate(equal).isNotEmpty())

        val inverted = DEFAULT_ZONES.toMutableList()
        inverted[0] = inverted[0].copy(low = 150, high = 139)
        assertTrue(Zones.validate(inverted).isNotEmpty())
    }

    @Test
    fun validateRejectsWrongCountAndBadIndices() {
        assertTrue(Zones.validate(DEFAULT_ZONES.take(4)).isNotEmpty())
        assertTrue(Zones.validate(DEFAULT_ZONES + HrZone(6, 221, 230)).isNotEmpty())

        val badIndex = DEFAULT_ZONES.toMutableList()
        badIndex[1] = badIndex[1].copy(index = 3)
        assertTrue(Zones.validate(badIndex).isNotEmpty())

        assertTrue(Zones.validate(DEFAULT_ZONES.reversed()).isNotEmpty())
    }

    @Test
    fun zoneForClampsAndMatchesRanges() {
        assertEquals(1, Zones.zoneFor(DEFAULT_ZONES, 80))
        assertEquals(1, Zones.zoneFor(DEFAULT_ZONES, 139))
        assertEquals(2, Zones.zoneFor(DEFAULT_ZONES, 140))
        assertEquals(2, Zones.zoneFor(DEFAULT_ZONES, 148))
        assertEquals(5, Zones.zoneFor(DEFAULT_ZONES, 220))
        assertEquals(5, Zones.zoneFor(DEFAULT_ZONES, 221))
    }

    @Test
    fun listExtensionZoneForMatchesObject() {
        assertEquals(2, DEFAULT_ZONES.zoneFor(148))
        assertEquals(1, DEFAULT_ZONES.zoneFor(80))
        assertEquals(5, DEFAULT_ZONES.zoneFor(220))
    }

    @Test
    fun settingsMapToAlertConfig() {
        val settings = AppSettings(
            voiceEnabled = false,
            vibrationEnabled = true,
            repeatIntervalMs = 45_000L,
            kmSplitsEnabled = false,
        )
        assertEquals(
            AlertConfig(
                voiceEnabled = false,
                vibrationEnabled = true,
                repeatIntervalMs = 45_000L,
                kmSplitsEnabled = false,
                autoPauseEnabled = true,
                stepCountdownEnabled = true,
            ),
            settings.toAlertConfig(),
        )
    }
}
