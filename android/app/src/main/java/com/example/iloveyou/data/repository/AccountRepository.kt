package com.example.iloveyou.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.iloveyou.BuildConfig
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.WeakHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

data class Account(val id: Long, val username: String)
data class Relationship(val id: Long, val name: String, val kind: String)
class ApiError(val status: Int) : IOException()

// Concurrent activities using the same private file must share rotation and logout.
private class LoginSlot {
    var generation = 0L
    var current: AuthSession? = null
    companion object {
        private val slots = WeakHashMap<SharedPreferences, WeakReference<LoginSlot>>()
        fun forStore(prefs: SharedPreferences?): LoginSlot = synchronized(slots) {
            if (prefs == null) return LoginSlot()
            slots[prefs]?.get() ?: LoginSlot().also { slots[prefs] = WeakReference(it) }
        }
    }
}

private fun JSONObject.credential(demo: Boolean = false): Credentials {
    val id = getJSONObject("user").getLong("id")
    val token = getString("token")
    val refresh = if (demo || isNull("refresh_token")) null else getString("refresh_token")
    if (id <= 0 || token.isBlank() || refresh?.isBlank() == true) throw ApiError(502)
    return Credentials(token, refresh, id)
}

private fun Credentials.refreshBody() = JSONObject().put("refresh_token", refresh).also {
    if (requestId != null) it.put("request_id", requestId)
}

class AccountRepository(context: Context) {
    private val store = SecureStore(context)
    private val slot = LoginSlot.forStore(store.preferences)
    private val key = "auth.v1@${BuildConfig.API_BASE}"

    fun hasSavedSession(): Boolean = store.has(key)

    // Only restore a credential. The caller must verify /me before rendering an account.
    suspend fun restore(): AuthSession? = withContext(Dispatchers.IO) {
        synchronized(slot) {
            slot.current?.takeIf { it.sessionActive && it.persistent }?.let { return@synchronized it }
            val text = store.read(key) ?: return@synchronized null
            val grant = try {
                val json = JSONObject(text)
                Credentials(json.getString("access"), json.getString("refresh_token"),
                    json.getLong("id"), if (json.isNull("request_id")) null else json.getString("request_id"))
            } catch (_: JSONException) {
                return@synchronized null
            }
            if (grant.access.isBlank() || grant.refresh.isNullOrBlank() || (grant.userId ?: 0L) <= 0L)
                return@synchronized null
            session(grant, true)
        }
    }

    private fun save(grant: Credentials): Boolean = store.write(key,
        grant.refreshBody().put("access", grant.access).put("id", grant.userId).toString())

    private fun session(grant: Credentials, persistent: Boolean): AuthSession {
        val active = AuthSession(slot, grant, persistent, ::save, { pending ->
            request("auth/refresh", body = pending.refreshBody()) { credential() }
        }, { store.remove(key) })
        slot.current = active
        return active
    }

    suspend fun authenticate(register: Boolean, username: String, password: String): AuthSession {
        val operation = if (register) "register" else "login"
        val body = JSONObject().put("username", username).put("password", password).put("persistent", true)
        return signIn("auth/$operation", body, false)
    }

    suspend fun demo(): AuthSession = signIn("demo", JSONObject(), true)

    private suspend fun signIn(path: String, body: JSONObject, demo: Boolean): AuthSession {
        val generation = synchronized(slot) { ++slot.generation }
        var installed: AuthSession? = null
        try {
            return withContext(Dispatchers.IO) {
                val grant = request(path, body = body) { credential(demo) }
                val context = currentCoroutineContext()
                synchronized(slot) {
                    context.ensureActive()
                    if (generation != slot.generation) throw CancellationException("已切换账号")
                    slot.current?.close()
                    val saved = grant.refresh != null && save(grant)
                    if (!saved) store.remove(key)
                    session(grant, saved).also { installed = it }
                }
            }
        } catch (e: CancellationException) {
            // A back press may cancel delivery after IO already committed.
            installed?.let { clearSession(it) }
            throw e
        }
    }

    suspend fun me(token: AuthSession): Account = withContext(Dispatchers.IO) {
        token.authorized { access ->
            request("auth/me", access) {
                val id = getLong("id")
                if (token.userId != id) throw ApiError(502)
                Account(id, getString("username"))
            }
        }
    }

    suspend fun relationships(token: AuthSession): List<Relationship> = withContext(Dispatchers.IO) {
        token.authorized { access ->
            request("relationships", access) {
                val items = getJSONArray("items")
                List(items.length()) { i ->
                    val row = items.getJSONObject(i)
                    Relationship(row.getLong("id"), row.getString("display_name"), row.getString("kind"))
                }
            }
        }
    }

    // Invalidate writers synchronously. An old callback may never remove a newer login.
    fun clearSession(token: AuthSession?) {
        synchronized(slot) {
            if (token != null && token !== slot.current) return
            slot.generation++
            slot.current?.close()
            slot.current = null
            store.remove(key)
        }
    }

    suspend fun logout(token: AuthSession) {
        clearSession(token)
        val grant = token.takeRevocation() ?: return
        withContext(Dispatchers.IO) {
            if (grant.refresh == null) request("auth/logout", grant.access, JSONObject()) { Unit }
            else request("auth/revoke", body = grant.refreshBody()) { Unit }
        }
    }

    private fun <T> request(
        path: String, token: String? = null, body: JSONObject? = null, decode: JSONObject.() -> T
    ): T {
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
                val json = if (status == 204) JSONObject() else
                    JSONObject(inputStream.bufferedReader().use { it.readText() })
                return json.decode()
            }
        } catch (_: JSONException) {
            throw ApiError(502)
        } finally {
            connection.disconnect()
        }
    }
}
