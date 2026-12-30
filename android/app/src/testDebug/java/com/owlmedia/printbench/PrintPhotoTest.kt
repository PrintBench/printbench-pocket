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
class PrintPhotoTest {
    @Test
    fun photoRoutesKeepTheServerPrefixAndNeverRedirectToWebSignIn() {
        MockWebServer().use { server ->
            for (suffix in listOf("", "/api/v1", "/api/v1/")) {
                val api = Remote(server.url("/workshop$suffix").toString(), "sample")
                server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/login"))
                val error = runBlocking {
                    runCatching { api.printPhoto("r1", "p1") }.exceptionOrNull()
                }
                assertEquals(302, (error as HttpFailure).code)
                assertEquals("/workshop/api/v1/prints/r1/photos/p1", server.takeRequest().path)
            }
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun uploadUsesOnlyThePrintApiWithBearerAndReusesTheKeyOnRetry() {
        MockWebServer().use { server ->
            val token = UUID.randomUUID().toString()
            val api = Remote(server.url("/").toString(), token)
            val key = UUID.randomUUID()
            val bytes = byteArrayOf(1, 2, 3)
            repeat(2) {
                server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"p1"}"""))
                assertEquals("p1", runBlocking { api.uploadPhoto("r1", bytes, key) })
                val request = server.takeRequest()
                assertEquals("POST", request.method)
                assertEquals("/api/v1/prints/r1/photos", request.path)
                assertTrue(request.getHeader("Authorization") == "Bearer $token")
                assertNull(request.getHeader("Cookie"))
                assertEquals(key.toString(), request.getHeader("Idempotency-Key"))
                assertEquals("image/jpeg", request.getHeader("Content-Type"))
                assertArrayEquals(bytes, request.body.readByteArray())
            }
        }
    }
}
