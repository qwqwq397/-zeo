package com.example.iloveyou.ui.moments

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.R
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.GardenHttpError
import com.example.iloveyou.data.repository.Relationship
import com.example.iloveyou.ui.theme.BrushFont
import com.example.iloveyou.ui.theme.Ink
import com.example.iloveyou.ui.theme.Paper
import com.example.iloveyou.ui.theme.Pine
import com.example.iloveyou.ui.theme.Rose as Plum
import com.example.iloveyou.ui.theme.Blush as RoseWash
import com.example.iloveyou.ui.theme.Mint as PaleGreen
import com.example.iloveyou.ui.theme.Quiet as Mist
import com.example.iloveyou.ui.theme.Rule as Line
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal enum class Mood(val key: String, val title: String, val tint: Color, val icon: ImageVector) {
    Daily("daily", "日常", Pine, Icons.Filled.LocalFlorist),
    Sweet("sweet", "甜蜜", Plum, Icons.Filled.Favorite),
    Conflict("conflict", "冲突", Color(0xff866023), Icons.Filled.Grain)
}

internal fun Throwable.messageForUser(fallback: String): String {
    if (this is CancellationException) throw this
    return message?.takeIf { msg -> msg.any { it in '一'..'龥' } } ?: fallback
}

internal fun momentTime(iso: String): String {
    val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
    parser.timeZone = TimeZone.getTimeZone("UTC")
    return runCatching {
        val date = requireNotNull(parser.parse(iso))
        SimpleDateFormat("yyyy.MM.dd   HH:mm", Locale.CHINA).format(date)
    }.getOrDefault(iso.take(10))
}

@Composable
fun MomentsScreen(
    api: GardenApi,
    person: Relationship,
    moments: List<JSONObject>,
    refresh: () -> Unit,
    composeNow: Boolean,
    onComposeHandled: () -> Unit,
    highlight: Long?,
    onHighlighted: () -> Unit,
    persistDraft: Boolean = false
) {
    val draftSlot = rememberDraftSlot(api, person.id, persistDraft)
    val listState = rememberLazyListState()
    val directory = rememberMediaDirectory(api, person.id)
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable(person.id) { mutableStateOf("") }
    var editor by rememberSaveable(person.id) { mutableStateOf<String?>(null) }
    var viewing by remember { mutableStateOf<MediaFile?>(null) }
    val notices = remember { SnackbarHostState() }
    val visible = moments.filter { filter.isEmpty() || it.optString("kind") == filter }
    var makingFilm by rememberSaveable(person.id) { mutableStateOf(false) }
    var showingPortraits by remember(api, person.id) { mutableStateOf(false) }
    var choosingVideo by rememberSaveable(api.userId, person.id) { mutableStateOf(false) }
    var videoId by rememberSaveable(api.userId, person.id) { mutableStateOf<Long?>(null) }
    var detailId by rememberSaveable(api.userId, person.id) { mutableStateOf<Long?>(null) }
    var publishedAfter by rememberSaveable(person.id) { mutableStateOf<Long?>(null) }
    LaunchedEffect(moments.firstOrNull()?.optLong("id"), publishedAfter) {
        if (publishedAfter != null && moments.firstOrNull()?.optLong("id") != publishedAfter) {
            listState.scrollToItem(0)
            publishedAfter = null
        }
    }
    var repairId by rememberSaveable(api.userId, person.id) { mutableStateOf<Long?>(null) }
    LaunchedEffect(highlight) {
        if (highlight != null) {
            // Only the explicit “去写后续” action uses this editing route.
            val selected = moments.firstOrNull { it.optLong("id") == highlight }
            if (selected?.optString("kind") == "conflict" && selected.optString("repair").isBlank()) {
                repairId = highlight
            } else detailId = highlight
            onHighlighted()
        }
    }
    moments.firstOrNull { it.optLong("id") == repairId }?.let { note ->
        MomentAction(api, person.id, note, false, onClose = { repairId = null }) { message ->
            repairId = null
            refresh()
            scope.launch { notices.showSnackbar(message) }
        }
    }
    detailId?.let { mid ->
        MomentDetail(api, person.id, mid, onUnavailable = refresh) { detailId = null }
    }
    LaunchedEffect(composeNow) {
        if (composeNow) {
            editor = "text"
            onComposeHandled()
        }
    }
    Box(Modifier.fillMaxSize().background(Paper)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                fun choose(key: String) {
                    filter = key
                    scope.launch { listState.scrollToItem(0) }
                }
                Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    CategoryChip("全部", filter.isEmpty()) { choose("") }
                    for (mood in Mood.entries) {
                        CategoryChip(mood.title, filter == mood.key) { choose(mood.key) }
                    }
                }
                val beta = BuildConfig.BUILD_TYPE == "beta"
                // The beta supports both video and portraits. New gardens can check access before posting.
                if (beta || (BuildConfig.BUILD_TYPE != "pai" && moments.isNotEmpty())) {
                    val tint = if (beta) Pine else Plum
                    Row(Modifier.clip(CircleShape).background(if (beta) PaleGreen else RoseWash)
                        .clickable { showingPortraits = true }.padding(horizontal = 11.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ViewInAr, "三维时光档案", Modifier.size(17.dp), tint = tint)
                        Text(" 立体", color = tint, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (BuildConfig.BUILD_TYPE == "pai" || beta) {
                    Row(Modifier.clip(CircleShape).background(RoseWash).clickable {
                        val clips = moments.filter { it.optString("media_type") == "video" }
                        when (clips.size) {
                            0 -> editor = "video"
                            1 -> videoId = clips.first().getLong("id")
                            else -> choosingVideo = true
                        }
                    }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.LocalFlorist, null, Modifier.size(17.dp), tint = Plum)
                        Text(" 指尖开梅", color = Plum, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                } else if (moments.isNotEmpty()) {
                    Row(Modifier.clip(CircleShape).background(PaleGreen).clickable { makingFilm = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Movie, null, Modifier.size(17.dp), tint = Pine)
                        Text(" 小影", color = Pine, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 102.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                draftSlot?.saved?.takeIf { editor == null }?.let { draft ->
                    item(key = "draft-${draft.clientId}") {
                        Surface(onClick = { editor = "text" }, modifier = Modifier.fillMaxWidth().testTag("resumeMomentDraft"),
                            color = PaleGreen, shape = RoundedCornerShape(20.dp)) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Edit, null, tint = Pine)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    val title = Mood.entries.first { it.key == draft.kind }.title
                                    Text("文字草稿 · $title", fontWeight = FontWeight.SemiBold, color = Pine)
                                    Text(if (draft.reselect) "只保留了文字，影像需重新选择" else "仅保存在这台设备，还没有发布",
                                        fontSize = 13.sp, lineHeight = 20.sp, color = Ink)
                                }
                                Text("继续写", color = Pine, fontSize = 14.sp)
                            }
                        }
                    }
                }
                if (visible.isEmpty()) item {
                    BlankPage(filter, person.name) { editor = it }
                }
                items(visible, key = { it.getLong("id") }) { note ->
                    MomentCard(api, person.id, note, directory,
                        onDetail = { detailId = note.getLong("id") },
                        onStudio = { videoId = note.getLong("id") },
                        onView = { viewing = it }, onChange = { message ->
                        refresh()
                        scope.launch { notices.showSnackbar(message) }
                    })
                }
            }
        }
        if (visible.isNotEmpty()) ExtendedFloatingActionButton(
            onClick = { editor = "text" },
            shape = RoundedCornerShape(50),
            containerColor = Plum, contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp).testTag("newMoment"),
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("记一笔", fontWeight = FontWeight.Bold) }
        )
        // Keep the publish notification out of the next entry's touch target.
        SnackbarHost(notices, Modifier.align(Alignment.BottomCenter)
            .padding(bottom = if (visible.isEmpty()) 0.dp else 84.dp))
    }
    editor?.takeIf { draftSlot?.loaded != false }?.let { opening ->
        MomentEditor(api, person, opening, filter, onClose = {
            editor = null
            if (draftSlot?.saved != null) scope.launch { listState.scrollToItem(0) }
        }, draftSlot = draftSlot) { published ->
            editor = null
            filter = ""
            publishedAfter = moments.firstOrNull()?.optLong("id") ?: -1L
            refresh()
            scope.launch {
                listState.scrollToItem(0)
                notices.showSnackbar(when (published) {
                    Mood.Sweet -> "甜蜜已收藏，去看看花开了几朵"
                    Mood.Conflict -> "心结已记录，想通了随时回来补写"
                    Mood.Daily -> "已记下，梅树也收到了你的心意"
                })
            }
        }
    }
    if (choosingVideo) AlertDialog(
        onDismissRequest = { choosingVideo = false },
        title = { Text("挑一段原片", fontFamily = BrushFont, fontSize = 25.sp) },
        text = {
            LazyColumn(Modifier.heightIn(max = 370.dp)) {
                items(moments.filter { it.optString("media_type") == "video" },
                    key = { it.getLong("id") }) { clip ->
                    ListItem(
                        headlineContent = { Text(clip.optString("text").ifBlank { "未命名短片" },
                            maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(momentTime(clip.getString("created_at")), color = Mist) },
                        leadingContent = { Icon(Icons.Filled.Movie, null, tint = Pine) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            choosingVideo = false
                            videoId = clip.getLong("id")
                        }
                    )
                }
            }
        },
        confirmButton = { TextButton({ choosingVideo = false; editor = "video" }) { Text("上传新视频") } },
        dismissButton = { TextButton({ choosingVideo = false }) { Text("返回") } }
    )
    if (makingFilm) FilmStudio(api, person, moments) { makingFilm = false }
    if (showingPortraits) PortraitStudio(api, person.id) { showingPortraits = false }
    videoId?.let { mid ->
        val source = moments.firstOrNull { it.optLong("id") == mid && it.optString("media_type") == "video" }
        if (source != null) key(api.userId, person.id, mid) {
            PlumStudio(api, person, moments, source) { videoId = null }
        } else LaunchedEffect(mid) {
            videoId = null
            notices.showSnackbar("这条点滴已不可用")
        }
    }
    viewing?.let { media -> Viewer(media) { viewing = null } }
}

@Composable
internal fun CategoryChip(
    title: String, selected: Boolean, mood: Mood? = null,
    enabled: Boolean = true, onClick: () -> Unit
) {
    val active = mood?.tint ?: Ink
    val tint = if (selected) Color.White else mood?.tint ?: Mist
    Row(
        Modifier.clip(CircleShape).background(if (selected) active else Line.copy(alpha = .58f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (mood != null) 14.dp else 17.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (mood != null) Icon(mood.icon, null, Modifier.size(15.dp), tint = tint)
        Text(title, color = tint, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun BlankPage(filter: String, name: String, onOpen: (String) -> Unit) {
    val mode = Mood.entries.firstOrNull { it.key == filter }
    val title = when (mode) {
        Mood.Sweet -> "想起一件甜甜的事"
        Mood.Conflict -> "有些话，慢慢说"
        Mood.Daily -> "寻常一天，也值得收藏"
        null -> "把今天，留在这里"
    }
    Surface(shape = RoundedCornerShape(28.dp), color = Color.White, border = BorderStroke(1.dp, Line)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(188.dp)) {
                Image(painterResource(R.drawable.plum_cover), null, Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Transparent, Color.White)
                )))
            }
            Text(title, color = Ink, fontFamily = BrushFont, fontSize = 28.sp)
            Text("和$name · 第一篇" + (mode?.title ?: "点滴"), color = Mist, maxLines = 1,
                overflow = TextOverflow.Ellipsis, fontSize = 14.sp, modifier = Modifier.padding(10.dp))
            Row(Modifier.padding(horizontal = 20.dp, vertical = 22.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                NewButton(Icons.Default.Edit, "写文字", Plum, RoseWash) { onOpen("text") }
                NewButton(Icons.Default.AddPhotoAlternate, "选照片", Pine, PaleGreen) { onOpen("image") }
                NewButton(Icons.Default.Movie, "选短片", Color(0xff88612C), Color(0xffFBF0DB)) { onOpen("video") }
            }
        }
    }
}

@Composable
private fun NewButton(icon: ImageVector, label: String, tint: Color, wash: Color, action: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = action).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Icon(icon, null, Modifier.size(56.dp).background(wash, CircleShape).padding(15.dp), tint)
        Text(label, color = Ink, fontWeight = FontWeight.Medium, fontSize = 14.sp)
    }
}

@Composable
private fun MomentCard(
    api: GardenApi, rid: Long, note: JSONObject, directory: File, onDetail: () -> Unit, onStudio: () -> Unit,
    onView: (MediaFile) -> Unit, onChange: (String) -> Unit
) {
    val mood = Mood.entries.firstOrNull { it.key == note.optString("kind") } ?: Mood.Daily
    val text = note.optString("text")
    val repair = note.optString("repair")
    val attachment = note.optLong("media_id")
    val file = File(directory, attachment.toString())
    var action by rememberSaveable { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    val time = remember(note) { momentTime(note.optString("created_at")) }
    Surface(color = Color.White, shape = RoundedCornerShape(23.dp), border = BorderStroke(1.dp, Line)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(mood.icon, null, Modifier.size(17.dp), mood.tint)
                Text(mood.title, color = mood.tint, modifier = Modifier.padding(start = 6.dp),
                    fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(time, Modifier.padding(start = 12.dp).weight(1f), color = Mist, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = onDetail, modifier = Modifier.testTag("momentDetail")) {
                    Text("原帖", color = Pine, fontSize = 13.sp)
                    Icon(Icons.Default.ChevronRight, null, Modifier.size(15.dp), Pine)
                }
                Box {
                    IconButton(onClick = { more = true }) {
                        Icon(Icons.Default.MoreHoriz, "更多操作", tint = Mist)
                    }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(text = { Text("删除点滴", color = Plum) }, onClick = {
                            more = false
                            action = "delete"
                        })
                    }
                }
            }
            if (text.isNotBlank()) {
                var expanded by rememberSaveable { mutableStateOf(false) }
                var expandable by remember { mutableStateOf(false) }
                Text(text, fontSize = 16.sp, lineHeight = 26.sp, color = Ink,
                    maxLines = if (expanded) Int.MAX_VALUE else 7,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!expanded) expandable = it.hasVisualOverflow })
                if (expandable) Text(
                    if (expanded) "收起" else "展开全文",
                    color = Pine, modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 8.dp)
                )
            }
            if (attachment > 0) {
                if (text.isNotBlank()) Spacer(Modifier.height(12.dp))
                MediaPreview(api, rid, note, file, onView)
                if (note.optString("media_type") == "video") {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth().testTag("plumStudio")
                        .clip(RoundedCornerShape(15.dp)).background(RoseWash)
                        .clickable(onClick = onStudio).padding(horizontal = 13.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.LocalFlorist, null, Modifier.size(20.dp), Plum)
                        Text("指尖开梅", Modifier.weight(1f).padding(start = 8.dp),
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Plum)
                        Text("选回忆", color = Ink, fontSize = 14.sp)
                        Icon(Icons.Default.ChevronRight, null, Modifier.size(17.dp), Ink)
                    }
                }
            }
            if (mood == Mood.Conflict) {
                Spacer(Modifier.height(14.dp))
                if (repair.isNotBlank()) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(PaleGreen)
                        .clickable { action = "repair" }.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Spa, null, Modifier.size(17.dp), Pine)
                            Text("  后来的我们", Modifier.weight(1f), color = Pine, fontSize = 13.sp)
                            Icon(Icons.Default.Edit, "修改和解", Modifier.size(15.dp), Pine)
                        }
                        Text(repair, color = Ink, lineHeight = 23.sp, fontSize = 15.sp,
                            modifier = Modifier.padding(top = 6.dp))
                    }
                } else {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(Paper).clickable { action = "repair" }.padding(13.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("还没解开的结", color = Mist, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text("补写和解", fontSize = 14.sp, color = Pine, fontWeight = FontWeight.Bold)
                        Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), Pine)
                    }
                }
            }
        }
    }
    action?.let { selected ->
        MomentAction(api, rid, note, selected == "delete", onClose = { action = null }) { summary ->
            if (selected == "delete" && attachment > 0) file.delete()
            action = null
            onChange(summary)
        }
    }
}

@Composable
private fun MomentAction(
    api: GardenApi, rid: Long, note: JSONObject, delete: Boolean, onClose: () -> Unit, onChange: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val mid = note.getLong("id")
    // Snapshot the original with the draft, even across background refreshes and rotation.
    var original by rememberSaveable(mid) { mutableStateOf(note.optString("repair")) }
    var draft by rememberSaveable(mid) { mutableStateOf(original) }
    var newer by rememberSaveable(mid) { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    newer?.let { latest ->
        AlertDialog(
            onDismissRequest = { newer = null },
            title = { Text("和解已在别处更新") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("最新内容", color = Pine)
                    Text(latest, Modifier.padding(vertical = 8.dp))
                    Text("我的草稿", color = Pine)
                    Text(draft, Modifier.padding(vertical = 8.dp))
                    Text("继续编辑会保留你的草稿，再次保存才会替换最新内容。", color = Mist)
                }
            },
            confirmButton = {
                TextButton({ original = latest; newer = null }) { Text("继续编辑") }
            },
            dismissButton = {
                TextButton({ onChange("已保留最新和解") }) { Text("保留新版") }
            }
        )
        return
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(if (delete) "删除这条点滴？" else "后来，发生了什么？") },
        text = {
            Column {
                if (delete) Text("文字和附件会一同移除，梅树会重新计算成长。")
                else OutlinedTextField(
                    value = draft, onValueChange = { if (it.length <= 2000) draft = it },
                    enabled = !busy, minLines = 4, maxLines = 8,
                    placeholder = { Text("哪句话，或哪个小动作，让你们重新靠近？") }
                )
                error?.let { Text(it, color = Plum) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && (delete || draft.isNotBlank()),
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val path = "moments/" + note.getLong("id")
                            if (delete) {
                                api.post("$path/delete")
                            } else {
                                try {
                                    api.post("$path/repair", JSONObject().put("repair", draft.trim())
                                        .put("relationship_id", rid).put("expected_repair", original))
                                } catch (e: GardenHttpError) {
                                    if (e.status != 409) throw e
                                    newer = api.get("relationships/$rid/moments/$mid").getString("repair")
                                    return@launch
                                }
                            }
                            onChange(if (delete) "点滴已删除" else "已记下和解，苔点也会慢慢退去")
                        } catch (e: Exception) {
                            error = e.messageForUser("保存失败，请重试")
                        } finally { busy = false }
                    }
                }
            ) { Text(if (busy) "请稍候…" else if (delete) "确认删除" else "保存和解") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("取消") } }
    )
}

@Composable
internal fun MediaPreview(api: GardenApi, rid: Long, note: JSONObject, file: File, onView: (MediaFile) -> Unit) {
    val id = note.getLong("media_id")
    val isVideo = note.optString("media_type") == "video"
    val effect = note.optString("effect")
    val hasDepth = effect.endsWith(".3d")
    var image by remember(file) { mutableStateOf<Frame?>(null) }
    var error by remember(file) { mutableStateOf<String?>(null) }
    var visible by remember(file) { mutableStateOf(false) }
    var opening by remember(file) { mutableStateOf(false) }
    var received by remember(file) { mutableIntStateOf(-1) }
    var attempt by remember(file) { mutableIntStateOf(0) }
    LaunchedEffect(file, visible, opening, attempt) {
        if (!visible) {
            opening = false
            return@LaunchedEffect
        }
        if (opening) {
            try {
                received = -1
                if (file.length() > 0) {
                    // A previous download may still be cached after deletion on another device.
                    val fresh = api.get("relationships/$rid/moments/${note.getLong("id")}")
                    if (fresh.optLong("media_id") != id) throw java.io.IOException("这条点滴已不可用")
                }
                loadMedia(api, id, file) { received = it }
                onView(MediaFile(file, isVideo, hasDepth))
            } catch (e: Exception) {
                if (e is com.example.iloveyou.data.repository.GardenHttpError && e.status == 404) {
                    image = null
                    file.delete()
                }
                error = e.messageForUser("打开失败") + " · 点击重试"
            } finally {
                opening = false
            }
            return@LaunchedEffect
        }
        if (image != null || error != null) return@LaunchedEffect
        kotlinx.coroutines.delay(180)
        try {
            image = if (isVideo) {
                videoCover(api, id, file, effect.substringAfter("cover=").toLongOrNull() ?: 0L)
            } else {
                loadMedia(api, id, file)
                withContext(Dispatchers.IO) { Frame(decodePhoto(file, 900)) }
            }
        } catch (e: Exception) {
            val message = e.messageForUser("加载失败")
            error = if (isVideo) "点击播放短片" else "$message · 点击重试"
            if (!isVideo) file.delete()
        }
    }
    val frame = image
    val aspect = frame?.bitmap?.let { (it.width.toFloat() / it.height).coerceIn(.92f, 1.86f) } ?: 1.6f
    Box(Modifier.fillMaxWidth().aspectRatio(aspect).clip(RoundedCornerShape(15.dp)).background(Paper)
        .watchMedia { visible = it }
        .clickable(enabled = !opening && (isVideo || error != null || frame != null),
            onClickLabel = if (isVideo) "播放短片" else "查看照片") {
            error = null
            if (isVideo || frame != null) opening = true else attempt++
        }, contentAlignment = Alignment.Center) {
        if (frame != null) {
            Image(frame.bitmap.asImageBitmap(), if (isVideo) "视频封面" else "点滴照片",
                Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (hasDepth || isVideo) Text(
                if (hasDepth) "3D 景深" else clipTime(frame.duration),
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp)
                    .background(Color.Black.copy(.48f), CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                fontSize = 12.sp, color = Color.White
            )
        }
        when {
            opening -> Row(
                Modifier.clip(CircleShape).background(Paper.copy(.94f))
                    .clickable { opening = false }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Close, "取消下载", Modifier.size(18.dp), Plum)
                Text(if (received >= 0) "  下载 $received% · 取消" else "  取消加载", color = Plum)
            }
            frame == null && error == null -> CircularProgressIndicator(
                Modifier.size(46.dp).background(Paper.copy(.9f), CircleShape).padding(11.dp),
                strokeWidth = 2.dp, color = Plum)
            error != null -> Row(
                Modifier.background(RoseWash, CircleShape).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isVideo) Icon(Icons.Default.PlayArrow, null, Modifier.size(22.dp), Plum)
                Text(error.orEmpty(), color = Plum)
            }
            isVideo -> Icon(Icons.Default.PlayArrow, "播放短片", Modifier.size(54.dp)
                .background(Color.Black.copy(.44f), CircleShape).padding(10.dp), Color.White)
            else -> Unit
        }
    }
}

