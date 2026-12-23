package cr.pulso.app.data

import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.CalorieEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalorieEstimatorTest {

    private val thirtyMinutes = 30 * 60_000L

    @Test
    fun usesHeartRateWhenTheProfileIsComplete() {
        val male = AppSettings(weightKg = 70.0, ageYears = 30, gender = "male")
        // (-55.0969 + 0.6309*150 + 0.1988*70 + 0.2017*30) / 4.184 * 30 min
        assertEquals(427, CalorieEstimator.estimate(5_000.0, thirtyMinutes, 150, male))
        val female = AppSettings(weightKg = 60.0, ageYears = 30, gender = "female")
        // (-20.4022 + 0.4472*150 - 0.1263*60 + 0.074*30) / 4.184 * 30 min
        assertEquals(296, CalorieEstimator.estimate(5_000.0, thirtyMinutes, 150, female))
    }

    @Test
    fun fallsBackToDistanceWithoutHeartRateOrFullProfile() {
        val complete = AppSettings(weightKg = 70.0, ageYears = 30, gender = "male")
        assertEquals(363, CalorieEstimator.estimate(5_000.0, thirtyMinutes, null, complete))
        val onlyWeight = AppSettings(weightKg = 70.0)
        assertEquals(363, CalorieEstimator.estimate(5_000.0, thirtyMinutes, 150, onlyWeight))
        val unspecified = complete.copy(gender = "unspecified")
        assertEquals(363, CalorieEstimator.estimate(5_000.0, thirtyMinutes, 150, unspecified))
    }

    @Test
    fun returnsNullWithoutWeightOrData() {
        assertNull(CalorieEstimator.estimate(5_000.0, thirtyMinutes, 150, AppSettings()))
        assertNull(CalorieEstimator.estimate(0.0, 0L, null, AppSettings(weightKg = 70.0)))
    }
}
