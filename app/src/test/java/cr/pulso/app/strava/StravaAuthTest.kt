package cr.pulso.app.strava

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.URLDecoder

class StravaAuthTest {

    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String
    private lateinit var auth: StravaAuth

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
        auth = StravaAuth(
            http = OkHttpClient(),
            webBaseUrl = baseUrl,
            apiBaseUrl = "$baseUrl/api/v3",
        )
    }

    private class FailingResponseBody : ResponseBody() {
        override fun contentType() = "application/json".toMediaType()
        override fun contentLength(): Long = 100L
        override fun source(): BufferedSource = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long =
                throw IOException("connection reset")
            override fun timeout(): Timeout = Timeout.NONE
            override fun close() = Unit
        }.buffer()
    }

    private fun bodyReadFailingClient(): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val response = chain.proceed(chain.request())
            val originalBody = response.body
            response.newBuilder()
                .body(FailingResponseBody())
                .build()
                .also { originalBody?.close() }
        }
        .build()

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun parseForm(body: String): Map<String, String> =
        body.split('&')
            .filter { it.isNotEmpty() }
            .associate { part ->
                val index = part.indexOf('=')
                val key = if (index >= 0) part.substring(0, index) else part
                val value = if (index >= 0) part.substring(index + 1) else ""
                URLDecoder.decode(key, "UTF-8") to URLDecoder.decode(value, "UTF-8")
            }

    @Test
    fun buildAuthorizeUrlContainsRequiredEncodedParameters() {
        val url = auth.buildAuthorizeUrl(clientId = "12345", port = 8765, state = "estado-1")

        assertTrue(
            "redirect_uri must be percent-encoded: $url",
            url.contains("redirect_uri=http%3A%2F%2Flocalhost%3A8765%2Fcallback"),
        )
        assertTrue("scope must encode the colon: $url", url.contains("scope=activity%3Awrite"))

        val parsed = url.toHttpUrl()
        assertEquals("/oauth/authorize", parsed.encodedPath)
        assertEquals("12345", parsed.queryParameter("client_id"))
        assertEquals("http://localhost:8765/callback", parsed.queryParameter("redirect_uri"))
        assertEquals("code", parsed.queryParameter("response_type"))
        assertEquals("auto", parsed.queryParameter("approval_prompt"))
        assertEquals("activity:write", parsed.queryParameter("scope"))
        assertEquals("estado-1", parsed.queryParameter("state"))
    }

    @Test
    fun buildAuthorizeUrlEncodesStateAndUsesTrimmedBaseUrl() {
        val authWithSlash = StravaAuth(
            http = OkHttpClient(),
            webBaseUrl = server.url("/").toString(),
        )

        val url = authWithSlash.buildAuthorizeUrl("cid", 1234, "a b&c")

        val parsed = url.toHttpUrl()
        assertEquals("/oauth/authorize", parsed.encodedPath)
        assertEquals("a b&c", parsed.queryParameter("state"))
        assertTrue(url.contains("state=a%20b%26c") || url.contains("state=a+b%26c"))
    }

    @Test
    fun exchangeCodePostsFormAndParsesTokens() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"access_token":"at-1","refresh_token":"rt-1","expires_at":1700000000}"""),
        )

        val tokens = auth.exchangeCode("cid", "secret", "code-1")

        assertEquals(StravaTokens("at-1", "rt-1", 1700000000L), tokens)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/oauth/token", request.path)
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/x-www-form-urlencoded"))
        assertEquals(
            mapOf(
                "client_id" to "cid",
                "client_secret" to "secret",
                "code" to "code-1",
                "grant_type" to "authorization_code",
            ),
            parseForm(request.body.readUtf8()),
        )
    }

    @Test
    fun refreshPostsRefreshTokenGrantAndParsesNewTokens() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"access_token":"at-2","refresh_token":"rt-2","expires_at":1700003600}"""),
        )

        val tokens = auth.refresh("cid", "secret", "rt-1")

        assertEquals(StravaTokens("at-2", "rt-2", 1700003600L), tokens)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/oauth/token", request.path)
        assertEquals(
            mapOf(
                "client_id" to "cid",
                "client_secret" to "secret",
                "refresh_token" to "rt-1",
                "grant_type" to "refresh_token",
            ),
            parseForm(request.body.readUtf8()),
        )
    }

    @Test
    fun non2xxResponseThrowsStravaExceptionWithDetails() {
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .setBody("""{"message":"Bad Request","errors":[{"resource":"Token","field":"code"}]}"""),
        )

        val error = assertThrows(StravaException::class.java) {
            auth.exchangeCode("cid", "secret", "bad-code")
        }

        assertTrue(error.message!!.contains("400"))
        assertTrue(error.message!!.contains("Bad Request"))
    }

    @Test
    fun malformedJsonThrowsStravaException() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("not json"))

        val error = assertThrows(StravaException::class.java) {
            auth.exchangeCode("cid", "secret", "code-1")
        }

        assertTrue(error.message!!.contains("inválida"))
    }

    @Test
    fun missingTokenFieldsThrowsStravaException() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"only"}"""))

        val error = assertThrows(StravaException::class.java) {
            auth.refresh("cid", "secret", "rt-1")
        }

        assertTrue(error.message!!.contains("refresh_token"))
    }

    @Test
    fun bodyReadFailureOnTokenSuccessResponseThrowsStravaException() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"access_token":"at-1","refresh_token":"rt-1","expires_at":1700000000}"""),
        )
        val failingAuth = StravaAuth(http = bodyReadFailingClient(), webBaseUrl = baseUrl)

        val error = assertThrows(StravaException::class.java) {
            failingAuth.exchangeCode("cid", "secret", "code-1")
        }

        assertTrue(error.message!!.contains("respuesta"))
        assertTrue(error.message!!.contains("connection reset"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun bodyReadFailureOnTokenErrorResponseThrowsStravaException() {
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .setBody("""{"message":"Bad Request"}"""),
        )
        val failingAuth = StravaAuth(http = bodyReadFailingClient(), webBaseUrl = baseUrl)

        val error = assertThrows(StravaException::class.java) {
            failingAuth.refresh("cid", "secret", "rt-1")
        }

        assertTrue(error.message!!.contains("respuesta"))
        assertTrue(error.message!!.contains("connection reset"))
        assertEquals(1, server.requestCount)
    }
}
