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

    @Test
    fun removalWaitsForAServerThatAllowsIt() {
        MockWebServer().use { server ->
            val api = Remote(server.url("/").toString(), "sample")
            for ((allow, expected) in listOf(
                "GET, HEAD, OPTIONS" to false, "DELETE, GET, HEAD, OPTIONS" to true, null to false,
            )) {
                val answer = MockResponse().setResponseCode(204)
                if (allow != null) answer.addHeader("Allow", allow)
                server.enqueue(answer)
                assertEquals(expected, runBlocking { api.allows("DELETE", "prints/r1/photos/p1") })
                val request = server.takeRequest()
                assertEquals("OPTIONS", request.method)
                assertEquals("/api/v1/prints/r1/photos/p1", request.path)
            }
            server.enqueue(MockResponse().setBody("x"))
            runBlocking { api.printPhoto("r1", "p1", thumbnail = true) }
            assertEquals("/api/v1/prints/r1/photos/p1?variant=thumb", server.takeRequest().path)
        }
    }

    /** Loses the answer to the first upload. */
    private class DroppedUpload : Api {
        override val server = "Sample"
        val keys = mutableListOf<UUID>()
        var removed = mutableListOf<String>()

        override suspend fun call(path: String, query: Query, method: String, body: Row?): Row {
            if (method == "DELETE") removed += path
            return row("data" to org.json.JSONArray(listOf(row("id" to "old"))))
        }

        override suspend fun image(id: String) = ByteArray(0)

        override suspend fun uploadPhoto(printId: String, jpeg: ByteArray, key: UUID): String {
            keys += key
            check(keys.size > 1) { "Connection lost." }
            return "new"
        }
    }

    @Test
    fun aFailedPhotoStaysUntilItIsRetriedWithTheSameKey() = runBlocking {
        val jpeg = java.io.ByteArrayOutputStream().also {
            android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it)
        }.toByteArray()
        val api = DroppedUpload()
        val store = PhotoStore(api, this)
        store.load("r1")
        suspend fun settle(done: () -> Boolean) =
            kotlinx.coroutines.withTimeout(5_000) { while (!done()) kotlinx.coroutines.delay(5) }
        var reads = 0
        store.add("r1", listOf(suspend { reads++; jpeg }))
        settle { store.uploads["r1"]?.single()?.failure != null }
        val upload = store.uploads.getValue("r1").single()
        assertEquals("Connection lost.", upload.failure)
        assertEquals(listOf("old"), store.photos.getValue("r1").map { it.id })

        store.retry("r1", upload)
        settle { store.uploads.getValue("r1").isEmpty() }
        assertEquals(1, reads)
        assertEquals(2, api.keys.size)
        assertEquals(1, api.keys.toSet().size)
        assertEquals(listOf("new", "old"), store.photos.getValue("r1").map { it.id })

        store.remove("r1", "old")
        assertEquals(listOf("prints/r1/photos/old"), api.removed)
        assertEquals(listOf("new"), store.photos.getValue("r1").map { it.id })
    }
}
