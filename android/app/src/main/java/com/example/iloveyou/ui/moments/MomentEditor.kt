package com.example.iloveyou.ui.moments

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.GardenHttpError
import com.example.iloveyou.data.repository.MomentLimits
import com.example.iloveyou.data.repository.Relationship
import com.example.iloveyou.ui.theme.Ink
import com.example.iloveyou.ui.theme.Paper
import com.example.iloveyou.ui.theme.Pine
import com.example.iloveyou.ui.theme.Rose as Plum
import com.example.iloveyou.ui.theme.Blush as RoseWash
import com.example.iloveyou.ui.theme.Mint as PaleGreen
import com.example.iloveyou.ui.theme.Quiet as Mist
import com.example.iloveyou.ui.theme.Rule as Line
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.roundToInt

// Save the draft's file path, never the bitmap, in the Android instance state.
// The client ID and successful upload ID must survive a retry after a rotation.
internal class MomentDraft(initial: Mood, val owner: String) {
    var mood by mutableStateOf(initial)
    var text by mutableStateOf("")
    var need by mutableStateOf("")
    var media by mutableStateOf<Import?>(null)
    var attachmentMissing by mutableStateOf(false)
    var closed by mutableStateOf(false)
    var photo by mutableStateOf(PhotoEdit())
    var anchored by mutableStateOf(false)
    var depth by mutableStateOf(false)
    var cover by mutableLongStateOf(0L)
    var clientId = UUID.randomUUID().toString()
    val folder get() = "$owner-$clientId"
    var uploadKey = UUID.randomUUID().toString()
    var uploaded: Long? = null
    fun invalidateUpload() {
        uploadKey = UUID.randomUUID().toString()
        uploaded = null
    }
    val body: String get() {
        val note = text.trim()
        if (mood != Mood.Conflict || need.isBlank()) return note
        return listOf(note, "我希望" + need.trim()).filter { it.isNotBlank() }.joinToString("\n\n")
    }
    val effect: String get() = when {
        media == null -> ""
        media?.isVideo == true -> "cover=$cover"
        else -> photo.tone.name.lowercase() + if (depth) ".3d" else ""
    }

    fun setFile(newFile: Import?) {
        media?.file?.delete()
        media = newFile
        attachmentMissing = false
        photo = PhotoEdit()
        invalidateUpload()
        anchored = false
        depth = false
        cover = 0L
    }

    fun edit(value: PhotoEdit) {
        if (photo != value) invalidateUpload()
        photo = value
    }

    fun reset() {
        setFile(null)
        text = ""
        need = ""
        clientId = UUID.randomUUID().toString()
    }

    fun asJson() = JSONObject()
        .put("kind", mood.key).put("text", body).put("effect", effect)
        .put("client_id", clientId).put("media_id", uploaded)

    companion object {
        fun saver(owner: String, slot: MomentDraftSlot?) = Saver<MomentDraft, String>(
            save = { d ->
                if (d.closed) null else JSONObject().apply {
                    put("owner", owner)
                    if (slot == null) {
                        // Transient editors (demo / practice) only retain the existing rotation state.
                        put("text", d.text)
                        put("need", d.need)
                    } else put("hasText", MomentTextDraft.capture(d) != null)
                    put("mood", d.mood.name)
                    put("id", d.clientId)
                    put("media", d.media?.file?.path)
                    put("mime", d.media?.type)
                    put("uploaded", d.uploaded)
                    put("uploadKey", d.uploadKey)
                    put("tone", d.photo.tone.name)
                    put("sticker", d.photo.sticker.name)
                    put("x", d.photo.face.x.toDouble())
                    put("y", d.photo.face.y.toDouble())
                    put("size", d.photo.face.size.toDouble())
                    put("anchored", d.anchored)
                    put("depth", d.depth)
                    put("cover", d.cover)
                }.toString()
            },
            restore = { raw ->
                val json = JSONObject(raw)
                val saved = slot?.saved
                // Never revive an older activity snapshot over a cleared or already published draft.
                if (json.optString("owner") != owner ||
                    (slot != null && (json.optBoolean("hasText") || saved != null) && saved?.clientId != json.optString("id"))
                ) null else MomentDraft(Mood.valueOf(json.getString("mood")), owner).apply {
                    text = saved?.text ?: json.optString("text")
                    need = saved?.need ?: json.optString("need")
                    if (saved != null) mood = Mood.entries.first { it.key == saved.kind }
                    clientId = json.getString("id")
                    if (json.has("media")) {
                        val file = File(json.getString("media"))
                        if (file.isFile && file.length() > 0) media = Import(file, json.getString("mime"))
                    }
                    attachmentMissing = media == null && (saved?.reselect == true || json.has("media"))
                    uploaded = json.optLong("uploaded").takeIf { it > 0 && media != null }
                    uploadKey = json.getString("uploadKey")
                    photo = PhotoEdit(Tone.valueOf(json.getString("tone")), Sticker.valueOf(json.getString("sticker")),
                        Face(json.getDouble("x").toFloat(), json.getDouble("y").toFloat(), json.getDouble("size").toFloat()))
                    anchored = json.getBoolean("anchored")
                    depth = json.getBoolean("depth")
                    cover = json.getLong("cover")
                }
            }
        )
    }
}

@Composable
internal fun MomentEditor(
    api: GardenApi, person: Relationship, opening: String, filter: String,
    onClose: () -> Unit, seedText: String = "", onPublished: (Long) -> Unit = {},
    draftSlot: MomentDraftSlot? = null,
    onSuccess: (Mood) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = "${api.userId}-${person.id}"
    val draft = rememberSaveable(owner, saver = MomentDraft.saver(owner, draftSlot)) {
        draftSlot?.saved?.restore() ?: MomentDraft(Mood.entries.firstOrNull { it.key == filter } ?: Mood.Daily, owner).apply {
            text = seedText
        }
    }
    if (draftSlot != null) AutoSaveMoment(draftSlot, draft)
    var restored by rememberSaveable(owner) { mutableStateOf(draftSlot?.saved != null) }
    var sourceUri by rememberSaveable { mutableStateOf<String?>(null) }
    var triggered by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var sent by remember { mutableIntStateOf(-1) }
    var sendJob by remember { mutableStateOf<Job?>(null) }
    var polishing by remember { mutableStateOf(false) }
    var suggestion by rememberSaveable { mutableStateOf<String?>(null) }
    var author by rememberSaveable { mutableStateOf("") }
    var discard by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<MediaFile?>(null) }
    val busy = sending || sourceUri != null || polishing
    val filePicker = rememberLauncherForActivityResult(PickVisualMedia()) { result ->
        if (result != null) sourceUri = result.toString()
    }
    var cameraMenu by rememberSaveable { mutableStateOf(false) }
    var capturePath by rememberSaveable { mutableStateOf<String?>(null) }
    fun singleFile(file: File) = FileProvider.getUriForFile(context, context.packageName + ".capture", file)
    fun cleanupCapture() {
        capturePath?.let { File(it).delete() }
        capturePath = null
    }
    val camera = rememberLauncherForActivityResult(StartActivityForResult()) { shot ->
        val file = capturePath?.let { File(it) }
        if (shot.resultCode == Activity.RESULT_OK && file != null && file.length() > 0) {
            sourceUri = singleFile(file).toString()
        } else {
            if (shot.resultCode == Activity.RESULT_OK) error = "相机没有返回文件，请从相册选择"
            cleanupCapture()
        }
    }
    fun shoot(video: Boolean) {
        cameraMenu = false
        error = null
        try {
            val dir = File(context.cacheDir, "capture").apply { mkdirs() }
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86400000 }
                ?.forEach { it.delete() }
            val file = File.createTempFile("shot-${draft.folder}-", if (video) ".mp4" else ".jpg", dir)
            capturePath = file.absolutePath
            val output = singleFile(file)
            val action = if (video) MediaStore.ACTION_VIDEO_CAPTURE else MediaStore.ACTION_IMAGE_CAPTURE
            camera.launch(Intent(action).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, output)
                clipData = ClipData.newRawUri("output", output)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (video) {
                    putExtra(MediaStore.EXTRA_DURATION_LIMIT, MomentLimits.CLIP_SECONDS)
                    putExtra(MediaStore.EXTRA_SIZE_LIMIT, MomentLimits.VIDEO_BYTES)
                }
            })
        } catch (e: Exception) {
            cleanupCapture()
            error = "设备没有可用相机，请从相册选择"
        }
    }
    fun pick(video: Boolean) {
        error = null
        try {
            filePicker.launch(PickVisualMediaRequest(if (video) PickVisualMedia.VideoOnly else PickVisualMedia.ImageOnly))
        } catch (e: Exception) {
            error = e.messageForUser("无法打开系统相册")
        }
    }
    LaunchedEffect(opening) {
        if (opening != "text" && !triggered) {
            triggered = true
            pick(opening == "video")
        }
    }
    LaunchedEffect(sourceUri) {
        val source = sourceUri ?: return@LaunchedEffect
        try {
            draft.setFile(pickFile(context, Uri.parse(source), draft.folder))
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = e.messageForUser("导入失败，请选择其他文件")
        }
        cleanupCapture()
        sourceUri = null
    }
    fun leave() {
        if (sending || draft.closed) return
        if (draft.text.isNotEmpty() || draft.need.isNotEmpty() || draft.media != null) discard = true
        else if (draftSlot != null && !draftSlot.flush(null)) {
            error = "暂时无法清除草稿，请稍后重试。"
        } else {
            draft.closed = true
            onClose()
        }
    }
    fun finishEditing(keep: Boolean) {
        if (sending || draft.closed) return
        if (draftSlot != null && !draftSlot.flush(if (keep) MomentTextDraft.capture(draft) else null)) {
            error = if (keep) "文字暂时无法保存，请继续编辑或稍后重试。" else "暂时无法清除草稿，请稍后重试。"
            discard = false
            clearing = false
            return
        }
        cleanupCapture()
        suggestion = null
        restored = false
        discard = false
        if (clearing) {
            clearing = false
            draft.reset()
            error = null
        } else {
            draft.closed = true
            draft.setFile(null)
            onClose()
        }
    }
    fun publish() {
        if (busy || sending || draft.closed || draft.attachmentMissing) return
        sending = true
        sent = -1
        error = null
        // A lost reply must retry with the same idempotency key after process recreation.
        draftSlot?.flush(MomentTextDraft.capture(draft))
        sendJob = scope.launch {
            try {
                val media = draft.media
                if (media != null && draft.uploaded == null) {
                    uploading = true
                    val key = draft.uploadKey
                    val result = uploadMedia(api, media, draft.photo, person.id, key) { sent = it }
                    ensureActive()
                    if (key != draft.uploadKey) {
                        error = "照片已调整，请确认后重新发布"
                        return@launch
                    }
                    draft.uploaded = result
                    uploading = false
                }
                ensureActive()
                val posted = api.post("moments/${person.id}", draft.asJson())
                val id = posted.getLong("id")
                draft.closed = true
                draftSlot?.flush(null)
                media?.file?.delete()
                onPublished(id)
                onSuccess(draft.mood)
            } catch (e: CancellationException) {
                error = "已取消上传，草稿已保留"
                throw e
            } catch (e: Exception) {
                if (e is GardenHttpError && e.status in setOf(404, 410)) draft.invalidateUpload()
                error = if (e is GardenHttpError && e.status == 409)
                    e.messageForUser("这条点滴可能已经发布，请先返回列表核对。")
                else e.messageForUser("保存失败，请检查连接后重试") + " · 可再次点击发布"
            } finally {
                uploading = false
                sending = false
            }
        }
    }
    fun polish() {
        if (busy || draft.text.isBlank()) return
        polishing = true
        error = null
        suggestion = null
        scope.launch {
            try {
                val proposal = api.post("polish", JSONObject().put("text", draft.text.trim()).put("kind", draft.mood.key))
                author = proposal.optString("source")
                suggestion = proposal.getString("text")
            } catch (e: Exception) {
                error = e.messageForUser("润色失败，原文已保留")
            } finally { polishing = false }
        }
    }
    Dialog(onDismissRequest = ::leave, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        com.example.iloveyou.ui.components.PaperBars()
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 5.dp, end = 15.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::leave, enabled = !sending) {
                    Icon(Icons.Default.Close, "关闭编辑", tint = Ink)
                }
                Column(Modifier.weight(1f).padding(horizontal = 5.dp)) {
                    Text("记一笔", fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 19.sp)
                    Text("写给 · " + person.name, fontSize = 13.sp, color = Mist, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                Button(
                    modifier = Modifier.testTag("momentPublish"),
                    enabled = !busy && !draft.attachmentMissing && !draft.closed &&
                        (draft.body.isNotBlank() || draft.media != null) && draft.body.length <= 6000,
                    onClick = { focus.clearFocus(); publish() },
                    colors = ButtonDefaults.buttonColors(containerColor = Plum)
                ) { Text(if (sending) "发布中…" else "发布") }
            }
            if (uploading) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(when (sent) {
                        -1 -> "正在准备影像"
                        100 -> "正在校验影像"
                        else -> "正在上传 $sent%"
                    }, Modifier.weight(1f), color = Pine, fontSize = 14.sp)
                    TextButton(onClick = { sendJob?.cancel() }, modifier = Modifier.testTag("cancelUpload")) {
                        Text("取消上传", color = Plum)
                    }
                }
                if (sent in 0..99) LinearProgressIndicator(progress = { sent / 100f },
                    modifier = Modifier.fillMaxWidth(), color = Plum)
                else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Plum)
            } else if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Plum)
            error?.let {
                Text(it, modifier = Modifier.fillMaxWidth().background(RoseWash).padding(14.dp),
                    color = Plum, fontSize = 14.sp)
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (mood in Mood.entries) {
                        CategoryChip(mood.title, draft.mood == mood, mood, !busy) {
                            draft.mood = mood
                            restored = false
                            suggestion = null
                        }
                    }
                }
                if (draft.attachmentMissing) {
                    Column(Modifier.fillMaxWidth().background(RoseWash, RoundedCornerShape(16.dp)).padding(14.dp)) {
                        Text("之前的照片或短片没有保留。请重新选择，或只发布文字。", color = Ink,
                            fontSize = 14.sp, lineHeight = 22.sp)
                        TextButton(onClick = { draft.attachmentMissing = false }, enabled = !busy) {
                            Text("仅保留文字")
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White).padding(17.dp)) {
                    val hint = when (draft.mood) {
                        Mood.Sweet -> "哪一瞬间，你觉得被爱着？"
                        Mood.Daily -> "今天发生了什么？"
                        Mood.Conflict -> "发生了什么？那时你有什么感受？"
                    }
                    WritingArea(draft.text, hint, "momentBody", !busy, 4) {
                        if (it.length <= 6000) {
                            draft.text = it
                            restored = false
                            suggestion = null
                        }
                    }
                    if (draft.mood == Mood.Conflict) {
                        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Line)
                        Text("我希望…", color = Pine, fontWeight = FontWeight.Medium)
                        WritingArea(draft.need, "写下没说出口的需要（选填）", "momentNeed", !busy, 2) {
                            if (it.length <= 1000) {
                                draft.need = it
                                restored = false
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (draft.body.length >= 5500) Text("${draft.body.length} / 6000",
                            color = if (draft.body.length > 6000) Plum else Mist, fontSize = 12.sp)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { focus.clearFocus(); polish() }, enabled = !busy && draft.text.isNotBlank()) {
                            Icon(Icons.Default.AutoAwesome, null, Modifier.size(17.dp))
                            Text(if (polishing) "  润色中…" else "  AI 润色")
                        }
                    }
                    suggestion?.let { candidate ->
                        Column(Modifier.fillMaxWidth().background(RoseWash, RoundedCornerShape(14.dp)).padding(14.dp)) {
                            Text(author, color = Plum, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(candidate, color = Ink, lineHeight = 23.sp, modifier = Modifier.padding(top = 8.dp))
                            Row(Modifier.align(Alignment.End)) {
                                TextButton(enabled = !busy, onClick = { suggestion = null }) { Text("保留原文") }
                                TextButton(enabled = !busy && candidate.length <= 6000, onClick = {
                                    draft.text = candidate
                                    restored = false
                                    suggestion = null
                                }) { Text("采用") }
                            }
                        }
                    }
                }
                if (draftSlot != null && (draft.text.isNotBlank() || draft.need.isNotBlank() || draftSlot.failed)) {
                    val status = when {
                        draftSlot.failed -> "本机保存失败，请先别关闭编辑。"
                        draft.mood != Mood.Conflict && draft.need.isNotBlank() -> "切回「冲突」可以看到「我希望」里的文字。"
                        draft.media != null -> "草稿只保存文字，重新打开时需要重选影像。"
                        draftSlot.saved != MomentTextDraft.capture(draft) -> "正在保存文字…"
                        restored -> "已恢复本机文字草稿"
                        else -> "文字已存到本机，退出账号后清除"
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(status, Modifier.weight(1f).testTag("momentDraftStatus"),
                            color = if (draftSlot.failed) Plum else Pine, fontSize = 13.sp, lineHeight = 20.sp)
                        TextButton(onClick = { focus.clearFocus(); clearing = true }, enabled = !busy) {
                            Text("清空草稿", color = Plum)
                        }
                    }
                }
                val media = draft.media
                if (sourceUri != null) {
                    Text("正在准备影像…", color = Mist, fontSize = 14.sp)
                } else if (media != null) {
                    key(media.file.path) {
                        if (media.isVideo) VideoEditor(draft, media, !busy) {
                            preview = MediaFile(media.file, true)
                        } else PhotoEditor(api, draft, media.file, !busy)
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    FilledTonalButton(
                        enabled = !busy,
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = PaleGreen, contentColor = Pine),
                        onClick = { focus.clearFocus(); pick(false) }
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, null, Modifier.size(18.dp))
                        Text(if (media == null) "  选照片" else "  换照片")
                    }
                    FilledTonalButton(
                        enabled = !busy,
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = RoseWash, contentColor = Plum),
                        onClick = { focus.clearFocus(); pick(true) }
                    ) {
                        Icon(Icons.Default.Movie, null, Modifier.size(18.dp))
                        Text(if (media == null) "  选短片" else "  换短片")
                    }
                    Box {
                        FilledTonalIconButton(onClick = { focus.clearFocus(); cameraMenu = true }, enabled = !busy) {
                            Icon(Icons.Default.PhotoCamera, "拍摄")
                        }
                        DropdownMenu(expanded = cameraMenu, onDismissRequest = { cameraMenu = false }) {
                            DropdownMenuItem(text = { Text("拍照") }, onClick = { shoot(false) },
                                leadingIcon = { Icon(Icons.Default.PhotoCamera, null) })
                            DropdownMenuItem(text = { Text("录短片") }, onClick = { shoot(true) },
                                leadingIcon = { Icon(Icons.Default.Videocam, null) })
                        }
                    }
                    if (media != null) IconButton(enabled = !busy, onClick = { draft.setFile(null) }) {
                        Icon(Icons.Default.DeleteOutline, "移除附件", tint = Mist)
                    }
                }
                val tip = when {
                    media != null -> "更换影像会替换当前附件"
                    draft.mood == Mood.Conflict -> "心结会在树上长出苔点。等时机合适，再回来补写和解。"
                    else -> "每篇可附一张照片（${MomentLimits.PHOTO_MIB} MB 内）或一段短片（${MomentLimits.VIDEO_MIB} MB 内）。"
                }
                Text(tip, fontSize = 13.sp, color = Mist, lineHeight = 20.sp)
            }
        }
        preview?.let { media -> Viewer(media) { preview = null } }
        if (discard || clearing) {
            val canKeep = !clearing && draftSlot != null && MomentTextDraft.capture(draft) != null
            fun cancel() { discard = false; clearing = false }
            AlertDialog(
                onDismissRequest = ::cancel,
                title = { Text(when {
                    clearing -> "清空这份草稿？"
                    canKeep -> "把文字留到下次写？"
                    else -> "放弃这篇点滴？"
                }) },
                text = {
                    Text(when {
                        clearing -> "未发布的文字和选中的附件都会移除，无法恢复。相册原件不受影响。"
                        canKeep && draft.media != null -> "只保留分类和文字。照片或短片需要重新选择，这里拍摄的影像也会移除。"
                        canKeep -> "分类和文字只保存在这台设备，退出账号后清除。"
                        draft.media != null -> "照片或短片不会保存为草稿，这里拍摄的影像也会移除。"
                        else -> "关闭后不会保留这里的文字。"
                    }, Modifier.verticalScroll(rememberScrollState()))
                },
                confirmButton = {
                    Button(onClick = { finishEditing(canKeep) }) {
                        Text(when { clearing -> "确认清空"; canKeep -> "保留草稿"; else -> "放弃" })
                    }
                },
                dismissButton = {
                    Row {
                        if (canKeep) TextButton(onClick = { finishEditing(false) }) { Text("放弃") }
                        TextButton(onClick = ::cancel) { Text("继续写") }
                    }
                }
            )
        }
    }
}

@Composable
private fun WritingArea(
    text: String, hint: String, tag: String, enabled: Boolean, lines: Int,
    onTextChange: (String) -> Unit
) {
    BasicTextField(
        value = text,
        onValueChange = onTextChange,
        modifier = Modifier.fillMaxWidth().testTag(tag).padding(vertical = 5.dp),
        enabled = enabled, minLines = lines, maxLines = 9,
        textStyle = TextStyle(color = Ink, fontSize = 17.sp, lineHeight = 27.sp),
        cursorBrush = SolidColor(Plum),
        decorationBox = { inner ->
            Box {
                if (text.isEmpty()) Text(hint, color = Mist, fontSize = 16.sp, lineHeight = 27.sp)
                inner()
            }
        }
    )
}


@Composable
private fun PhotoEditor(api: GardenApi, draft: MomentDraft, file: File, enabled: Boolean) {
    val editable by rememberUpdatedState(enabled)
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var filtered by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var sample by remember { mutableStateOf<Bitmap?>(null) }
    var detected by remember { mutableStateOf<Face?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(file) {
        try {
            val image = withContext(Dispatchers.IO) { decodePhoto(file, 1000) }
            source = image
            sample = withContext(Dispatchers.Default) {
                val scale = 105f / maxOf(image.width, image.height)
                Bitmap.createScaledBitmap(image, (image.width * scale).roundToInt().coerceAtLeast(1),
                    (image.height * scale).roundToInt().coerceAtLeast(1), true)
            }
            detected = withContext(Dispatchers.Default) { detectFace(image) }
            if (!draft.anchored && detected != null && editable && draft.uploaded == null) {
                draft.edit(draft.photo.copy(face = detected!!))
            }
        } catch (e: Exception) {
            error = e.messageForUser("照片加载失败，请重新选择")
        }
    }
    var asking by rememberSaveable { mutableStateOf(false) }
    var applied by rememberSaveable { mutableStateOf("") }
    if (asking) PhotoWish(api, { asking = false }) { look ->
        draft.edit(draft.photo.copy(tone = look.tone, sticker = look.sticker))
        draft.depth = look.depth
        applied = listOfNotNull(look.from, look.tone.label, look.sticker.takeIf { it != Sticker.None }?.label,
            if (look.depth) "3D 景深" else null).joinToString(" · ")
    }
    val current = draft.photo
    LaunchedEffect(source, current.tone) {
        source?.let { image ->
            filtered = withContext(Dispatchers.Default) { develop(image, current.tone) }
        }
    }
    LaunchedEffect(filtered, current.sticker, current.face) {
        filtered?.let { image ->
            if (current.sticker != Sticker.None) delay(26)
            preview = withContext(Dispatchers.Default) { stamp(image, current) }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("照片工坊", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Row(Modifier.clip(CircleShape).background(RoseWash)
                .clickable(enabled = enabled) { asking = true }.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp), tint = Plum)
                Text(" 一句话修图", color = Plum, fontSize = 13.sp)
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.clip(CircleShape).background(if (draft.depth) Pine else PaleGreen)
                .clickable(enabled = enabled) { draft.depth = !draft.depth; applied = "" }
                .padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                val tint = if (draft.depth) Color.White else Pine
                Icon(Icons.Default.Layers, null, Modifier.size(17.dp), tint)
                Text("  3D 景深", fontWeight = FontWeight.Medium, color = tint, fontSize = 14.sp)
                if (draft.depth) Icon(Icons.Default.Check, "已开启", Modifier.padding(start = 5.dp).size(15.dp), tint)
            }
        }
        Box(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(20.dp)).background(Line),
            contentAlignment = Alignment.Center) {
            val image = preview
            when {
                image != null -> {
                    val place: ((Offset) -> Unit)? = if (enabled && current.sticker != Sticker.None) {
                        { p ->
                            draft.anchored = true
                            draft.edit(current.copy(face = current.face.copy(x = p.x, y = p.y)))
                        }
                    } else null
                    PhotoStage(image, draft.depth, Modifier.fillMaxSize(), place = place)
                }
                error != null -> Text(error.orEmpty(), color = Plum)
                else -> CircularProgressIndicator()
            }
        }
        if (applied.isNotEmpty()) Text(applied, color = Plum, fontSize = 13.sp)
        if (draft.depth) {
            Text(if (current.sticker == Sticker.None) "轻点选焦点 · 拖动照片感受景深" else "轻点调整贴纸 · 拖动感受景深",
                color = Pine, fontSize = 13.sp)
        }
        sample?.let { thumb ->
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (tone in Tone.entries) {
                    val selected = tone == current.tone
                    val thumbnail = remember(thumb, tone) { develop(thumb, tone) }
                    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled) {
                        applied = ""
                        draft.edit(current.copy(tone = tone))
                    }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(thumbnail.asImageBitmap(), null, Modifier.size(60.dp)
                            .border(if (selected) 2.dp else 0.dp, if (selected) Plum else Line, RoundedCornerShape(12.dp))
                            .padding(3.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                        Text(tone.label, color = if (selected) Plum else Mist,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, fontSize = 12.sp)
                    }
                }
            }
        }
        Text("表情贴纸", color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (stamp in Sticker.entries) {
                CategoryChip(stamp.label, stamp == current.sticker, enabled = enabled) {
                    applied = ""
                    draft.edit(current.copy(sticker = stamp))
                }
            }
        }
        if (current.sticker != Sticker.None) {
            Text(if (detected != null && !draft.anchored) "已自动对齐脸部 · 轻点可微调"
                else "轻点双眼之间，贴纸会移动到那里", color = Mist, fontSize = 13.sp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("大小", color = Ink, fontSize = 14.sp)
                Slider(current.face.size, onValueChange = {
                    draft.anchored = true
                    draft.edit(current.copy(face = current.face.copy(size = it)))
                }, modifier = Modifier.weight(1f), valueRange = .055f.. .5f, enabled = enabled)
                TextButton(onClick = {
                    draft.anchored = false
                    draft.edit(current.copy(face = detected ?: PhotoEdit().face))
                }, enabled = enabled) { Text("复位") }
            }
        }
    }
}

@Composable
private fun VideoEditor(draft: MomentDraft, clip: Import, enabled: Boolean, play: () -> Unit) {
    var duration by remember { mutableLongStateOf(0) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var timeline by remember { mutableStateOf(emptyList<Bitmap>()) }
    val cover = draft.cover
    LaunchedEffect(clip, cover) {
        if (duration != 0L) delay(150)
        try {
            val full = withContext(Dispatchers.IO) { videoFrame(clip.file, cover, 900) }
            duration = full.duration
            preview = full.bitmap
            error = null
        } catch (e: Exception) {
            error = e.messageForUser("封面加载失败，请选其他时间点")
        }
    }
    LaunchedEffect(clip, duration) {
        if (duration == 0L) return@LaunchedEffect
        for (index in 0..5) {
            val frame = withContext(Dispatchers.IO) {
                runCatching { videoFrame(clip.file, duration * index / 6, 180).bitmap }.getOrNull()
            } ?: break
            timeline = timeline + frame
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("短片封面", Modifier.weight(1f), color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(clipTime(draft.cover) + " / " + clipTime(duration), color = Pine, fontSize = 14.sp)
        }
        Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(18.dp))
            .background(Color(0xff29252A)).clickable(enabled = enabled, onClick = play),
            contentAlignment = Alignment.Center) {
            preview?.let {
                Image(it.asImageBitmap(), "预览短片", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                Icon(Icons.Default.PlayArrow, "播放短片", Modifier.size(50.dp)
                    .background(Color.Black.copy(.52f), CircleShape).padding(10.dp), Color.White)
            } ?: if (error == null) CircularProgressIndicator(color = Color.White) else Unit
        }
        error?.let { status -> Text(status, color = Plum) }
        Row(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(10.dp)).background(Line)) {
            repeat(6) { slot ->
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    timeline.getOrNull(slot)?.let { frame ->
                        Image(frame.asImageBitmap(), "封面 ${slot+1}", Modifier.fillMaxSize()
                            .clickable(enabled = enabled) { draft.cover = duration * slot / 6 },
                            contentScale = ContentScale.Crop)
                    }
                }
            }
        }
        if (duration > 1) Slider(
            value = cover.coerceIn(0L, duration - 1).toFloat(),
            onValueChange = { draft.cover = it.toLong() },
            valueRange = 0f..(duration - 1).toFloat(), enabled = enabled
        )
        Text("拖动或轻点时间轴选封面，轻点画面播放", fontSize = 13.sp, color = Mist)
        Text("指尖开梅可选最长 ${MomentLimits.CLIP_SECONDS} 秒。让手腕和指尖入镜，双手靠近停一拍，再向两侧拉开。发布后可选回忆。",
            Modifier.fillMaxWidth().background(PaleGreen, RoundedCornerShape(12.dp)).padding(12.dp),
            fontSize = 13.sp, lineHeight = 20.sp, color = Pine)
    }
}

