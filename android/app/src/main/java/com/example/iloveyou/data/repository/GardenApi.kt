package com.example.iloveyou.data.repository

import com.example.iloveyou.BuildConfig
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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

class GardenApi(val userId: Long, private val token: String, private val expired: () -> Unit) {
    suspend fun get(path: String) = exchange(path) { readJson(it) }

    suspend fun post(path: String, body: JSONObject = JSONObject()): JSONObject =
        exchange(path, jsonBody(body), ::readJson)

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

    suspend fun upload(file: File, mime: String): Long = exchange("media", send = { connection ->
        connection.setRequestProperty("Content-Type", mime)
        connection.setFixedLengthStreamingMode(file.length())
        connection.outputStream.use { output ->
            file.inputStream().use { it.copyTo(output, 65536) }
        }
    }) { readJson(it).getLong("id") }

    suspend fun download(id: Long, file: File) {
        val context = currentCoroutineContext()
        exchange("media/$id") { connection ->
            file.outputStream().use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        context.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
        }
    }

    // MediaDataSource calls synchronously on a worker. Never consume a full
    // response if the server or an intermediary ignores the Range header.
    internal fun mediaRange(
        id: Long, start: Long, count: Int, onConnect: (HttpURLConnection) -> Unit
    ): Pair<Long, ByteArray> {
        val connection = authorizedConnection("media/$id")
        try {
            val end = start + count - 1
            connection.readTimeout = 5000
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("Range", "bytes=$start-$end")
            onConnect(connection)
            val status = connection.responseCode
            if (status == 401) {
                android.os.Handler(android.os.Looper.getMainLooper()).post { expired() }
                throw IOException("登录已过期")
            }
            if (status != HttpURLConnection.HTTP_PARTIAL) throw IOException("暂时无法预览短片")
            val range = connection.getHeaderField("Content-Range").orEmpty()
            val total = range.substringAfter('/').toLongOrNull() ?: throw IOException("短片长度无效")
            val last = minOf(end, total - 1)
            if (total <= start || range != "bytes $start-$last/$total") throw IOException("短片分段无效")
            val data = ByteArray((last - start + 1).toInt())
            DataInputStream(connection.inputStream).use { it.readFully(data) }
            return total to data
        } finally {
            connection.disconnect()
        }
    }

    private fun authorizedConnection(path: String): HttpURLConnection {
        val url = URL(BuildConfig.API_BASE + "/api/v1/" + path)
        return (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = if (path.startsWith("film/")) 120000 else 45000
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Authorization", "Bearer $token")
        }
    }

    private fun readJson(connection: HttpURLConnection): JSONObject =
        if (connection.responseCode == 204) JSONObject()
        else JSONObject(connection.inputStream.bufferedReader().use { it.readText() })

    private suspend fun <T> exchange(
        path: String,
        send: ((HttpURLConnection) -> Unit)? = null,
        receive: (HttpURLConnection) -> T
    ): T = withContext(Dispatchers.IO) {
        val connection = authorizedConnection(path)
        try {
            if (send != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                send(connection)
            }
            val code = connection.responseCode
            if (code == 401) {
                withContext(Dispatchers.Main) { expired() }
                throw IOException("登录已过期")
            }
            if (code !in 200..299) {
                val message = connection.errorStream?.bufferedReader()?.use { reader ->
                    runCatching { JSONObject(reader.readText()).optString("detail") }.getOrNull()
                }
                throw IOException(message?.takeIf { it.isNotBlank() } ?: "请求失败，请稍后重试")
            }
            receive(connection)
        } catch (e: java.net.SocketTimeoutException) {
            throw IOException("等待超时，请检查网络后重试", e)
        } catch (e: java.net.ConnectException) {
            throw IOException("无法连接梅间，请检查本机服务", e)
        } catch (e: JSONException) {
            throw IOException("暂时无法读取数据，请稍后重试", e)
        } finally {
            connection.disconnect()
        }
    }
}
