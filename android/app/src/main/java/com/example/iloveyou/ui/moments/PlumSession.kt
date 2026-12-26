package com.example.iloveyou.ui.moments

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.GardenHttpError
import com.example.iloveyou.data.repository.Relationship
import com.example.iloveyou.data.repository.rows
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject

// Rotation may recreate the dialog during an upload or in the document picker.
// Hold a single private editing session, never an Activity or login token on disk.
internal class PlumOwner : ViewModel() {
    private var current: PlumSession? = null

    fun open(context: Context, api: GardenApi, person: Relationship, video: JSONObject): PlumSession {
        current?.let {
            if (it.api === api && it.person.id == person.id && it.mid == video.getLong("id")) return it
            it.close()
        }
        return PlumSession(context.applicationContext, api, person, video).also { current = it }
    }

    fun release(session: PlumSession) {
        if (current === session) {
            current = null
            session.close()
        }
    }

    override fun onCleared() {
        current?.close()
        current = null
    }
}

internal data class PlumProgress(val message: String, val percent: Int? = null, val cancellable: Boolean = true)
internal data class PlumExport(val file: File, val events: List<PlumEvent>, val keepAudio: Boolean)
internal data class PlumFailure(val message: String, val retry: () -> Unit)

internal class PlumSession(
    private val context: Context,
    val api: GardenApi,
    val person: Relationship,
    val video: JSONObject
) {
    val mid = video.getLong("id")
    private val rid = person.id
    private val savedPath = "relationships/$rid/moments/$mid/plum"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val directory = File(context.cacheDir, "plum/${UUID.randomUUID()}")
    private val photoSlots = Semaphore(3)
    val source = File(directory, "source.mp4")
    private val selectedPhotos = mutableStateMapOf<Long, Bitmap>()
    private var jobId: String? = null
    private var operation: Job? = null
    private var lastSelection: String? = null
    private var requestKey: String? = null
    private var pendingExport: JSONObject? = null
    private var exportStarted = false
    private var saveAfterVerify: Uri? = null
    private var undo: List<PlumEvent>? by mutableStateOf(null)
    val canUndo get() = undo != null

    var picks by mutableStateOf(listOf<PlumPick>())
    var clip by mutableStateOf(PlumClip())
    var manual by mutableStateOf(false)
    var busy by mutableStateOf<PlumProgress?>(null)
        private set
    var failure by mutableStateOf<PlumFailure?>(null)
    var message by mutableStateOf("")
    var manifest by mutableStateOf<PlumManifest?>(null)
        private set
    var events by mutableStateOf(listOf<PlumEvent>())
        private set
    var output by mutableStateOf<PlumExport?>(null)
        private set
    var detail by mutableStateOf<Long?>(null)
        private set
    var expanded by mutableStateOf(false)
    var showOriginal by mutableStateOf(false)
    var showExport by mutableStateOf(false)
    var playhead by mutableIntStateOf(0)
    var playing by mutableStateOf(false)
    var speed by mutableFloatStateOf(1f)
    var focused by mutableIntStateOf(0)
    var confirmExport by mutableStateOf(false)
    var confirmSave by mutableStateOf(false)
    var savedCount by mutableIntStateOf(0)
        private set
    var savedReadFailed by mutableStateOf(false)
        private set
    var unavailable by mutableStateOf(false)
        private set
    var blocked by mutableStateOf(false)
        private set
    var queryRevision by mutableIntStateOf(0)
    private var resumeAfterDetail = false

    init {
        scope.launch(Dispatchers.IO) {
            directory.parentFile?.listFiles()?.filter {
                it != directory && System.currentTimeMillis() - it.lastModified() > 86400000
            }?.forEach { it.deleteRecursively() }
        }
        scope.launch {
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { directory.deleteRecursively() }
            }
        }
    }

    suspend fun cover(): Frame = videoCover(api, video.getLong("media_id"), source,
        video.optString("effect").substringAfter("cover=").toLongOrNull() ?: 0L)

    // Thumbnails remain inside this session. Decode at display size, with bounded I/O.
    suspend fun thumbnail(id: Long, pixels: Int = 160): Bitmap = photoSlots.withPermit {
        val file = File(directory, "photos/$id")
        loadMedia(api, id, file)
        withContext(Dispatchers.IO) { decodeCompletePhoto(file, pixels) }
    }

    fun photo(id: Long) = selectedPhotos[id]

    private suspend fun fetchOriginal(id: Long): JSONObject =
        api.plumGet("relationships/$rid/moments/$id")

    private fun taskPath(): String = "gesture-films/${checkNotNull(jobId)}"

    private fun runTask(label: String, retry: () -> Unit, cancellable: Boolean = true, work: suspend () -> Unit) {
        if (busy != null) return
        failure = null
        message = ""
        playing = false
        busy = PlumProgress(label, cancellable = cancellable)
        operation = scope.launch {
            try {
                work()
            } catch (e: Exception) {
                ensureActive()
                if (e is GardenHttpError && e.status in listOf(403, 404, 410)) {
                    invalidate()
                } else {
                    failure = PlumFailure(e.messageForUser("连接中断，请检查网络后重试"), retry)
                }
            } finally {
                if (isActive) {
                    busy = null
                    saveAfterVerify?.let { uri ->
                        saveAfterVerify = null
                        if (!blocked && failure == null) save(uri)
                    }
                }
            }
        }
    }

    private suspend fun awaitTask(render: Boolean) {
        // A 30 s piece can take six minutes per pass, in addition to queue time.
        // On timeout the job ID survives so Retry polls the same job.
        val until = SystemClock.elapsedRealtime() + 15 * 60_000L
        while (SystemClock.elapsedRealtime() < until) {
            val data = api.plumGet(taskPath())
            val state = data.getString("state")
            val progress = data.optInt("progress").coerceIn(0, 100)
            val hint = data.optString("detail").takeIf { !data.isNull("detail") && it.isNotBlank() }
            val label = when (state) {
                "done" -> return
                "ready" -> {
                    if (!render) return
                    applyAvailability(api.plumGet(taskPath() + "/manifest"))
                    pendingExport = null
                    message = "部分回忆已更新，请检查剩余相纸后重新导出。"
                    return
                }
                "queued" -> "已排队，等待制作"
                "analyzing" -> "寻找指尖和画面留白"
                "rendering" -> "把梅花与回忆合成到原片"
                "failed", "canceled", "cancelled" -> {
                    forgetJob()
                    resetEditor()
                    throw IOException(hint ?: "制作中断，可重试或改用手动排版")
                }
                else -> throw IOException("任务状态异常，请重试")
            }
            busy = PlumProgress(hint ?: label, progress)
            delay(if (state == "queued") 1800L else 900L)
        }
        throw IOException("制作时间较长，点「重试」继续查看同一任务的进度。")
    }

    suspend fun checkSaved() {
        savedReadFailed = false
        try {
            val result = api.plumGet(savedPath)
            savedCount = if (result.optBoolean("saved")) result.optInt("count") else 0
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            savedReadFailed = true
        }
    }

    fun removeSaved() {
        runTask("正在移除互动版", ::removeSaved, cancellable = false) {
            api.plumDelete(savedPath)
            savedCount = 0
            message = "互动版已移除。原片和点滴仍然保留。"
        }
    }

    fun saveInteractive() {
        confirmSave = false
        if (events.isEmpty()) return
        runTask("正在保存互动版", ::saveInteractive, cancellable = false) {
            if (applyAvailability(api.plumGet(taskPath() + "/manifest"))) return@runTask
            val body = JSONObject().put("events", JSONArray(events.map { it.request() }))
            val result = api.plumPost(taskPath() + "/save", body)
            savedCount = result.getInt("count")
            message = "互动版已保存。下次从原视频的「指尖开梅」继续看。"
        }
    }

    fun openSaved() {
        if (busy != null) return
        forgetJob()
        runTask("正在打开互动版", ::openSaved) {
            val saved = createTask("$savedPath/open", JSONObject())
            val targets = saved.rows("items").map { item ->
                val pick = item.getJSONObject("moment").plumPick()
                require(pick.id == item.getLong("moment_id"))
                pick.copy(bud = item.getString("style") == "bud",
                    includeRepair = item.optBoolean("include_repair"))
            }
            val data = saved.getJSONObject("manifest")
            val film = PlumManifest.read(data, targets)
            picks = targets
            manual = saved.optString("mode") == "manual"
            clip = PlumClip(film.offset, film.duration)
            loadPreview(data)
            savedCount = events.size
        }
    }

    private suspend fun createTask(path: String, body: JSONObject): JSONObject {
        // Cancellation may race a successful POST. Collect its ID so the
        // server can discard the temporary job in that case as well.
        val owner = currentCoroutineContext()
        val result = withContext(NonCancellable) {
            val data = api.plumPost(path, body)
            val id = data.getString("job_id")
            if (owner.isActive) jobId = id
            else runCatching { api.plumDelete("gesture-films/$id") }
            data
        }
        owner.ensureActive()
        return result
    }

    fun prepare() {
        val mode = when {
            picks.isEmpty() -> "flowers"
            manual -> "manual"
            else -> "auto"
        }
        val body = JSONObject().put("video_moment_id", mid)
            .put("items", JSONArray(picks.map { it.request() }))
            .put("mode", mode)
            .put("effect_version", 2)
            .put("clip_start_ms", clip.start).put("duration_ms", clip.duration)
        if (lastSelection != body.toString()) {
            forgetJob()
            lastSelection = body.toString()
            requestKey = UUID.randomUUID().toString()
        }
        runTask(if (mode == "flowers") "正在寻找指尖轨迹" else "正在准备手中的回忆", ::prepare) {
            if (jobId == null) {
                createTask("relationships/$rid/gesture-films", body.put("client_id", requestKey))
            }
            awaitTask(render = false)
            loadPreview(api.plumGet(taskPath() + "/manifest"))
        }
    }

    private suspend fun loadPreview(data: JSONObject) {
        applyAvailability(data)
        val timeline = PlumManifest.read(data, picks)
        busy = PlumProgress("正在读取私有原片")
        val original = fetchOriginal(mid)
        check(original.getLong("media_id") == video.getLong("media_id"))
        val owner = currentCoroutineContext()
        loadMedia(api, original.getLong("media_id"), source) { pct ->
            if (owner.isActive) busy = PlumProgress("正在读取私有原片", pct)
        }
        val visible = timeline.original.map { it.target }.distinct()
        for ((index, id) in visible.withIndex()) {
            busy = PlumProgress("正在展开第 ${index + 1} / ${visible.size} 条回忆")
            loadPick(id)
        }
        val refreshed = api.plumGet(taskPath() + "/manifest")
        applyAvailability(refreshed)
        val current = PlumManifest.read(refreshed, picks)
        playhead = 0
        focused = 0
        showOriginal = false
        events = current.original
        manifest = current
        blocked = false
        playing = true
    }

    suspend fun loadPick(id: Long) {
        val pick = picks.first { it.id == id }
        val media = pick.photo ?: return
        if (selectedPhotos.containsKey(id)) return
        val bitmap = thumbnail(media, 560)
        if (pick in picks) selectedPhotos[id] = bitmap
    }

    fun export(buds: Boolean, audio: Boolean) {
        confirmExport = false
        // A newer export may exclude a regret that the old preview contained.
        output?.file?.delete()
        output = null
        showExport = false
        exportStarted = false
        pendingExport = JSONObject().put("events", JSONArray(events.map { it.request() }))
            .put("include_buds", buds).put("keep_audio", audio)
        makeExport()
    }

    private fun makeExport() {
        val request = pendingExport ?: return
        runTask("正在提交导出", { if (jobId == null) prepare() else makeExport() }) {
            if (applyAvailability(api.plumGet(taskPath() + "/manifest"))) return@runTask
            if (!exportStarted) {
                // Never accept a different, already running export. Its privacy
                // choices (especially whether to render regrets) may differ.
                api.plumPost(taskPath() + "/exports", request)
                exportStarted = true
            }
            downloadExport(request)
        }
    }

    private suspend fun downloadExport(request: JSONObject) {
        awaitTask(render = true)
        if (pendingExport == null) return
        busy = PlumProgress("正在取回私有成片")
        val file = File(directory, "movie-${UUID.randomUUID()}.mp4")
        try {
            val owner = currentCoroutineContext()
            api.plumDownload(taskPath() + "/video", file) { percent ->
                if (owner.isActive) busy = PlumProgress("正在取回私有成片", percent)
            }
            check(file.length() > 0L)
            if (applyAvailability(api.plumGet(taskPath() + "/manifest"))) return
            currentCoroutineContext().ensureActive()
            output?.file?.delete()
            output = PlumExport(file, events.filter { !it.bud || request.getBoolean("include_buds") },
                request.getBoolean("keep_audio"))
            showOriginal = false
            showExport = true
            playhead = 0
            playing = true
            pendingExport = null
        } finally {
            if (output?.file != file) file.delete()
        }
    }

    fun save(uri: Uri) {
        val file = output?.file ?: return
        if (busy != null && blocked) {
            saveAfterVerify = uri
            return
        }
        runTask("另存视频", { save(uri) }) {
            // The document picker may have been in front for a long time.
            if (applyAvailability(api.plumGet(taskPath() + "/manifest"))) return@runTask
            withContext(Dispatchers.IO) {
                val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("无法写入所选位置")
                stream.use { target ->
                    file.inputStream().use { input ->
                        val bytes = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val n = input.read(bytes)
                            if (n < 0) break
                            target.write(bytes, 0, n)
                        }
                    }
                }
            }
            message = "已保存到你选择的位置"
        }
    }

    fun openDetail(id: Long) {
        resumeAfterDetail = playing
        playing = false
        detail = id
    }

    fun closeDetail() {
        detail = null
        if (manifest != null) verify(resumeAfterDetail)
        resumeAfterDetail = false
    }

    fun removeUnavailable(id: Long) {
        prune(setOf(id))
        queryRevision++
    }

    // Never retain stale photos, exported pixels, undo states or reset targets
    // after deletion. Keep the timing and coordinates of all surviving cards.
    private fun prune(ids: Set<Long>) {
        val active = events.getOrNull(focused)
        val removed = picks.filter { it.id in ids }
        picks = picks.filterNot { it.id in ids }
        for (item in removed) {
            selectedPhotos.remove(item.id)
            item.photo?.let { File(directory, "photos/$it").delete() }
        }
        val keep: (PlumEvent) -> Boolean = { it.target !in ids }
        events = events.filter(keep)
        undo = null
        focused = active?.let { events.indexOf(it).coerceAtLeast(0) } ?: 0
        manifest = manifest?.let {
            val originals = it.original.filter(keep)
            it.copy(original = originals, suggestions = it.suggestions.filter(keep),
                pulls = it.pulls.filter { p -> originals.any { e -> e.start == p.start } })
        }
        pendingExport = null
        output?.file?.delete()
        output = null
        showExport = false
        confirmExport = false
        confirmSave = false
        playing = false
        resumeAfterDetail = false
        message = "部分点滴已不可用。其他回忆的时间和位置已保留。"
    }

    private fun applyAvailability(data: JSONObject): Boolean {
        val available = data.getJSONArray("available_ids")
        val allowed = List(available.length()) { available.getLong(it) }.toSet()
        val missing = picks.map { it.id }.toSet() - allowed
        if (missing.isEmpty()) return false
        prune(missing)
        return true
    }

    fun verify(resume: Boolean = false) {
        if (manifest == null || busy != null) return
        blocked = true
        runTask("正在核对回忆", { verify(resume) }) {
            val pruned = applyAvailability(api.plumGet(taskPath() + "/manifest"))
            blocked = false
            playing = resume && !pruned
        }
    }

    suspend fun monitor() {
        while (true) {
            delay(4500)
            if (busy != null || blocked || detail != null || manifest == null) continue
            val path = taskPath()
            try {
                val latest = api.plumGet("$path/manifest")
                if (jobId != null && taskPath() == path && busy == null && detail == null) {
                    applyAvailability(latest)
                }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (jobId != null && taskPath() == path && busy == null) verify(playing)
            }
        }
    }

    private suspend fun invalidate() {
        forgetJob()
        resetEditor()
        blocked = true
        // A missing source invalidates the entire film. A missing target never
        // silently advances another item into its place.
        try {
            unavailable = fetchOriginal(mid).optLong("media_id") != video.optLong("media_id")
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            unavailable = e is GardenHttpError && e.status in listOf(403, 404, 410)
        }
        if (unavailable) {
            source.delete()
            picks = emptyList()
            blocked = false
            message = "原片已不可用，这段预览已关闭。"
            return
        }
        val keep = mutableListOf<PlumPick>()
        for (pick in picks) {
            try {
                val current = fetchOriginal(pick.id).plumPick()
                if (pick.copy(bud = false, includeRepair = false) == current) keep += pick
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
            }
        }
        picks = keep
        queryRevision++
        blocked = false
        message = "素材已更新或预览过期。请核对保留的回忆，重新制作。"
    }

    fun rememberEdit() {
        undo = events
        showOriginal = false
        output?.file?.delete()
        output = null
        pendingExport = null
        showExport = false
    }

    fun useSuggestions() {
        val film = manifest ?: return
        if (events.isNotEmpty() || film.suggestions.isEmpty()) return
        runTask("正在按时间排片", ::useSuggestions) {
            if (applyAvailability(api.plumGet(taskPath() + "/manifest"))) return@runTask
            for (event in film.suggestions) loadPick(event.target)
            if (manifest !== film || events.isNotEmpty()) return@runTask
            replace(film.suggestions, 0)
            message = "已按时间放入 ${events.size} 条回忆，可拖动调整或撤销。"
        }
    }

    fun edit(index: Int, event: PlumEvent) {
        if (index in events.indices && events[index].target == event.target) {
            events = events.toMutableList().apply { set(index, event) }
        }
    }

    fun replace(next: List<PlumEvent>, focus: Int) {
        rememberEdit()
        events = next
        select(focus)
    }

    fun movePlayhead(ms: Int) {
        playhead = ms
        if (!showExport && !showOriginal) {
            val current = events.indexOfFirst { it.active(ms) }
            if (current >= 0) focused = current
        }
    }

    fun select(index: Int) {
        playing = false
        showOriginal = false
        focused = index.coerceIn(0, maxOf(0, events.lastIndex))
        playhead = events.getOrNull(focused)?.middle ?: 0
    }

    fun undoEdit() {
        val previous = undo ?: return
        rememberEdit()
        events = previous
        undo = null
        select(focused)
    }

    private fun resetEditor() {
        manifest = null
        expanded = false
        events = emptyList()
        undo = null
        selectedPhotos.clear()
        showExport = false
        output?.file?.delete()
        output = null
        blocked = false
        confirmExport = false
        confirmSave = false
        playing = false
    }

    fun backToPicks() {
        operation?.cancel()
        busy = null
        failure = null
        forgetJob()
        resetEditor()
        queryRevision++
    }

    private fun forgetJob() {
        val old = jobId
        jobId = null
        lastSelection = null
        requestKey = null
        pendingExport = null
        if (old != null) scope.launch {
            withContext(NonCancellable) {
                runCatching { api.plumDelete("gesture-films/$old") }
            }
        }
    }

    fun close() {
        forgetJob()
        scope.cancel()
    }
}
