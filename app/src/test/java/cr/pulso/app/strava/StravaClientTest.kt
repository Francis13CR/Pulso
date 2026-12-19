package cr.pulso.app.strava

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StravaClientTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var tcxFile: File
    private val sleeps = mutableListOf<Long>()

    private val tcxContent = """<?xml version="1.0" encoding="UTF-8"?><TrainingCenterDatabase><Activities/></TrainingCenterDatabase>"""

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tcxFile = tempFolder.newFile("session.tcx").apply { writeText(tcxContent) }
        sleeps.clear()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun client(maxPolls: Int = 40): StravaClient = StravaClient(
        http = OkHttpClient(),
        apiBaseUrl = server.url("/api/v3").toString().trimEnd('/'),
        sleep = { sleeps.add(it) },
        pollIntervalMs = 3_000,
        maxPolls = maxPolls,
    )

    @Test
    fun uploadPostsMultipartThenPollsUntilReady() {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":7,"status":"processing"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":7,"status":"processing"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":7,"status":"ready","activity_id":999}"""))

        val outcome = client().uploadTcx(
            accessToken = "tok",
            tcxFile = tcxFile,
            name = "Carrera mañana",
            externalId = "pulso-session-1",
        )

        assertEquals(UploadOutcome.Success(999L), outcome)
        assertEquals(listOf(3_000L), sleeps)

        val uploadRequest = server.takeRequest()
        assertEquals("POST", uploadRequest.method)
        assertEquals("/api/v3/uploads", uploadRequest.path)
        assertEquals("Bearer tok", uploadRequest.getHeader("Authorization"))
        assertTrue(uploadRequest.getHeader("Content-Type")!!.startsWith("multipart/form-data; boundary="))
        val body = uploadRequest.body.readUtf8()
        assertTrue(body.contains("name=\"data_type\""))
        assertTrue(body.contains("tcx"))
        assertTrue(body.contains("name=\"activity_type\""))
        assertTrue(body.contains("Run"))
        assertTrue(body.contains("name=\"external_id\""))
        assertTrue(body.contains("pulso-session-1"))
        assertTrue(body.contains("name=\"name\""))
        assertTrue(body.contains("Carrera mañana"))
        assertTrue(body.contains("name=\"file\""))
        assertTrue(body.contains("session.tcx"))
        assertTrue(body.contains(tcxContent))

        val poll1 = server.takeRequest()
        assertEquals("GET", poll1.method)
        assertEquals("/api/v3/uploads/7", poll1.path)
        assertEquals("Bearer tok", poll1.getHeader("Authorization"))

        val poll2 = server.takeRequest()
        assertEquals("GET", poll2.method)
        assertEquals("/api/v3/uploads/7", poll2.path)
        assertEquals("Bearer tok", poll2.getHeader("Authorization"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun readyResponseOnPostReturnsSuccessWithoutPolling() {
        server.enqueue(
            MockResponse().setResponseCode(201)
                .setBody("""{"id":7,"status":"ready","activity_id":999}"""),
        )

        val outcome = client().uploadTcx("tok", tcxFile, "Carrera", "pulso-s1")

        assertEquals(UploadOutcome.Success(999L), outcome)
        assertTrue(sleeps.isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun pollErrorDuplicateMapsToInformativeError() {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":7,"status":"processing"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"id":7,"status":"error","error":"duplicate of activity 123"}"""),
        )

        val outcome = client().uploadTcx("tok", tcxFile, "Carrera", "pulso-s1")

        val error = outcome as UploadOutcome.Error
        assertTrue(error.duplicate)
        assertTrue(error.message.contains("duplicate", ignoreCase = true))
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun postResponseWithErrorFieldReturnsErrorWithoutPolling() {
        server.enqueue(
            MockResponse().setResponseCode(201)
                .setBody("""{"id":7,"status":"error","error":"duplicate of activity 123"}"""),
        )

        val outcome = client().uploadTcx("tok", tcxFile, "Carrera", "pulso-s1")

        val error = outcome as UploadOutcome.Error
        assertTrue(error.duplicate)
        assertTrue(error.message.contains("duplicate", ignoreCase = true))
        assertTrue(sleeps.isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun exhaustedPollsReturnTimeoutWithoutSleepAfterLastPoll() {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":7,"status":"processing"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":7,"status":"processing"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":7,"status":"processing"}"""))

        val outcome = client(maxPolls = 2).uploadTcx("tok", tcxFile, "Carrera", "pulso-s1")

        assertEquals(UploadOutcome.Timeout(7L), outcome)
        assertEquals(listOf(3_000L), sleeps)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun unauthorizedUploadReturnsError() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Authorization Error"}"""))

        val outcome = client().uploadTcx("tok", tcxFile, "Carrera", "pulso-s1")

        val error = outcome as UploadOutcome.Error
        assertTrue(error.message.contains("401"))
        assertFalse(error.duplicate)
        assertTrue(sleeps.isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun unauthorizedPollReturnsError() {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":7,"status":"processing"}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Authorization Error"}"""))

        val outcome = client().uploadTcx("tok", tcxFile, "Carrera", "pulso-s1")

        val error = outcome as UploadOutcome.Error
        assertTrue(error.message.contains("401"))
        assertFalse(error.duplicate)
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun malformedUploadResponseReturnsError() {
        server.enqueue(MockResponse().setResponseCode(201).setBody("not json"))

        val outcome = client().uploadTcx("tok", tcxFile, "Carrera", "pulso-s1")

        val error = outcome as UploadOutcome.Error
        assertTrue(error.message.contains("inválida"))
        assertTrue(sleeps.isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun malformedPollResponseReturnsError() {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":7,"status":"processing"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{broken"))

        val outcome = client().uploadTcx("tok", tcxFile, "Carrera", "pulso-s1")

        val error = outcome as UploadOutcome.Error
        assertTrue(error.message.contains("inválida"))
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun uploadResponseWithoutIdReturnsError() {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"status":"processing"}"""))

        val outcome = client().uploadTcx("tok", tcxFile, "Carrera", "pulso-s1")

        val error = outcome as UploadOutcome.Error
        assertTrue(error.message.contains("id"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun readyStatusWithoutActivityIdReturnsError() {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":7,"status":"processing"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":7,"status":"ready"}"""))

        val outcome = client().uploadTcx("tok", tcxFile, "Carrera", "pulso-s1")

        val error = outcome as UploadOutcome.Error
        assertTrue(error.message.contains("activity_id"))
    }

    @Test
    fun activityUrlPointsToStravaActivity() {
        assertEquals("https://www.strava.com/activities/999", client().activityUrl(999L))
    }
}
