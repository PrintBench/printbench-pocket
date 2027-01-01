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
    @Test fun sharesAcceptOnlyModelSiteLinks() {
        assertEquals("https://www.thingiverse.com/thing:123",
            modelLink("Check this out https://www.thingiverse.com/thing:123."))
        assertEquals("https://makerworld.com/en/models/1", modelLink("https://makerworld.com/en/models/1"))
        assertNull(modelLink("https://makerworld.com.example.org/model"))
        assertNull(modelLink("https://example.org@makerworld.com/model"))
        assertNull(modelLink("file:///example"))
    }

    @Test fun deviceSnapshotsRespectConsentLockAndDisconnect() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        DeviceData.reset(app)
        val storage = DeviceData(app)
        val model = row("publicId" to "m", "thumbnailFileId" to "t").toString().encodeToByteArray()
        storage.capture("models/m", model)
        storage.enable(true)
        assertTrue(storage.models().isEmpty())
        storage.capture("models/m", model)
        storage.capture("files/t/thumbnail", byteArrayOf(1))
        storage.capture("me", model)
        val folder = java.io.File(app.noBackupFilesDir, "workshop")
        assertEquals(setOf("model-m", "image-t"), folder.list()!!.toSet())
        assertEquals("m", storage.models().single().id)
        storage.enable(false)
        assertFalse(folder.exists())
        val widget = app.getSharedPreferences("workshop", 0)
        storage.widget("Tracking", "Printing")
        assertEquals("Printing", widget.getString("Tracking", null))
        val lock = app.getSharedPreferences("app_lock", 0)
        lock.edit().putBoolean("enabled", true).apply()
        WorkshopWidget.hide(app)
        storage.widget("Tracking", "Printing")
        assertTrue(widget.all.isEmpty())
        lock.edit().clear().apply()
        storage.enable(true)
        storage.capture("models/m", model)
        DeviceData.reset(app)
        DeviceData(app).enable(true)
        storage.capture("models/m", model)
        storage.widget("Tracking", "Printing")
        assertTrue(widget.all.isEmpty())
        assertFalse(folder.exists())
        DeviceData.reset(app)
    }

    @Test fun uploadResumesFromConfirmedOffsetAfterLostResponse() {
        MockWebServer().use { server ->
            val api = Remote(server.url("/").toString(), "sample")
            val file = java.io.File.createTempFile("sample", ".stl")
            try {
                file.writeText("abcdef")
                server.enqueue(MockResponse().setResponseCode(201).setBody(
                    row("id" to "ticket", "uploadUrl" to server.url("/upload").toString()).toString()))
                server.enqueue(MockResponse().setResponseCode(201).addHeader("Location", "/upload/1?signature=test"))
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
                server.enqueue(MockResponse().addHeader("Upload-Offset", "3"))
                server.enqueue(MockResponse().setResponseCode(204).addHeader("Upload-Offset", "6"))
                assertEquals("ticket", runBlocking { api.upload("library", "part.stl", file) {} })
                repeat(3) { server.takeRequest() }
                val head = server.takeRequest()
                assertEquals("HEAD", head.method)
                assertNull(head.getHeader("Authorization"))
                val patch = server.takeRequest()
                assertEquals("/upload/1?signature=test", patch.path)
                assertEquals("3", patch.getHeader("Upload-Offset"))
                assertEquals("def", patch.body.readUtf8())
            } finally { file.delete() }
        }
    }

    @Test fun signedTransfersKeepBearerOnTicketRequestsOnly() {
        MockWebServer().use { server ->
            val api = Remote(server.url("/").toString(), "sample")
            val file = java.io.File.createTempFile("sample", ".stl")
            try {
                file.writeText("abc")
                server.enqueue(MockResponse().setResponseCode(201).setBody(
                    row("id" to "ticket", "uploadUrl" to server.url("/upload?signature=test").toString()).toString()))
                server.enqueue(MockResponse().setResponseCode(201).addHeader("Location", "/upload/1"))
                server.enqueue(MockResponse().setResponseCode(204).addHeader("Upload-Offset", "3"))
                assertEquals("ticket", runBlocking { api.upload("library", "part.stl", file) {} })
                assertNotNull(server.takeRequest().getHeader("Idempotency-Key"))
                assertNull(server.takeRequest().getHeader("Authorization"))
                val patch = server.takeRequest()
                assertNull(patch.getHeader("Authorization"))
                assertEquals("abc", patch.body.readUtf8())
                server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/raw"))
                server.enqueue(MockResponse().setBody("download"))
                runBlocking { api.download("models/m/archive", file) }
                assertEquals("download", file.readText())
                assertEquals("Bearer sample", server.takeRequest().getHeader("Authorization"))
                assertNull(server.takeRequest().getHeader("Authorization"))
                server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "https://other.invalid/file"))
                assertThrows(IllegalArgumentException::class.java) {
                    runBlocking { api.download("files/f/content", file) }
                }
            } finally { file.delete() }
        }
    }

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
    fun addingAFilamentAndItsSpoolsReturnsTheirIds() {
        MockWebServer().use { server ->
            val api = Remote(server.url("/").toString(), "sample")
            server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"f1"}"""))
            val added = runBlocking {
                api.call("filaments", method = "POST", body = row("name" to "Sample"))
            }
            assertEquals("f1", added.id)
            // Each spool's too, so that a label can be put on it.
            server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"s1"}"""))
            assertEquals("s1", runBlocking {
                api.call("filaments/f1/spools", method = "POST", body = row("nominalWeight" to 1000))
            }.id)
        }
    }

    @Test
    fun barcodesOnAnOlderServerAskForAnUpdate() {
        MockWebServer().use { server ->
            val api = Remote(server.url("/").toString(), "sample")
            server.enqueue(MockResponse().setResponseCode(404))
            val failure =
                runCatching { runBlocking { api.call("filament-lookup", mapOf("code" to "1")) } }
            assertTrue(failure.exceptionOrNull()!!.message!!.contains("Update PrintBench"))
            assertEquals("/api/v1/filament-lookup?code=1", server.takeRequest().path)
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
