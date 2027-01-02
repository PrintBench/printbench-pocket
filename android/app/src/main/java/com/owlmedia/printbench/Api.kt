package com.owlmedia.printbench

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties.*
import android.util.Base64
import java.io.IOException
import java.net.URI
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

typealias Row = JSONObject

typealias Query = Map<String, String>

fun row(vararg fields: Pair<String, Any?>) =
    Row().apply { fields.forEach { (key, value) -> put(key, value ?: Row.NULL) } }

fun Row?.str(key: String, fallback: String = "") =
    if (this == null || isNull(key)) fallback else getString(key)

fun Row.items(key: String): List<Row> =
    optJSONArray(key)?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty()

fun Row.words(key: String): List<String> =
    optJSONArray(key)?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()

val Row.id
    get() = str("publicId", str("id", str("uuid")))
val Row.name
    get() = str("name")

/** An answer from the server that was not a success. */
class HttpFailure(val code: Int, message: String) : IllegalStateException(message)

fun String.optional() = trim().ifEmpty { null }

fun endpoint(address: String): HttpUrl {
    val uri = runCatching { URI(address.trim()) }.getOrNull()
    require(
        uri?.host != null && uri.userInfo == null && uri.query == null && uri.fragment == null
    ) {
        "Enter the server address, including https://."
    }
    require(
        uri!!.scheme.equals("https", true) ||
            (uri.scheme == "http" && uri.host in listOf("localhost", "127.0.0.1", "[::1]"))
    ) {
        "Use HTTPS to protect your API token."
    }
    val base = uri.toString().trimEnd('/')
    return (if (base.endsWith("/api/v1")) base else "$base/api/v1").toHttpUrl()
}

interface Api {
    val server: String
    val demo
        get() = false

    suspend fun call(
        path: String,
        query: Query = emptyMap(),
        method: String = "GET",
        body: Row? = null,
    ): Row

    suspend fun image(id: String): ByteArray

    /** Whether the server has a method at a path, so a feature can wait for one that does. */
    suspend fun allows(method: String, path: String): Boolean = false

    suspend fun printPhoto(printId: String, photoId: String, thumbnail: Boolean = false): ByteArray =
        error("Print photos are unavailable.")

    suspend fun uploadPhoto(printId: String, jpeg: ByteArray, key: UUID): String =
        error("Print photos are unavailable.")
}

/** Every page of a list that is short enough to hold whole. */
suspend fun Api.every(path: String): List<Row> {
    val rows = mutableListOf<Row>()
    var cursor: String? = null
    do {
        val page = call(path, cursor?.let { mapOf("cursor" to it) } ?: emptyMap())
        rows += page.items("data")
        cursor = page.str("nextCursor").optional()
    } while (cursor != null)
    return rows
}

class Remote(override val server: String, private val token: String) : Api {
    internal var storage: DeviceData? = null
    private val base = endpoint(server)

    init {
        require(token.isNotBlank() && token.trim().all { it.code in 33..126 }) {
            "Enter a valid personal API token."
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun bytes(
        path: String,
        query: Query,
        method: String,
        body: Row?,
        photo: Pair<ByteArray, UUID>? = null,
        inspect: (Response) -> Unit = {},
    ) =
        withContext(Dispatchers.IO) {
            val url =
                base
                    .newBuilder()
                    .apply {
                        path.split('/').forEach {
                            require(it.isNotBlank() && it != "." && it != "..")
                            addPathSegment(it)
                        }
                        query.forEach { (k, v) -> addQueryParameter(k, v) }
                    }
                    .build()
            val content = photo?.first?.toRequestBody("image/jpeg".toMediaType())
                ?: body?.toString()?.toRequestBody("application/json".toMediaType())
            val request =
                Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer " + token.trim())
                    .method(
                        method,
                        content ?: if (method == "PUT") ByteArray(0).toRequestBody() else null,
                    )
            if (photo != null) request.header("Idempotency-Key", photo.second.toString())
            if (
                method == "POST" &&
                    (path in listOf("queue", "prints", "imports", "uploads", "maintenance/records") ||
                        path.endsWith("/move") ||
                        path.endsWith("/jobs"))
            ) {
                request.header("Idempotency-Key", UUID.randomUUID().toString())
            }
            val client = if (path.endsWith("/jobs")) jobs else http
            val call = client.newCall(request.build())
            val result =
                suspendCancellableCoroutine<Response> { continuation ->
                    continuation.invokeOnCancellation { call.cancel() }
                    call.enqueue(
                        object : Callback {
                            override fun onFailure(call: Call, e: IOException) {
                                continuation.resumeWith(Result.failure(e))
                            }

                            override fun onResponse(call: Call, response: Response) {
                                continuation.resume(response) { response.close() }
                            }
                        }
                    )
                }
            result.use { response ->
                val data = response.body?.bytes() ?: ByteArray(0)
                if (!response.isSuccessful) {
                    val problem = runCatching { Row(data.decodeToString()) }.getOrNull()
                    throw HttpFailure(
                        response.code,
                        when {
                            response.code == 401 ->
                                "Token rejected. Reconnect with a valid API token."
                            response.code in listOf(404, 405) && path.endsWith("/photos") ->
                                "Print photos are unavailable. Update PrintBench or check that this print still exists."
                            response.code in listOf(404, 405) && path.endsWith("/move") ->
                                "Update PrintBench or move the model on desktop."
                            else ->
                                problem.str(
                                    "detail",
                                    problem.str(
                                        "title",
                                        "PrintBench returned HTTP ${response.code}.",
                                    ),
                                )
                        },
                    )
                }
                inspect(response)
                if (method == "GET" && path.startsWith("models/")) storage?.capture(path, data)
                data
            }
        }

    override suspend fun allows(method: String, path: String): Boolean {
        var allowed = emptyList<String>()
        bytes(path, emptyMap(), "OPTIONS", null) { response ->
            allowed = response.headers("Allow").flatMap { it.split(',') }.map { it.trim().uppercase() }
        }
        return method in allowed
    }

    override suspend fun printPhoto(printId: String, photoId: String, thumbnail: Boolean) =
        bytes(
            "prints/$printId/photos/$photoId",
            if (thumbnail) mapOf("variant" to "thumb") else emptyMap(),
            "GET",
            null,
        )

    override suspend fun uploadPhoto(printId: String, jpeg: ByteArray, key: UUID): String {
        val data = bytes("prints/$printId/photos", emptyMap(), "POST", null, jpeg to key)
        return Row(data.decodeToString()).getString("id")
    }

    override suspend fun image(id: String) = bytes("files/$id/thumbnail", emptyMap(), "GET", null)

    override suspend fun call(path: String, query: Query, method: String, body: Row?): Row {
        val data = bytes(path, query, method, body)
        val answers = method == "GET" || path == "imports" || path == "uploads" || path == "filaments" || path == "maintenance/records"
        if (!answers) return Row()
        return runCatching { Row(data.decodeToString()) }
            .getOrElse {
                error("Unexpected response. Check the server address and PrintBench API version.")
            }
    }

    private fun transferUrl(from: HttpUrl, location: String?, storage: Boolean = false): HttpUrl {
        val url = location?.let { from.resolve(it) } ?: error("Invalid transfer address.")
        val same = url.scheme == base.scheme && url.host == base.host && url.port == base.port
        require((same || (storage && url.isHttps)) && url.username.isEmpty() && url.password.isEmpty()) {
            "Unsafe transfer address. Check the public server URL."
        }
        return url
    }

    suspend fun download(path: String, target: java.io.File) = withContext(Dispatchers.IO) {
        require(Regex("(files/[^/]+/content|models/[^/]+/archive)").matches(path))
        val url = base.newBuilder().addPathSegments(path).build()
        var next = jobs.newCall(Request.Builder().url(url).header("Authorization", "Bearer " + token.trim()).build())
            .execute().use {
                check(it.code == 302) { "Download unavailable (HTTP ${it.code})." }
                transferUrl(url, it.header("Location"))
            }
        // Follow the storage handoff explicitly. Signed requests never inherit the bearer header.
        for (hop in 0..2) {
            jobs.newCall(Request.Builder().url(next).build()).execute().use { response ->
                if (response.isRedirect) {
                    next = transferUrl(next, response.header("Location"), storage = true)
                } else {
                    check(response.code == 200) { "Download failed (HTTP ${response.code})." }
                    target.outputStream().use { response.body!!.byteStream().copyTo(it) }
                    return@withContext
                }
            }
        }
        error("Too many redirects.")
    }

    suspend fun upload(library: String, name: String, file: java.io.File, progress: (Float) -> Unit): String =
        withContext(Dispatchers.IO) {
            val size = file.length()
            require(size in 1..8589934592L && name.isNotBlank() && '/' !in name && '\\' !in name)
            val ticket = call("uploads", method = "POST", body = row("libraryId" to library, "path" to name, "size" to size))
            val create = transferUrl(base, ticket.str("uploadUrl"))
            fun tus(url: HttpUrl) = Request.Builder().url(url).header("Tus-Resumable", "1.0.0")
            val request = tus(create).header("Upload-Length", size.toString()).post(ByteArray(0).toRequestBody())
            val resource = jobs.newCall(request.build()).execute().use {
                check(it.code == 201) { "Upload refused (HTTP ${it.code})." }
                transferUrl(create, it.header("Location"))
            }
            java.io.RandomAccessFile(file, "r").use { input ->
                var offset = 0L
                var retries = 0
                val buffer = ByteArray(4 * 1024 * 1024)
                while (offset < size) {
                    ensureActive()
                    input.seek(offset)
                    val n = input.read(buffer)
                    check(n > 0)
                    val patch = tus(resource).header("Upload-Offset", offset.toString())
                        .patch(buffer.toRequestBody("application/offset+octet-stream".toMediaType(), 0, n))
                    try {
                        jobs.newCall(patch.build()).execute().use {
                            check(it.code == 204 && it.header("Upload-Offset")?.toLongOrNull() == offset + n)
                            offset += n
                            retries = 0
                        }
                    } catch (e: IOException) {
                        if (++retries > 2) throw e
                        delay(500)
                        jobs.newCall(tus(resource).head().build()).execute().use {
                            check(it.isSuccessful)
                            val resumed = it.header("Upload-Offset")!!.toLong()
                            check(resumed in offset..offset + n)
                            offset = resumed
                        }
                    }
                    progress(offset.toFloat() / size)
                }
            }
            ticket.id
        }

    fun credentials() = row("server" to base.toString(), "token" to token)

    companion object {
        private val http =
            OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .callTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
        private val jobs =
            http
                .newBuilder()
                .callTimeout(300, TimeUnit.SECONDS)
                .readTimeout(300, TimeUnit.SECONDS)
                .build()
    }
}

// Both address and token are authenticated together. Only ciphertext leaves Android Keystore's
// cipher.
class Vault(context: Context) {
    private val app = context.applicationContext
    private val prefs = context.getSharedPreferences("connection", Context.MODE_PRIVATE)
    private val alias = "pocket.v1"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey
            ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                init(
                    KeyGenParameterSpec.Builder(alias, PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
                        .setBlockModes(BLOCK_MODE_GCM)
                        .setEncryptionPaddings(ENCRYPTION_PADDING_NONE)
                        .build()
                )
                generateKey()
            }
    }

    fun save(api: Remote) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(api.credentials().toString().encodeToByteArray())
        check(prefs.edit().putString(alias, Base64.encodeToString(bytes, Base64.NO_WRAP)).commit())
        DeviceData.reset(app)
        api.storage = DeviceData(app)
    }

    fun load(): Remote? {
        val bytes = Base64.decode(prefs.getString(alias, null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        val saved = Row(cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString())
        return Remote(saved.getString("server"), saved.getString("token")).also { it.storage = DeviceData(app) }
    }

    fun clear() {
        DeviceData.reset(app)
        check(prefs.edit().clear().commit())
    }
}
