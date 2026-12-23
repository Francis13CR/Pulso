package cr.pulso.app.strava

import android.app.job.JobInfo
import android.app.job.JobScheduler
import androidx.test.core.app.ApplicationProvider
import cr.pulso.app.PulsoApp
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionSummary
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutoUploadTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val connected = AppSettings(
        stravaClientId = "1", stravaClientSecret = "s", stravaAccessToken = "a", stravaRefreshToken = "r",
        stravaExpiresAtSec = 1L,
    )

    private fun summary(activeMs: Long = 600_000L, meters: Double = 2_000.0) = SessionSummary(
        sessionId = "s", mode = SessionMode.FREE, title = "t", startedAtMs = 0L, endedAtMs = 1L,
        activeTimeMs = activeMs, pausedMs = 0L, distanceMeters = meters, avgPaceSecPerKm = null, avgHr = null,
        maxHr = null, freeGoals = null, steps = emptyList(), splits = emptyList(), completedAllSteps = true,
        finishedByCompletion = false,
    )

    @Test
    fun onlyRealWorkoutsWithStravaConnectedAndTheSettingOn() {
        assertTrue(AutoUpload.shouldUpload(connected, summary()))
        assertFalse(AutoUpload.shouldUpload(connected.copy(autoUploadStrava = false), summary()))
        assertFalse(AutoUpload.shouldUpload(AppSettings(), summary()))
        assertFalse(AutoUpload.shouldUpload(connected, summary(activeMs = 60_000L)))
        assertFalse(AutoUpload.shouldUpload(connected, summary(meters = 50.0)))
    }

    @Test
    fun schedulesOneJobPerSessionThatWaitsForTheNetworkAndSurvivesAReboot() {
        val app = ApplicationProvider.getApplicationContext<PulsoApp>()
        AutoUpload.schedule(app, "s-1")
        AutoUpload.schedule(app, "s-1")
        val job = app.getSystemService(JobScheduler::class.java).allPendingJobs.single()
        assertEquals("s-1", job.extras.getString("session_id"))
        assertEquals(JobInfo.NETWORK_TYPE_ANY, job.networkType)
        assertTrue(job.isPersisted)
    }

    private fun upload(vararg responses: MockResponse): UploadOutcome {
        val server = MockWebServer()
        responses.forEach { server.enqueue(it) }
        server.start()
        return try {
            StravaClient(OkHttpClient(), server.url("/").toString(), sleep = {}, maxPolls = 1)
                .uploadTcx("t", folder.newFile().apply { writeText("x") }, "n", "e")
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun onlyTemporaryFailuresAreRetried() {
        fun retryable(code: Int) = (upload(MockResponse().setResponseCode(code)) as UploadOutcome.Error).retryable
        assertTrue(retryable(503))
        assertTrue(retryable(429))
        assertFalse(retryable(401))
        assertFalse(retryable(400))
        val duplicate = upload(MockResponse().setBody("""{"id":1,"error":"x is a duplicate of y"}"""))
        assertFalse((duplicate as UploadOutcome.Error).retryable)
        val offline = StravaClient(OkHttpClient(), "http://127.0.0.1:1", sleep = {})
            .uploadTcx("t", folder.newFile(), "n", "e")
        assertTrue((offline as UploadOutcome.Error).retryable)
    }
}
