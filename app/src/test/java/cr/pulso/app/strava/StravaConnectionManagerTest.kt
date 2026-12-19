package cr.pulso.app.strava

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import cr.pulso.app.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
class StravaConnectionManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var auth: StravaAuth
    private val requests: MutableList<RecordedRequest> = Collections.synchronizedList(mutableListOf())

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        server = MockWebServer()
        server.start()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                return when (request.path) {
                    "/oauth/token" -> MockResponse().setBody(
                        """{"access_token":"tok-access","refresh_token":"tok-refresh","expires_at":2000000000}""",
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        auth = StravaAuth(OkHttpClient(), webBaseUrl = server.url("/").toString().trimEnd('/'))
        val dir = tempFolder.newFolder("settings")
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { File(dir, "test.preferences_pb") },
        )
        settingsRepository = SettingsRepository(dataStore)
        requests.clear()
    }

    @After
    fun tearDown() {
        server.shutdown()
        dataStoreScope.cancel()
    }

    private fun manager(
        timeoutMs: Long = 5_000L,
        launcher: (Context, String) -> String?,
    ) = StravaConnectionManager(
        context = context,
        settingsRepository = settingsRepository,
        stravaAuth = auth,
        callbackTimeoutMs = timeoutMs,
        launcher = launcher,
        mainDispatcher = Dispatchers.Unconfined,
    )

    private fun queryParams(url: String): Map<String, String> {
        val query = url.substringAfter('?', "")
        return query.split('&').filter { it.isNotEmpty() }.associate { pair ->
            val rawKey = pair.substringBefore('=')
            val rawValue = pair.substringAfter('=', "")
            URLDecoder.decode(rawKey, StandardCharsets.UTF_8.name()) to
                URLDecoder.decode(rawValue, StandardCharsets.UTF_8.name())
        }
    }

    private fun callbackInBackground(
        url: String,
        code: String = "auth-code",
        stateOverride: String? = null,
        error: String? = null,
    ): Thread {
        val params = queryParams(url)
        val redirect = params.getValue("redirect_uri")
        val state = stateOverride ?: params.getValue("state")
        val thread = Thread {
            runCatching {
                val connection = URL(
                    "$redirect?code=$code&state=$state" + (error?.let { "&error=$it" } ?: ""),
                ).openConnection() as HttpURLConnection
                connection.responseCode
                connection.inputStream.use { it.readBytes() }
                connection.disconnect()
            }
        }
        thread.start()
        return thread
    }

    @Test
    fun connectBuildsAuthorizeUrlSendsCallbackAndSavesTokens() = runBlocking {
        var capturedUrl: String? = null
        var callbackStatus = -1
        var callbackBody = ""
        var callbackThread: Thread? = null
        val m = manager { _, url ->
            capturedUrl = url
            val params = queryParams(url)
            val redirect = params.getValue("redirect_uri")
            val state = params.getValue("state")
            val thread = Thread {
                val connection = URL("$redirect?code=auth-code&state=$state")
                    .openConnection() as HttpURLConnection
                callbackStatus = connection.responseCode
                callbackBody = connection.inputStream.bufferedReader().readText()
                connection.disconnect()
            }
            callbackThread = thread
            thread.start()
            null
        }

        val result = m.connect(" 12345 ", " s3cr3t ")
        callbackThread?.join(2_000L)

        assertTrue(result.isSuccess)
        val url = capturedUrl!!
        assertTrue(url.startsWith(server.url("/").toString().trimEnd('/')))
        assertTrue(url.contains("/oauth/authorize?"))
        val params = queryParams(url)
        assertEquals("12345", params["client_id"])
        assertEquals("code", params["response_type"])
        assertEquals("auto", params["approval_prompt"])
        assertEquals("activity:write", params["scope"])
        assertTrue(params.getValue("state").isNotBlank())
        assertTrue(
            params.getValue("redirect_uri").matches(Regex("http://localhost:\\d+/callback")),
        )
        assertEquals(200, callbackStatus)
        assertTrue(callbackBody.contains("Listo"))

        val saved = settingsRepository.current()
        assertEquals("12345", saved.stravaClientId)
        assertEquals("s3cr3t", saved.stravaClientSecret)
        assertEquals("tok-access", saved.stravaAccessToken)
        assertEquals("tok-refresh", saved.stravaRefreshToken)
        assertEquals(2_000_000_000L, saved.stravaExpiresAtSec)

        val tokenRequest = requests.single()
        assertEquals("/oauth/token", tokenRequest.path)
        val body = tokenRequest.body.readUtf8()
        assertTrue(body.contains("code=auth-code"))
        assertTrue(body.contains("client_id=12345"))
        assertTrue(body.contains("grant_type=authorization_code"))
    }

    @Test
    fun callbackErrorReturnsFailureWithoutExchangingCode() = runBlocking {
        var callbackThread: Thread? = null
        val m = manager { _, url ->
            callbackThread = callbackInBackground(url, error = "access_denied")
            null
        }
        val result = m.connect("123", "secret")
        callbackThread?.join(2_000L)
        assertTrue(result.isFailure)
        val message = result.exceptionOrNull()!!.message!!
        assertTrue(message.contains("rechazó la autorización"))
        assertTrue(requests.isEmpty())
        assertEquals(null, settingsRepository.current().stravaAccessToken)
    }

    @Test
    fun stateMismatchReturnsFailureWithoutExchangingCode() = runBlocking {
        var callbackThread: Thread? = null
        val m = manager { _, url ->
            callbackThread = callbackInBackground(url, stateOverride = "otro-estado")
            null
        }
        val result = m.connect("123", "secret")
        callbackThread?.join(2_000L)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("estado distinto"))
        assertTrue(requests.isEmpty())
        assertEquals(null, settingsRepository.current().stravaAccessToken)
    }

    @Test
    fun timeoutReturnsFailure() = runBlocking {
        val m = manager(timeoutMs = 200L) { _, _ -> null }
        val started = System.currentTimeMillis()
        val result = m.connect("123", "secret")
        val elapsed = System.currentTimeMillis() - started
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("Se agotó el tiempo"))
        assertTrue(elapsed < 5_000L)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun launchFailureReturnsItsMessage() = runBlocking {
        val m = manager { _, _ -> "No hay un navegador disponible para autorizar Strava." }
        val result = m.connect("123", "secret")
        assertTrue(result.isFailure)
        assertEquals(
            "No hay un navegador disponible para autorizar Strava.",
            result.exceptionOrNull()!!.message,
        )
        assertTrue(requests.isEmpty())
    }

    @Test
    fun blankCredentialsFailValidationWithoutLaunching() = runBlocking {
        var launched = false
        val m = manager { _, _ ->
            launched = true
            null
        }
        val result = m.connect("  ", "secret")
        assertTrue(result.isFailure)
        assertEquals(
            "Ingresa Client ID y Client Secret de Strava.",
            result.exceptionOrNull()!!.message,
        )
        assertFalse(launched)
    }

    @Test
    fun disconnectClearsTokensButKeepsCredentials() = runBlocking {
        settingsRepository.update {
            it.copy(
                stravaClientId = "123",
                stravaClientSecret = "secret",
                stravaAccessToken = "a",
                stravaRefreshToken = "r",
                stravaExpiresAtSec = 123L,
            )
        }
        val m = manager { _, _ -> null }
        val result = m.disconnect()
        assertTrue(result.isSuccess)
        val saved = settingsRepository.current()
        assertEquals("123", saved.stravaClientId)
        assertEquals("secret", saved.stravaClientSecret)
        assertEquals(null, saved.stravaAccessToken)
        assertEquals(null, saved.stravaRefreshToken)
        assertEquals(null, saved.stravaExpiresAtSec)
    }
}
