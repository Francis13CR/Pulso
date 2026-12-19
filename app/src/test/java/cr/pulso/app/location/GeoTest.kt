package cr.pulso.app.location

import org.junit.Assert.assertEquals
import org.junit.Test

class GeoTest {

    @Test
    fun samePointIsZeroMeters() {
        assertEquals(0.0, Geo.haversineMeters(10.0, 0.0, 10.0, 0.0), 1e-9)
    }

    @Test
    fun latitudeTenthOfMillidegreeIsAboutElevenMeters() {
        assertEquals(11.12, Geo.haversineMeters(10.0, 0.0, 10.0001, 0.0), 0.1)
    }

    @Test
    fun longitudeAtTenDegreesLatitudeIsShorter() {
        assertEquals(10.95, Geo.haversineMeters(10.0, 0.0, 10.0, 0.0001), 0.1)
    }
}
