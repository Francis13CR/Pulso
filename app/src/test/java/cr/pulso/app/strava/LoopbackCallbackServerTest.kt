package cr.pulso.app.strava

import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class LoopbackCallbackServerTest {

    private val http = OkHttpClient.Builder()
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    private fun get(url: String): Pair<Int, String> {
        val response = http.newCall(Request.Builder().url(url).build()).execute()
        return response.use { it.code to (it.body?.string() ?: "") }
    }

    @Test
    fun startReturnsPortAndCallbackIsParsedAndConfirmed() {
        val server = LoopbackCallbackServer()
        try {
            val port = server.start()
            assertTrue(port > 0)

            val (status, body) = get("http://127.0.0.1:$port/callback?code=abc123&state=s1")

            assertEquals(200, status)
            assertTrue(body.contains("volver a Pulso"))
            assertEquals(
                CallbackResult(code = "abc123", state = "s1", error = null),
                server.awaitCallback(2000),
            )
        } finally {
            server.close()
        }
    }

    @Test
    fun callbackQueryIsUrlDecodedAndErrorIsReported() {
        val server = LoopbackCallbackServer()
        try {
            val port = server.start()

            val (status, _) = get(
                "http://127.0.0.1:$port/callback?error=access_denied&state=a%20b%2Bc",
            )

            assertEquals(200, status)
            assertEquals(
                CallbackResult(code = null, state = "a b+c", error = "access_denied"),
                server.awaitCallback(2000),
            )
        } finally {
            server.close()
        }
    }

    @Test
    fun wrongPathReturns400AndServerStillAcceptsValidCallback() {
        val server = LoopbackCallbackServer()
        try {
            val port = server.start()

            val (badStatus, _) = get("http://127.0.0.1:$port/other?code=abc123&state=s1")
            assertEquals(400, badStatus)

            val (goodStatus, body) = get("http://127.0.0.1:$port/callback?code=good&state=s2")
            assertEquals(200, goodStatus)
            assertTrue(body.contains("volver a Pulso"))

            assertEquals(
                CallbackResult(code = "good", state = "s2", error = null),
                server.awaitCallback(2000),
            )
        } finally {
            server.close()
        }
    }

    @Test
    fun awaitCallbackReturnsNullOnTimeout() {
        val server = LoopbackCallbackServer()
        try {
            server.start()

            val start = System.nanoTime()
            val result = server.awaitCallback(100)
            val elapsedMs = (System.nanoTime() - start) / 1_000_000

            assertNull(result)
            assertTrue("expected to wait most of the timeout, was ${elapsedMs}ms", elapsedMs >= 80)
        } finally {
            server.close()
        }
    }

    @Test
    fun closeUnblocksAwaitAndAllowsCleanup() {
        val server = LoopbackCallbackServer()
        val port = server.start()
        assertTrue(port > 0)
        server.close()

        assertNull(server.awaitCallback(50))
    }
}
