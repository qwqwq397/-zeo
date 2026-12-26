package com.example.iloveyou.ui.moments

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.SecureStore
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// Keep no attachment path, URI, upload receipt or generated suggestion in the durable draft.
@Serializable
internal data class MomentTextDraft(
    val owner: String,
    val clientId: String,
    val kind: String,
    val text: String,
    val need: String,
    val reselect: Boolean
) {
    fun encode() = Json.encodeToString(this)

    fun restore() = MomentDraft(Mood.entries.first { it.key == kind }, owner).also {
        it.clientId = clientId
        it.text = text
        it.need = need
        it.attachmentMissing = reselect
    }

    companion object {
        fun key(userId: Long, rid: Long) = "draft.$userId.moment.$rid"

        fun decode(raw: String?, owner: String): MomentTextDraft? {
            if (raw == null) return null
            return runCatching {
                Json.decodeFromString<MomentTextDraft>(raw).takeIf { saved ->
                    saved.owner == owner && saved.text.length <= 6000 && saved.need.length <= 1000 &&
                        (saved.text.isNotBlank() || saved.need.isNotBlank()) &&
                        Mood.entries.any { it.key == saved.kind } &&
                        UUID.fromString(saved.clientId).toString() == saved.clientId
                }
            }.getOrNull()
        }

        fun capture(draft: MomentDraft): MomentTextDraft? {
            if (draft.text.isBlank() && draft.need.isBlank()) return null
            return MomentTextDraft(draft.owner, draft.clientId, draft.mood.key, draft.text, draft.need,
                draft.media != null || draft.attachmentMissing)
        }
    }
}

internal class MomentDraftSlot(
    private val api: GardenApi, rid: Long, private val store: SecureStore
) {
    private val owner = "${api.userId}-$rid"
    private val key = MomentTextDraft.key(api.userId, rid)
    private val revision = AtomicLong()
    private var pending = false
    var loaded by mutableStateOf(false)
        private set
    var saved by mutableStateOf<MomentTextDraft?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    suspend fun load() {
        saved = withContext(Dispatchers.IO) {
            MomentTextDraft.decode(store.read(key), owner)
        }
        loaded = true
    }

    private fun write(value: MomentTextDraft?, version: Long): Boolean {
        // Checked under the store lock. A pending write cannot undo a discard or logout.
        val active = { api.sessionActive && revision.get() == version }
        return if (value == null) store.removeIf(key, active)
        else store.writeIf(key, value.encode(), active)
    }

    private fun record(value: MomentTextDraft?, version: Long, ok: Boolean): Boolean {
        if (revision.get() != version) return false
        pending = false
        failed = !ok
        if (ok) saved = value
        return ok
    }

    suspend fun autosave(value: MomentTextDraft?) {
        if (value == saved && !pending && !failed) return
        pending = true
        val version = revision.incrementAndGet()
        if (value != null) delay(300)
        if (version != revision.get()) return
        val ok = withContext(Dispatchers.IO) { write(value, version) }
        record(value, version, ok)
    }

    // Pause and final user actions must finish before the Activity can be torn down.
    fun flush(value: MomentTextDraft?): Boolean {
        if (value == saved && !pending && !failed) return true
        val version = revision.incrementAndGet()
        return record(value, version, write(value, version))
    }
}

@Composable
internal fun rememberDraftSlot(api: GardenApi, rid: Long, enabled: Boolean): MomentDraftSlot? {
    if (!enabled) return null
    val context = LocalContext.current.applicationContext
    val slot = remember(api, rid) { MomentDraftSlot(api, rid, SecureStore(context)) }
    LaunchedEffect(slot) { slot.load() }
    return slot
}

@Composable
internal fun AutoSaveMoment(slot: MomentDraftSlot, draft: MomentDraft) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val value = MomentTextDraft.capture(draft)
    LaunchedEffect(slot, value, draft.closed) {
        if (!draft.closed && value == MomentTextDraft.capture(draft)) slot.autosave(value)
    }
    DisposableEffect(slot, draft, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (!draft.closed && event == Lifecycle.Event.ON_PAUSE) {
                slot.flush(MomentTextDraft.capture(draft))
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}
