package cr.pulso.app.strava

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One-shot HTTP server bound to 127.0.0.1 for the Strava OAuth loopback redirect.
 *
 * Accepts GET /callback?... on a daemon thread, responds with a short Spanish
 * confirmation page, and continues waiting (answering 400 to other paths) until a
 * valid callback arrives or [close] is called.
 */
class LoopbackCallbackServer {

    private val closed = AtomicBoolean(false)
    private val done = CountDownLatch(1)
    private val lock = Any()

    @Volatile
    private var result: CallbackResult? = null

    @Volatile
    private var serverSocket: ServerSocket? = null

    /**
     * Binds the loopback socket and starts the accept thread. Returns the bound port.
     *
     * @throws IllegalStateException if the socket cannot be bound or the server was
     * already closed.
     */
    fun start(): Int {
        synchronized(lock) {
            serverSocket?.let { existing ->
                if (!existing.isClosed) return existing.localPort
            }
            if (closed.get()) {
                throw IllegalStateException("El servidor local de callback ya fue cerrado")
            }
            val socket = try {
                ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
            } catch (e: IOException) {
                throw IllegalStateException("No se pudo iniciar el servidor local: ${e.message}", e)
            }
            serverSocket = socket
            val worker = Thread({ acceptLoop(socket) }, "pulso-strava-callback")
            worker.isDaemon = true
            worker.start()
            return socket.localPort
        }
    }

    /**
     * Waits up to [timeoutMs] for the callback. Returns null on timeout or if the
     * server is closed before a callback arrives. Can be called after the callback
     * was already received and returns the stored result immediately.
     */
    fun awaitCallback(timeoutMs: Long): CallbackResult? {
        return try {
            done.await(timeoutMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            result
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }

    /** Stops accepting connections, closes the socket, and unblocks [awaitCallback]. */
    fun close() {
        closed.set(true)
        val socket = synchronized(lock) {
            val current = serverSocket
            serverSocket = null
            current
        }
        try {
            socket?.close()
        } catch (_: IOException) {
            // Already closed.
        }
        done.countDown()
    }

    private fun acceptLoop(socket: ServerSocket) {
        try {
            while (!closed.get() && !socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                try {
                    handleConnection(client)
                } catch (_: IOException) {
                    // Broken client connection: keep waiting for the real callback.
                } finally {
                    try {
                        client.close()
                    } catch (_: IOException) {
                        // Ignore close failures.
                    }
                }
                if (result != null) break
            }
        } finally {
            try {
                socket.close()
            } catch (_: IOException) {
                // Ignore close failures.
            }
            done.countDown()
        }
    }

    private fun handleConnection(client: Socket) {
        client.soTimeout = 2_000
        val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII))
        val requestLine = reader.readLine() ?: return
        // Drain request headers so closing the socket does not reset the connection.
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
        }
        val parts = requestLine.split(' ')
        if (parts.size < 2 || parts[0] != "GET") {
            writeResponse(client, 400, "Bad Request", BAD_REQUEST_PAGE)
            return
        }
        val target = parts[1]
        val path = target.substringBefore('?')
        if (path != "/callback") {
            writeResponse(client, 400, "Bad Request", BAD_REQUEST_PAGE)
            return
        }
        val query = target.substringAfter('?', "")
        val params = try {
            parseQuery(query)
        } catch (_: IllegalArgumentException) {
            writeResponse(client, 400, "Bad Request", BAD_REQUEST_PAGE)
            return
        }
        result = CallbackResult(
            code = params["code"],
            state = params["state"],
            error = params["error"],
        )
        writeResponse(client, 200, "OK", CONFIRMATION_PAGE)
        done.countDown()
    }

    private fun parseQuery(query: String): Map<String, String> {
        val params = mutableMapOf<String, String>()
        if (query.isEmpty()) return params
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val index = pair.indexOf('=')
            val rawKey = if (index >= 0) pair.substring(0, index) else pair
            val rawValue = if (index >= 0) pair.substring(index + 1) else ""
            val key = URLDecoder.decode(rawKey, StandardCharsets.UTF_8.name())
            val value = URLDecoder.decode(rawValue, StandardCharsets.UTF_8.name())
            params[key] = value
        }
        return params
    }

    private fun writeResponse(client: Socket, statusCode: Int, statusText: String, html: String) {
        val body = html.toByteArray(StandardCharsets.UTF_8)
        val header = "HTTP/1.1 $statusCode $statusText\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        val output = client.getOutputStream()
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private companion object {
        const val CONFIRMATION_PAGE =
            "<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\">" +
                "<title>Pulso</title></head><body>" +
                "<h1>Listo, ya puedes volver a Pulso.</h1></body></html>"

        const val BAD_REQUEST_PAGE =
            "<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\">" +
                "<title>Pulso</title></head><body>" +
                "<h1>Solicitud inválida.</h1></body></html>"
    }
}
