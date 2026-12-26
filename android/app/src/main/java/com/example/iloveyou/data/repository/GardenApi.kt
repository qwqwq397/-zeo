package com.example.iloveyou.data.repository

import com.example.iloveyou.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

fun JSONObject.rows(key: String = "items"): List<JSONObject> {
    val array = optJSONArray(key) ?: return emptyList()
    return List(array.length()) { array.getJSONObject(it) }
}

fun JSONObject.words(key: String): List<String> {
    val array = optJSONArray(key) ?: return emptyList()
    return List(array.length()) { array.getString(it) }
}

class GardenHttpError(val status: Int, message: String) : IOException(message)

class GardenApi(val userId: Long, private val token: AuthSession, private val expired: () -> Unit) {
    val sessionActive: Boolean get() = token.sessionActive

    suspend fun get(path: String) = exchange(path) { readJson(it) }

    // Use the authenticated connection. No public model URL or persistent model cache.
    internal suspend fun portraitBytes(rid: Long, key: String, cover: Boolean): ByteArray {
        require(key.matches(Regex("[0-9a-f]{32}")))
        val kind = if (cover) "cover" else "model"
        val expected = if (cover) "image/jpeg" else "model/gltf-binary"
        val limit = if (cover) 512 * 1024 else 24 * 1024 * 1024
        val context = currentCoroutineContext()
        return exchange("relationships/$rid/portraits/$key/$kind") { connection ->
            val length = connection.contentLengthLong
            if (connection.contentType?.substringBefore(';') != expected || length > limit) {
                throw IOException("立体回忆的文件格式或大小不支持")
            }
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream(length.toInt().coerceIn(4096, limit))
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    context.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > limit) throw IOException("模型太大，暂时无法在手机上打开")
                    out.write(buffer, 0, n)
                }
                if (out.size() == 0 || (length >= 0 && out.size().toLong() != length)) {
                    throw IOException("档案下载未完成")
                }
                out.toByteArray()
            }
        }
    }

    suspend fun post(path: String, body: JSONObject = JSONObject()): JSONObject =
        exchange(path, jsonBody(body), receive = ::readJson)

    suspend fun plumPost(path: String, body: JSONObject): JSONObject = post(path, body)

    suspend fun plumGet(path: String): JSONObject = get(path)

    suspend fun plumDelete(path: String): JSONObject =
        exchange(path, method = "DELETE", receive = ::readJson)

    suspend fun plumDownload(
        path: String, destination: File, progress: ((Int) -> Unit)? = null
    ) = withContext(Dispatchers.IO) {
        val parent = requireNotNull(destination.absoluteFile.parentFile).apply { mkdirs() }
        val temp = File.createTempFile("plum-", ".part", parent)
        try {
            downloadPath(path, temp, progress, export = true)
            currentCoroutineContext().ensureActive()
            if (temp.length() == 0L || !temp.renameTo(destination)) throw IOException("保存失败，请重试")
        } finally {
            temp.delete()
        }
    }

    suspend fun film(id: Long, body: JSONObject, destination: File) {
        exchange("film/$id", jsonBody(body)) { connection ->
            connection.inputStream.use { input ->
                destination.outputStream().use { input.copyTo(it, 65536) }
            }
        }
    }

    private fun jsonBody(body: JSONObject): (HttpURLConnection) -> Unit = { connection ->
        val bytes = body.toString().toByteArray()
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setFixedLengthStreamingMode(bytes.size)
        connection.outputStream.use { it.write(bytes) }
    }

    suspend fun upload(
        file: File, mime: String, rid: Long, key: String, progress: (Int) -> Unit
    ): Long {
        val context = currentCoroutineContext()
        return exchange("media", send = { connection ->
            val size = file.length()
            if (size <= 0) throw IOException("草稿文件已失效，请重新选择")
            MomentLimits.checkOriginal(size, mime.startsWith("video/"))
            connection.setRequestProperty("Content-Type", mime)
            connection.setRequestProperty("X-Relationship-Id", rid.toString())
            connection.setRequestProperty("Idempotency-Key", key)
            connection.setFixedLengthStreamingMode(size)
            connection.outputStream.use { output ->
                file.inputStream().use { input ->
                    val buffer = ByteArray(65536)
                    var sent = 0L
                    while (true) {
                        context.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        sent += n
                        progress((sent * 100 / size).toInt().coerceIn(0, 100))
                    }
                }
            }
        }) { readJson(it).getLong("id") }
    }

    suspend fun download(id: Long, file: File, progress: ((Int) -> Unit)? = null) =
        downloadPath("media/$id", file, progress)

    private suspend fun downloadPath(
        path: String, file: File, progress: ((Int) -> Unit)? = null, export: Boolean = false
    ) {
        val context = currentCoroutineContext()
        exchange(path) { connection ->
            val length = connection.contentLengthLong
            val video = connection.contentType.orEmpty().startsWith("video/")
            MomentLimits.checkDownload(length, video, export)
            var received = 0L
            var reported = -1
            file.outputStream().use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        context.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        MomentLimits.checkDownload(received, video, export)
                        output.write(buffer, 0, count)
                        if (length > 0 && progress != null) {
                            val percent = (received * 100 / length).toInt().coerceIn(0, 100)
                            if (percent != reported) {
                                progress(percent)
                                reported = percent
                            }
                        }
                    }
                }
            }
            if (length >= 0 && received != length) throw IOException("下载未完成，请重试")
        }
    }

    // MediaDataSource calls synchronously on a worker. Never consume a full
    // response if the server or an intermediary ignores the Range header.
    internal fun mediaRange(
        id: Long, start: Long, count: Int, onConnect: (HttpURLConnection) -> Unit
    ): Pair<Long, ByteArray> {
        return try {
            token.authorized { access -> rangeRequest(access, id, start, count, onConnect) }
        } catch (error: ApiError) {
            if (error.status == 401) {
                android.os.Handler(android.os.Looper.getMainLooper()).post { expired() }
                throw IOException("登录已过期")
            }
            throw IOException("暂时无法预览短片，请稍后重试", error)
        }
    }

    private fun rangeRequest(
        access: String, id: Long, start: Long, count: Int, onConnect: (HttpURLConnection) -> Unit
    ): Pair<Long, ByteArray> {
        val connection = authorizedConnection("media/$id", access)
        try {
            val end = start + count - 1
            connection.readTimeout = 10000
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("Range", "bytes=$start-$end")
            onConnect(connection)
            val status = connection.responseCode
            if (status == 401) throw ApiError(401)
            if (status != HttpURLConnection.HTTP_PARTIAL) throw IOException("暂时无法预览短片")
            val range = connection.getHeaderField("Content-Range").orEmpty()
            val total = range.substringAfter('/').toLongOrNull() ?: throw IOException("短片长度无效")
            MomentLimits.checkOriginal(total, video = true)
            val last = minOf(end, total - 1)
            if (total <= start || range != "bytes $start-$last/$total") throw IOException("短片分段无效")
            val data = ByteArray((last - start + 1).toInt())
            DataInputStream(connection.inputStream).use { it.readFully(data) }
            return total to data
        } finally {
            connection.disconnect()
        }
    }

    private fun authorizedConnection(path: String, access: String): HttpURLConnection {
        val url = URL(BuildConfig.API_BASE + "/api/v1/" + path)
        return (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = when {
                path.startsWith("film/") || path == "media" || path.startsWith("media/") ||
                    (path.startsWith("gesture-films/") && path.endsWith("/video")) -> 120000
                else -> 45000
            }
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Authorization", "Bearer $access")
        }
    }

    private fun readJson(connection: HttpURLConnection): JSONObject =
        if (connection.responseCode == 204) JSONObject()
        else JSONObject(connection.inputStream.bufferedReader().use { it.readText() })

    private suspend fun <T> exchange(
        path: String,
        send: ((HttpURLConnection) -> Unit)? = null,
        method: String = if (send == null) "GET" else "POST",
        receive: (HttpURLConnection) -> T
    ): T = withContext(Dispatchers.IO) {
        try {
            token.authorized { access ->
                ensureActive()
                val connection = authorizedConnection(path, access)
                val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                    try { awaitCancellation() } finally { connection.disconnect() }
                }
                try {
                    connection.requestMethod = method
                    if (send != null) {
                        connection.doOutput = true
                        send(connection)
                    }
                    val code = connection.responseCode
                    if (code == 401) throw ApiError(401)
                    if (code !in 200..299) throw serverError(connection, code)
                    receive(connection)
                } finally {
                    closer.cancel()
                    connection.disconnect()
                }
            }
        } catch (e: ApiError) {
            if (e.status == 401) {
                withContext(NonCancellable + Dispatchers.Main.immediate) { expired() }
                throw GardenHttpError(401, "登录已过期")
            }
            throw GardenHttpError(e.status, "登录状态暂时无法更新，请稍后重试")
        } catch (e: java.net.SocketTimeoutException) {
            throw IOException("等待超时，请检查网络后重试", e)
        } catch (e: java.net.ConnectException) {
            throw IOException("无法连接梅间，请检查网络后重试", e)
        } catch (e: JSONException) {
            throw IOException("暂时无法读取数据，请稍后重试", e)
        }
    }

    private fun serverError(connection: HttpURLConnection, code: Int): GardenHttpError {
        val message = connection.errorStream?.bufferedReader()?.use { reader ->
            runCatching { JSONObject(reader.readText()).optString("detail") }.getOrNull()
        }
        val detail = when {
            code == 503 && message?.contains("存储空间不足") == true ->
                "保存空间不足，请稍后再上传。原文件仍在你的设备上。"
            code == 429 -> "操作太快了，请稍等片刻再试。"
            message.isNullOrBlank() || message.startsWith("[") -> "这次没能完成，请稍后重试。"
            else -> message
        }
        return GardenHttpError(code, detail)
    }
}
