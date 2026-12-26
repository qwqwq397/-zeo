package com.example.iloveyou.viewmodel

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.R
import com.example.iloveyou.data.repository.Account
import com.example.iloveyou.data.repository.AuthSession
import com.example.iloveyou.data.repository.SecureStore
import com.example.iloveyou.data.repository.AccountRepository
import com.example.iloveyou.data.repository.ApiError
import com.example.iloveyou.data.repository.Relationship
import com.example.iloveyou.ui.components.MainTab
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.rows
import com.example.iloveyou.data.repository.words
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
    private val api = AccountRepository(application)
    private var token: AuthSession? = null
    private var continuity: GardenContinuity? = null
    private var previousId: Long? = null
    val canResume get() = token?.persistent == true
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
    private var currentTab by mutableStateOf(MainTab.Me)
    var tab: MainTab
        get() = currentTab
        set(value) {
            if (value == currentTab) return
            currentTab = value
            continuity?.remember(value, selectedId ?: previousId)
        }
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

    // Local hints are never enough to show an account. Wait for /me, even offline.
    fun verify() {
        if (loading || verifying && message == null) return
        if (token == null && !api.hasSavedSession()) return
        verifying = true
        message = null
        request = viewModelScope.launch {
            try {
                val active = token ?: api.restore()
                if (active == null) {
                    message = R.string.unlock_again
                    return@launch
                }
                token = active
                val firstLogin = account == null
                val user = api.me(active)
                if (!isActive || token !== active) return@launch
                if (firstLogin) {
                    if (!isDemo && active.persistent) {
                        val saved = GardenContinuity(getApplication(), viewModelScope, active, user.id)
                        if (resuming) {
                            val (lastTab, lastId) = saved.lastLocation()
                            if (!isActive || token !== active) return@launch
                            currentTab = lastTab ?: startTab ?: MainTab.Me
                            previousId = lastId
                        }
                        continuity = saved
                    }
                    resuming = false
                    gardenApi = GardenApi(user.id, active) { if (token === active) clear(R.string.expired) }
                }
                account = user
                verifying = false
                if (firstLogin || items.isEmpty()) loadRelationships() else refresh()
            } catch (e: IOException) {
                if (!isActive) return@launch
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
                if (!isActive || token !== active) return@launch
                items = result
                if (selected == null) {
                    selectedId = result.find { it.id == previousId }?.id ?: result.firstOrNull()?.id
                }
                previousId = null
                resumeSelection()
                refresh()
            } catch (e: IOException) {
                if (!isActive || token !== active) return@launch
                if (unauthorized(e)) clear(R.string.expired) else listError = errorText(e)
            } finally {
                if (isActive) loading = false
            }
        }
    }

    fun select(id: Long) {
        if (selectedId == id || items.none { it.id == id }) return
        selectedId = id
        resumeSelection()
        garden = null
        refresh()
    }

    private fun resumeSelection() {
        val saved = continuity ?: return
        val id = selectedId
        saved.remember(tab, id)
        if (!inputs.containsKey(id)) saved.chat(id)?.let { inputs[id] = ChatInput(it) }
    }

    fun flushDrafts() { continuity?.flush() }

    lateinit var gardenApi: GardenApi
        private set
    var myProfile by mutableStateOf<JSONObject?>(null)
        private set
    var garden by mutableStateOf<JSONObject?>(null)
        private set
    var gardenError by mutableStateOf<String?>(null)
        private set
    // Account history is shared. Unsent text, a selected conflict and tool consent
    // belong to just one relationship, even if a response arrives after a switch.
    private val inputs = mutableStateMapOf<Long?, ChatInput>()
    internal val chatInput get() = inputs[selectedId] ?: ChatInput()
    var chatDraft: String
        get() = chatInput.text
        set(value) {
            inputs[selectedId] = ChatInput(value)
            continuity?.type(selectedId, value)
        }
    internal fun typeChat(rid: Long?, value: String) {
        if (rid == selectedId && !sending) {
            inputs[rid] = chatInput.copy(text = value)
            continuity?.type(rid, value)
        }
    }
    internal var chatTools by mutableStateOf(emptySet<ChatTool>())
        private set
    internal fun chooseTool(rid: Long?, tool: ChatTool, momentId: Long? = null) {
        if (sending || rid != selectedId) return
        if (tool != ChatTool.Auto && (rid == null || tool !in chatTools)) return
        inputs[rid] = ChatInput(chatDraft, tool, momentId)
    }
    internal val conflicts get() = garden?.rows("moments").orEmpty()
        .filter { it.optString("kind") == "conflict" && it.optString("repair").isBlank() }
        .associateBy { it.optLong("id") }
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
    private var actionJob: Job? = null
    internal val agentDrafts = mutableStateMapOf<String, AgentDraft>()
    internal val savedSuggestions = mutableStateMapOf<String, Boolean>()
    internal var savingSuggestion by mutableStateOf<String?>(null)
        private set
    internal var suggestionError by mutableStateOf<Pair<String, String>?>(null)
        private set

    internal fun saveSuggestion(draft: AgentDraft, happened: Boolean) {
        if (savingSuggestion != null || sending || draft.id in savedSuggestions) return
        val original = chatHistory.firstNotNullOfOrNull { row ->
            row.agentDraft()?.takeIf { it.id == draft.id }
        } ?: return
        val targets = if (draft.tool == ChatTool.Repair) conflicts.keys else emptySet()
        if (original.copy(text = draft.text, title = draft.title, steps = draft.steps) != draft ||
            draft.tool !in chatTools || !draft.canSave(selectedId, targets, happened)) return
        val api = gardenApi
        val (path, body) = draft.write()
        savingSuggestion = draft.id
        suggestionError = null
        actionJob = viewModelScope.launch {
            try {
                api.post(path, body)
                savedSuggestions[draft.id] = true
                agentDrafts.remove(draft.id)
                if (draft.tool == ChatTool.Repair && selectedId == draft.rid) refresh()
            } catch (e: IOException) {
                suggestionError = draft.id to (e.message ?: "没收到保存结果，请重试")
                if (draft.tool == ChatTool.Repair && selectedId == draft.rid) refresh()
            } finally {
                if (isActive) savingSuggestion = null
            }
        }
    }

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

    fun chat(action: String = "read") {
        if (sending || (action != "read" && savingSuggestion != null)) return
        val rid = selectedId
        val input = chatInput
        if (action == "send") {
            val targets = if (input.tool == ChatTool.Repair) conflicts.keys else emptySet()
            if (!input.canSend(rid, chatTools, targets)) return
        }
        chatJob?.cancel()
        chatStatus = ""
        sending = action != "read"
        chatJob = viewModelScope.launch {
            try {
                if (action == "send") {
                    gardenApi.post("chat", input.body(rid, chatTools.isNotEmpty()))
                    if (inputs[rid] == input) {
                        inputs.remove(rid)
                        continuity?.sent(rid)
                    }
                }
                if (action == "clear") {
                    gardenApi.post("chat/clear")
                    chatHistory = emptyList()
                    clearSuggestions()
                }
                val response = gardenApi.get("chat")
                chatHistory = response.rows()
                provider = response.optString("provider")
                val available = response.words("tools")
                chatTools = ChatTool.entries.filter { it != ChatTool.Auto && it.wire in available }.toSet()
            } catch (e: IOException) {
                chatStatus = e.message ?: "连接失败，请重试"
            } finally {
                if (isActive) sending = false
            }
        }
    }

    private fun clearSuggestions() {
        agentDrafts.clear()
        savedSuggestions.clear()
        savingSuggestion = null
        suggestionError = null
    }

    fun logout() {
        val active = token
        clear(null)
        if (active == null) return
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
        api.clearSession(token)
        if (continuity != null) continuity?.clear()
        else if (!isDemo) SecureStore(getApplication()).removePrefix("draft.")
        continuity = null
        previousId = null
        resuming = false
        show(Entry.Welcome)
        chatJob?.cancel()
        gardenJob?.cancel()
        actionJob?.cancel()
        inputs.clear()
        clearSuggestions()
        chatTools = emptySet()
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

    private var resuming = api.hasSavedSession()
    init {
        if (resuming) verify()
    }

    private fun unauthorized(e: IOException) = e is ApiError && e.status == 401
    private fun errorText(e: IOException) = when ((e as? ApiError)?.status) {
        429 -> R.string.too_many_requests
        null -> R.string.unavailable
        else -> R.string.failed
    }
}
