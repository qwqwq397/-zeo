package com.example.iloveyou.viewmodel

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.R
import com.example.iloveyou.data.repository.Account
import com.example.iloveyou.data.repository.AccountRepository
import com.example.iloveyou.data.repository.ApiError
import com.example.iloveyou.data.repository.Relationship
import com.example.iloveyou.ui.components.MainTab
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.rows
import org.json.JSONObject
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

enum class Entry { Welcome, Register, Login }

private class DeviceSwitch(
    private val preferences: SharedPreferences,
    private val key: String,
    fallback: Boolean
) : ReadWriteProperty<Any?, Boolean> {
    private var value by mutableStateOf(preferences.getBoolean(key, fallback))
    override fun getValue(thisRef: Any?, property: KProperty<*>) = value
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
        this.value = value
        preferences.edit().putBoolean(key, value).apply()
    }
}

internal fun betaRegistrationError(username: String, password: String): Int? {
    val name = username.trim()
    return when {
        name.codePointCount(0, name.length) !in 1..32 -> R.string.username_length
        password.isBlank() || password.codePointCount(0, password.length) !in 8..128 -> R.string.password_length
        else -> null
    }
}

class SessionViewModel(application: Application) : AndroidViewModel(application) {
    private val api = AccountRepository()
    private var token: String? = null
    private var request: Job? = null

    var entry by mutableStateOf(Entry.Welcome)
        private set
    var username by mutableStateOf("")
        private set
    var password by mutableStateOf("")
        private set
    var confirmation by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<Int?>(null)
        private set
    var account by mutableStateOf<Account?>(null)
        private set
    var isDemo by mutableStateOf(false)
        private set
    // Device preferences are intentionally separate from credentials and user content.
    private val preferences = application.getSharedPreferences("garden_display", Context.MODE_PRIVATE)
    var night by DeviceSwitch(preferences, "night", false)
    var breeze by DeviceSwitch(preferences, "breeze", true)
    var reduceMotion by DeviceSwitch(preferences, "reduceMotion", false)
    var protectScreen by DeviceSwitch(preferences, "protectScreen", false)
    var startTab by mutableStateOf(preferences.getString("startTab", null)?.let { name ->
        MainTab.entries.find { it.name == name }
    })
        private set

    fun chooseStartTab(next: MainTab?) {
        startTab = next
        preferences.edit().putString("startTab", next?.name).apply()
    }
    val displayName get() = if (isDemo) "阿梨" else account?.username.orEmpty()
    var tab by mutableStateOf(MainTab.Me)
    var items by mutableStateOf<List<Relationship>>(emptyList())
        private set
    var selectedId by mutableStateOf<Long?>(null)
        private set
    val selected get() = items.find { it.id == selectedId }
    var loading by mutableStateOf(false)
        private set
    var listError by mutableStateOf<Int?>(null)
        private set
    var verifying by mutableStateOf(false)
        private set

    fun edit(
        username: String = this.username,
        password: String = this.password,
        confirmation: String = this.confirmation
    ) {
        if (busy) return
        this.username = username
        this.password = password
        this.confirmation = confirmation
        message = null
    }

    fun show(page: Entry) {
        request?.cancel()
        busy = false
        entry = page
        message = null
        username = ""
        password = ""
        confirmation = ""
    }

    fun permissionDenied() {
        message = R.string.local_permission
    }

    fun submit(demo: Boolean = false, requestAccess: (() -> Unit)? = null) {
        if (busy || (!demo && entry == Entry.Welcome) || account != null) return
        val register = entry == Entry.Register
        val validation = if (!demo && register && BuildConfig.BUILD_TYPE == "beta")
            betaRegistrationError(username, password) else null
        message = when {
            demo -> null
            validation != null -> validation
            username.isBlank() || password.isEmpty() || (register && confirmation.isEmpty()) ->
                R.string.required
            register && password != confirmation -> R.string.mismatch
            else -> null
        }
        if (message != null) return
        if (requestAccess != null) {
            requestAccess()
            return
        }
        busy = true
        request = viewModelScope.launch {
            try {
                token = if (demo) api.demo() else api.authenticate(register, username.trim(), password)
                isDemo = demo
                tab = startTab ?: if (demo) MainTab.Plant else MainTab.Me
                username = ""
                password = ""
                confirmation = ""
                entry = Entry.Welcome
                verify()
            } catch (e: IOException) {
                message = when ((e as? ApiError)?.status) {
                    409 -> R.string.duplicate
                    401 -> R.string.incorrect
                    422 -> R.string.required
                    else -> errorText(e)
                }
            } finally {
                if (isActive) busy = false
            }
        }
    }

    // Only an in-memory session verified by /me can open the main screen.
    fun verify() {
        val active = token ?: return
        if (loading || verifying && message == null) return
        verifying = true
        message = null
        request = viewModelScope.launch {
            try {
                val firstLogin = account == null
                val user = api.me(active)
                if (token != active) return@launch
                account = user
                if (firstLogin) {
                    gardenApi = GardenApi(user.id, active) { if (token == active) clear(R.string.expired) }
                }
                verifying = false
                if (firstLogin || items.isEmpty()) loadRelationships() else refresh()
            } catch (e: IOException) {
                if (unauthorized(e)) clear(R.string.expired)
                else if (account == null) message = errorText(e)
                else verifying = false
            }
        }
    }

    fun loadRelationships() {
        val active = token ?: return
        if (loading || verifying) return
        loading = true
        listError = null
        request = viewModelScope.launch {
            try {
                val result = api.relationships(active)
                items = result
                if (selected == null) selectedId = result.firstOrNull()?.id
                refresh()
            } catch (e: IOException) {
                if (unauthorized(e)) clear(R.string.expired) else listError = errorText(e)
            } finally {
                if (isActive) loading = false
            }
        }
    }

    fun select(id: Long) {
        if (selectedId == id || items.none { it.id == id }) return
        selectedId = id
        garden = null
        refresh()
    }

    lateinit var gardenApi: GardenApi
        private set
    var myProfile by mutableStateOf<JSONObject?>(null)
        private set
    var garden by mutableStateOf<JSONObject?>(null)
        private set
    var gardenError by mutableStateOf<String?>(null)
        private set
    var chatDraft by mutableStateOf("")
    var chatHistory by mutableStateOf<List<JSONObject>>(emptyList())
        private set
    var chatStatus by mutableStateOf("")
        private set
    var provider by mutableStateOf("")
        private set
    var sending by mutableStateOf(false)
        private set
    private var chatJob: Job? = null
    private var gardenJob: Job? = null

    fun refresh() {
        if (account == null) return
        val id = selectedId
        gardenJob?.cancel()
        gardenError = null
        gardenJob = viewModelScope.launch {
            try {
                if (id == null) myProfile = gardenApi.get("profiles/0")
                else {
                    val data = gardenApi.get("garden/$id")
                    myProfile = data.optJSONObject("me") ?: JSONObject()
                    garden = data
                }
            } catch (e: IOException) {
                gardenError = e.message
            }
        }
    }

    suspend fun updatePortrait(id: Long, body: JSONObject) {
        val saved = gardenApi.post("profiles/$id", body)
        if (id == 0L) myProfile = saved
        if (id == 0L || id == selectedId) {
            garden = garden?.let { JSONObject(it.toString()).put(if (id == 0L) "me" else "you", saved) }
        }
        refresh()
    }

    suspend fun addPerson(name: String, kind: String) {
        val result = gardenApi.post("relationships",
            JSONObject().put("display_name", name.trim()).put("kind", kind))
        val new = Relationship(result.getLong("id"), name.trim(), kind)
        items = items + new
        select(new.id)
    }

    fun chat(action: String = "read", prompt: String = chatDraft) {
        if (sending || action == "send" && prompt.isBlank()) return
        chatJob?.cancel()
        chatStatus = ""
        sending = action != "read"
        chatJob = viewModelScope.launch {
            try {
                if (action == "send") {
                    gardenApi.post("chat", JSONObject().put("text", prompt.trim()))
                    if (chatDraft == prompt) chatDraft = ""
                }
                if (action == "clear") gardenApi.post("chat/clear")
                val response = gardenApi.get("chat")
                chatHistory = response.rows()
                provider = response.optString("provider")
            } catch (e: IOException) {
                chatStatus = e.message ?: "连接失败，请重试"
            } finally {
                if (isActive) sending = false
            }
        }
    }

    fun logout() {
        val active = token ?: return
        clear(null)
        busy = true
        request = viewModelScope.launch {
            try {
                api.logout(active)
            } catch (e: IOException) {
                if (!unauthorized(e)) message = R.string.offline_logout
            } finally {
                busy = false
            }
        }
    }

    private fun clear(notice: Int?) {
        show(Entry.Welcome)
        chatJob?.cancel()
        gardenJob?.cancel()
        chatDraft = ""
        chatStatus = ""
        chatHistory = emptyList()
        provider = ""
        sending = false
        garden = null
        myProfile = null
        gardenError = null
        token = null
        account = null
        tab = MainTab.Me
        isDemo = false
        items = emptyList()
        selectedId = null
        verifying = false
        loading = false
        listError = null
        message = notice
    }

    private fun unauthorized(e: IOException) = e is ApiError && e.status == 401
    private fun errorText(e: IOException) = when ((e as? ApiError)?.status) {
        429 -> R.string.too_many_requests
        null -> R.string.unavailable
        else -> R.string.failed
    }
}
