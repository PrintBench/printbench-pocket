package com.owlmedia.printbench

import java.util.UUID
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ApiTest {
    @Test
    fun connectionRequiresDirectSecureAddress() {
        assertEquals(
            "https://example.org/base/api/v1",
            endpoint(" https://example.org/base/api/v1/ ").toString(),
        )
        assertEquals("http://127.0.0.1:8080/api/v1", endpoint("http://127.0.0.1:8080").toString())
        listOf(
                "http://example.org",
                "https://a@host",
                "https://host?a",
                "https://host#x",
                "http://localhost.example.org",
                "ftp://localhost",
                "example.org",
            )
            .forEach { assertThrows(IllegalArgumentException::class.java) { endpoint(it) } }
    }

    @Test
    fun addingAFilamentReturnsItsIdForTheSpools() {
        MockWebServer().use { server ->
            val api = Remote(server.url("/").toString(), "sample")
            server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"f1"}"""))
            val added = runBlocking {
                api.call("filaments", method = "POST", body = row("name" to "Sample"))
            }
            assertEquals("f1", added.id)
        }
    }

    @Test
    fun bearerIsNeverRedirectedAndWritesHaveUniqueKeys() {
        MockWebServer().use { server ->
            val secret = UUID.randomUUID().toString()
            val api = Remote(server.url("/base/").toString(), secret)
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/elsewhere"))
            server.enqueue(MockResponse().setResponseCode(401))
            repeat(2) { server.enqueue(MockResponse().setResponseCode(201).setBody("{}")) }
            runBlocking {
                assertTrue(runCatching { api.call("me") }.isFailure)
                assertEquals(1, server.requestCount)
                val request = server.takeRequest()
                assertEquals("/base/api/v1/me", request.path)
                assertTrue(request.getHeader("Authorization") == "Bearer $secret")
                assertTrue(
                    runCatching { api.call("me") }
                        .exceptionOrNull()!!
                        .message!!
                        .contains("Token rejected")
                )
                server.takeRequest()
                val keys =
                    listOf("queue", "maintenance/records").map {
                        api.call(it, method = "POST", body = row("title" to "Sample"))
                        server.takeRequest().getHeader("Idempotency-Key")
                    }
                assertTrue(keys.none { it.isNullOrBlank() })
                assertNotEquals(keys.first(), keys.last())
            }
        }
    }
}
