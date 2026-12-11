package com.honeytranslate.core

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/** Runs the client against a tiny fake server to check the install-token flow. */
class HoneyApiAuthTest {
    private lateinit var server: HttpServer
    private val registrations = AtomicInteger()
    private var acceptedToken = "token-1"
    private val seenAuth = mutableListOf<String?>()

    private val okBody = """
        {"summary":"s","key_points":[],"intensity":3,"intensity_reason":"r",
         "emotional_state":{"primary":"calm","secondary":[],"description":"d"},
         "disclaimer":"AI","model":"m"}
    """.trimIndent()

    private class MemoryStore(var token: String? = null) : TokenStore {
        override fun load() = token
        override fun save(token: String?) { this.token = token }
    }

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/register") { ex ->
            val body = """{"token":"token-${registrations.incrementAndGet()}"}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong()); ex.responseBody.use { it.write(body) }
        }
        server.createContext("/v1/summarize") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization")
            seenAuth += auth
            if (auth == "Bearer $acceptedToken") {
                val body = okBody.toByteArray()
                ex.sendResponseHeaders(200, body.size.toLong()); ex.responseBody.use { it.write(body) }
            } else {
                val body = """{"detail":"Missing or invalid install token"}""".toByteArray()
                ex.responseHeaders.add("WWW-Authenticate", "Bearer error=\"invalid_token\"")
                ex.sendResponseHeaders(401, body.size.toLong()); ex.responseBody.use { it.write(body) }
            }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun api(store: TokenStore) =
        HoneyApi("http://127.0.0.1:${server.address.port}", appKey = "k", tokenStore = store)

    private val request = SummaryRequest(listOf(ChatMessage("them", "hi")))

    @Test
    fun registersOnFirstUseAndReusesToken() = runBlocking {
        val store = MemoryStore()
        api(store).summarize(request)
        api(store).summarize(request)
        assertEquals(1, registrations.get())
        assertEquals("token-1", store.token)
        assertEquals(listOf("Bearer token-1", "Bearer token-1"), seenAuth)
    }

    @Test
    fun reRegistersOnceWhenTokenIsRejected() = runBlocking {
        val store = MemoryStore("old-token")
        acceptedToken = "token-1"
        val result = api(store).summarize(request)
        assertEquals(3, result.intensity)
        assertEquals(1, registrations.get())
        assertEquals("token-1", store.token)
    }

    @Test
    fun givesUpAfterOneRetry() = runBlocking {
        acceptedToken = "never"
        val store = MemoryStore()
        val error = runCatching { api(store).summarize(request) }.exceptionOrNull()
        assertTrue(error is HoneyApiException && error.tokenRejected)
        assertEquals(2, registrations.get())
    }
}
