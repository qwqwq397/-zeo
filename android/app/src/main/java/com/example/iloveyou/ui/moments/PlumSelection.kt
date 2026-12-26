package com.example.iloveyou.ui.moments

import android.app.DatePickerDialog
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.example.iloveyou.R
import com.example.iloveyou.data.repository.MomentLimits.CLIP_MS
import com.example.iloveyou.data.repository.MomentLimits.CLIP_SECONDS
import com.example.iloveyou.data.repository.rows
import com.example.iloveyou.ui.theme.*
import kotlin.math.roundToInt
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

@Composable
internal fun ColumnScope.PlumSelection(session: PlumSession, notes: List<JSONObject>) {
    var kind by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Frame?>(null) }
    var retryCover by remember(session) { mutableIntStateOf(0) }
    var coverFailed by remember(session) { mutableStateOf(false) }
    LaunchedEffect(session, retryCover) {
        coverFailed = false
        try {
            // A seek-heavy MP4 may need more than the small remote-cover cache.
            // Read the full private original only when the user explicitly asks.
            if (retryCover > 0) loadMedia(session.api, session.video.getLong("media_id"), session.source)
            val frame = session.cover()
            preview = frame
            session.clip = session.clip.withSource(frame.duration)
        } catch (_: Exception) {
            ensureActive()
            coverFailed = true
        }
    }
    val context = LocalContext.current
    var retrySaved by remember { mutableIntStateOf(0) }
    LaunchedEffect(session.queryRevision, retrySaved) { session.checkSaved() }
    val picks = session.picks
    val key = listOf(query, date, kind, session.queryRevision)
    var cursor by remember(key) { mutableStateOf<String?>(null) }
    var next by remember(key) { mutableStateOf<String?>(null) }
    var choices by remember(key) { mutableStateOf(listOf<PlumPick>()) }
    var loading by remember(key) { mutableStateOf(true) }
    var failure by remember(key) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(key, cursor, attempt) {
        loading = true
        failure = null
        try {
            if (query.isNotEmpty()) delay(300)
            val path = buildString {
                append("relationships/${session.person.id}/moments?limit=20")
                if (kind.isNotEmpty()) append("&kind=$kind")
                if (date.isNotEmpty()) append("&date=$date")
                if (query.isNotBlank()) append("&q=${Uri.encode(query.trim())}")
                cursor?.let { append("&cursor=${Uri.encode(it)}") }
            }
            val response = session.api.plumGet(path)
            val page = response.rows().filter { it.optString("media_type") != "video" }
                .map { it.plumPick() }
            choices = (choices + page).distinctBy { it.id }
            next = response.optString("next_cursor").takeUnless {
                response.isNull("next_cursor") || it.isBlank()
            }
        } catch (e: Exception) {
            failure = e.messageForUser("暂时读不到点滴")
        } finally {
            loading = false
        }
    }

    fun toggle(pick: PlumPick, bud: Boolean) {
        val at = picks.indexOfFirst { it.id == pick.id }
        if (at >= 0) {
            session.picks = if (picks[at].bud == bud) picks - picks[at]
            else picks.toMutableList().apply { set(at, picks[at].copy(bud = bud)) }
        } else if (picks.size < 30) {
            session.picks = picks + pick.copy(bud = bud)
        } else session.message = "一次最多选 30 条，移除一条后再添加。"
    }

    if (session.savedReadFailed) {
        TextButton({ retrySaved++ }, Modifier.padding(horizontal = 14.dp)) { Text("查看已存互动版失败 · 重试") }
    } else if (session.savedCount > 0) {
        PlumSavedVersion(session)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CategoryChip("选回忆", !selectedOnly) { selectedOnly = false }
        CategoryChip("已选顺序  ${picks.size}", selectedOnly) { selectedOnly = true }
        Spacer(Modifier.weight(1f))
        if (picks.isNotEmpty()) Text("遗憾 ${picks.count { it.bud }}", color = Quiet, fontSize = 12.sp)
    }
    key(selectedOnly) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(14.dp, 6.dp, 14.dp, 18.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (selectedOnly) {
                item {
                    Text(if (picks.isEmpty()) "还没选回忆。点「选回忆」添加图文，也可以直接看花迹。"
                        else "按这个顺序翻开。片段放不下的点滴留在回忆列。", color = Quiet, fontSize = 14.sp)
                }
            } else {
                item {
                    PlumIntro(session, preview)
                    if (coverFailed) {
                        TextButton({ retryCover++ }) { Text("封面未载入 · 读取原片选片段") }
                    } else if (retryCover > 0 && preview == null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                item {
                    OutlinedTextField(value = query, onValueChange = { query = it.take(60) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(19.dp),
                        placeholder = { Text("搜索点滴正文", fontSize = 14.sp) },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton({ query = "" }) {
                                Icon(Icons.Outlined.Close, "清空关键词")
                            } else IconButton({
                                val now = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
                                DatePickerDialog(context, { _, year, month, day ->
                                    date = String.format(Locale.ROOT, "%04d-%02d-%02d", year, month + 1, day)
                                }, now[Calendar.YEAR], now[Calendar.MONTH], now[Calendar.DAY_OF_MONTH]).show()
                            }) { Icon(Icons.Outlined.CalendarToday, "按日期筛选") }
                        })
                    if (date.isNotBlank()) TextButton({ date = "" }) { Text("$date 北京时间   ×") }
                }
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        CategoryChip("全部", kind.isBlank()) { kind = "" }
                        Mood.entries.forEach { mood ->
                            CategoryChip(if (mood == Mood.Conflict) "心结" else mood.title,
                                kind == mood.key, mood) { kind = mood.key }
                        }
                    }
                }
                if (choices.isEmpty() && !loading && next == null && failure == null) item {
                    Text(if (notes.none { it.optString("media_type") != "video" })
                        "这段视频可以直接看花迹。想拉开相纸，先在当前「你」的「点滴」里发一张照片或一段文字。"
                        else "这次没有找到图文点滴，试试换一个筛选条件。", color = Quiet, fontSize = 14.sp)
                }
            }
            items(if (selectedOnly) picks else choices, key = { it.id }) { pick ->
                val order = picks.indexOfFirst { it.id == pick.id }
                val active = picks.getOrNull(order)
                PlumPickRow(session, active ?: pick, order, selectedOnly, { toggle(pick, it) })
            }
            if (!selectedOnly) item {
                when {
                    loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    failure != null -> TextButton({ attempt++ }) { Text("$failure · 重试") }
                    next != null -> OutlinedButton({ cursor = next }, Modifier.fillMaxWidth()) { Text("看更早的点滴") }
                }
            }
        }
    }
    Surface(tonalElevation = 2.dp, shadowElevation = 4.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val flowersOnly = picks.isEmpty()
            Text(when {
                flowersOnly -> "直接识别指尖，或点图文下的「美好」「选作遗憾」加入回忆。"
                session.manual -> "已选 ${picks.size} 条 · 拖动相纸调整位置和时间。"
                picks.size == 1 -> "已选 1 条 · 两根食指靠近，停一下再拉开。另选一条可翻页。"
                else -> "已选 ${picks.size} 条 · 双手拉开相纸，看清照片后再张掌横挥。"
            }, color = Pine, fontSize = 13.sp, lineHeight = 18.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (!flowersOnly) {
                    CategoryChip("手势", !session.manual) { session.manual = false }
                    Box(Modifier.testTag("plumManual")) {
                        CategoryChip("手动", session.manual) { session.manual = true }
                    }
                }
                Button(session::prepare, Modifier.weight(1f).heightIn(min = 48.dp).testTag("plumNext"),
                    contentPadding = PaddingValues(6.dp)) {
                    if (flowersOnly) {
                        Icon(Icons.Outlined.LocalFlorist, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(when {
                        flowersOnly -> "只看花迹"
                        session.manual -> "手动排版"
                        else -> "识别手势"
                    }, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun PlumIntro(session: PlumSession, preview: Frame?) {
    var trim by rememberSaveable { mutableStateOf(false) }
    val clip = session.clip
    val duration = clip.sourceMs
    val canTrim = duration > PlumClip.MIN_MS
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Milk)) {
        Box(Modifier.fillMaxWidth()) {
            Image(painterResource(R.drawable.valley), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop,
                alpha = .56f)
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (preview != null) {
                    Image(preview.bitmap.asImageBitmap(), "原片封面",
                        Modifier.size(72.dp, 94.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop)
                    Spacer(Modifier.width(14.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("让手心开出那一天", fontFamily = BrushFont, fontSize = 22.sp, color = Ink)
                    Text(if (session.manual && session.picks.isNotEmpty()) "挑两三条回忆，在画面中拖动相纸，调节大小和时间。"
                        else "单指画梅。两根食指或双手捏合后靠近，停一拍再向两边拉开。留两秒看照片。",
                        color = Ink, fontSize = 13.sp, lineHeight = 19.sp)
                    val range = "${plumTime(clip.start)} – ${plumTime(clip.end)}"
                    Text(if (canTrim) "$range    " + if (trim) "收起" else "选片段 ›"
                        else "原片开头 · 最长 $CLIP_SECONDS 秒",
                        Modifier.fillMaxWidth().testTag("plumTrim")
                            .clickable(enabled = canTrim) { trim = !trim }.padding(vertical = 5.dp),
                        fontWeight = FontWeight.SemiBold, color = Pine, fontSize = 13.sp)
                }
            }
        }
        if (trim && canTrim) Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
            Text("原片 ${plumTime(duration)}  ·  最长选 $CLIP_SECONDS 秒，不修改原片", color = Quiet, fontSize = 13.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (seconds in listOf(10, 25, CLIP_SECONDS)) {
                    val ms = seconds * 1000
                    if (ms <= duration) CategoryChip("$seconds 秒", clip.duration == ms) {
                        session.clip = clip.preset(ms)
                    }
                }
                TextButton({ session.clip = PlumClip().withSource(duration.toLong()) }) {
                    Text(if (duration <= CLIP_MS) "选整段" else "重置")
                }
            }
            Text("起点  ${plumTime(clip.start)}", color = Quiet, fontSize = 13.sp)
            Slider(clip.start.toFloat(), { session.clip = clip.move(it.roundToInt()) },
                valueRange = 0f..clip.latestStart.toFloat(), modifier = Modifier.testTag("plumClipStart"))
            Text("截取  ${plumTime(clip.duration)}", color = Quiet, fontSize = 13.sp)
            if (clip.maxDuration > PlumClip.MIN_MS) Slider(clip.duration.toFloat(),
                { session.clip = clip.resize(it.roundToInt()) },
                valueRange = PlumClip.MIN_MS.toFloat()..clip.maxDuration.toFloat(),
                modifier = Modifier.testTag("plumClipDuration"))
        }
    }
}

@Composable
internal fun PlumThumbnail(session: PlumSession, pick: PlumPick, modifier: Modifier) {
    val media = pick.photo
    var visible by remember(media) { mutableStateOf(false) }
    val bitmap by produceState<android.graphics.Bitmap?>(null, media, visible) {
        if (media != null && visible && value == null) {
            delay(100)
            value = runCatching { session.thumbnail(media) }.getOrNull()
        }
    }
    Box(modifier.watchMedia { visible = it }.clip(RoundedCornerShape(12.dp)).background(if (pick.bud) Mint else Blush),
        contentAlignment = Alignment.Center) {
        bitmap?.let {
            Image(it.asImageBitmap(), "回忆照片", Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } ?: Icon(if (media == null) Icons.Outlined.EditNote else Icons.Outlined.Photo, null,
            tint = if (pick.bud) Pine else Rose)
    }
}

@Composable
private fun PlumPickRow(
    session: PlumSession, pick: PlumPick, order: Int, reorder: Boolean, toggle: (Boolean) -> Unit
) {
    val selected = order >= 0
    val picks = session.picks
    val tone = if (pick.bud) Pine else Rose
    val shape = RoundedCornerShape(18.dp)
    fun move(to: Int) {
        session.picks = picks.toMutableList().apply { add(to, removeAt(order)) }
    }
    Column(Modifier.fillMaxWidth().background(Milk, shape)
        .border(1.dp, if (selected) tone else Rule, shape).padding(11.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp))
            .clickable(onClickLabel = "预览原帖") { session.openDetail(pick.id) },
            verticalAlignment = Alignment.CenterVertically) {
            PlumThumbnail(session, pick, Modifier.size(52.dp))
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                val mood = when (pick.kind) { "sweet" -> "甜蜜"; "conflict" -> "心结"; else -> "日常" }
                Text("${pick.date}   ·   $mood", fontSize = 11.sp, color = Quiet)
                Text(pick.title, fontSize = 15.sp, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (selected) Box(Modifier.size(27.dp).background(tone, CircleShape), contentAlignment = Alignment.Center) {
                Text("${order + 1}", color = Milk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            } else Icon(Icons.AutoMirrored.Outlined.OpenInNew, "查看原帖", tint = Quiet, modifier = Modifier.size(18.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (reorder) {
                Text(if (pick.bud) "遗憾 · 花苞" else "美好 · 梅花", Modifier.weight(1f), color = tone, fontSize = 13.sp)
                IconButton({ move(order - 1) }, enabled = order > 0) { Icon(Icons.Outlined.ArrowUpward, "上移") }
                IconButton({ move(order + 1) }, enabled = order < picks.lastIndex) { Icon(Icons.Outlined.ArrowDownward, "下移") }
                IconButton({ toggle(pick.bud) }) { Icon(Icons.Outlined.Close, "移除选择") }
            } else {
                if (pick.kind != "conflict") FilterChip(
                    selected = selected && !pick.bud, onClick = { toggle(false) }, label = { Text("美好") },
                    modifier = Modifier.testTag("plumBloom-${pick.id}"),
                    leadingIcon = { Icon(Icons.Outlined.LocalFlorist, null, Modifier.size(16.dp), tint = Rose) }
                ) else Text("不默认加入", fontSize = 12.sp, color = Quiet)
                FilterChip(
                    selected = selected && pick.bud, onClick = { toggle(true) }, label = { Text("选作遗憾") },
                    modifier = Modifier.testTag("plumBud-${pick.id}"),
                    leadingIcon = { Icon(Icons.Outlined.Spa, null, Modifier.size(16.dp), tint = Pine) })
            }
        }
        if (selected && pick.bud && pick.kind == "conflict" && pick.repair != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(pick.includeRepair, { checked ->
                    session.picks = picks.toMutableList().apply { set(order, pick.copy(includeRepair = checked)) }
                })
                Text("附上和解文字", fontSize = 13.sp, color = Pine)
            }
            if (pick.includeRepair) Text(pick.repair, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontSize = 13.sp, color = Quiet)
        }
    }
}

@Composable
private fun PlumSavedVersion(session: PlumSession) {
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmOpen by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
        .clip(RoundedCornerShape(19.dp)).background(Mint).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).testTag("plumOpenSaved")
            .clickable { if (session.picks.isEmpty()) session.openSaved() else confirmOpen = true }
            .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.PlayCircle, null, Modifier.size(30.dp), tint = Pine)
            Column(Modifier.padding(start = 10.dp)) {
                Text("继续看互动版", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Pine)
                Text("已存 ${session.savedCount} 张相纸 · 仅自己可见", fontSize = 12.sp, color = Pine)
            }
        }
        TextButton({ confirmDelete = true }, modifier = Modifier.testTag("plumRemoveSaved")) {
            Text("移除", color = Quiet)
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("移除互动版？") },
        text = { Text("这个视频的互动排版将被移除，原视频、点滴和另存的 MP4 不受影响。") },
        confirmButton = {
            TextButton({ confirmDelete = false; session.removeSaved() }) { Text("确认移除") }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("保留") } })
    if (confirmOpen) AlertDialog(
        onDismissRequest = { confirmOpen = false },
        title = { Text("继续看互动版？") },
        text = { Text("打开后会用已保存的回忆替换这次的临时选择。") },
        confirmButton = { TextButton({ confirmOpen = false; session.openSaved() }) { Text("打开") } },
        dismissButton = { TextButton({ confirmOpen = false }) { Text("继续选择") } })
}
