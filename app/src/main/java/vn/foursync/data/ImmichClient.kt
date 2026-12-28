package vn.foursync.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import vn.foursync.sync.Album
import vn.foursync.sync.ErrorCode
import vn.foursync.sync.LocalItem
import vn.foursync.sync.PhotoServer
import vn.foursync.sync.Stored
import vn.foursync.sync.SyncError
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The few Immich calls the app needs. Tested with Immich 1.132, 2.7 and 3.4. */
class ImmichClient(baseUrl: String, private val apiKey: String) : PhotoServer {
    private val api = normalizeUrl(baseUrl) + "/api"

    private val active = ConcurrentHashMap.newKeySet<HttpURLConnection>()

    /** Closes the running requests from another thread, so that stopping does not wait for the network. */
    fun abort() {
        active.forEach { it.disconnect() }
    }

    fun version(): String = parse(call("GET", "/server/version")) {
        JSONObject(it).run { "${getInt("major")}.${getInt("minor")}.${getInt("patch")}" }
    }

    /** What this API key may do, or null on older servers that do not tell. */
    fun keyPermissions(): List<String>? = try {
        parse(call("GET", "/api-keys/me")) { text ->
            JSONObject(text).getJSONArray("permissions").let { p -> (0 until p.length()).map { p.getString(it) } }
        }
    } catch (e: SyncError) {
        if (e.code != ErrorCode.NO_PERMISSION && e.code != ErrorCode.BAD_REQUEST) throw e
        null
    }

    override fun albums(): List<Album> = parse(call("GET", "/albums")) { text ->
        JSONArray(text).objects().map { Album(it.getString("id"), it.getString("albumName"), it.optInt("assetCount")) }
    }

    fun createAlbum(name: String): Album =
        parse(call("POST", "/albums", JSONObject().put("albumName", name))) { text ->
            JSONObject(text).let { Album(it.getString("id"), it.getString("albumName"), 0) }
        }

    override fun check(sha1s: Collection<String>): Map<String, Stored> {
        val assets = JSONArray(sha1s.distinct().map { JSONObject().put("id", it).put("checksum", it) })
        return parse(call("POST", "/assets/bulk-upload-check", JSONObject().put("assets", assets))) { text ->
            JSONObject(text).getJSONArray("results").objects().associate {
                val held = it.getString("action") == "reject" && it.optString("reason") == "duplicate"
                val assetId = if (held) it.optString("assetId").ifEmpty { null } else null
                it.getString("id") to Stored(assetId, it.optBoolean("isTrashed"))
            }
        }
    }

    override fun addToAlbum(albumId: String, assetIds: Collection<String>): Set<String> =
        parse(call("PUT", "/albums/$albumId/assets", JSONObject().put("ids", JSONArray(assetIds.distinct())))) { text ->
            JSONArray(text).objects()
                .filter { it.getBoolean("success") || it.optString("error") == "duplicate" }
                .map { it.getString("id") }.toSet()
        }

    override fun upload(item: LocalItem, length: Long, open: () -> InputStream, onBytes: (Int) -> Unit) {
        val boundary = "4user-sync-" + UUID.randomUUID()
        val head = multipartHead(item, boundary)
        val tail = "\r\n--$boundary--\r\n".toByteArray()
        request("POST", "/assets") { c ->
            c.readTimeout = UPLOAD_ANSWER_TIMEOUT
            c.doOutput = true
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            c.setFixedLengthStreamingMode(head.size + length + tail.size)
            try {
                c.outputStream.use { out ->
                    out.write(head)
                    copyExactly(open, length, out, onBytes)
                    out.write(tail)
                }
            } catch (e: IOException) {
                // A server that refuses early closes the connection; its answer explains more.
                val refused = runCatching { c.responseCode }.getOrDefault(-1) >= 400
                if (!refused) throw e
            }
            answer(c)
        }
    }

    private fun multipartHead(item: LocalItem, boundary: String): ByteArray {
        val name = item.name.replace("\r", "").replace("\n", "")
        // Text fields come first: Immich reads "filename" while the file is still arriving.
        val fields = listOf(
            "deviceAssetId" to item.uri, // deviceAssetId and deviceId are required up to Immich 2
            "deviceId" to "4user-sync",
            "fileCreatedAt" to Instant.ofEpochMilli(item.takenAt).toString(),
            "fileModifiedAt" to Instant.ofEpochMilli(item.modifiedAt).toString(),
            "filename" to name,
        )
        return buildString {
            for ((key, value) in fields) {
                append("--$boundary\r\nContent-Disposition: form-data; name=\"$key\"\r\n\r\n$value\r\n")
            }
            val quoted = name.replace("\"", "%22")
            append("--$boundary\r\nContent-Disposition: form-data; name=\"assetData\"; filename=\"$quoted\"\r\n")
            append("Content-Type: application/octet-stream\r\n\r\n")
        }.toByteArray()
    }

    private fun copyExactly(open: () -> InputStream, length: Long, out: OutputStream, onBytes: (Int) -> Unit) {
        val buffer = ByteArray(BUFFER)
        var sent = 0L
        open().use { input ->
            while (true) {
                val n = try {
                    input.read(buffer)
                } catch (e: IOException) {
                    throw SyncError(ErrorCode.FILE_UNREADABLE, e.toString(), e)
                }
                if (n < 0) break
                sent += n
                if (sent > length) throw SyncError(ErrorCode.FILE_CHANGED)
                out.write(buffer, 0, n)
                onBytes(n)
            }
        }
        if (sent != length) throw SyncError(ErrorCode.FILE_CHANGED)
    }

    private fun call(method: String, path: String, body: JSONObject? = null): String = request(method, path) { c ->
        if (body != null) {
            val bytes = body.toString().toByteArray()
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
        }
        answer(c)
    }

    private fun <T> request(method: String, path: String, block: (HttpURLConnection) -> T): T {
        val c = try {
            URL(api + path).openConnection() as HttpURLConnection
        } catch (e: IOException) {
            throw SyncError(ErrorCode.NOT_IMMICH, e.toString(), e)
        }
        active += c
        try {
            c.requestMethod = method
            c.connectTimeout = CONNECT_TIMEOUT
            c.readTimeout = ANSWER_TIMEOUT
            c.instanceFollowRedirects = false
            c.setRequestProperty("x-api-key", apiKey)
            c.setRequestProperty("Accept", "application/json")
            return block(c)
        } catch (e: SyncError) {
            c.disconnect() // a half-sent request must not go back to the connection pool
            throw e
        } catch (e: SocketTimeoutException) {
            c.disconnect()
            throw SyncError(ErrorCode.TIMEOUT, "$method $path: $e", e)
        } catch (e: IOException) {
            c.disconnect()
            throw SyncError(ErrorCode.NETWORK_LOST, "$method $path: $e", e)
        } finally {
            active -= c
        }
    }

    private fun answer(c: HttpURLConnection): String {
        val status = c.responseCode
        if (status < 300) return c.inputStream.use { it.readBytes().decodeToString() }
        if (status < 400) throw SyncError(ErrorCode.REDIRECTED, c.getHeaderField("Location").orEmpty())
        val text = c.errorStream?.use { it.readBytes().decodeToString() }.orEmpty()
        val reason = runCatching { JSONObject(text).get("message").toString() }.getOrDefault(text.take(200))
        val code = when (status) {
            401 -> ErrorCode.BAD_KEY
            403 -> ErrorCode.NO_PERMISSION
            413 -> ErrorCode.TOO_LARGE
            502, 503, 504 -> ErrorCode.SERVER_BUSY
            in 500..599 -> ErrorCode.SERVER_ERROR
            else -> ErrorCode.BAD_REQUEST
        }
        throw SyncError(code, "HTTP $status ${c.requestMethod} ${c.url.path}: $reason")
    }

    private fun <T> parse(text: String, block: (String) -> T): T = try {
        block(text)
    } catch (e: JSONException) {
        throw SyncError(ErrorCode.NOT_IMMICH, e.message.orEmpty().take(200), e)
    }

    companion object {
        private const val BUFFER = 64 * 1024
        private const val CONNECT_TIMEOUT = 15_000
        private const val ANSWER_TIMEOUT = 60_000
        private const val UPLOAD_ANSWER_TIMEOUT = 180_000 // storing a large video takes a while

        fun normalizeUrl(raw: String): String {
            val url = raw.trim().trimEnd('/').removeSuffix("/api").trimEnd('/')
            return if ("://" in url) url else "http://$url"
        }
    }
}

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
