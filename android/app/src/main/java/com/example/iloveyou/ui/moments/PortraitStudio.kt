package com.example.iloveyou.ui.moments

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.rows
import com.example.iloveyou.ui.components.PaperBars
import com.example.iloveyou.ui.theme.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

@Composable
internal fun PortraitStudio(
    api: GardenApi, rid: Long, entry: Long? = null, onClose: () -> Unit
) = key(api, rid, entry) {
    val book = remember { PortraitBook(api, rid, entry) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var active by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                active = false
                book.pause()
            }
            if (event == Lifecycle.Event.ON_START) active = true
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun back() {
        // A POST may already be in flight. Reopen with a fresh timeline instead
        // of navigating to a cached collection with an outdated submission limit.
        if (book.page == PortraitPage.Timeline || entry != null || !book.ready || book.busy) onClose()
        else book.home()
    }
    Dialog(onDismissRequest = { back() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        PaperBars()
        Surface(Modifier.fillMaxSize(), color = Paper) {
            if (active) PortraitBody(book, ::back)
        }
    }
}

@Composable
private fun PortraitBody(book: PortraitBook, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(book) {
        // A previous screen instance may still be disconnecting an interrupted POST.
        snapshotFlow { book.busy }.first { !it }
        book.run(this) { book.refresh() }
    }
    val waiting = book.entries.firstOrNull { it.waiting }
    LaunchedEffect(waiting?.id, book.busy, book.error) {
        if (waiting != null && !book.busy && book.error == null) {
            try {
                book.poll(waiting)
                if (!waiting.sample && book.entries.any { it.id == waiting.id && !it.waiting }) {
                    book.run(scope) { book.refresh() }
                }
            } catch (e: Exception) {
                book.error = e.messageForUser("暂时无法读取进度，可重新读取原任务")
            }
        }
    }
    val name = when (book.page) {
        PortraitPage.Timeline -> "三维时光档案"
        PortraitPage.Choose -> "选择照片点滴"
        PortraitPage.Compose -> "立体回忆"
        PortraitPage.Task -> if (book.task?.state == "preview") "预览立体回忆" else "立体回忆"
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Ink) }
            Column(Modifier.weight(1f)) {
                Text(name, fontSize = 19.sp, color = Ink, fontWeight = FontWeight.SemiBold)
                if (book.title.isNotBlank()) Text(book.title, color = Quiet, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (book.busy) CircularProgressIndicator(Modifier.size(20.dp), color = Pine, strokeWidth = 2.dp)
            else if (book.ready && book.page == PortraitPage.Timeline) {
                IconButton(onClick = { book.run(scope) { book.refresh() } }) {
                    Icon(Icons.Default.Refresh, if (book.sample) "刷新档案" else "刷新档案和额度", tint = Pine)
                }
                TextButton(onClick = { book.choose() }) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp), tint = Pine)
                    Text("选照片", color = Pine)
                }
            }
        }
        book.error?.let { message ->
            Row(Modifier.fillMaxWidth().background(Blush).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), color = Ink, fontSize = 14.sp)
                TextButton(enabled = !book.busy, onClick = {
                    book.run(scope) { book.refresh() }
                }) { Text("重新读取", color = Rose) }
            }
        }
        if (book.ready) key(book.page) {
            when (book.page) {
                PortraitPage.Timeline -> PortraitTimeline(book)
                PortraitPage.Choose -> PortraitChooser(book)
                PortraitPage.Compose -> book.source?.let { Composer(book, it) }
                PortraitPage.Task -> book.task?.let { PortraitTask(book, it, scope) }
            }
        }
    }
}

// A private, short-lived decode file is needed for EXIF orientation. No thumbnail
// or model survives disposal of this screen, even on a reused Android profile.
private val photoSlots = Semaphore(2)

@Composable
internal fun PortraitPhoto(
    book: PortraitBook, media: Long, maxSide: Int, modifier: Modifier,
    content: @Composable (Bitmap) -> Unit
) {
    val context = LocalContext.current
    var retry by remember(media) { mutableIntStateOf(0) }
    var image by remember(book, media, maxSide) { mutableStateOf<Bitmap?>(null) }
    var error by remember(book, media, maxSide) { mutableStateOf<String?>(null) }
    LaunchedEffect(book, media, maxSide, retry) {
        error = null
        try {
            image = withContext(Dispatchers.IO) {
                photoSlots.withPermit {
                    val file = File.createTempFile("memory-", ".tmp", context.cacheDir)
                    try {
                        book.api.download(media, file)
                        decodePhoto(file, maxSide)
                    } finally {
                        file.delete()
                    }
                }
            }
        } catch (e: Exception) {
            error = e.messageForUser("暂时无法打开点滴照片")
        }
    }
    val bitmap = image
    if (bitmap != null) content(bitmap) else Box(modifier, contentAlignment = Alignment.Center) {
        if (error == null) CircularProgressIndicator(Modifier.size(24.dp), color = Pine, strokeWidth = 2.dp)
        else if (maxSide < 400) Icon(Icons.Default.BrokenImage, "照片加载失败", tint = Quiet)
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(error.orEmpty(), color = Rose)
            TextButton(onClick = { retry++ }) { Text("重试", color = Pine) }
        }
    }
}

@Composable
private fun PortraitChooser(book: PortraitBook) {
    val scope = rememberCoroutineScope()
    var photos by remember { mutableStateOf(emptyList<PortraitSource>()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var issue by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(0) }
    LaunchedEffect(page) {
        loading = true
        issue = null
        try {
            val next = cursor?.let { "&cursor=$it" }.orEmpty()
            val response = book.api.get("relationships/${book.rid}/moments?photos_only=true&limit=24$next")
            photos = (photos + response.rows().filter { it.optString("media_type") == "image" }
                .map { PortraitSource.read(it) }).distinctBy { it.mid }
            cursor = if (response.isNull("next_cursor")) null else response.getString("next_cursor")
        } catch (e: Exception) {
            issue = e.messageForUser("暂时无法读取点滴")
        } finally {
            loading = false
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("选一张人物清晰的照片。想记住全身，尽量让头顶和鞋子都留在画面里。",
                color = Quiet, fontSize = 14.sp, lineHeight = 21.sp)
        }
        items(photos, key = { it.mid }) { photo ->
            val prior = book.entries.firstOrNull { it.mid == photo.mid && !it.saved }
                ?: book.entries.firstOrNull { it.mid == photo.mid }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Milk)
                .clickable(enabled = !book.busy) { book.run(scope) { book.edit(photo.mid) } }
                .padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val tile = Modifier.size(78.dp).clip(RoundedCornerShape(14.dp)).background(Mint)
                PortraitPhoto(book, photo.media, 256, tile) {
                    Image(it.asImageBitmap(), "点滴照片", tile, contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(photo.date.replace('-', '.'), color = Quiet, fontSize = 12.sp)
                    Text(photo.caption.ifBlank { "照片点滴" }, color = Ink, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                    if (prior != null) Text(if (prior.saved) "已收藏 · 可重新构图" else prior.progress,
                        color = Pine, fontSize = 13.sp)
                }
                Icon(Icons.Default.ChevronRight, null, tint = Pine)
            }
        }
        item {
            if (loading) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Pine)
            } else if (issue != null || cursor != null) {
                issue?.let { Text(it, color = Rose) }
                TextButton(onClick = { page++ }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (issue != null) "重试" else "更早的照片", color = Pine)
                }
            } else if (photos.isEmpty()) {
                Text("这里还没有照片。先到「点滴」记一笔，附上一张照片。", color = Ink)
            }
        }
    }
}

@Composable
private fun Composer(book: PortraitBook, photo: PortraitSource) {
    val scope = rememberCoroutineScope()
    // Bind the confirmation to the billing mode displayed after the last refresh.
    var confirmationMode by remember(photo, book.frame, book.day, book.sample) {
        mutableStateOf<Boolean?>(null)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("点滴发布于 " + photo.date.replace('-', '.'), Modifier.weight(1f), color = Quiet, fontSize = 14.sp)
            TextButton(onClick = { book.choose() }, enabled = !book.busy) { Text("换一张", color = Pine) }
        }
        PortraitPhoto(book, photo.media, 1600, Modifier.fillMaxWidth().height(300.dp)) { bitmap ->
            PortraitFraming(bitmap, book.frame, { if (!book.busy) book.reframe(it) },
                book.day, { if (!book.busy) book.date(it) })
            PortraitAvailability(book, composing = true)
            val waiting = book.entries.firstOrNull { it.waiting }
            if (waiting != null) TextButton(onClick = { book.showTask(waiting) }, enabled = !book.busy) {
                Text("先查看进行中的任务", color = Pine)
            } else if (book.canStart) {
                Button(onClick = {
                    if (book.sample) confirmationMode = false
                    else book.run(scope) {
                        // Quota can change while the photo is being framed. Refresh without submitting.
                        book.refresh()
                        confirmationMode = book.paidContinuation.takeIf {
                            book.page == PortraitPage.Compose && book.canStart
                        }
                    }
                }, enabled = !book.busy && portraitDateValid(book.day),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Pine)) {
                    Text(if (book.sample) "体验示例" else "生成立体人物形象")
                }
            } else TextButton(enabled = !book.busy, onClick = { book.run(scope) { book.refresh() } }) {
                Text(if (book.hunyuan) "刷新额度" else "重新连接", color = Pine)
            }
            if (confirmationMode == book.paidContinuation && book.canStart) {
                GenerationConfirmation(book, bitmap, dismiss = { confirmationMode = null }) {
                    if (confirmationMode != book.paidContinuation || book.busy) return@GenerationConfirmation
                    confirmationMode = null
                    book.run(scope) { book.start(authorized = book.hunyuan) }
                }
            }
        }
    }
}

@Composable
private fun GenerationConfirmation(
    book: PortraitBook, bitmap: Bitmap, dismiss: () -> Unit, submit: () -> Unit
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (book.sample) "用这幅构图作示例封面？" else "生成立体人物形象？", fontSize = 20.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PortraitCropPreview(bitmap, book.frame, Modifier.fillMaxWidth().height(150.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Ink))
                Text("拍摄时间  " + book.day.ifBlank { "待确认" })
                if (book.sample) {
                    Text("只在示例花园中预览固定陶俑，不会根据照片生成人物。", color = Quiet)
                } else {
                    Text(when {
                        !book.paidContinuation -> "本次生成会消耗 1 次共享额度。"
                        book.remaining > 0 -> "本次生成优先使用共享免费额度。免费额度用完后，腾讯云将按量计费，费用由梅间服务方承担。"
                        else -> "共享免费额度预计已用完。本次生成可能产生按量费用，由梅间服务方承担。"
                    },
                        color = Pine, fontWeight = FontWeight.Medium)
                    Text("确认即表示你有权使用这张照片，并同意将框选区域发给腾讯云混元。",
                        color = Quiet, fontSize = 14.sp, lineHeight = 21.sp)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !book.busy && book.canStart,
                onClick = submit) { Text(if (book.sample) "准备示例" else "确认并生成", color = Pine) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("再调整") } }
    )
}

@Composable
internal fun PortraitAvailability(book: PortraitBook, composing: Boolean = false) {
    val message = when {
        book.sample && composing -> "这张照片只用作封面。示例展示固定小陶俑，不消耗额度。"
        book.sample -> "示例花园只展示小陶俑。退出后无法找回这里的记录。"
        book.entries.any { it.waiting } -> "有一份立体回忆正在制作，完成后可以继续生成。"
        !book.hunyuan -> "生成服务暂时不可用。你仍然可以预览构图、回看已保存的形象。"
        book.paidContinuation && book.remaining == 0 -> "免费额度预计已用完。继续生成可能产生费用，由梅间服务方承担。回看免费。"
        book.paidContinuation -> "共享免费额度预计还剩 ${book.remaining} 次。用完后可继续生成，按量计费。回看免费。"
        book.remaining == 0 -> "当前没有可用的共享额度。稍后可以刷新，已保存的形象仍能回看。"
        composing -> return
        else -> "共享额度还剩 ${book.remaining} 次。回看已保存的形象不消耗额度。"
    }
    PortraitNote(message)
}

@Composable
internal fun PortraitNote(text: String) {
    Text(text, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Mint).padding(14.dp),
        color = Pine, fontSize = 14.sp, lineHeight = 21.sp)
}
