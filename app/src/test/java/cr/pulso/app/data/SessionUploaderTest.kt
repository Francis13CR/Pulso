package cr.pulso.app.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cr.pulso.app.core.model.CalorieEstimator
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.UploadStatus
import cr.pulso.app.data.db.PulsoDatabase
import cr.pulso.app.data.db.TrackPointEntity
import cr.pulso.app.export.TcxExport
import cr.pulso.app.strava.StravaAuth
import cr.pulso.app.strava.StravaClient
import cr.pulso.app.strava.UploadOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class SessionUploaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var db: PulsoDatabase
    private lateinit var repository: SessionRepository
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var server: MockWebServer
    private lateinit var http: OkHttpClient
    private lateinit var auth: StravaAuth
    private lateinit var client: StravaClient
    private lateinit var filesDir: File
    private val requests: MutableList<RecordedRequest> = Collections.synchronizedList(mutableListOf())

    private val nowMs = 1_800_000_000_000L
    private val startMs = Instant.parse("2026-12-19T12:00:00Z").toEpochMilli()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PulsoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = SessionRepository(db)
        val dir = tempFolder.newFolder("settings")
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { File(dir, "test.preferences_pb") },
        )
        settingsRepository = SettingsRepository(dataStore)
        filesDir = tempFolder.newFolder("files")
        server = MockWebServer()
        server.start()
        http = OkHttpClient()
        auth = StravaAuth(
            http = http,
            webBaseUrl = server.url("/").toString().trimEnd('/'),
        )
        client = StravaClient(
            http = http,
            apiBaseUrl = server.url("/api/v3").toString().trimEnd('/'),
            sleep = {},
            pollIntervalMs = 3_000,
            maxPolls = 1,
        )
        requests.clear()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return defaultResponse(request)
            }
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
        dataStoreScope.cancel()
        db.close()
    }

    private fun defaultResponse(request: RecordedRequest): MockResponse =
        MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")

    private fun uploader(maxPolls: Int = 1): SessionUploader {
        val uploadClient = StravaClient(
            http = http,
            apiBaseUrl = server.url("/api/v3").toString().trimEnd('/'),
            sleep = {},
            pollIntervalMs = 3_000,
            maxPolls = maxPolls,
        )
        return SessionUploader(
            settingsRepository = settingsRepository,
            sessionRepository = repository,
            stravaAuth = auth,
            stravaClient = uploadClient,
            filesDir = filesDir,
            clock = { nowMs },
        )
    }

    private fun summary(sessionId: String, title: String = "Tirada") = SessionSummary(
        sessionId = sessionId,
        mode = SessionMode.FREE,
        title = title,
        startedAtMs = startMs,
        endedAtMs = startMs + 600_000,
        activeTimeMs = 600_000,
        pausedMs = 0,
        distanceMeters = 1234.5,
        avgPaceSecPerKm = 300,
        avgHr = 150,
        maxHr = 175,
        freeGoals = null,
        steps = emptyList(),
        splits = emptyList(),
        completedAllSteps = false,
        finishedByCompletion = false,
    )

    private suspend fun createFinishedSession(
        sessionId: String,
        title: String = "Tirada",
        tcxPath: String = "",
    ): SessionSummary {
        val summary = summary(sessionId, title)
        repository.createSession(SessionPlan(sessionId = sessionId, mode = SessionMode.FREE, title = title))
        repository.finishSession(sessionId, summary, emptyList(), tcxPath, summary.endedAtMs)
        return summary
    }

    private suspend fun createFinishedSessionWithTrackPoint(sessionId: String): SessionSummary {
        val summary = createFinishedSession(sessionId)
        repository.appendTrackPoints(
            listOf(
                TrackPointEntity(
                    sessionId = sessionId,
                    idx = 0,
                    timeMs = startMs + 1_000,
                    latitude = -34.6037,
                    longitude = -58.3816,
                    elevationM = null,
                    accuracyM = 4.0f,
                    distanceMeters = 10.0,
                    activeTimeMs = 1_000,
                    heartRate = 140,
                    stepIndex = null,
                ),
            ),
        )
        return summary
    }

    private suspend fun saveCredentials(
        clientId: String = "12345",
        secret: String = "s3cr3t",
        accessToken: String? = "access-1",
        refreshToken: String? = "refresh-1",
        expiresAtSec: Long? = 2_000_000_000L,
    ) {
        settingsRepository.update {
            it.copy(
                stravaClientId = clientId,
                stravaClientSecret = secret,
                stravaAccessToken = accessToken,
                stravaRefreshToken = refreshToken,
                stravaExpiresAtSec = expiresAtSec,
            )
        }
    }

    @Test
    fun uploadSuccessRegeneratesTcxMarksUploadedAndSendsExpectedFields() = runBlocking {
        val sessionId = "session-success"
        createFinishedSessionWithTrackPoint(sessionId)
        saveCredentials()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return when {
                    request.path == "/api/v3/uploads" -> MockResponse().setBody(
                        """{"id":10,"status":"ready","activity_id":555}""",
                    )
                    else -> defaultResponse(request)
                }
            }
        }

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Success(555), outcome)
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.UPLOADED.name, detail.session.uploadStatus)
        assertEquals(555L, detail.session.stravaActivityId)
        assertNull(detail.session.uploadError)

        // TCX was regenerated from summary + track points when tcxPath was empty.
        val exported = TcxExport.exportFile(filesDir, sessionId)
        assertTrue(exported.isFile)
        val xml = exported.readText()
        assertTrue(xml.contains("<TrainingCenterDatabase"))
        assertTrue(xml.contains("<Trackpoint>"))
        assertTrue(xml.contains("<HeartRateBpm><Value>140</Value></HeartRateBpm>"))

        assertEquals(1, requests.size)
        val request = requests.single()
        assertEquals("POST", request.method)
        assertEquals("/api/v3/uploads", request.path)
        assertEquals("Bearer access-1", request.getHeader("Authorization"))
        val body = request.body.readUtf8()
        assertTrue(body.contains("name=\"external_id\""))
        assertTrue(body.contains("pulso-$sessionId"))
        assertTrue(body.contains("name=\"data_type\""))
        assertTrue(body.contains("tcx"))
        val expectedName = SessionUploader.uploadDisplayName("Tirada", startMs) { nowMs }
        assertTrue("Body missing name $expectedName", body.contains(expectedName))
        assertTrue(body.contains("<TrainingCenterDatabase"))
    }

    @Test
    fun existingStaleTcxFileIsRegeneratedWithCaloriesAndHeartRateBeforeUpload() = runBlocking {
        val sessionId = "session-stale-tcx"
        val exportsDir = File(filesDir, "exports").apply { mkdirs() }
        val staleFile = File(exportsDir, "$sessionId.tcx").apply {
            writeText("""<TrainingCenterDatabase><old-format/></TrainingCenterDatabase>""")
        }
        val summary = createFinishedSession(sessionId, tcxPath = staleFile.absolutePath)
        repository.appendTrackPoints(
            listOf(
                TrackPointEntity(
                    sessionId = sessionId,
                    idx = 0,
                    timeMs = startMs + 1_000,
                    latitude = -34.6037,
                    longitude = -58.3816,
                    elevationM = null,
                    accuracyM = 4.0f,
                    distanceMeters = 10.0,
                    activeTimeMs = 1_000,
                    heartRate = 141,
                    stepIndex = null,
                ),
            ),
        )
        saveCredentials()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return when {
                    request.path == "/api/v3/uploads" -> MockResponse().setBody(
                        """{"id":11,"status":"ready","activity_id":556}""",
                    )
                    else -> defaultResponse(request)
                }
            }
        }

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Success(556), outcome)
        assertEquals(summary.sessionId, sessionId)
        val uploadedXml = staleFile.readText()
        assertFalse("Stale TCX content should have been replaced", uploadedXml.contains("old-format"))
        assertTrue(uploadedXml.contains("<Calories>0</Calories>"))
        assertTrue(uploadedXml.contains("<HeartRateBpm><Value>141</Value></HeartRateBpm>"))
        val body = requests.single().body.readUtf8()
        assertTrue(body.contains("<Calories>0</Calories>"))
        assertTrue(body.contains("<HeartRateBpm><Value>141</Value></HeartRateBpm>"))
    }

    @Test
    fun treadmillSessionsKeepTheirSpeedAndAreUploadedAsTrainer() = runBlocking {
        val sessionId = "session-treadmill"
        val summary = summary(sessionId).copy(treadmill = true)
        repository.createSession(
            SessionPlan(sessionId, SessionMode.FREE, "Cinta", treadmillSpeedKmh = 9.5),
        )
        repository.appendTrackPoints(
            listOf(
                TrackPointEntity(sessionId, 0, startMs, null, null, null, 0f, 1_000.0, 1_000, 140, null, 170),
            ),
        )
        repository.finishSession(
            sessionId, summary, emptyList(), "", summary.endedAtMs, trackDistanceFactor = 1.1,
        )
        assertEquals(9.5, repository.getSessionDetail(sessionId)!!.plan.treadmillSpeedKmh!!, 0.0)
        assertEquals(1_100.0, repository.getTrackPoints(sessionId).single().distanceMeters, 0.001)
        saveCredentials()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return MockResponse().setBody("""{"id":13,"status":"ready","activity_id":558}""")
            }
        }

        assertEquals(UploadOutcome.Success(558), uploader().upload(sessionId))

        val body = requests.single().body.readUtf8()
        assertTrue(Regex("name=\"trainer\"[^1]*Content-Length: 1\\s+1\\s").containsMatchIn(body))
        assertFalse(body.contains("<Position>"))
        assertTrue(body.contains("<RunCadence>85</RunCadence>"))
    }

    @Test
    fun uploadSendsCaloriesEstimatedFromTheRunnerProfile() = runBlocking {
        val sessionId = "session-calories"
        val summary = createFinishedSessionWithTrackPoint(sessionId)
        saveCredentials()
        settingsRepository.update { it.copy(weightKg = 70.0, ageYears = 30, gender = "male") }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return MockResponse().setBody("""{"id":12,"status":"ready","activity_id":557}""")
            }
        }

        assertEquals(UploadOutcome.Success(557), uploader().upload(sessionId))

        val expected = CalorieEstimator.estimate(summary, settingsRepository.current())!!
        assertTrue(expected > 0)
        val body = requests.single().body.readUtf8()
        assertTrue(body.contains("<Calories>$expected</Calories>"))
        assertTrue(body.contains("<AverageHeartRateBpm><Value>150</Value></AverageHeartRateBpm>"))
        assertTrue(body.contains("<HeartRateBpm><Value>140</Value></HeartRateBpm>"))
    }

    @Test
    fun expiresSoonTriggersRefreshAndPersistsNewTokens() = runBlocking {
        val sessionId = "session-refresh"
        createFinishedSession(sessionId)
        saveCredentials(
            accessToken = "old-access",
            refreshToken = "old-refresh",
            expiresAtSec = (nowMs / 1000L) + 60L,
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return when {
                    request.path == "/oauth/token" -> MockResponse().setBody(
                        """{"access_token":"new-access","refresh_token":"new-refresh","expires_at":2000000000}""",
                    )
                    request.path == "/api/v3/uploads" -> MockResponse().setBody(
                        """{"id":11,"activity_id":777}""",
                    )
                    else -> defaultResponse(request)
                }
            }
        }

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Success(777), outcome)
        val settings = settingsRepository.current()
        assertEquals("12345", settings.stravaClientId)
        assertEquals("s3cr3t", settings.stravaClientSecret)
        assertEquals("new-access", settings.stravaAccessToken)
        assertEquals("new-refresh", settings.stravaRefreshToken)
        assertEquals(2_000_000_000L, settings.stravaExpiresAtSec)

        assertEquals(2, requests.size)
        val tokenRequest = requests[0]
        assertEquals("/oauth/token", tokenRequest.path)
        val tokenBody = tokenRequest.body.readUtf8()
        assertTrue(tokenBody.contains("grant_type=refresh_token"))
        assertTrue(tokenBody.contains("refresh_token=old-refresh"))
        val uploadRequest = requests[1]
        assertEquals("Bearer new-access", uploadRequest.getHeader("Authorization"))
    }

    @Test
    fun refreshFailureMarksFailedWithClearMessage() = runBlocking {
        val sessionId = "session-refresh-fail"
        createFinishedSession(sessionId)
        saveCredentials(
            accessToken = "old-access",
            refreshToken = "old-refresh",
            expiresAtSec = 1_000L,
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}""")
            }
        }

        val outcome = uploader().upload(sessionId)

        assertTrue(outcome is UploadOutcome.Error)
        val message = (outcome as UploadOutcome.Error).message
        assertEquals(
            "No se pudo renovar la sesión de Strava. Vuelve a conectar en Ajustes.",
            message,
        )
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.FAILED.name, detail.session.uploadStatus)
        assertEquals(message, detail.session.uploadError)
        assertEquals(1, requests.size)
    }

    @Test
    fun missingCredentialsMarksFailedWithoutNetwork() = runBlocking {
        val sessionId = "session-no-creds"
        createFinishedSession(sessionId)

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Error("Configura Strava en Ajustes.", duplicate = false), outcome)
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.FAILED.name, detail.session.uploadStatus)
        assertEquals("Configura Strava en Ajustes.", detail.session.uploadError)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun credentialsWithoutTokensMarksFailedWithoutNetwork() = runBlocking {
        val sessionId = "session-no-tokens"
        createFinishedSession(sessionId)
        saveCredentials(accessToken = null, refreshToken = null, expiresAtSec = null)

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Error("Conecta Strava en Ajustes."), outcome)
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.FAILED.name, detail.session.uploadStatus)
        assertEquals("Conecta Strava en Ajustes.", detail.session.uploadError)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun alreadyUploadedReturnsExistingActivityWithoutNetwork() = runBlocking {
        val sessionId = "session-uploaded"
        createFinishedSession(sessionId)
        saveCredentials()
        repository.updateUploadState(sessionId, UploadStatus.UPLOADED, 999L, null)

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Success(999L), outcome)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun uploadInProgressReturnsErrorWithoutNetworkOrStateChange() = runBlocking {
        val sessionId = "session-uploading"
        createFinishedSession(sessionId)
        saveCredentials()
        repository.updateUploadState(sessionId, UploadStatus.UPLOADING, null, null)
        // Recent UPLOADING timestamp relative to the uploader clock (not stale).
        db.openHelper.writableDatabase.execSQL(
            "UPDATE sessions SET lastUpdatedAtMs = ? WHERE id = ?",
            arrayOf<Any>(nowMs, sessionId),
        )

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Error("Ya hay una subida en curso."), outcome)
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.UPLOADING.name, detail.session.uploadStatus)
        assertEquals(nowMs, detail.session.lastUpdatedAtMs)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun duplicateErrorBecomesInformationalMessageAndMarksFailed() = runBlocking {
        val sessionId = "session-duplicate"
        createFinishedSession(sessionId)
        saveCredentials()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return MockResponse().setBody(
                    """{"id":12,"error":"duplicate of activity 123","status":"error"}""",
                )
            }
        }

        val outcome = uploader().upload(sessionId)

        assertEquals(
            UploadOutcome.Error("Strava dijo que esta actividad ya estaba subida.", duplicate = true),
            outcome,
        )
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.FAILED.name, detail.session.uploadStatus)
        assertNull(detail.session.stravaActivityId)
        assertEquals("Strava dijo que esta actividad ya estaba subida.", detail.session.uploadError)
    }

    @Test
    fun otherStravaErrorUsesServerMessage() = runBlocking {
        val sessionId = "session-error"
        createFinishedSession(sessionId)
        saveCredentials()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return MockResponse().setBody(
                    """{"id":13,"error":"Token invalid","status":"error"}""",
                )
            }
        }

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Error("Token invalid"), outcome)
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.FAILED.name, detail.session.uploadStatus)
        assertEquals("Token invalid", detail.session.uploadError)
    }

    @Test
    fun timeoutMarksFailedWithRetryMessage() = runBlocking {
        val sessionId = "session-timeout"
        createFinishedSession(sessionId)
        saveCredentials()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return MockResponse().setBody("""{"id":42,"status":"processing"}""")
            }
        }

        val outcome = uploader(maxPolls = 1).upload(sessionId)

        assertEquals(UploadOutcome.Timeout(42L), outcome)
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.FAILED.name, detail.session.uploadStatus)
        assertEquals(SessionUploader.TIMEOUT_MESSAGE, detail.session.uploadError)
        assertEquals(2, requests.size)
    }

    @Test
    fun networkFailureMarksFailedWithServerConnectionMessageAndPreservesData() = runBlocking {
        val sessionId = "session-network"
        createFinishedSession(sessionId)
        saveCredentials()
        server.shutdown()

        val outcome = uploader().upload(sessionId)

        assertTrue(outcome is UploadOutcome.Error)
        val message = (outcome as UploadOutcome.Error).message
        assertTrue(message.contains("No se pudo conectar con Strava"))
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.FAILED.name, detail.session.uploadStatus)
        assertEquals(message, detail.session.uploadError)
        assertNotNull(detail.summary)
        assertFalse(detail.summary!!.title.isBlank())
        // Local data/TCX untouched; retry is possible.
        assertTrue(TcxExport.exportFile(filesDir, sessionId).isFile)
    }

    @Test
    fun missingSessionReturnsErrorWithoutNetwork() = runBlocking {
        saveCredentials()

        val outcome = uploader().upload("does-not-exist")

        assertEquals(UploadOutcome.Error("No se encontró el entrenamiento."), outcome)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun missingSummaryAndMissingTcxMarksFailed() = runBlocking {
        val sessionId = "session-broken-tcx"
        repository.createSession(SessionPlan(sessionId = sessionId, mode = SessionMode.FREE, title = "Rota"))
        // Mark as finished-ish row with no summary and a missing TCX path.
        db.openHelper.writableDatabase.execSQL(
            "UPDATE sessions SET status = 'FINISHED', tcxPath = '' WHERE id = ?",
            arrayOf(sessionId),
        )
        saveCredentials()

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Error("No se pudo generar el archivo TCX."), outcome)
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.FAILED.name, detail.session.uploadStatus)
        assertEquals("No se pudo generar el archivo TCX.", detail.session.uploadError)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun uploadAcceptsZeroExpiryWithValidAccessTokenAndRefresh() = runBlocking {
        val sessionId = "session-fresh"
        createFinishedSession(sessionId)
        // Already valid access token (well before expiry) => no refresh call.
        saveCredentials(expiresAtSec = (nowMs / 1000L) + 3_600L)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return when {
                    request.path == "/api/v3/uploads" -> MockResponse().setBody(
                        """{"id":14,"activity_id":888}""",
                    )
                    request.path?.startsWith("/api/v3/uploads/") == true -> MockResponse().setBody(
                        """{"id":14,"activity_id":888}""",
                    )
                    else -> defaultResponse(request)
                }
            }
        }

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Success(888L), outcome)
        // First request is the upload; polling poll #1 occurs because initial upload
        // response had no activity_id, then poll returns the activity_id.
        assertEquals("/api/v3/uploads", requests.first().path)
        assertTrue(requests.none { it.path == "/oauth/token" })
    }

    @Test
    fun overlappingUploadDuringRefreshOnlyRefreshesOnceAndSecondIsRejected() = runBlocking {
        val sessionId = "overlap-refresh"
        createFinishedSession(sessionId)
        saveCredentials(
            accessToken = "old-access",
            refreshToken = "old-refresh",
            expiresAtSec = (nowMs / 1000L) + 60L,
        )
        val refreshArrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return when (request.path) {
                    "/oauth/token" -> {
                        refreshArrived.countDown()
                        release.await(5, TimeUnit.SECONDS)
                        MockResponse().setBody(
                            """{"access_token":"new-access","refresh_token":"new-refresh","expires_at":2000000000}""",
                        )
                    }
                    "/api/v3/uploads" -> MockResponse().setBody(
                        """{"id":21,"activity_id":902}""",
                    )
                    else -> defaultResponse(request)
                }
            }
        }

        // Separate uploader instances simulate leaving and re-entering the screen.
        val first = async(Dispatchers.IO) { uploader().upload(sessionId) }
        val second = async(Dispatchers.IO) { uploader().upload(sessionId) }
        try {
            assertTrue("Refresh did not reach server", refreshArrived.await(5, TimeUnit.SECONDS))
            // Give the overlapping call time to pass its guard and start a second refresh
            // on the old (non-atomic) implementation.
            delay(400)
            assertEquals(
                UploadStatus.UPLOADING.name,
                repository.getSessionDetail(sessionId)!!.session.uploadStatus,
            )
        } finally {
            release.countDown()
        }
        val outcomes = listOf(first.await(), second.await())
        assertEquals(1, requests.count { it.path == "/oauth/token" })
        assertEquals(1, requests.count { it.path == "/api/v3/uploads" })
        assertEquals(1, outcomes.count { it == UploadOutcome.Success(902L) })
        assertEquals(1, outcomes.count { it == UploadOutcome.Error("Ya hay una subida en curso.") })
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.UPLOADED.name, detail.session.uploadStatus)
        assertEquals(902L, detail.session.stravaActivityId)
        assertNull(detail.session.uploadError)
    }

    @Test
    fun overlappingUploadsOnlyOneRunsNetworkAndSecondIsRejected() = runBlocking {
        val sessionId = "overlap-upload"
        createFinishedSession(sessionId)
        saveCredentials()
        val uploadArrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                if (request.path == "/api/v3/uploads") {
                    uploadArrived.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    return MockResponse().setBody("""{"id":20,"activity_id":901}""")
                }
                return defaultResponse(request)
            }
        }

        val first = async(Dispatchers.IO) { uploader().upload(sessionId) }
        try {
            assertTrue("Upload did not reach server", uploadArrived.await(5, TimeUnit.SECONDS))
            val second = uploader().upload(sessionId)
            assertEquals(UploadOutcome.Error("Ya hay una subida en curso."), second)
            assertEquals(1, requests.size)
            assertEquals(
                UploadStatus.UPLOADING.name,
                repository.getSessionDetail(sessionId)!!.session.uploadStatus,
            )
        } finally {
            release.countDown()
        }
        assertEquals(UploadOutcome.Success(901L), first.await())
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.UPLOADED.name, detail.session.uploadStatus)
        assertEquals(901L, detail.session.stravaActivityId)
        assertNull(detail.session.uploadError)
        assertEquals(1, requests.size)
    }

    @Test
    fun staleUploadingIsRetryableAndTransitionsToUploadedWithNewActivityId() = runBlocking {
        val sessionId = "stale-upload-retry"
        createFinishedSession(sessionId)
        saveCredentials()
        repository.updateUploadState(sessionId, UploadStatus.UPLOADING, 111L, "old error")
        db.openHelper.writableDatabase.execSQL(
            "UPDATE sessions SET lastUpdatedAtMs = ? WHERE id = ?",
            arrayOf<Any>(nowMs - 180_000L - 1L, sessionId),
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return when {
                    request.path == "/api/v3/uploads" -> MockResponse().setBody(
                        """{"id":22,"activity_id":903}""",
                    )
                    else -> defaultResponse(request)
                }
            }
        }

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Success(903L), outcome)
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.UPLOADED.name, detail.session.uploadStatus)
        assertEquals(903L, detail.session.stravaActivityId)
        assertNull(detail.session.uploadError)
        assertEquals(1, requests.size)
    }

    @Test
    fun staleUploadingRetryFailureEndsFailedNotUploading() = runBlocking {
        val sessionId = "stale-upload-fail"
        createFinishedSession(sessionId)
        saveCredentials()
        repository.updateUploadState(sessionId, UploadStatus.UPLOADING, null, null)
        db.openHelper.writableDatabase.execSQL(
            "UPDATE sessions SET lastUpdatedAtMs = ? WHERE id = ?",
            arrayOf<Any>(nowMs - 180_000L, sessionId),
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return MockResponse().setBody(
                    """{"id":23,"error":"Token invalid","status":"error"}""",
                )
            }
        }

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Error("Token invalid"), outcome)
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.FAILED.name, detail.session.uploadStatus)
        assertEquals("Token invalid", detail.session.uploadError)
        assertNull(detail.session.stravaActivityId)
    }

    @Test
    fun staleUploadingHelperHonorsThresholdBoundary() {
        val t = 1_000_000L
        val stale = SessionUploader.STALE_UPLOADING_MS
        assertFalse(SessionUploader.isUploadInProgressStale(UploadStatus.UPLOADING, t, t + stale - 1L))
        assertTrue(SessionUploader.isUploadInProgressStale(UploadStatus.UPLOADING, t, t + stale))
        assertTrue(SessionUploader.isUploadInProgressStale(UploadStatus.UPLOADING, t, t + stale + 5_000L))
        assertFalse(SessionUploader.isUploadInProgressStale(UploadStatus.UPLOADING, t, t))
        assertFalse(SessionUploader.isUploadInProgressStale(UploadStatus.UPLOADING, t, t - 1_000L))
        for (other in listOf(UploadStatus.NOT_UPLOADED, UploadStatus.FAILED, UploadStatus.UPLOADED)) {
            assertFalse(SessionUploader.isUploadInProgressStale(other, 0L, t))
        }
    }

    @Test
    fun claimUploadIsAtomicAndOnlyClaimsFreshOrStaleRowsAtBoundary() = runBlocking {
        val sessionId = "claim-boundary"
        createFinishedSession(sessionId)
        val stale = SessionUploader.STALE_UPLOADING_MS

        repository.updateUploadState(
            sessionId,
            UploadStatus.UPLOADING,
            null,
            null,
            nowMs = nowMs - stale + 1L,
        )
        assertFalse(repository.claimUpload(sessionId, nowMs = nowMs, staleUploadingMs = stale))

        repository.updateUploadState(
            sessionId,
            UploadStatus.UPLOADING,
            null,
            null,
            nowMs = nowMs - stale,
        )
        assertTrue(repository.claimUpload(sessionId, nowMs = nowMs, staleUploadingMs = stale))
        // Immediately after claiming, the row is fresh UPLOADING and cannot be re-claimed.
        assertFalse(repository.claimUpload(sessionId, nowMs = nowMs, staleUploadingMs = stale))
        val claimed = repository.getSessionDetail(sessionId)!!.session
        assertEquals(UploadStatus.UPLOADING.name, claimed.uploadStatus)
        assertNull(claimed.stravaActivityId)
        assertNull(claimed.uploadError)
        assertEquals(nowMs, claimed.lastUpdatedAtMs)

        assertTrue(repository.claimUpload(sessionId, nowMs = nowMs + stale, staleUploadingMs = stale))

        // UPLOADED rows are never claimable, regardless of age.
        repository.updateUploadState(sessionId, UploadStatus.UPLOADED, 555L, null, nowMs = nowMs)
        assertFalse(
            repository.claimUpload(
                sessionId,
                nowMs = nowMs + stale * 10,
                staleUploadingMs = stale,
            ),
        )
    }

    @Test
    fun reuploadUploadedSessionWithAllowReuploadUploadsNewActivity() = runBlocking {
        val sessionId = "session-reupload-success"
        createFinishedSessionWithTrackPoint(sessionId)
        saveCredentials()
        repository.updateUploadState(sessionId, UploadStatus.UPLOADED, 999L, null)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return when (request.path) {
                    "/api/v3/uploads" -> MockResponse().setBody(
                        """{"id":30,"status":"ready","activity_id":1234}""",
                    )
                    else -> defaultResponse(request)
                }
            }
        }

        val outcome = uploader().upload(sessionId, allowReupload = true)

        assertEquals(UploadOutcome.Success(1234L), outcome)
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.UPLOADED.name, detail.session.uploadStatus)
        assertEquals(1234L, detail.session.stravaActivityId)
        assertNull(detail.session.uploadError)
        assertEquals(1, requests.size)
        val request = requests.single()
        assertEquals("POST", request.method)
        assertEquals("/api/v3/uploads", request.path)
        val body = request.body.readUtf8()
        assertTrue(body.contains("pulso-$sessionId"))
        assertTrue(body.contains("<TrainingCenterDatabase"))
    }

    @Test
    fun claimUploadWithAllowReuploadClaimsUploadedRowOnlyWhenEnabled() = runBlocking {
        val sessionId = "claim-reupload"
        createFinishedSession(sessionId)
        val stale = SessionUploader.STALE_UPLOADING_MS
        repository.updateUploadState(
            sessionId,
            UploadStatus.UPLOADED,
            999L,
            "old error",
            nowMs = nowMs,
        )

        assertFalse(repository.claimUpload(sessionId, nowMs = nowMs + stale, staleUploadingMs = stale))
        val untouched = repository.getSessionDetail(sessionId)!!.session
        assertEquals(UploadStatus.UPLOADED.name, untouched.uploadStatus)
        assertEquals(999L, untouched.stravaActivityId)
        assertEquals("old error", untouched.uploadError)
        assertEquals(nowMs, untouched.lastUpdatedAtMs)

        assertTrue(
            repository.claimUpload(
                sessionId,
                nowMs = nowMs + stale,
                staleUploadingMs = stale,
                allowReupload = true,
            ),
        )
        val claimed = repository.getSessionDetail(sessionId)!!.session
        assertEquals(UploadStatus.UPLOADING.name, claimed.uploadStatus)
        assertNull(claimed.stravaActivityId)
        assertNull(claimed.uploadError)
        assertEquals(nowMs + stale, claimed.lastUpdatedAtMs)
        // The freshly claimed UPLOADING row cannot be claimed again immediately.
        assertFalse(
            repository.claimUpload(
                sessionId,
                nowMs = nowMs + stale + 1L,
                staleUploadingMs = stale,
                allowReupload = true,
            ),
        )
    }

    @Test
    fun reuploadDuplicateResponseMarksFailedWithInformativeMessage() = runBlocking {
        val sessionId = "session-reupload-duplicate"
        createFinishedSession(sessionId)
        saveCredentials()
        repository.updateUploadState(sessionId, UploadStatus.UPLOADED, 999L, null)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return MockResponse().setBody(
                    """{"id":12,"error":"duplicate of activity 123","status":"error"}""",
                )
            }
        }

        val outcome = uploader().upload(sessionId, allowReupload = true)

        assertEquals(
            UploadOutcome.Error("Strava dijo que esta actividad ya estaba subida.", duplicate = true),
            outcome,
        )
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.FAILED.name, detail.session.uploadStatus)
        assertNull(detail.session.stravaActivityId)
        assertEquals("Strava dijo que esta actividad ya estaba subida.", detail.session.uploadError)
        assertEquals(1, requests.size)
    }

    @Test
    fun alreadyUploadedWithoutActivityIdReturnsErrorWithoutNetwork() = runBlocking {
        val sessionId = "session-uploaded-no-id"
        createFinishedSession(sessionId)
        saveCredentials()
        repository.updateUploadState(sessionId, UploadStatus.UPLOADED, null, null)

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Error("La actividad ya fue subida."), outcome)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun staleUploadingWithMissingCredentialsEndsFailedNotUploading() = runBlocking {
        val sessionId = "stale-upload-creds"
        createFinishedSession(sessionId)
        repository.updateUploadState(sessionId, UploadStatus.UPLOADING, null, null)
        db.openHelper.writableDatabase.execSQL(
            "UPDATE sessions SET lastUpdatedAtMs = ? WHERE id = ?",
            arrayOf<Any>(nowMs - SessionUploader.STALE_UPLOADING_MS - 1L, sessionId),
        )

        val outcome = uploader().upload(sessionId)

        assertEquals(UploadOutcome.Error("Configura Strava en Ajustes."), outcome)
        val detail = repository.getSessionDetail(sessionId)!!
        assertEquals(UploadStatus.FAILED.name, detail.session.uploadStatus)
        assertEquals("Configura Strava en Ajustes.", detail.session.uploadError)
        assertTrue(requests.isEmpty())
    }
}
