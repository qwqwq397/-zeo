package com.example.iloveyou.ui.me

import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.GardenHttpError
import com.example.iloveyou.data.repository.rows
import com.example.iloveyou.ui.components.GardenSheet
import com.example.iloveyou.ui.components.SheetInput
import com.example.iloveyou.ui.moments.MomentDetail
import com.example.iloveyou.ui.moments.MomentEditor
import com.example.iloveyou.ui.moments.messageForUser
import com.example.iloveyou.ui.moments.momentTime
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.viewmodel.SessionViewModel
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import org.json.JSONArray
import org.json.JSONObject

internal suspend fun loadPractices(api: GardenApi, rid: Long): List<Practice> =
    api.get("practices/$rid").rows().map { frameJson.decodeFromString<Practice>(it.toString()) }

private val photoSteps = listOf("拍清一枝花", "换两个光线方向，挑出喜欢的一张", "用三张照片讲完一次赏花")

@Serializable
private data class Plan(
    val title: String = "",
    val scaled: Boolean = false,
    val steps: List<String> = List(3) { "" },
    val start: Int = 0,
    val target: Int = 1,
    val observed: Int? = null
) {
    fun body() = JSONObject().put("title", title.trim()).apply {
        if (scaled) {
            put("steps", JSONArray(steps.map { it.trim() }))
            put("start", start).put("target", target).put("observed", observed)
        }
    }
}

private val planSaver = Saver<Plan, String>(
    save = { frameJson.encodeToString(it) }, restore = { frameJson.decodeFromString<Plan>(it) }
)

private fun suggestion(tag: FrameTag?) = when {
    tag == null -> Plan()
    tag.topic == "photography" && tag.label == "出片担当" -> Plan("给同一枝梅花找光", true, photoSteps, 1, 2, 3)
    else -> Plan(tag.label)
}

private val Practice.nextStep get() = steps.getOrNull(current) ?: title
private val Practice.sideLight get() = current == 1 && steps == photoSteps
private val Practice.status get() = when {
    current >= target -> "已做到"
    paused -> "已暂停"
    steps.isEmpty() -> "进行中"
    else -> "已走到 $current · 目标 $target"
}

@Composable
internal fun PracticeSheet(
    model: SessionViewModel, rid: Long, name: String, items: List<Practice>,
    update: (List<Practice>) -> Unit, seed: FrameTag?, onClose: () -> Unit
) {
    val api = model.gardenApi
    val person = model.selected?.takeIf { it.id == rid } ?: return
    key(api.userId, rid) {
        val scope = rememberCoroutineScope()
        val latest by rememberUpdatedState(items)
        val publishList by rememberUpdatedState(update)
        var selected by rememberSaveable { mutableLongStateOf(0L) }
        var creating by rememberSaveable { mutableStateOf(seed != null) }
        var draft by rememberSaveable(stateSaver = planSaver) { mutableStateOf(suggestion(seed)) }
        var dirty by rememberSaveable { mutableStateOf(false) }
        var picking by rememberSaveable { mutableStateOf(false) }
        var writing by rememberSaveable { mutableStateOf<String?>(null) }
        var writingRevision by rememberSaveable { mutableLongStateOf(0L) }
        var reading by rememberSaveable { mutableStateOf<Long?>(null) }
        var published by rememberSaveable { mutableStateOf<Long?>(null) }
        var discard by remember { mutableStateOf(false) }
        var pending by rememberSaveable { mutableStateOf<String?>(null) }
        var lastRequest by rememberSaveable { mutableStateOf("") }
        var lastId by rememberSaveable { mutableStateOf("") }
        var stepTap by remember { mutableLongStateOf(-600L) }
        var stepAction by remember { mutableStateOf("") }
        var job by remember { mutableStateOf<Job?>(null) }
        var error by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var slow by remember { mutableStateOf(false) }
        val practice = items.firstOrNull { it.id == selected }
        val notes = remember(model.garden) { model.garden?.rows("moments").orEmpty().associateBy { it.getLong("id") } }

        // A saved write contains both the original revision and the UUID. Restoring the
        // sheet or a dropped response must never turn "retry" into another step.
        fun runRequest(retry: Boolean = false) {
            if (busy) return
            busy = true
            error = ""
            val write = pending?.let { JSONObject(it) }
            job = scope.launch {
                try {
                    if (write != null) {
                        val id = write.getLong("id")
                        val path = "practices/$rid" + if (id == 0L) "" else "/$id/events"
                        val result = api.post(path, write.getJSONObject("body"))
                        val savedId = result.getLong("id")
                        val rest = latest.filterNot { it.id == savedId }
                        if (result.optBoolean("deleted")) {
                            publishList(rest)
                            selected = 0L
                        } else {
                            val saved = frameJson.decodeFromString<Practice>(result.toString())
                            val newer = latest.firstOrNull { it.id == savedId && it.revision > saved.revision }
                            publishList((rest + (newer ?: saved)).sortedByDescending { it.id })
                            selected = savedId
                        }
                        pending = null
                        lastRequest = ""
                        creating = false
                        dirty = false
                        picking = false
                        if (result.optBoolean("deleted") || write.getJSONObject("body").optLong("moment_id") == published)
                            published = null
                    }
                    // Replayed writes describe the original revision. A different device
                    // may already have made a later change.
                    if (write == null || retry) {
                        val fresh = loadPractices(api, rid)
                        publishList(fresh)
                        val active = fresh.firstOrNull { it.id == selected }
                        if (active == null) {
                            selected = 0L
                            picking = false
                            published = null
                        } else if (published?.let { it in active.moments } == true) {
                            published = null
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is GardenHttpError && e.status in 400..499 && e.status != 408) {
                        pending = null
                        if (e.status == 404) {
                            published = null
                            model.refresh()
                        }
                    }
                    error = e.messageForUser(if (pending != null) "还没收到保存结果" else "暂时无法读取练习")
                } finally {
                    busy = false
                    slow = false
                }
            }
        }
        fun save(id: Long, body: JSONObject) {
            if (busy || pending != null) return
            // Even if the user stopped waiting and refreshed, a matching unconfirmed
            // form submission must resolve to the same operation on the server.
            val envelope = JSONObject().put("id", id).put("body", body)
            val content = envelope.toString()
            val replay = lastRequest == content
            if (!replay) {
                lastRequest = content
                lastId = UUID.randomUUID().toString()
            }
            body.put("client_id", lastId)
            pending = envelope.toString()
            runRequest(retry = replay)
        }
        fun event(action: String, mid: Long? = null, target: Int? = null) {
            val item = practice ?: return
            if (action == "complete" || action == "undo") {
                val now = SystemClock.elapsedRealtime()
                if (stepAction == action && now - stepTap < 600L) return
                stepAction = action
                stepTap = now
            }
            save(item.id, JSONObject().put("action", action).put("base_revision", item.revision)
                .put("moment_id", mid).put("target", target))
        }
        fun mayClose(): Boolean {
            if (busy || pending != null) return false
            if (creating && dirty) discard = true
            return !discard
        }
        LaunchedEffect(busy) {
            if (busy) { delay(450); slow = true }
        }

        val title = when {
            creating -> "新建练习"
            picking && practice != null -> "关联已有点滴"
            practice != null -> "我的练习"
            else -> "练习簿"
        }
        // Recreate the scroll position for the next page, leaving the editor state above it.
        key(title) {
            GardenSheet(title, onClose, canDismiss = ::mayClose) {
                if (!creating) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selected != 0L) IconButton(onClick = {
                            if (picking) picking = false
                            else { selected = 0L; published = null }
                        }, enabled = !busy) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, if (picking) "返回练习" else "返回练习簿")
                        }
                        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Pine)
                        IconButton(onClick = { model.refresh(); runRequest() }, enabled = !busy) {
                            Icon(Icons.Outlined.Refresh, "刷新练习", tint = Pine)
                        }
                    }
                }
                when {
                    creating -> PlanEditor(name, draft, !busy, {
                        draft = it
                        dirty = true
                    }) { save(0, draft.body()) }
                    selected != 0L && practice == null -> {
                        Text("还没读到这项练习，可以刷新后再看。", color = Quiet)
                    }
                    practice == null -> {
                        Button(onClick = { draft = Plan(); creating = true }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.Add, null)
                            Text("新建练习")
                        }
                        if (items.isEmpty()) Text("想从对方身上学到什么？先挑一件下次就能试的小事。", color = Quiet)
                        for (item in items) {
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Milk)
                                .clickable(enabled = !busy) { selected = item.id }.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(item.title, color = Ink, fontWeight = FontWeight.SemiBold)
                                    Text(item.status + "  ·  " + item.moments.size + " 条点滴", color = Pine, fontSize = 14.sp)
                                }
                                Icon(Icons.Outlined.ChevronRight, "查看练习", tint = Quiet)
                            }
                        }
                    }
                    picking -> ChooseNote(notes.filterKeys { it !in practice.moments }, !busy,
                        open = { reading = it }, link = { event("link", it) })
                    else -> {
                        published?.let { mid ->
                            Text("点滴已发布，关联还未确认。可以直接关联这条原帖。", color = Rose)
                            TextButton({ event("link", mid) }, enabled = !busy) { Text("关联刚才的点滴") }
                        }
                        PracticeDetail(practice, name, !busy,
                            write = {
                                writingRevision = practice.revision
                                writing = if (practice.sideLight) "周六在同一枝花前分别拍顺光和侧光" else practice.nextStep
                            }, action = { event(it) }, target = { event("target", target = it) })
                        HorizontalDivider(color = Rule)
                        Text("我的练习记录  ·  ${practice.moments.size} 条点滴", color = Ink, fontWeight = FontWeight.SemiBold)
                        Text("关联只记下出处。亲自点「我做到了」，花苞才会开。", color = Quiet, fontSize = 14.sp)
                        OutlinedButton({ picking = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                            Text("关联已有点滴")
                        }
                        practice.moments.reversed().forEach { mid ->
                            NoteRow(notes[mid], "解除关联", !busy, { reading = mid }) { event("unlink", mid) }
                        }
                    }
                }
            }
        }

        // The practice list reloads after rotation. Keep the original editor and
        // revision attached while that read is in flight.
        writing?.let { prompt ->
            MomentEditor(api, person, "text", "", onClose = { writing = null }, seedText = prompt,
                onPublished = { mid ->
                    published = mid
                    save(selected, JSONObject().put("action", "link").put("base_revision", writingRevision)
                        .put("moment_id", mid))
                }) {
                writing = null
                model.refresh()
            }
        }
        reading?.let { mid ->
            MomentDetail(api, rid, mid, onUnavailable = { model.refresh(); runRequest() }) { reading = null }
        }
        if (discard) AlertDialog(
            onDismissRequest = { discard = false }, title = { Text("放弃这次练习设置？") },
            confirmButton = { TextButton(onClose) { Text("放弃修改") } },
            dismissButton = { TextButton({ discard = false }) { Text("继续编辑") } }
        )
        if (busy && slow) AlertDialog(
            onDismissRequest = {}, title = { Text(if (pending == null) "读取练习中…" else "保存中…") },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
            confirmButton = { TextButton({ job?.cancel() }) { Text("取消等待") } }
        )
        if (!busy && (pending != null || error.isNotEmpty())) {
            val uncertain = pending != null
            AlertDialog(
                onDismissRequest = { if (!uncertain) error = "" },
                title = { Text(if (published != null) "点滴已发布，关联还未确认" else "核对练习") },
                text = { Text(listOfNotNull(error.takeIf { it.isNotBlank() },
                    if (uncertain) "还没确认这次操作的结果。重试会沿用原请求。" else null).joinToString("\n")) },
                confirmButton = { TextButton({ runRequest(retry = uncertain) }) {
                    Text(if (uncertain) "重试原操作" else "刷新练习")
                } },
                dismissButton = { TextButton({
                    error = ""
                    if (uncertain) {
                        pending = null
                        runRequest()
                    }
                }) { Text(if (uncertain) "取消并刷新" else "关闭") } }
            )
        }
    }
}

@Composable
private fun PlanEditor(name: String, plan: Plan, enabled: Boolean, edit: (Plan) -> Unit, save: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!plan.scaled, { edit(plan.copy(scaled = false)) }, { Text("一件事") }, enabled = enabled)
        FilterChip(plan.scaled, { edit(plan.copy(scaled = true)) }, { Text("分三步") }, enabled = enabled)
    }
    SheetInput(plan.title, "我想学的是", 500, enabled = enabled) { edit(plan.copy(title = it)) }
    if (plan.scaled) {
        Text(if (plan.steps == photoSteps) "下面是找光的例子，步骤和位置都可以改。"
            else "每一步写一件做得出来、看得见的事。", color = Quiet, fontSize = 14.sp)
        plan.steps.forEachIndexed { index, step ->
            SheetInput(step, "第 ${index + 1} 步", 200, enabled = enabled) { value ->
                edit(plan.copy(steps = plan.steps.toMutableList().apply { set(index, value) }))
            }
        }
        LevelChoices("我的起点 · 0 表示刚开始", 0..2, plan.start, enabled) {
            edit(plan.copy(start = it, target = maxOf(plan.target, it + 1)))
        }
        LevelChoices("这次想做到第几步", plan.start + 1..3, plan.target, enabled) {
            edit(plan.copy(target = it))
        }
        LevelChoices("我眼中的$name · 可不选", -1..3, plan.observed ?: -1, enabled) {
            edit(plan.copy(observed = it.takeIf { value -> value >= 0 }))
        }
    } else {
        Text("我现在会什么？我欣赏什么？下次想试什么？\n可以只写一句，比如「先复述一遍对方的话，再给建议」。",
            color = Quiet, fontSize = 14.sp, lineHeight = 22.sp)
    }
    val complete = plan.title.isNotBlank() && (!plan.scaled || plan.steps.all { it.isNotBlank() })
    Button(save, enabled = enabled && complete, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text("保存练习")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LevelChoices(label: String, choices: IntRange, selected: Int, enabled: Boolean, choose: (Int) -> Unit) {
    Column {
        Text(label, color = Ink, fontSize = 15.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            for (i in choices) {
                FilterChip(selected == i, { choose(i) }, { Text(if (i < 0) "留空" else i.toString()) },
                    enabled = enabled)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PracticeDetail(
    item: Practice, name: String, enabled: Boolean, write: () -> Unit,
    action: (String) -> Unit, target: (Int) -> Unit
) {
    var deleting by remember(item.id) { mutableStateOf(false) }
    var newTarget by remember(item.id, item.revision) { mutableStateOf<Int?>(null) }
    val done = item.current >= item.target
    Text(item.title, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 29.sp)
    if (item.steps.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Milk).padding(14.dp)) {
            Text("起点 ${item.start}   ·   现在 ${item.current}   ·   目标 ${item.target}", color = Rose)
            item.observed?.let { Text("我眼中的$name  ·  $it", color = Pine, fontSize = 14.sp) }
            item.steps.forEachIndexed { index, step ->
                val n = index + 1
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                    PracticeBloom(n, n <= item.current, n == item.target)
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        val badges = listOfNotNull("第 $n 步", "现在的我".takeIf { n == item.current },
                            "这次目标".takeIf { n == item.target }, name.takeIf { n == item.observed })
                        Text(badges.joinToString(" · "), color = if (n == item.current) Rose else Pine, fontSize = 13.sp)
                        Text(step, color = Ink, lineHeight = 22.sp)
                    }
                }
            }
        }
    }
    when {
        done -> Text("这次的目标，做到了。", color = Pine, fontWeight = FontWeight.SemiBold)
        item.paused -> Text("练习暂停中，想继续时再回来。", color = Quiet)
        else -> {
            if (item.steps.isNotEmpty()) Text("下一步，" + if (item.sideLight) "试一次侧光" else item.nextStep, color = Rose)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(write, Modifier.weight(1f), enabled = enabled) { Text("去练习") }
                Button({ action("complete") }, Modifier.weight(1f), enabled = enabled) { Text("我做到了") }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (item.current > item.start) TextButton({ action("undo") }, enabled = enabled) { Text("撤销一步") }
        if (!done || item.paused) TextButton({ action(if (item.paused) "resume" else "pause") }, enabled = enabled) {
            Text(if (item.paused) "继续练习" else "暂停")
        }
        if (item.steps.isNotEmpty() && item.current < 3) TextButton({ newTarget = item.target }, enabled = enabled) {
            Text("改目标")
        }
        TextButton({ deleting = true }, enabled = enabled) { Text("删除练习", color = Quiet) }
    }
    newTarget?.let { n ->
        AlertDialog(onDismissRequest = { newTarget = null }, title = { Text("改目标") },
            text = { Column {
                LevelChoices("这次想做到第几步", maxOf(1, item.current)..3, n, enabled) { newTarget = it }
                Text(item.steps[n - 1], color = Pine)
            } },
            confirmButton = { TextButton({ newTarget = null; target(n) }, enabled = n != item.target) { Text("确定") } },
            dismissButton = { TextButton({ newTarget = null }) { Text("取消") } })
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("删除这项练习？") },
        text = { Text("练习进度和关联记录会一起删除，原来的点滴仍会保留。") },
        confirmButton = { TextButton({ deleting = false; action("delete") }) { Text("删除练习", color = Rose) } },
        dismissButton = { TextButton({ deleting = false }) { Text("取消") } })
}

@Composable
private fun PracticeBloom(index: Int, open: Boolean, goal: Boolean) {
    Canvas(Modifier.width(48.dp).fillMaxHeight()) {
        val x = 19.dp.toPx()
        val y = size.height / 2f
        val stalk = Color(0xFF835855)
        val centre = Offset(x + (if (index == 2) 5.dp else (-3).dp).toPx(), y)
        fun stem(a: Offset, b: Offset) = drawLine(stalk, a, b, 2.dp.toPx(), StrokeCap.Round)
        if (index != 1) stem(Offset(x, 0f), centre)
        if (index != 3) stem(centre, Offset(x, size.height))
        if (goal) drawCircle(Blush, 18.dp.toPx(), centre)
        if (open) {
            repeat(5) { petal ->
                rotate(72f * petal + 10f, centre) {
                    drawCircle(Rose, 6.dp.toPx(), centre - Offset(0f, 7.dp.toPx()))
                    drawLine(Paper, centre, centre - Offset(0f, 6.dp.toPx()), 1.dp.toPx())
                }
            }
            drawCircle(Color(0xFFFFCB7C), 3.dp.toPx(), centre)
        } else {
            drawCircle(Pine, 7.dp.toPx(), centre + Offset(0f, 3.dp.toPx()))
            drawCircle(if (goal) Rose else Color(0xFFE7A4A6), 7.dp.toPx(), centre)
            drawCircle(Blush, 2.dp.toPx(), centre - Offset(2.dp.toPx(), 2.dp.toPx()))
        }
    }
}

@Composable
private fun ChooseNote(notes: Map<Long, JSONObject>, enabled: Boolean, open: (Long) -> Unit, link: (Long) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var count by rememberSaveable(search) { mutableIntStateOf(15) }
    if (notes.isEmpty()) {
        Text("还没有可以关联的点滴。下次练习时，记一件小事吧。", color = Quiet)
        return
    }
    SheetInput(search, "搜索这段关系里的点滴", 128, enabled = enabled) { search = it }
    val shown = notes.filterValues { it.optString("text").contains(search.trim(), ignoreCase = true) }
    if (shown.isEmpty()) Text("没有找到，试试别的词。", color = Quiet)
    shown.entries.take(count).forEach { (id, row) ->
        NoteRow(row, "关联", enabled, { open(id) }) { link(id) }
    }
    if (shown.size > count) TextButton({ count += 15 }, enabled = enabled) { Text("查看更多") }
}

@Composable
private fun NoteRow(row: JSONObject?, label: String, enabled: Boolean, open: () -> Unit, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(Milk),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(enabled = enabled, onClickLabel = "打开点滴原帖", onClick = open)
            .padding(13.dp)) {
            if (row != null) Text(momentTime(row.optString("created_at")), color = Quiet, fontSize = 12.sp)
            Text(row?.optString("text")?.ifBlank {
                if (row.optString("media_type") == "video") "一段视频" else "一张照片"
            } ?: "查看原帖", color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        TextButton(action, enabled = enabled) { Text(label, color = Pine) }
    }
}
