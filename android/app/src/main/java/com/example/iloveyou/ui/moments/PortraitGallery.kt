package com.example.iloveyou.ui.moments

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.iloveyou.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun PortraitTimeline(book: PortraitBook) {
    val scope = rememberCoroutineScope()
    val saved = book.saved
    val current = saved.firstOrNull { it.id == book.selected } ?: saved.firstOrNull()
    var remove by remember { mutableStateOf<PortraitTake?>(null) }
    var original by remember { mutableStateOf<Long?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)) {
        book.pending.forEach { item ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Blush)
                .clickable(enabled = !book.busy) { book.showTask(item) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Schedule, null, tint = Rose)
                Text("  ${item.label} · ${item.progress}", Modifier.weight(1f), color = Ink, fontSize = 14.sp)
                Icon(Icons.Default.ChevronRight, "继续查看", tint = Rose)
            }
        }
        if (current == null) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(Mint, Milk))).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Default.ViewInAr, null, tint = Pine, modifier = Modifier.size(40.dp))
                Text("从一张照片开始", color = Ink, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                Text(if (book.sample) "选一张照片当封面，转动小陶俑，体验立体回忆。"
                    else "从点滴里选一张照片，生成可以转动的立体人物形象。保存后，就能按拍摄时间回看。",
                    color = Quiet, fontSize = 15.sp, lineHeight = 24.sp)
                Button(onClick = { book.choose() }, enabled = !book.busy,
                    colors = ButtonDefaults.buttonColors(containerColor = Pine)) {
                    Text(when {
                        book.sample -> "选择照片体验"
                        book.canStart -> "选照片"
                        else -> "预览照片构图"
                    })
                }
            }
        } else {
            Text(current.label, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 23.sp)
            key(current.id) { PortraitCompare(book, current) }
            Filmstrip(book, saved, current)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(enabled = !book.busy, onClick = { original = current.mid }) {
                    Text("回看原帖", color = Pine)
                }
                if (book.canStart) TextButton(enabled = !book.busy, onClick = {
                    book.run(scope) { book.edit(current.mid) }
                }) { Text("重新制作", color = Pine) }
                IconButton(enabled = !book.busy, onClick = { remove = current }) {
                    Icon(Icons.Default.DeleteOutline, "删除档案", tint = Rose)
                }
            }
        }
        PortraitAvailability(book)
    }
    remove?.let { item ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("删除这份立体回忆？") },
            text = { Text("将从梅间移除模型、封面和这张照片正在准备的预览。原帖和原照会保留。" +
                if (item.sample) "" else "删除不会退回已用额度，也无法撤回已发送的照片。") },
            confirmButton = { TextButton(onClick = {
                remove = null
                book.run(scope) { book.forget(item) }
            }) { Text("删除档案", color = Rose) } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("取消") } })
    }
    original?.let { mid ->
        MomentDetail(book.api, book.rid, mid, onUnavailable = {
            book.run(scope) { book.refresh() }
        }, allowPortrait = false) { original = null }
    }
}

@Composable
private fun Filmstrip(book: PortraitBook, records: List<PortraitTake>, current: PortraitTake) {
    val position = records.indexOf(current).coerceAtLeast(0)
    val strip = rememberLazyListState()
    var scrub by remember(records, position) { mutableFloatStateOf(position.toFloat()) }
    LaunchedEffect(current.id) { strip.animateScrollToItem(position) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("回忆时间轴", color = Ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text("${position + 1} / ${records.size}", color = Quiet, fontSize = 13.sp)
        }
        if (records.size > 1) {
            Text("拖到 " + records[scrub.roundToInt().coerceIn(records.indices)].label + "，松手切换",
                color = Pine, fontSize = 13.sp)
            Slider(value = scrub, onValueChange = { scrub = it }, enabled = !book.busy,
                valueRange = 0f..records.lastIndex.toFloat(), steps = records.size - 2,
                onValueChangeFinished = { book.selected = records[scrub.roundToInt().coerceIn(records.indices)].id },
                colors = SliderDefaults.colors(thumbColor = Pine, activeTrackColor = Pine, inactiveTrackColor = Rule))
        }
        LazyRow(Modifier.fillMaxWidth(), state = strip, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            items(records, key = { it.id }) { item ->
                val selected = item.id == current.id
                Column(Modifier.width(104.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (selected) Mint else Milk)
                    .border(1.dp, if (selected) Pine else Rule, RoundedCornerShape(16.dp))
                    .clickable(enabled = !book.busy) { book.selected = item.id }.padding(7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    var cover by remember(item.id) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(item.id) {
                        try {
                            val bytes = book.api.portraitBytes(book.rid, item.id, cover = true)
                            cover = withContext(Dispatchers.Default) {
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // A missing thumbnail does not disable the entry or its original photo.
                        }
                    }
                    val tile = Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(11.dp))
                    val pic = cover
                    if (pic == null) Box(tile.background(Paper), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.LocalFlorist, null, tint = Rose)
                    } else Image(pic.asImageBitmap(), "回忆封面", tile, contentScale = ContentScale.Crop)
                    Text(item.label, Modifier.padding(top = 6.dp), color = if (selected) Pine else Quiet, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
internal fun PortraitTask(book: PortraitBook, item: PortraitTake, scope: CoroutineScope) {
    var decision by remember(item.id) { mutableStateOf("") }
    var rendered by remember(item.id) { mutableStateOf(false) }
    val replacement = book.saved.any { it.mid == item.mid }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(item.label, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        when {
            item.waiting -> {
                Text(item.progress, color = Pine, fontWeight = FontWeight.Medium)
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Pine)
                PortraitNote(if (item.phase == "uncertain") "还在确认是否提交成功，请勿重复生成。"
                    else "可以先回到「点滴」，再从这张照片或时间轴继续查看。")
            }
            item.state == "preview" -> {
                PortraitCompare(book, item) { rendered = true }
                Text(if (replacement) "保存后会替换原收藏。放弃此次预览会保留原收藏。"
                    else "预览只保留 24 小时。确认保存后，这张照片会出现在当前人物的时间轴。",
                    color = Quiet, fontSize = 14.sp, lineHeight = 21.sp)
                Button(enabled = !book.busy && rendered, onClick = {
                    if (replacement) decision = "save" else book.run(scope) { book.save(item) }
                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Pine)) {
                    Text(when {
                        !rendered -> "请先查看模型"
                        replacement -> "替换原收藏"
                        else -> "保存到时间轴"
                    })
                }
            }
            else -> {
                Text(item.progress, color = Rose, fontSize = 19.sp)
                if (item.error.isNotBlank()) Text(item.error, color = Quiet)
                if (!item.sample && item.phase == "uncertain") {
                    PortraitNote("这次提交可能已消耗额度，请先联系管理员核对，避免重复生成。")
                } else if (!book.canStart) PortraitAvailability(book)
                else if (item.error.isBlank()) Text("可以回到照片重新选择构图。", color = Quiet)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(enabled = !book.busy, onClick = { decision = "discard" }) {
                Text(if (item.waiting && item.sample) "取消任务" else "放弃本次", color = Rose)
            }
            if (!item.waiting && book.canStart && item.phase != "uncertain") TextButton(enabled = !book.busy,
                onClick = { decision = "edit" }) { Text("重新构图", color = Pine) }
        }
    }
    if (decision.isNotEmpty()) {
        val choice = decision
        val save = choice == "save"
        AlertDialog(onDismissRequest = { decision = "" },
            title = { Text(if (save) "替换这一天的收藏？" else "放弃本次制作？") },
            text = { Text(if (save) "原模型和封面会被替换，点滴中的照片会保留。"
                else "梅间会清除本次预览，原帖和之前已保存的档案不受影响。" +
                    if (item.sample) "" else "已发送的照片无法撤回，已用额度不会退回。") },
            confirmButton = { TextButton(onClick = {
                decision = ""
                book.run(scope) {
                    if (save) book.save(item) else book.forget(item, editAgain = choice == "edit")
                }
            }) { Text(if (save) "替换" else "确认放弃", color = Rose) } },
            dismissButton = { TextButton(onClick = { decision = "" }) { Text("返回") } })
    }
}

@Composable
private fun PortraitCompare(book: PortraitBook, item: PortraitTake, onRendered: () -> Unit = {}) {
    var view by remember(item.id) { mutableIntStateOf(0) }
    val area = Modifier.fillMaxWidth().height(340.dp).clip(RoundedCornerShape(18.dp)).background(Ink)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            CategoryChip(if (item.sample) "示例模型" else "立体形象", view == 0) { view = 0 }
            CategoryChip("选中构图", view == 1) { view = 1 }
            CategoryChip("当日照片", view == 2) { view = 2 }
        }
        if (view == 0) {
            Text(if (item.sample) "示例小陶俑 · 与所选照片无关" else "照片中看不到的部分由系统补全，可能与本人有差异。",
                color = Quiet, fontSize = 14.sp, lineHeight = 21.sp)
            PortraitModel(book, item, onRendered)
        } else PortraitPhoto(book, item.media, 1600, area) { photo ->
            if (view == 1) PortraitCropPreview(photo, item.frame, area)
            else PhotoStage(photo, false, area, zoom = true)
        }
    }
}

@Composable
private fun PortraitModel(book: PortraitBook, item: PortraitTake, onRendered: () -> Unit) {
    var bytes by remember(item.id) { mutableStateOf<ByteArray?>(null) }
    var problem by remember(item.id) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(item.id, attempt) {
        problem = null
        try {
            bytes = book.api.portraitBytes(book.rid, item.id, cover = false)
        } catch (e: Exception) {
            problem = e.messageForUser("模型暂时无法读取，可以切回当日照片")
        }
    }
    val model = bytes
    val area = Modifier.fillMaxWidth().height(340.dp)
    if (model != null) Box(area) {
        PortraitViewer(model, area, onRendered)
        Text(if (item.sample) "示例模型" else "照片建模",
            Modifier.padding(10.dp).clip(RoundedCornerShape(20.dp)).background(Ink.copy(alpha = .76f))
                .padding(horizontal = 10.dp, vertical = 4.dp), color = Paper, fontSize = 12.sp)
    }
    else Box(area.clip(RoundedCornerShape(18.dp)).background(Milk), contentAlignment = Alignment.Center) {
        if (problem == null) CircularProgressIndicator(color = Pine)
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(problem.orEmpty(), color = Quiet)
            TextButton(onClick = { attempt++ }) { Text("再试一次", color = Pine) }
        }
    }
}
