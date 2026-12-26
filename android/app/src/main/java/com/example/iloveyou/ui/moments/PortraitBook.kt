package com.example.iloveyou.ui.moments

import androidx.compose.runtime.*
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.GardenHttpError
import com.example.iloveyou.data.repository.rows
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.json.JSONObject

internal data class PortraitSource(
    val mid: Long, val media: Long, val date: String, val caption: String
) {
    companion object {
        fun read(note: JSONObject): PortraitSource {
            if (note.optString("media_type") != "image" || note.optLong("media_id") <= 0L) {
                throw IOException("这条点滴没有可用的照片")
            }
            return PortraitSource(
                note.getLong("id"), note.getLong("media_id"),
                momentTime(note.getString("created_at")).take(10).replace('.', '-'),
                note.optString("text").take(100)
            )
        }
    }
}

internal data class PortraitTake(
    val id: String, val mid: Long, val media: Long, val day: String,
    val state: String, val sample: Boolean, val frame: PortraitFrame, val error: String,
    val phase: String = ""
) {
    val waiting get() = state == "queued" || state == "processing"
    val saved get() = state == "saved"
    val label get() = when (day.length) {
        4 -> day + " 年"
        10 -> day.replace('-', '.')
        else -> "日期待确认"
    }
    val progress get() = when (state) {
        "queued" -> "正在排队"
        "processing" -> if (sample) "正在准备示例" else when (phase) {
            "submitting" -> "正在提交给腾讯云"
            "generating" -> "正在生成立体人物形象"
            "downloading" -> "正在加载立体形象"
            "uncertain" -> "等待确认受理状态"
            else -> "正在生成"
        }
        "preview" -> "等待确认"
        "failed" -> if (phase == "uncertain") "受理状态待核实" else "制作未完成"
        "expired" -> "预览已过期"
        else -> "已收藏"
    }

    companion object {
        fun read(item: JSONObject): PortraitTake {
            val crop = item.getJSONObject("frame")
            return PortraitTake(
                item.getString("id"), item.getLong("moment_id"), item.getLong("media_id"),
                item.getString("captured_on"), item.getString("state"), item.getBoolean("sample"),
                PortraitFrame(crop.getInt("rotation"), crop.getDouble("left").toFloat(),
                    crop.getDouble("top").toFloat(), crop.getDouble("right").toFloat(),
                    crop.getDouble("bottom").toFloat()), item.optString("error"), item.optString("phase")
            )
        }
    }
}

internal enum class PortraitPage { Timeline, Choose, Compose, Task }

/** Scoped to one login, relationship and dialog. Only the backend retains work in progress. */
internal class PortraitBook(val api: GardenApi, val rid: Long, private val entry: Long?) {
    private val root = "relationships/$rid/portraits"
    private var initial = true
    private var request = UUID.randomUUID().toString()

    var page by mutableStateOf(PortraitPage.Timeline)
        private set
    var title by mutableStateOf("")
        private set
    private var mode by mutableStateOf("disabled")
    val sample get() = mode == "sample" && (BuildConfig.DEBUG || BuildConfig.BUILD_TYPE == "beta")
    val hunyuan get() = mode == "hunyuan"
    var remaining by mutableIntStateOf(0)
        private set
    var paidContinuation by mutableStateOf(false)
        private set
    val canStart get() = (sample || (hunyuan && (remaining > 0 || paidContinuation))) &&
        entries.none { it.waiting }
    var ready by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var entries by mutableStateOf(emptyList<PortraitTake>())
        private set
    var selected by mutableStateOf<String?>(null)
    var taskId by mutableStateOf<String?>(null)
        private set
    var source by mutableStateOf<PortraitSource?>(null)
        private set
    var frame by mutableStateOf(PortraitFrame())
        private set
    var day by mutableStateOf("")
        private set
    val saved get() = entries.filter { it.saved }
    val pending get() = entries.filterNot { it.saved }
    val task get() = pending.firstOrNull { it.id == taskId }

    fun pause() {
        ready = false
        entries = emptyList()
        error = null
    }

    // All writes are serialized on the UI dispatcher. A lost response can be retried
    // with the same client id until the user actually changes the composition.
    fun run(scope: CoroutineScope, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                block()
            } catch (e: Exception) {
                if (e is GardenHttpError && e.status == 404) {
                    entries = emptyList()
                    ready = false
                    home()
                }
                error = e.messageForUser("暂时无法读取档案，请稍后重试")
            } finally {
                busy = false
            }
        }
    }

    suspend fun refresh() {
        val data = api.get(root)
        currentCoroutineContext().ensureActive()
        mode = data.optString("mode")
        paidContinuation = hunyuan && data.optBoolean("paid_continuation", false)
        remaining = data.optInt("remaining", 0).coerceAtLeast(0)
        title = data.optString("name")
        entries = data.rows().map { PortraitTake.read(it) }.filter { it.sample == sample }
        if (page == PortraitPage.Task && task == null) home()
        if (selected == null || saved.none { it.id == selected }) selected = saved.firstOrNull()?.id
        if (initial && entry != null) {
            val waiting = pending.firstOrNull { it.mid == entry }
            val record = saved.firstOrNull { it.mid == entry }
            when {
                waiting != null -> showTask(waiting)
                record != null -> selected = record.id
                else -> edit(entry)
            }
        } else if (page == PortraitPage.Compose) {
            val before = source
            val pendingItem = pending.firstOrNull { it.mid == before?.mid }
            if (pendingItem != null) {
                showTask(pendingItem)
            } else if (before != null && photo(before.mid).media != before.media) {
                home()
                error = "原帖照片已改变，请重新选取"
            }
        }
        initial = false
        ready = true
    }

    fun home() {
        page = PortraitPage.Timeline
        taskId = null
        source = null
        error = null
    }

    fun choose() {
        page = PortraitPage.Choose
        error = null
    }

    fun showTask(item: PortraitTake) {
        taskId = item.id
        page = PortraitPage.Task
        error = null
    }

    private suspend fun photo(mid: Long): PortraitSource =
        PortraitSource.read(api.get("relationships/$rid/moments/$mid"))

    suspend fun edit(mid: Long, again: PortraitTake? = null) {
        val current = pending.firstOrNull { it.mid == mid }
        if (current != null) {
            showTask(current)
            return
        }
        val original = photo(mid)
        val last = again ?: saved.firstOrNull { it.mid == mid }
        source = original
        day = last?.day ?: original.date
        frame = last?.frame ?: PortraitFrame()
        request = UUID.randomUUID().toString()
        page = PortraitPage.Compose
    }

    fun reframe(value: PortraitFrame) {
        if (frame == value) return
        frame = value
        request = UUID.randomUUID().toString()
    }

    fun date(value: String) {
        if (day == value) return
        day = value
        request = UUID.randomUUID().toString()
    }

    suspend fun start(authorized: Boolean) {
        val note = source ?: return
        if (!ready || !canStart || !portraitDateValid(day) || (hunyuan && !authorized)) return
        val crop = JSONObject().put("rotation", frame.rotation)
            .put("left", frame.left.toDouble()).put("top", frame.top.toDouble())
            .put("right", frame.right.toDouble()).put("bottom", frame.bottom.toDouble())
        val body = JSONObject().put("client_id", request).put("captured_on", day)
            .put("moment_id", note.mid).put("media_id", note.media).put("frame", crop)
        if (hunyuan) body.put("consent", if (paidContinuation) "hy-3d-3.6-flash-paid-v2" else "hy-3d-3.6-flash-v1")
        val result = try {
            PortraitTake.read(api.post(root, body)).also {
                if (it.sample != sample || it.mid != note.mid || it.media != note.media) {
                    throw IOException("任务返回的照片或生成方式与选择不符，请重新读取")
                }
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            // An interrupted POST may already have started a billable job. Reconcile by
            // GET before enabling the form again, retaining this composition's client_id.
            if (hunyuan) {
                // A different account can claim the last slot while the dialog is open.
                // A rejected POST never triggers another POST. Reconcile the timeline
                // and keep the user's crop unless this photo already has a task.
                if (e is GardenHttpError && (e.status == 409 || e.status == 429)) {
                    refresh()
                    if (page != PortraitPage.Compose || !canStart) return
                    throw e
                }
                ready = false
                if (e !is GardenHttpError || e.status >= 500 || e.status == 408) {
                    throw IOException("暂时无法确认提交结果，请先重新读取档案，避免重复消耗额度。", e)
                }
            }
            throw e
        }
        if (hunyuan) remaining = (remaining - 1).coerceAtLeast(0)
        source = null
        entries = listOf(result) + entries.filterNot { it.id == result.id }
        if (result.saved) {
            selected = result.id
            home()
        } else showTask(result)
    }

    suspend fun poll(item: PortraitTake) {
        var latest = item
        while (latest.waiting && !busy) {
            delay(if (item.sample) 950L else 3_000L)
            if (busy || entries.none { it.id == item.id }) return
            latest = PortraitTake.read(api.get("$root/${item.id}"))
            currentCoroutineContext().ensureActive()
            if (busy || entries.none { it.id == item.id }) return
            entries = entries.map { if (it.id == item.id) latest else it }
        }
    }

    suspend fun save(item: PortraitTake) {
        if (item.state != "preview") return
        val record = PortraitTake.read(api.post("$root/${item.id}/save"))
        entries = (entries.filterNot { it.mid == record.mid } + record)
            .sortedWith(compareByDescending<PortraitTake> { it.day }.thenByDescending { it.mid })
        selected = record.id
        home()
    }

    suspend fun forget(item: PortraitTake, editAgain: Boolean = false) {
        val action = if (item.saved) "delete" else "discard"
        api.post("$root/${item.id}/$action")
        entries = entries.filterNot { it.id == item.id || (item.saved && it.mid == item.mid) }
        if (selected == item.id) selected = saved.firstOrNull()?.id
        home()
        // A queued job cancelled before upload can return its local reservation.
        if (!item.sample) refresh()
        if (editAgain && canStart) edit(item.mid, item)
    }
}
