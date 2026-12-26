package com.example.iloveyou.ui.me

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.example.iloveyou.data.repository.*
import com.example.iloveyou.ui.components.GardenSheet
import com.example.iloveyou.ui.moments.MomentEditor
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.viewmodel.SessionViewModel
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import org.json.JSONObject

private enum class Panel { Frame, Notes, Dress, Tags, Story, Practice, Write }

@Composable
fun ProfilePage(model: SessionViewModel, name: String, id: Long, ideal: Boolean, profile: JSONObject,
                add: () -> Unit = {}) = key(model.gardenApi.userId, id) {
    val api = model.gardenApi
    val solo = id == 0L
    val own = model.myProfile ?: JSONObject()
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var notesTop by remember { mutableIntStateOf(0) }
    var mineRaw by rememberSaveable { mutableStateOf("") }
    var otherRaw by rememberSaveable { mutableStateOf("") }
    val mine = remember(mineRaw) { mineRaw.asExtras() }
    val other = remember(otherRaw) { otherRaw.asExtras() }
    var practices by remember { mutableStateOf(emptyList<Practice>()) }
    var practiceVersion by remember { mutableIntStateOf(0) }
    var practiceIssue by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var error by rememberSaveable { mutableStateOf("") }
    var panel by rememberSaveable { mutableStateOf(Panel.Frame) }
    var right by rememberSaveable { mutableStateOf(false) }
    var tagId by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf("") }
    var remote by rememberSaveable { mutableStateOf("") }
    var problem by rememberSaveable { mutableStateOf("") }

    fun close() { panel = Panel.Frame; tagId = "" }
    fun open(next: Panel, side: Boolean, tag: String = "") {
        right = side
        tagId = tag
        panel = next
    }
    val subject = if (right) id else 0L
    val data = if (right) other else mine
    val info = if (right) profile else own
    val personName = if (right) name else model.displayName
    val leftLook = mine.look(own, true, false)
    val rightLook = other.look(profile, false, ideal)
    val selectedLook = if (right) rightLook else leftLook
    val tag = data.tags.find { it.id == tagId }
    val peer = tag?.peer(if (right) mine.tags else other.tags)
    val ready = mineRaw.isNotEmpty() && (id <= 0 || otherRaw.isNotEmpty())

    LaunchedEffect(api, id, attempt) {
        if (!ready) {
            try {
                val (me, partner) = coroutineScope {
                    val left = async { api.readFrame(0L) }
                    val partner = if (id > 0) api.readFrame(id) else ""
                    left.await() to partner
                }
                ensureActive()
                mineRaw = me
                otherRaw = partner
                error = ""
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "暂时没有读到造型，点这里重试" }
        }
        if (id > 0) {
            val version = practiceVersion
            try {
                val result = loadPractices(api, id)
                ensureActive()
                if (practiceVersion != version) return@LaunchedEffect
                practices = result
                practiceIssue = false
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (practiceVersion == version) practiceIssue = true }
        }
    }

    fun setFrame(raw: String) {
        if (right) otherRaw = raw else mineRaw = raw
        pending = ""
        remote = ""
        problem = ""
        if (panel != Panel.Notes) close()
    }
    fun save(next: Extras) {
        if (saving) return
        pending = frameJson.encodeToString(next)
        saving = true
        problem = ""
        scope.launch {
            try {
                val result = api.post("profile-extras/$subject?look_version=2", next.request()).toString()
                ensureActive()
                setFrame(result)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (e is GardenHttpError && e.status == 409) {
                    try {
                        val latest = api.readFrame(subject)
                        ensureActive()
                        // The first reply may have been lost after a successful save.
                        if (latest.asExtras().copy(revision = next.revision) == next) setFrame(latest)
                        else remote = latest
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { problem = "暂时读不到另一份修改，请重试。" }
                } else problem = e.message ?: "没有保存成功，修改仍在这里。"
            } finally { saving = false }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 620.dp).fillMaxSize().verticalScroll(scroll)
            .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (solo) Arrangement.Top else Arrangement.Center) {
            if (ready) {
                PortraitFrame(
                    solo, id < 0, model.night, if (ideal) "未来的我" else name,
                    leftLook, rightLook, mine.tags, other.tags,
                    if (panel == Panel.Story) (if (right) peer else tag)?.id else null,
                    if (panel == Panel.Story) (if (right) tag else peer)?.id else null,
                    practices.any { !it.paused && it.current < it.target },
                    details = { side ->
                        if (solo) scope.launch { scroll.animateScrollTo(notesTop) } else open(Panel.Notes, side)
                    },
                    dress = { open(Panel.Dress, it) }, manage = { open(Panel.Tags, it) },
                    story = { side, word -> open(Panel.Story, side, word.id) },
                    practice = { open(Panel.Practice, true) }, add = add
                )
                if (solo) {
                    TextButton({ open(Panel.Tags, false) }, Modifier.testTag("frameTags0")) {
                        Text("我的标签   ·   答两题", color = Rose)
                    }
                }
            } else if (error.isNotBlank()) {
                TextButton({ error = ""; attempt++ }) { Text(error) }
                // Existing servers can still display the original biography and text tags.
                if (id > 0) ProfileNotes(model, name, id, ideal, profile, null)
                if (id < 0) Button(add) { Text("添加对象") }
            } else CircularProgressIndicator(Modifier.padding(48.dp))
            if (solo) Box(Modifier.onGloballyPositioned { notesTop = it.positionInParent().y.toInt() }) {
                ProfileNotes(model, name, id, false, profile, mine.avatar)
            }
        }
    }

    when (panel) {
        Panel.Frame -> Unit
        Panel.Notes -> GardenSheet(if (!right) "我的画像" else if (ideal) "理想中的自己" else "我眼中的$name", ::close) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton({ open(Panel.Tags, right) },
                    Modifier.testTag(if (right) "frameTags1" else "frameTags0")) {
                    Text("管理标签 · 答两题")
                }
                if (right) OutlinedButton({ open(Panel.Practice, true) }) { Text("我的练习") }
            }
            if (right && practiceIssue) TextButton({ attempt++ }) { Text("练习未能加载，点此重试") }
            if (right && !ideal) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("把$name 设为我的榜样", Modifier.weight(1f), color = Ink)
                Switch(other.inspiration, { save(other.copy(inspiration = it)) },
                    Modifier.testTag("inspiration"), enabled = !saving)
            }
            if (data.tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                data.tags.forEach { word ->
                    TextButton({ open(Panel.Story, right, word.id) }) { Text("#${word.label}") }
                }
            }
            ProfileNotes(model, personName, subject, right && ideal, info, data.avatar)
        }
        Panel.Dress -> Wardrobe(selectedLook, data.wardrobe,
            if (right && ideal) leftLook.copy(propTagId = "") else null, ::close) { look, named ->
            save(data.copy(avatar = look, wardrobe = named.mapValues { it.value.copy(propTagId = "") }))
        }
        Panel.Tags -> TagEditor(data.tags, subject, personName, right && ideal,
            info.words("strengths") + info.words("growth"), tag?.id, selectedLook.propTagId, ::close, selectedLook
        ) { updated, prop, ref ->
            val avatar = when {
                prop.isNotEmpty() -> selectedLook.copy(prop = prop, propTagId = ref)
                selectedLook.propTagId.isNotBlank() && updated.none { it.id == selectedLook.propTagId } ->
                    selectedLook.copy(prop = "", propTagId = "")
                else -> data.avatar
            }
            save(data.copy(tags = updated, avatar = avatar))
        }
        Panel.Story -> if (tag != null) {
            val learn = right && tag.perspective != "unsure" &&
                (tag.category == "skill" || ((ideal || other.inspiration) && tag.category == "trait"))
            GardenSheet("#${tag.label}", ::close) {
                val perspective = tagPerspectives[tag.perspective] ?: when {
                    !right -> "我给自己的词"
                    ideal -> "我希望成为的样子"
                    else -> "我眼中的$name"
                }
                val origin = when (tag.source) {
                    "quiz" -> "答两题"
                    "library" -> "词库"
                    "legacy" -> "从原画像复制"
                    else -> "自己写"
                }
                Text("$perspective   ·   $origin", color = Quiet, fontSize = 14.sp)
                if (tag.note.isNotBlank()) Text(tag.note, color = Ink, fontSize = 18.sp, lineHeight = 30.sp)
                if (peer != null) {
                    Text("#${peer.label}", Modifier.background(if (right) Blush else Mint, CircleShape)
                        .padding(horizontal = 12.dp, vertical = 6.dp), color = if (right) Rose else Pine)
                    Text(pairSentence(tag, peer), color = Pine, lineHeight = 24.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ open(Panel.Tags, right, tag.id) }) { Text("编辑标签") }
                    Spacer(Modifier.weight(1f))
                    if (learn) Button({ open(Panel.Practice, true, tag.id) }) { Text("我也想试试") }
                    else if (id > 0 && tag.perspective != "unsure" && (peer != null || tag.category == "interest"))
                        Button({ panel = Panel.Write }) { Text("写进点滴") }
                }
            }
        }
        Panel.Write -> model.selected?.takeIf { it.id == id }?.let { relation ->
            val seed = if (tag != null && peer != null) pairSentence(tag, peer) else tag?.note?.ifBlank { "#${tag.label}" }.orEmpty()
            MomentEditor(api, relation, "text", "", onClose = ::close, seedText = seed) {
                close()
                model.refresh()
            }
        }
        Panel.Practice -> PracticeSheet(model, id, name, practices, {
            practiceVersion++
            practices = it
            practiceIssue = false
        }, tag, ::close)
    }
    if (pending.isNotBlank()) {
        if (saving) AlertDialog(onDismissRequest = {}, title = { Text("正在保存") },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) }, confirmButton = {})
        else if (remote.isNotBlank()) {
            val local = pending.asExtras()
            val latest = remote.asExtras()
            val combined = data.reapply(local, latest)
            AlertDialog(onDismissRequest = { remote = ""; pending = "" },
                title = { Text("这份画像刚被修改过") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text("当前修改", color = Rose)
                        FrameSummary(local, selectedLook)
                        Text("最新保存", color = Pine)
                        FrameSummary(latest, selectedLook)
                        Text(if (combined == null)
                            "合并后有重名标签，或超过了标签、置顶、衣橱上限。请返回修改或选用最新版本。"
                        else "将保留其他标签和搭配。两边都改过的同一标签、同名搭配或造型，以当前修改为准。点空白可返回编辑。")
                    }
                },
                confirmButton = {
                    if (combined != null) TextButton({ save(combined) }) { Text("合并并保存") }
                    else TextButton({ remote = ""; pending = "" }) { Text("返回编辑") }
                },
                dismissButton = { TextButton({ setFrame(remote) }) { Text("使用最新") } })
        } else AlertDialog(onDismissRequest = { pending = "" }, title = { Text("修改已保留") },
            text = { Text(problem.ifBlank { "上一次保存尚未确认，请重试。" }) },
            confirmButton = { TextButton({ save(pending.asExtras()) }) { Text("重试") } },
            dismissButton = { TextButton({ pending = "" }) { Text("返回编辑") } })
    }
}

@Composable
private fun FrameSummary(frame: Extras, fallback: Look) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CharacterArt(frame.avatar ?: fallback, Modifier.size(70.dp, 88.dp))
        Column {
            Text(frame.tags.joinToString(" ") { "#${it.label} " + it.note })
            Text(frame.wardrobe.keys.joinToString())
            if (frame.inspiration) Text("我的榜样", fontWeight = FontWeight.SemiBold)
        }
    }
}

private suspend fun GardenApi.readFrame(subject: Long): String {
    val raw = get("profile-extras/$subject").toString()
    raw.asExtras() // Validate before replacing the active snapshot.
    return raw
}

private fun String.asExtras(): Extras = if (isEmpty()) Extras() else frameJson.decodeFromString(this)

internal fun pairSentence(tag: FrameTag, peer: FrameTag): String = when {
    tag.axis.isNotBlank() && tag.axis == peer.axis && tag.side != peer.side -> when (tag.axis) {
        "plan" -> "一人收藏了三条路线，一人最期待路口那条没走过的小巷。"
        else -> "同样是${tagAxisLabel(tag.axis)}，一个喜欢「${tag.label}」，一个偏爱「${peer.label}」。"
    }
    tag.topic == "photography" && tag.topic == peer.topic -> "你拍我看花，我拍你等光。"
    tag.topic.isNotBlank() && tag.topic == peer.topic -> "原来，我们都喜欢${tagTopicLabel(tag.topic).ifBlank { tag.topic }}。"
    else -> "在「${tagAxisLabel(tag.axis)}」这件事上，我们想到一块去了。"
}
