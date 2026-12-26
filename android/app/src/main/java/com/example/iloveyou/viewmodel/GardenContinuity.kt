package com.example.iloveyou.viewmodel

import android.content.Context
import com.example.iloveyou.data.repository.AuthSession
import com.example.iloveyou.data.repository.SecureStore
import com.example.iloveyou.ui.components.MainTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A single verified account owns these device-only hints. Never persist tool consent. */
internal class GardenContinuity(
    context: Context,
    private val scope: CoroutineScope,
    private val session: AuthSession,
    userId: Long
) {
    private val store = SecureStore(context)
    private val prefix = "draft.$userId."
    private val location = prefix + "nav"
    private val pending = mutableMapOf<String, Save>()
    private class Save(val text: String) {
        @Volatile var valid = true
        var job: Job? = null
    }

    suspend fun lastLocation(): Pair<MainTab?, Long?> = withContext(Dispatchers.IO) {
        val saved = store.read(location).orEmpty().split('/')
        MainTab.entries.find { it.name == saved.first() } to saved.getOrNull(1)?.toLongOrNull()
    }

    fun remember(tab: MainTab, id: Long?) = enqueue(location, tab.name + "/" + (id ?: ""), 0)
    private fun chatKey(id: Long?) = prefix + "chat." + (id ?: 0)
    fun chat(id: Long?) = pending[chatKey(id)]?.text ?: store.read(chatKey(id))
    fun type(id: Long?, text: String) = enqueue(chatKey(id), text, 300)
    fun sent(id: Long?) {
        val key = chatKey(id)
        cancel(key)
        store.removeIf(key) { session.sessionActive }
    }

    private fun cancel(key: String) {
        pending.remove(key)?.let { it.valid = false; it.job?.cancel() }
    }

    private fun write(key: String, save: Save): Boolean {
        val allowed = { session.sessionActive && session.persistent && save.valid }
        return if (save.text.isEmpty()) store.removeIf(key, allowed)
        else store.writeIf(key, save.text, allowed)
    }

    private fun enqueue(key: String, text: String, wait: Long) {
        cancel(key)
        val save = Save(text)
        pending[key] = save
        save.job = scope.launch {
            delay(wait)
            val saved = withContext(Dispatchers.IO) { write(key, save) }
            if (saved && pending[key] === save) pending.remove(key)
        }
    }

    // Finish just the last uncommitted edits before Android can reclaim the process.
    fun flush() {
        pending.keys.toList().forEach { key ->
            val save = pending.getValue(key)
            if (write(key, save)) cancel(key)
        }
    }

    fun clear() {
        pending.keys.toList().forEach(::cancel)
        store.removePrefix(prefix)
    }
}
