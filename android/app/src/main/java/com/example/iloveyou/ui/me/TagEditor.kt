@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.example.iloveyou.ui.me

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.iloveyou.ui.components.SheetInput
import com.example.iloveyou.ui.theme.*
import kotlinx.serialization.encodeToString
import java.util.UUID

private enum class TagPage { Home, Library, Themes, First, Second, Result, Edit }

private val tagSaver = Saver<FrameTag, String>(
    save = { frameJson.encodeToString(it) },
    restore = { frameJson.decodeFromString<FrameTag>(it) }
)

private val props = mapOf("camera" to "相机", "book" to "小册子", "coffee" to "咖啡")

@Composable
fun TagEditor(
    initial: List<FrameTag>, subject: Long, name: String, ideal: Boolean, legacy: List<String>,
    initialId: String?, wornId: String, onClose: () -> Unit, look: Look? = null,
    onSave: (List<FrameTag>, String, String) -> Unit
) = key(subject, initialId) {
    val person = when {
        subject == 0L -> TagPerson.Self
        ideal -> TagPerson.Ideal
        else -> TagPerson.Other
    }
    val direct = initial.firstOrNull { it.id == initialId }
    var page by rememberSaveable { mutableStateOf(if (direct == null) TagPage.Home else TagPage.Edit) }
    var from by rememberSaveable { mutableStateOf(TagPage.Home) }
    var seed by rememberSaveable(stateSaver = tagSaver) { mutableStateOf(direct ?: FrameTag("", "")) }
    var draft by rememberSaveable(stateSaver = tagSaver) { mutableStateOf(seed) }
    var prop by rememberSaveable { mutableStateOf("") }
    var unpinId by rememberSaveable { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var quizId by rememberSaveable { mutableStateOf("") }
    var first by rememberSaveable { mutableStateOf("") }
    var second by rememberSaveable { mutableStateOf("") }
    val quiz = tagQuizzes.firstOrNull { it.axis == quizId } ?: tagQuizzes.first()
    val preview = previewTag(initial, draft, unpinId)
    val original = initial.firstOrNull { it.id == draft.id }
    val pinned = initial.filter { it.pinned && it.id != draft.id }
    val changed = page == TagPage.Edit && (seed != draft || prop.isNotEmpty() || unpinId.isNotEmpty())
    val title = when (page) {
        TagPage.Home -> when (person) {
            TagPerson.Self -> "我的标签"
            TagPerson.Ideal -> "未来的我"
            TagPerson.Other -> "我眼中的$name"
        }
        TagPage.Library -> "逛词库"
        TagPage.Themes -> "答两题"
        TagPage.First, TagPage.Second -> quiz.title
        TagPage.Result -> "一枚小标签"
        TagPage.Edit -> if (original == null) "添一枚标签" else "编辑标签"
    }
    fun edit(word: TagWord, source: String) {
        val label = cleanTagLabel(word.label)
        // An existing word opens in place. A new quiz must never overwrite its annotations.
        val existing = initial.firstOrNull { it.label == label }
        seed = existing ?: FrameTag(
            id = UUID.randomUUID().toString(), label = label, category = word.category,
            source = source, perspective = person.perspective, pinned = initial.count { it.pinned } < TAG_PIN_LIMIT,
            topic = word.topic, axis = word.axis, side = word.side,
            quizVersion = if (source == "quiz") TAG_QUIZ_VERSION else 0
        )
        draft = seed
        unpinId = ""
        prop = ""
        from = page
        page = TagPage.Edit
    }
    fun navigateBack() {
        when (page) {
            TagPage.Home -> onClose()
            TagPage.Library, TagPage.Themes -> page = TagPage.Home
            TagPage.First -> page = TagPage.Themes
            TagPage.Second -> page = TagPage.First
            TagPage.Result -> page = TagPage.Second
            TagPage.Edit -> if (direct == null) page = from else onClose()
        }
    }
    fun leave(close: Boolean) {
        if (changed) confirmation = if (close) "close" else "back"
        else if (close) onClose() else navigateBack()
    }
    fun commit() {
        if (preview.error == null) onSave(preview.tags, prop, if (prop.isBlank()) "" else draft.id)
    }
    fun save() {
        if (preview.replacedPreferences.isNotEmpty() || prop.isNotEmpty()) confirmation = "save"
        else commit()
    }
    Dialog(onDismissRequest = { leave(false) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.imePadding().padding(horizontal = 12.dp, vertical = 16.dp)
                .widthIn(max = 510.dp).fillMaxWidth().heightIn(max = 760.dp),
            color = Paper, shape = RoundedCornerShape(28.dp)
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (page != TagPage.Home && direct == null) {
                        IconButton({ leave(false) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
                    } else Spacer(Modifier.width(14.dp))
                    Text(title, Modifier.weight(1f), color = Ink, fontSize = 25.sp,
                        fontFamily = BrushFont, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton({ leave(true) }) { Icon(Icons.Outlined.Close, "关闭标签") }
                }
                key(page) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp).padding(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (page) {
                            TagPage.Home -> TagHome(initial, legacy, ::edit, { page = it })
                            TagPage.Library -> TagLibrary(initial, ::edit)
                            TagPage.Themes -> QuizThemes { id ->
                                quizId = id
                                first = ""
                                second = ""
                                page = TagPage.First
                            }
                            TagPage.First, TagPage.Second -> QuestionCard(quiz, person, page == TagPage.First) { answer ->
                                if (page == TagPage.First) {
                                    first = answer
                                    page = TagPage.Second
                                } else {
                                    second = answer
                                    page = TagPage.Result
                                }
                            }
                            TagPage.Result -> QuizResult(quiz, person, first, second, initial,
                                onEdit = ::edit, onSkip = { page = TagPage.Home }, onAccept = { word ->
                                    edit(word, "quiz")
                                    val result = previewTag(initial, draft)
                                    if (result.error == null && result.replacedPreferences.isEmpty()) {
                                        onSave(result.tags, "", "")
                                    } else if (result.error == null) confirmation = "save"
                                })
                            TagPage.Edit -> TagForm(
                                draft, person, original != null, pinned, unpinId, prop, wornId, look,
                                update = { draft = it }, unpin = { unpinId = it }, tryProp = { prop = it },
                                remove = { confirmation = "delete" }
                            )
                        }
                    }
                }
                if (page == TagPage.Edit) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (preview.error != null && draft.label.isNotEmpty()) {
                            Text(preview.error, color = Rose, fontSize = 13.sp)
                        }
                        Button(onClick = ::save, enabled = preview.error == null,
                            modifier = Modifier.fillMaxWidth().testTag("saveFrameTag").heightIn(min = 48.dp)) {
                            Text(if (draft.source == "quiz" && original == null) "收下标签" else "保存标签")
                        }
                    }
                }
            }
        }
        if (confirmation.isNotEmpty()) {
            val deletion = confirmation == "delete"
            val saving = confirmation == "save"
            val info = when {
                deletion -> "移除「#${draft.label}」和它的注解。" +
                    (if (draft.id == wornId) "同时摘下关联的随身物。" else "") + "已有的独立练习会保留。"
                saving -> buildList {
                    if (preview.replacedPreferences.isNotEmpty()) {
                        val old = preview.replacedPreferences.joinToString("、") { "#${it.label}" }
                        add("改用「#${cleanTagLabel(draft.label)}」对照${tagAxisLabel(draft.axis)}。$old 的原词和注解会保留。")
                    }
                    if (prop.isNotBlank()) add("同时换上${props[prop]}，替换现有随身物。")
                }.joinToString("\n")
                else -> "标签还没有保存。"
            }
            AlertDialog(
                onDismissRequest = { confirmation = "" },
                title = { Text(when { deletion -> "移除标签？"; saving -> "确认替换？"; else -> "放弃修改？" }) },
                text = { Text(info) },
                confirmButton = {
                    TextButton(onClick = {
                        val action = confirmation
                        confirmation = ""
                        when (action) {
                            "delete" -> onSave(initial.filterNot { it.id == draft.id }, "", "")
                            "save" -> commit()
                            "close" -> onClose()
                            "back" -> navigateBack()
                        }
                    }) { Text(when { deletion -> "移除"; saving -> "确认替换"; else -> "放弃修改" }) }
                },
                dismissButton = { TextButton({ confirmation = "" }) { Text("继续编辑") } }
            )
        }
    }
}

@Composable
private fun SectionName(label: String) {
    Text(label, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
}

@Composable
private fun Chips(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
private fun WordChip(text: String, selected: Boolean = false, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, shape = CircleShape,
        label = { Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        colors = FilterChipDefaults.filterChipColors(
            labelColor = Ink, selectedLabelColor = Pine, containerColor = Milk, selectedContainerColor = Mint
        ))
}

@Composable
private fun TagHome(
    tags: List<FrameTag>, legacy: List<String>, edit: (TagWord, String) -> Unit, open: (TagPage) -> Unit
) {
    @Composable
    fun RowScope.Entry(label: String, icon: ImageVector, action: () -> Unit) {
        Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(Milk)
            .clickable(onClick = action).padding(vertical = 15.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, tint = Rose, modifier = Modifier.size(23.dp))
            Text(label, color = Ink, fontSize = 14.sp)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Entry("自己写", Icons.Outlined.Edit) { edit(TagWord("", "custom"), "custom") }
        Entry("逛词库", Icons.Outlined.LocalFlorist) { open(TagPage.Library) }
        Entry("答两题", Icons.Outlined.QuestionAnswer) { open(TagPage.Themes) }
    }
    SectionName("人物身边  ·  ${tags.count { it.pinned }} / $TAG_PIN_LIMIT")
    if (tags.none { it.pinned }) {
        Text("可以挑两枚最像的词，放在人物身边。", color = Quiet, fontSize = 14.sp)
    }
    for (pinned in listOf(true, false)) {
        val group = tags.filter { it.pinned == pinned }
        if (group.isEmpty()) continue
        if (!pinned) SectionName("收下的标签  ·  ${tags.size} / $TAG_LIMIT")
        Chips {
            group.forEach { item ->
                WordChip("#${item.label}", item.pinned) { edit(TagWord(item.label), item.source) }
            }
        }
    }
    val available = legacy.map(::cleanTagLabel).filter { word ->
        word.isNotEmpty() && tags.none { it.label == word }
    }.distinct()
    if (available.isNotEmpty()) {
        HorizontalDivider(color = Rule)
        SectionName("从画像里挑一个")
        Text("选中后另存为同框标签，原来的文字会保留。", color = Quiet, fontSize = 13.sp)
        Chips {
            available.forEach { word ->
                WordChip("+ $word") { edit(TagWord(word, "custom"), "legacy") }
            }
        }
    }
}

@Composable
private fun TagLibrary(tags: List<FrameTag>, edit: (TagWord, String) -> Unit) {
    tagLibrary.forEach { (section, words) ->
        SectionName(section)
        Chips {
            words.forEach { word ->
                WordChip("#${word.label}", tags.any { it.label == word.label }) { edit(word, "library") }
            }
        }
    }
}

@Composable
private fun QuizThemes(onPick: (String) -> Unit) {
    Text("挑一组就好，随时可以跳过。", color = Quiet)
    tagQuizzes.forEachIndexed { index, quiz ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Milk)
            .clickable { onPick(quiz.axis) }.padding(horizontal = 15.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text((index + 1).toString().padStart(2, '0'), color = Rose, fontSize = 16.sp)
            Text(quiz.title, Modifier.weight(1f).padding(horizontal = 12.dp), color = Ink)
            Icon(Icons.Outlined.LocalFlorist, null, Modifier.size(18.dp), tint = Pine)
        }
    }
}

@Composable
private fun QuestionCard(quiz: TagQuiz, person: TagPerson, isFirst: Boolean, answer: (String) -> Unit) {
    val q = if (isFirst) quiz.first else quiz.second
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.LocalFlorist, null, tint = Rose, modifier = Modifier.size(18.dp))
        Text(when (person) {
            TagPerson.Self -> "此刻的我"
            TagPerson.Other -> "按你观察到的情况回答"
            TagPerson.Ideal -> "理想中的自己"
        }, Modifier.weight(1f).padding(horizontal = 8.dp), color = Pine, fontSize = 14.sp)
        Text(if (isFirst) "1 / 2" else "2 / 2", color = Quiet, fontSize = 14.sp)
    }
    Text(q.prompt(person), Modifier.fillMaxWidth().background(Blush, RoundedCornerShape(20.dp))
        .padding(horizontal = 18.dp, vertical = 22.dp), fontSize = 19.sp, lineHeight = 29.sp, color = Ink)
    q.answers.forEach { option ->
        OutlinedButton({ answer(option.side) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.outlinedButtonColors(containerColor = Milk)) {
            Text(option.text, fontSize = 16.sp, color = Ink)
        }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton({ answer("both") }) { Text("都喜欢", color = Quiet) }
        TextButton({ answer("depends") }) { Text("看情况", color = Quiet) }
        if (person == TagPerson.Other) TextButton({ answer("unknown") }) { Text("还不了解", color = Quiet) }
        TextButton({ answer("skip") }) { Text("跳过", color = Quiet) }
    }
}

@Composable
private fun QuizResult(
    quiz: TagQuiz, person: TagPerson, first: String, second: String, tags: List<FrameTag>,
    onEdit: (TagWord, String) -> Unit, onSkip: () -> Unit, onAccept: (TagWord) -> Unit
) {
    val label = quiz.suggestion(first, second)
    val caption = if (label == null) {
        if (quiz.label(first) == null || quiz.label(second) == null) "先留一点空白" else "两个场景，两种选择"
    } else "#$label"
    Column(Modifier.fillMaxWidth().background(Milk, RoundedCornerShape(22.dp)).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.LocalFlorist, null, Modifier.size(30.dp), tint = Rose)
        Text(caption, color = Rose, fontFamily = BrushFont, fontSize = 27.sp, textAlign = TextAlign.Center)
        val explanation = if (label != null) {
            quiz.reason(first) + when (person) {
                TagPerson.Self -> "这个词像你吗？"
                TagPerson.Other -> "这个词像你眼中的对方吗？"
                TagPerson.Ideal -> "希望未来的自己是这样吗？"
            }
        } else {
            "这次没有推荐词。你可以用自己的话记下来，或者先放一放。"
        }
        Text(explanation, color = Ink, fontSize = 15.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
    }
    if (label == null) {
        OutlinedButton({ onEdit(TagWord("", "custom"), "custom") }, modifier = Modifier.fillMaxWidth()) {
            Text("自己写一个词")
        }
    } else {
        val candidate = TagWord(label, "trait", quiz.topic, quiz.axis, first)
        if (tags.none { it.label == label }) {
            Button({ onAccept(candidate) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(person.accept)
            }
            OutlinedButton({ onEdit(candidate, "quiz") }, modifier = Modifier.fillMaxWidth()) { Text("改一改") }
        } else {
            Text("你已经收下过这个词了，原来的注解还在。", color = Quiet)
            OutlinedButton({ onEdit(candidate, "quiz") }, modifier = Modifier.fillMaxWidth()) { Text("查看原词") }
        }
    }
    TextButton(onSkip, modifier = Modifier.fillMaxWidth()) { Text("先放一放", color = Quiet) }
}

@Composable
private fun TagForm(
    draft: FrameTag, person: TagPerson, editing: Boolean, pinned: List<FrameTag>, unpinId: String,
    prop: String, wornId: String, look: Look?, update: (FrameTag) -> Unit,
    unpin: (String) -> Unit, tryProp: (String) -> Unit, remove: () -> Unit
) {
    val origin = when (draft.source) {
        "library" -> "词库"
        "legacy" -> "从原画像复制"
        "quiz" -> "答题建议"
        else -> "自己写"
    }
    Text(origin, color = Pine, fontSize = 14.sp)
    SheetInput(draft.label, "标签", 80) { update(draft.renamed(it)) }
    SheetInput(draft.note, "记下一件小事（可选）", 500, 2) { update(draft.copy(note = it)) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("放在人物身边", Modifier.weight(1f), color = Ink, fontWeight = FontWeight.SemiBold)
        Switch(draft.pinned, {
            unpin("")
            update(draft.copy(pinned = it))
        })
    }
    if (draft.pinned && pinned.size >= TAG_PIN_LIMIT) {
        Text("选一个移回标签页，原词仍会保留。", color = Quiet, fontSize = 13.sp)
        Chips {
            pinned.forEach { tag -> WordChip("#${tag.label}", tag.id == unpinId) { unpin(tag.id) } }
        }
    }
    SectionName("词的类别")
    Chips {
        tagCategories.forEach { (id, name) ->
            WordChip(name, draft.category == id) { update(draft.copy(category = id)) }
        }
    }
    if (person == TagPerson.Other) {
        SectionName("我怎么知道的")
        Chips {
            tagPerspectives.forEach { (id, name) ->
                WordChip(name, draft.perspective == id) { update(draft.copy(perspective = id)) }
            }
        }
        if (draft.perspective == "unsure") {
            Text("先留在画像里，不参与同框对照。", color = Quiet, fontSize = 13.sp)
        }
    }
    MappingEditor(draft, update)
    PropSelector(draft.id == wornId, prop, look, tryProp)
    if (editing) TextButton(remove, modifier = Modifier.fillMaxWidth()) { Text("移除标签", color = Rose) }
}

@Composable
private fun MappingEditor(draft: FrameTag, update: (FrameTag) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var activeAxis by rememberSaveable(draft.axis) { mutableStateOf(draft.axis) }
    val preference = tagQuizzes.find { it.axis == draft.axis }?.label(draft.side)
    val summary = listOfNotNull(tagTopicLabel(draft.topic).ifBlank { null }, preference)
        .joinToString(" · ").ifEmpty { "只展示" }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Milk)
        .clickable { expanded = !expanded }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("同框关联", color = Ink, fontWeight = FontWeight.SemiBold)
        Text(summary, Modifier.weight(1f).padding(horizontal = 6.dp), color = Pine,
            fontSize = 14.sp, textAlign = TextAlign.End)
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = Quiet)
    }
    if (!expanded) return
    Text("两个词选了同一爱好或偏好主题，点开时可以一起看。改名后请重新选择关联。", fontSize = 13.sp, color = Quiet)
    SectionName("共同爱好")
    Chips {
        WordChip("无", draft.topic.isEmpty()) { update(draft.copy(topic = "")) }
        tagTopics.forEach { (id, name) ->
            WordChip(name, draft.topic == id) { update(draft.copy(topic = id)) }
        }
    }
    SectionName("偏好主题")
    Chips {
        WordChip("无", activeAxis.isEmpty()) {
            activeAxis = ""
            update(draft.copy(axis = "", side = ""))
        }
        tagQuizzes.forEach { quiz ->
            WordChip(quiz.title, activeAxis == quiz.axis) { activeAxis = quiz.axis }
        }
    }
    tagQuizzes.find { it.axis == activeAxis }?.let { quiz ->
        Text("哪个更贴近这个词？选中后才会生效。", fontSize = 13.sp, color = Quiet)
        Chips {
            listOf("a", "b").forEach { side ->
                WordChip(quiz.label(side).orEmpty(), draft.axis == quiz.axis && draft.side == side) {
                    update(draft.copy(axis = quiz.axis, side = side))
                }
            }
        }
    }
    TextButton({
        activeAxis = ""
        update(draft.copy(topic = "", axis = "", side = ""))
        expanded = false
    }) { Text("清除关联，仅展示") }
}

@Composable
private fun PropSelector(wearing: Boolean, prop: String, look: Look?, tryProp: (String) -> Unit) {
    SectionName("试戴随身物")
    Text(if (wearing) "已关联随身物，改名后仍会保留。" else "可选，保存前会再确认一次。", color = Quiet, fontSize = 13.sp)
    Chips {
        WordChip("不更换", prop.isEmpty()) { tryProp("") }
        props.forEach { (id, name) -> WordChip(name, prop == id) { tryProp(id) } }
    }
    if (prop.isNotBlank() && look != null) {
        Box(Modifier.fillMaxWidth().background(Milk, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
            CharacterArt(look.copy(prop = prop), Modifier.size(100.dp, 125.dp))
        }
    }
}
