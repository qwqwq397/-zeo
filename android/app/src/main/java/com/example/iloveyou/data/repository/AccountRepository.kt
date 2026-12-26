package com.example.iloveyou.data.repository

import com.example.iloveyou.BuildConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

data class Account(val id: Long, val username: String)
data class Relationship(val id: Long, val name: String, val kind: String)
class ApiError(val status: Int) : IOException()

class AccountRepository {
    suspend fun authenticate(register: Boolean, username: String, password: String): String {
        val operation = if (register) "register" else "login"
        val body = JSONObject().put("username", username).put("password", password)
        return request("auth/$operation", body = body) { getString("token") }
    }

    suspend fun demo() = request("demo", body = JSONObject()) { getString("token") }

    suspend fun me(token: String) = request("auth/me", token) {
        Account(getLong("id"), getString("username"))
    }

    suspend fun relationships(token: String) = request("relationships", token) {
        val items = getJSONArray("items")
        List(items.length()) { i ->
            val row = items.getJSONObject(i)
            Relationship(row.getLong("id"), row.getString("display_name"), row.getString("kind"))
        }
    }

    suspend fun logout(token: String) = request("auth/logout", token, JSONObject()) { Unit }

    private suspend fun <T> request(
        path: String,
        token: String? = null,
        body: JSONObject? = null,
        decode: JSONObject.() -> T
    ): T = withContext(Dispatchers.IO) {
        val url = URL("${BuildConfig.API_BASE}/api/v1/$path")
        val connection = url.openConnection() as HttpURLConnection
        try {
            with(connection) {
                connectTimeout = 4000
                readTimeout = 8000
                instanceFollowRedirects = false
                useCaches = false
                token?.let { setRequestProperty("Authorization", "Bearer $it") }
                if (body != null) {
                    val bytes = body.toString().toByteArray()
                    requestMethod = "POST"
                    doOutput = true
                    setFixedLengthStreamingMode(bytes.size)
                    setRequestProperty("Content-Type", "application/json")
                    outputStream.use { it.write(bytes) }
                }
                val status = responseCode
                if (status !in 200..299) throw ApiError(status)
                val json = if (status == 204) JSONObject() else {
                    JSONObject(inputStream.bufferedReader().use { it.readText() })
                }
                json.decode()
            }
        } catch (_: JSONException) {
            throw ApiError(502)
        } finally {
            connection.disconnect()
        }
    }
}
