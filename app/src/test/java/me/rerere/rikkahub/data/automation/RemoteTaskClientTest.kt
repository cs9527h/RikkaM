package me.rerere.rikkahub.data.automation

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

class RemoteTaskClientTest {
    private lateinit var server: HttpServer
    private lateinit var client: RemoteTaskClient
    private var lastAuth: String? = null
    private var lastIdempotency: String? = null

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/jobs/job-1") { exchange ->
            lastAuth = exchange.requestHeaders.getFirst("Authorization")
            lastIdempotency = exchange.requestHeaders.getFirst("Idempotency-Key")
            val body = """{"jobId":"job-1","state":"RUNNING","progress":42,"updatedAt":1}"""
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/v1/jobs/redirect") { exchange ->
            exchange.responseHeaders.add("Location", "https://evil.example.com/steal")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/v1/jobs/big") { exchange ->
            val bytes = ByteArray(RemoteTaskProtocol.MAX_RESPONSE_BYTES + 1) { 'x'.code.toByte() }
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/v1/jobs/denied") { exchange ->
            val bytes = """{"error":"token expired"}""".toByteArray()
            exchange.sendResponseHeaders(401, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        client = RemoteTaskClient()
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun base() = "http://127.0.0.1:${server.address.port}"

    @Test
    fun sendsBearerAndParsesStatus() {
        val result = client.status(base(), "secret-token", "job-1")
        assertTrue(result is RemoteCallResult.Success)
        val status = (result as RemoteCallResult.Success).value
        assertEquals(RemoteJobState.RUNNING, RemoteTaskProtocol.parseState(status.state))
        assertEquals(42, status.progress)
        assertEquals("Bearer secret-token", lastAuth)
    }

    @Test
    fun submitCarriesIdempotencyKey() {
        val request = RemoteJobRequest("job-1", "t", "p", 99, "idem-1")
        val result = client.submit(base(), "secret-token", request)
        assertTrue(result is RemoteCallResult.Success)
        assertEquals("idem-1", lastIdempotency)
    }

    @Test
    fun refusesRedirectToProtectToken() {
        val result = client.status(base(), "secret-token", "redirect")
        assertTrue(result is RemoteCallResult.HttpError)
        assertEquals(302, (result as RemoteCallResult.HttpError).code)
    }

    @Test
    fun rejectsOversizedResponse() {
        val result = client.status(base(), "secret-token", "big")
        assertTrue(result is RemoteCallResult.NetworkError)
    }

    @Test
    fun mapsHttpErrorBody() {
        val result = client.status(base(), "secret-token", "denied")
        assertTrue(result is RemoteCallResult.HttpError)
        val error = result as RemoteCallResult.HttpError
        assertEquals(401, error.code)
        assertEquals("token expired", error.message)
    }
}