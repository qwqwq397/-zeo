package com.example.iloveyou.ui.moments

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.example.iloveyou.ui.theme.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun ColumnScope.PlumEditor(session: PlumSession, film: PlumManifest, save: () -> Unit) {
    val output = session.output
    val preview = session.showExport && output != null
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 14.dp, bottom = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        fun mode(original: Boolean, result: Boolean) {
            session.playing = false
            session.showOriginal = original
            session.showExport = result
        }
        CategoryChip("原片", session.showOriginal) { mode(true, false) }
        CategoryChip(if (session.picks.isEmpty()) "花迹预览" else "互动预览",
            !session.showOriginal && !preview) { mode(false, false) }
        if (output != null) CategoryChip("成片", preview) { mode(false, true) }
        if (!preview && session.picks.isNotEmpty()) {
            IconButton(session::undoEdit, enabled = session.canUndo, modifier = Modifier.size(36.dp)) {
                Icon(Icons.AutoMirrored.Outlined.Undo, "撤销上次调整")
            }
            TextButton({ session.replace(film.original, 0) }, enabled = session.events != film.original,
                contentPadding = PaddingValues(horizontal = 6.dp), modifier = Modifier.height(36.dp)) {
                Text("恢复构图", fontSize = 13.sp)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp)) {
        if (maxWidth > maxHeight * 1.35f) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlumMovie(session, film, Modifier.fillMaxHeight().weight(1f))
                PlumPanel(session, film, preview, Modifier.fillMaxHeight().weight(1f))
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                PlumMovie(session, film, Modifier.fillMaxWidth().weight(if (session.picks.isEmpty() || preview) 2.6f else 1.62f))
                PlumPanel(session, film, preview, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (preview) OutlinedButton({ session.showExport = false; session.playing = false }) {
            Text("继续编辑")
        } else if (session.events.isEmpty()) OutlinedButton(session::backToPicks,
            modifier = Modifier.weight(1.1f).heightIn(min = 46.dp)) {
            Text(if (session.picks.isEmpty()) "选回忆" else "重选片段")
        } else OutlinedButton({ session.playing = false; session.confirmSave = true },
            enabled = session.events.isNotEmpty(), modifier = Modifier.weight(1.1f)
                .heightIn(min = 46.dp).testTag("plumSaveInteraction"), contentPadding = PaddingValues(5.dp)) {
            Text("保存互动版")
        }
        if (preview) Button(save, Modifier.weight(1f).heightIn(min = 46.dp).testTag("plumSave")) {
            Icon(Icons.Outlined.Download, null, Modifier.size(17.dp))
            Text("  另存 MP4")
        } else Button({ session.playing = false; session.confirmExport = true },
            Modifier.weight(1f).heightIn(min = 46.dp).testTag("plumExport")) {
            Text("导出视频")
        }
    }
    if (session.confirmExport) PlumExportSettings(session)
    if (session.confirmSave) PlumSaveInteraction(session)
}

@Composable
private fun PlumPanel(session: PlumSession, film: PlumManifest, preview: Boolean, modifier: Modifier) {
    val events = if (preview) session.output!!.events else session.events
    val index = session.focused
    val selected = events.getOrNull(index)
    val inView by remember(events) {
        derivedStateOf { events.indexOfFirst { it.active(session.playhead) } }
    }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (session.picks.isEmpty()) {
            val found = film.tips.isNotEmpty()
            Text(when {
                preview -> "成片已就绪"
                session.showOriginal -> "正在看原片"
                found -> "已识别到指尖轨迹"
                else -> "这段视频里没有找到清晰的指尖"
            }, color = Pine, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(when {
                preview -> if (found) "成片只包含原片和花迹，没有加入其他点滴。" else "未识别到指尖，成片只保留原片。"
                session.showOriginal -> "点「花迹预览」查看识别结果。"
                found -> "梅花会跟着指尖绽放。点「选回忆」可加入照片和文字，再识别拉幕和翻页。"
                else -> "点「选回忆」重选片段。试着让手腕和指尖完整入镜，在光线充足处慢慢移动食指。"
            }, color = Quiet, fontSize = 14.sp, lineHeight = 21.sp)
            if (!preview && film.notice.isNotBlank() && (found || film.notice.contains("手部"))) {
                Text(film.notice, color = Pine, fontSize = 13.sp)
            }
            return@Column
        }
        if (preview) {
            Text("成片已就绪", fontSize = 18.sp, color = Pine, fontWeight = FontWeight.SemiBold)
            Text("${events.size} 段回忆  ·  ${events.count { it.bud }} 段遗憾  ·  " +
                if (session.output?.keepAudio == true) "保留原声（如有）" else "静音",
                color = Quiet, fontSize = 13.sp)
            Text("在梅间点相纸能回到原帖。另存的 MP4 只保留画面和声音，删除原帖也不会收回。", color = Quiet, fontSize = 14.sp)
        } else {
            if (film.notice.isNotBlank() && (film.suggestions.isEmpty() || events.isEmpty())) {
                Text(film.notice, color = Pine, fontSize = 14.sp, lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium)
            }
            if (events.isEmpty() && film.suggestions.isNotEmpty()) {
                Text("这次没自动放照片。点下方「＋ 插入」放一张，或采用时间建议。", color = Quiet,
                    fontSize = 13.sp, lineHeight = 19.sp)
                OutlinedButton(session::useSuggestions, modifier = Modifier.testTag("plumArrange")) {
                    Icon(Icons.Outlined.Schedule, null, Modifier.size(16.dp))
                    Text("  按时间排片 · ${film.suggestions.size} 条")
                }
            } else if (events.isNotEmpty()) {
                Text(when {
                    session.showOriginal -> "正在看原片。点时间轴上的一张相纸切回预览。"
                    film.version < 2 -> "点相纸看原帖 · 拖动定位 · 双指缩放"
                    events.all { it.gesture == "manual" } -> "手动排版 · 拖动相纸定位，双指缩放"
                    else -> "点相纸或收尾的梅花回看原帖 · 拖动调整落点"
                }, color = Quiet, fontSize = 13.sp)
            }
        }
        if (events.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            itemsIndexed(events) { i, event ->
                val number = session.picks.indexOfFirst { it.id == event.target } + 1
                val action = when (event.gesture) {
                    "reveal" -> "拉幕"
                    "swipe_next" -> "下一张"
                    "swipe_prev" -> "上一张"
                    else -> "手动"
                }
                val highlight = if (session.playing || preview) inView == i else index == i
                val background = if (event.bud) Mint else Blush
                val tone = if (event.bud) Pine else Rose
                val shape = RoundedCornerShape(14.dp)
                Column(Modifier.clip(shape).background(if (highlight) background else Milk)
                    .border(1.dp, if (highlight) tone else Rule, shape)
                    .clickable {
                        if (preview) {
                            session.playing = false
                            session.playhead = event.middle
                        } else session.select(i)
                    }.padding(horizontal = 12.dp, vertical = 7.dp)) {
                    Text("$number · $action", color = tone, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text("${plumTime(event.start)} – ${plumTime(event.end)}", color = Quiet, fontSize = 11.sp)
                }
            }
        } else if (!preview && film.suggestions.isEmpty()) {
            Text("当前没有相纸，可从回忆列添加。", color = Quiet, fontSize = 13.sp)
        }
        val visible = events.getOrNull(inView)
        if (visible != null) {
            val pick = session.picks.firstOrNull { it.id == visible.target }
            if (pick != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(if (pick.bud) Mint else Blush)
                .clickable(onClickLabel = "打开点滴原帖") { session.openDetail(pick.id) }
                .testTag("plumOriginal").padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (pick.bud) Icons.Outlined.Spa else Icons.Outlined.LocalFlorist,
                    "梅花签", tint = if (pick.bud) Pine else Rose, modifier = Modifier.size(20.dp))
                Text("  ${pick.title}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontSize = 14.sp)
                Text("看原帖  ›", color = if (pick.bud) Pine else Rose, fontSize = 13.sp)
            }
        }
        if (!preview && selected != null) PlumAdjust(session, film, selected, index)
        if (!preview) {
            PlumShelf(session, film)
            Text("临时预览最长保留 24 小时，退出会清除。保存互动版后可从原视频再次打开。",
                color = Quiet, fontSize = 12.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun PlumAdjust(session: PlumSession, film: PlumManifest, selected: PlumEvent, index: Int) {
    val target = session.picks.indexOfFirst { it.id == selected.target } + 1
    val left = session.events.getOrNull(index - 1)?.end ?: 0
    val right = session.events.getOrNull(index + 1)?.start ?: film.duration
    val minDuration = minOf(film.duration, 300)
    var adjusting by remember(index) { mutableStateOf(false) }
    fun adjust(event: PlumEvent) {
        if (!adjusting) {
            session.rememberEdit()
            adjusting = true
        }
        session.edit(index, event)
        session.select(index)
    }
    Column(Modifier.fillMaxWidth().background(Milk, RoundedCornerShape(16.dp))
        .padding(horizontal = 13.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("回忆 $target  ·  ${plumTime(selected.start)} – ${plumTime(selected.end)}",
                Modifier.weight(1f), fontSize = 13.sp, color = Ink, fontWeight = FontWeight.Medium)
            IconButton({
                session.replace(session.events.toMutableList().apply { removeAt(index) }, index)
            }) { Icon(Icons.Outlined.DeleteOutline, "删除本次展示", tint = Quiet) }
        }
        if (right > left + minDuration) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("时间", color = Pine, fontSize = 13.sp)
                RangeSlider(value = selected.start.toFloat()..selected.end.toFloat(),
                    onValueChange = { range ->
                        val start = range.start.roundToInt().coerceIn(left, selected.end - minDuration)
                        val end = range.endInclusive.roundToInt().coerceIn(start + minDuration, right)
                        adjust(selected.copy(start = start, end = end,
                            gesture = if (film.version >= 2 && start != selected.start) "manual" else selected.gesture))
                    }, onValueChangeFinished = { adjusting = false }, valueRange = left.toFloat()..right.toFloat(),
                    modifier = Modifier.weight(1f).testTag("plumInterval"))
            }
        }
        val aspect = selected.h / selected.w
        val min = maxOf(.08f, .08f / aspect)
        val max = minOf(1f, 1f / aspect)
        if (max > min) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("大小", color = Pine, fontSize = 13.sp)
            Slider(value = selected.w.coerceIn(min, max), valueRange = min..max,
                onValueChange = { adjust(selected.transform(scale = it / selected.w)) },
                onValueChangeFinished = { adjusting = false }, modifier = Modifier.weight(1f).testTag("plumScale"))
            Text("${(selected.w * 100).roundToInt()}%", color = Quiet, fontSize = 12.sp)
        }
    }
}

@Composable
private fun PlumShelf(session: PlumSession, film: PlumManifest) {
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(false) }
    val selected = session.events.getOrNull(session.focused)
    fun bind(pick: PlumPick, replace: Boolean) {
        session.playing = false
        val time = session.playhead
        pending = true
        scope.launch {
            try {
                session.loadPick(pick.id)
                if (session.manifest !== film || pick !in session.picks) return@launch
                val ratio = session.photo(pick.id)?.let { it.width.toFloat() / it.height }
                val events = session.events
                val index = session.focused
                if (replace) {
                    if (selected == null || events.getOrNull(index) != selected) return@launch
                    val updated = film.fitPaper(selected.copy(target = pick.id, bud = pick.bud), ratio)
                    session.replace(events.toMutableList().apply { set(index, updated) }, index)
                } else {
                    val new = film.insertAt(events, pick, time)?.let { film.fitPaper(it, ratio) }
                    if (new == null) session.message = "片中没有足够空隙。缩短一段展示，或直接替换相纸。"
                    else {
                        val sorted = (events + new).sortedBy { it.start }
                        session.replace(sorted, sorted.indexOf(new))
                        if (new.start != time) session.message = "已放在最近的空隙，从 ${plumTime(new.start)} 开始。"
                    }
                }
            } catch (e: Exception) {
                session.message = e.messageForUser("回忆加载失败，请重试")
            } finally { pending = false }
        }
    }
    Text("回忆列  ·  ${session.picks.size}", color = Pine, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    Text("点开查看原帖，未排入时间轴的回忆不会出现在成片中。", color = Quiet, fontSize = 12.sp, lineHeight = 17.sp)
    if (pending) LinearProgressIndicator(Modifier.fillMaxWidth())
    session.picks.forEachIndexed { i, pick ->
        key(pick.id) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Milk).padding(7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable { session.openDetail(pick.id) },
                    verticalAlignment = Alignment.CenterVertically) {
                    PlumThumbnail(session, pick, Modifier.size(42.dp))
                    Column(Modifier.padding(start = 8.dp)) {
                        Text("${i + 1}  ${if (pick.bud) "遗憾" else "美好"}", fontSize = 11.sp,
                            color = if (pick.bud) Pine else Rose)
                        Text(pick.title, maxLines = 1, fontSize = 13.sp, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (selected != null && selected.target != pick.id) {
                    TextButton({ bind(pick, true) }, enabled = !pending, contentPadding = PaddingValues(2.dp)) {
                        Text("替换", fontSize = 12.sp)
                    }
                }
                TextButton({ bind(pick, false) }, enabled = !pending, contentPadding = PaddingValues(2.dp)) {
                    Text("＋ 插入", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun PlumExportSettings(session: PlumSession) {
    var audio by remember { mutableStateOf(true) }
    var buds by remember { mutableStateOf(false) }
    val budCount = session.events.count { it.bud }
    val count = session.events.size - if (buds) 0 else budCount
    AlertDialog(
        onDismissRequest = { session.confirmExport = false },
        title = { Text("导出指尖开梅", fontFamily = BrushFont, fontSize = 25.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("$count 段回忆  ·  最长边 1280  ·  30 帧/秒", color = Pine)
                if (budCount > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(buds, { buds = it }, modifier = Modifier.testTag("plumIncludeBuds"))
                        Text("带上 $budCount 段遗憾及已勾选的和解文字")
                    }
                    if (!buds) Text("默认不导出遗憾。", color = Quiet, fontSize = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(audio, { audio = it })
                    Text("保留原声（如有）")
                }
                if (count == 0) Text("这次只保留原片和已有花迹。", color = Rose, fontSize = 13.sp)
                Text("请检查照片、文字和原声中的私人信息。先在梅间私下预览，确认后再另存。普通 MP4 不含原帖链接。",
                    color = Quiet, fontSize = 13.sp, lineHeight = 20.sp)
            }
        },
        dismissButton = { TextButton({ session.confirmExport = false }) { Text("再看看") } },
        confirmButton = {
            Button({ session.export(buds, audio) }, modifier = Modifier.testTag("plumRender")) { Text("生成成片") }
        })
}

@Composable
private fun PlumSaveInteraction(session: PlumSession) {
    val events = session.events
    val buds = events.count { it.bud }
    var consent by remember(events) { mutableStateOf(false) }
    val update = session.savedCount > 0 || session.savedReadFailed
    AlertDialog(
        onDismissRequest = { session.confirmSave = false },
        title = { Text(if (update) "更新互动版？" else "保存互动版", fontFamily = BrushFont, fontSize = 26.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("只保存时间轴上的 ${events.size} 张相纸。下次登录后，仍可在原视频上点开回忆。", color = Ink)
                if (update) Text("每段原片只保留一份互动版，本次保存会覆盖之前的排版。", color = Rose)
                if (buds > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(consent, { consent = it }, modifier = Modifier.testTag("plumSaveBuds"))
                    Text("确认保留 $buds 段遗憾和已勾选的和解文字", color = Pine)
                }
                Text("仅自己可见，随时可移除。删除来源会让相应回忆失效。保存互动版不会生成 MP4。",
                    color = Quiet, fontSize = 13.sp, lineHeight = 20.sp)
            }
        },
        dismissButton = { TextButton({ session.confirmSave = false }) { Text("返回编辑") } },
        confirmButton = {
            Button(session::saveInteractive, enabled = events.isNotEmpty() && (buds == 0 || consent),
                modifier = Modifier.testTag("plumConfirmSave")) { Text(if (update) "确认覆盖" else "确认保存") }
        })
}
