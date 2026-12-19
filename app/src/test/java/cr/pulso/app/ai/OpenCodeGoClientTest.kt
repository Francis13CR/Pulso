package cr.pulso.app.ai

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenCodeGoClientTest {

    private lateinit var server: MockWebServer
    private lateinit var http: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        http = OkHttpClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun client(userAgent: String = "Pulso-Android/test"): OpenCodeGoClient =
        OpenCodeGoClient(
            http = http,
            baseUrl = server.url("/").toString().trimEnd('/'),
            userAgent = userAgent,
        )

    @Test
    fun listModelsParsesChatModelsFiltersOthersAndDedupesWithoutKey() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"data":[
                  {"id":"deepseek-v4.1-flash","name":"DeepSeek V4.1 Flash","type":"chat"},
                  {"id":"embed-1","name":"Embeddings","type":"embedding"},
                  {"id":"claude-haiku-5-5","type":"chat"},
                  {"id":"deepseek-v4.1-flash","name":"Duplicate","type":"chat"},
                  {"id":"","name":"Empty","type":"chat"}
                ]}
                """.trimIndent(),
            ),
        )

        val result = client().listModels()

        assertTrue(result.isSuccess)
        assertEquals(
            listOf(
                AiModel("deepseek-v4.1-flash", "DeepSeek V4.1 Flash"),
                AiModel("claude-haiku-5-5", "claude-haiku-5-5"),
            ),
            result.getOrThrow(),
        )
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/v1/models", request.path)
        assertEquals("Pulso-Android/test", request.getHeader("User-Agent"))
        assertEquals("application/json", request.getHeader("Accept"))
        assertNull(request.getHeader("Authorization"))
    }

    @Test
    fun listModelsSendsOptionalKeyAndMapsErrors() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))

        val ok = client().listModels(apiKey = "  key-123  ")

        assertTrue(ok.isSuccess)
        assertTrue(ok.getOrThrow().isEmpty())
        val request = server.takeRequest()
        assertEquals("/v1/models", request.path)
        assertEquals("Bearer key-123", request.getHeader("Authorization"))

        server.enqueue(
            MockResponse().setResponseCode(500)
                .setBody("""{"error":{"message":"Upstream caído"}}"""),
        )
        val failed = client().listModels()
        assertTrue(failed.isFailure)
        val message = failed.exceptionOrNull()!!.message!!
        assertTrue(message.contains("500"))
        assertTrue(message.contains("Upstream caído"))

        server.enqueue(MockResponse().setResponseCode(200).setBody("not json"))
        val malformed = client().listModels()
        assertTrue(malformed.isFailure)
        assertTrue(malformed.exceptionOrNull()!!.message!!.contains("inválida"))

        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"no"}"""))
        val unauthorized = client().listModels()
        assertTrue(unauthorized.isFailure)
        assertEquals(
            OpenCodeGoClient.INVALID_KEY_MESSAGE,
            unauthorized.exceptionOrNull()!!.message,
        )
    }

    @Test
    fun analyzePostsExpectedRequestHeadersAndBodyAndReturnsContent() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"choices":[{"message":{"role":"assistant","content":"  Análisis listo.  "}}]}""",
            ),
        )

        val result = client().analyze(
            apiKey = " secret-key ",
            model = "deepseek-v4.1-flash",
            systemPrompt = "Eres coach",
            userPrompt = "Datos de la sesión",
            sessionKey = "pulso-session-1",
        )

        assertTrue(result.isSuccess)
        assertEquals("Análisis listo.", result.getOrThrow())

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/openai/v1/chat/completions", request.path)
        assertEquals("Bearer secret-key", request.getHeader("Authorization"))
        assertEquals("Pulso-Android/test", request.getHeader("User-Agent"))
        assertEquals("pulso-session-1", request.getHeader("x-opencode-session"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        assertEquals("application/json", request.getHeader("Accept"))

        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("deepseek-v4.1-flash", body["model"]!!.jsonPrimitive.content)
        assertEquals(0.35, body["temperature"]!!.jsonPrimitive.double, 1e-9)
        assertFalse(body["stream"]!!.jsonPrimitive.boolean)
        val messages = body["messages"]!!.jsonArray
        assertEquals(2, messages.size)
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("Eres coach", messages[0].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("user", messages[1].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals(
            "Datos de la sesión",
            messages[1].jsonObject["content"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun analyzeSupportsContentArrayPartsAndOptionalSessionHeader() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"choices":[{"message":{"content":[
                  {"type":"text","text":"Hola "},
                  {"type":"text","text":"mundo"}
                ]}}]}
                """.trimIndent(),
            ),
        )

        val result = client().analyze(
            apiKey = "key",
            model = "deepseek-v4.1-flash",
            systemPrompt = "Sistema",
            userPrompt = "Usuario",
        )

        assertTrue(result.isSuccess)
        assertEquals("Hola mundo", result.getOrThrow())
        val request = server.takeRequest()
        assertNull(request.getHeader("x-opencode-session"))
        assertEquals("/openai/v1/chat/completions", request.path)
    }

    @Test
    fun analyzeMapsAuthRateLimitAndServerErrors() = runBlocking {
        for (status in listOf(401, 403)) {
            server.enqueue(
                MockResponse().setResponseCode(status).setBody("""{"error":{"message":"nope"}}"""),
            )
            val result = client().analyze("key", "model", "sys", "user")
            assertTrue(result.isFailure)
            assertEquals(
                OpenCodeGoClient.INVALID_KEY_MESSAGE,
                result.exceptionOrNull()!!.message,
            )
        }

        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"message":"slow down"}"""))
        val limited = client().analyze("key", "model", "sys", "user")
        assertTrue(limited.isFailure)
        assertEquals(
            OpenCodeGoClient.RATE_LIMIT_MESSAGE,
            limited.exceptionOrNull()!!.message,
        )

        server.enqueue(
            MockResponse().setResponseCode(500)
                .setBody("""{"error":{"message":"Modelo no disponible"}}"""),
        )
        val serverError = client().analyze("key", "model", "sys", "user")
        assertTrue(serverError.isFailure)
        val message = serverError.exceptionOrNull()!!.message!!
        assertTrue(message.contains("500"))
        assertTrue(message.contains("Modelo no disponible"))
        assertFalse(message.contains("key"))

        server.enqueue(MockResponse().setResponseCode(502).setBody("bad gateway"))
        val plain = client().analyze("key", "model", "sys", "user")
        assertTrue(plain.isFailure)
        assertTrue(plain.exceptionOrNull()!!.message!!.contains("502"))
    }

    @Test
    fun analyzeNetworkFailureMapsToSpanishMessage() = runBlocking {
        server.shutdown()

        val result = client().analyze("key", "model", "sys", "user")

        assertTrue(result.isFailure)
        assertEquals(
            OpenCodeGoClient.NETWORK_ERROR_MESSAGE,
            result.exceptionOrNull()!!.message,
        )
    }

    @Test
    fun analyzeBlankInputsFailWithoutNetwork() = runBlocking {
        val client = client()
        val cases = listOf(
            client.analyze(" ", "model", "sys", "user"),
            client.analyze("key", " ", "sys", "user"),
            client.analyze("key", "model", " ", "user"),
            client.analyze("key", "model", "sys", " "),
        )

        cases.forEach { result ->
            assertTrue(result.isFailure)
            assertFalse(result.exceptionOrNull()!!.message.isNullOrBlank())
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun analyzeMalformedAndBlankResponsesFailClearly() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("not json"))
        val malformed = client().analyze("key", "model", "sys", "user")
        assertTrue(malformed.isFailure)
        assertTrue(malformed.exceptionOrNull()!!.message!!.contains("inválida"))

        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"choices":[{"message":{"content":"   "}}]}"""),
        )
        val blank = client().analyze("key", "model", "sys", "user")
        assertTrue(blank.isFailure)
        assertTrue(blank.exceptionOrNull()!!.message!!.contains("vacía"))

        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"choices":[{"message":{"content":[{"type":"text","text":" "}]}}]}"""),
        )
        val blankParts = client().analyze("key", "model", "sys", "user")
        assertTrue(blankParts.isFailure)
        assertTrue(blankParts.exceptionOrNull()!!.message!!.contains("vacía"))
    }
}
