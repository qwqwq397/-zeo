package com.example.iloveyou.ui.agent

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.ui.components.GardenSheet
import com.example.iloveyou.ui.components.SheetInput
import com.example.iloveyou.ui.moments.momentTime
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.viewmodel.AgentDraft
import com.example.iloveyou.viewmodel.ChatTool
import com.example.iloveyou.viewmodel.SessionViewModel
import org.json.JSONObject

private fun JSONObject.preview() = optString("text").ifBlank {
    if (optString("media_type") == "video") "一段视频" else "一张照片"
}

@Composable
internal fun ToolBar(
    model: SessionViewModel, enabled: Boolean, conflict: JSONObject?, clear: () -> Unit, pick: () -> Unit
) {
    val input = model.chatInput
    val person = model.selected
    val tools = model.chatTools
    val stale = input.tool != ChatTool.Auto && input.tool !in tools
    val hint = when {
        stale -> "当前服务不支持这项操作，请取消选择"
        input.searchTooLong -> "查点滴最多输入 128 个字，请缩短关键词。"
        input.tool == ChatTool.Recall -> "发送后查「${person?.name}」的点滴。摘录会保存在梅团对话，可清空。"
        input.tool == ChatTool.Repair && conflict == null -> "这条心结已不可用，请重新选择"
        input.tool == ChatTool.Repair -> "只起草，不会自动保存和解"
        input.tool == ChatTool.Practice -> "为「${person?.name}」拟三步练习，确认后再保存"
        model.provider == "DeepSeek" -> "发送内容和最近对话将交给 DeepSeek"
        tools.isNotEmpty() && person == null -> "先在右上角选择对象，再使用工具。"
        tools.isNotEmpty() -> "对话保存在服务器，可随时清空。"
        BuildConfig.BUILD_TYPE == "beta" -> "对话保存在服务器上，可随时清空。"
        else -> "切换对象后也可以继续这段对话"
    }
    val showTools = tools.isNotEmpty() || stale
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showTools) Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((tool, label) in listOf(ChatTool.Recall to "找点滴", ChatTool.Practice to "做练习",
                    ChatTool.Repair to "写和解")) {
                    val selected = input.tool == tool
                    if (selected || tool in tools) FilterChip(
                        selected, {
                            when {
                                selected -> model.chooseTool(person?.id, ChatTool.Auto)
                                tool == ChatTool.Repair -> pick()
                                else -> model.chooseTool(person?.id, tool)
                            }
                        }, { Text(if (selected) "×  $label" else label) },
                        enabled = enabled && person != null,
                        shape = RoundedCornerShape(20.dp),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Mint,
                            selectedLabelColor = Pine)
                    )
                }
            } else Text(hint, Modifier.weight(1f), fontSize = 12.sp, color = Quiet)
            if (model.chatHistory.isNotEmpty()) IconButton(clear, enabled = enabled) {
                Icon(Icons.Outlined.DeleteOutline, "清空对话", tint = Quiet, modifier = Modifier.size(21.dp))
            }
        }
        if (input.tool == ChatTool.Repair && !stale) {
            val caption = conflict?.let { momentTime(it.optString("created_at")).take(10) + " · " + it.preview() }
            Text("换一条  ›  " + caption.orEmpty(), Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = pick)
                .padding(vertical = 5.dp), color = Pine, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
        }
        if (showTools) Text(hint, fontSize = 12.sp, lineHeight = 17.sp, color = Quiet)
    }
}

@Composable
internal fun ConflictPicker(
    model: SessionViewModel, notes: List<JSONObject>, close: () -> Unit, select: (Long) -> Unit
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("想给哪条心结写后续？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("只选「${model.selected?.name}」中还没写和解的点滴。选好后再输入想法，点发送。", color = Quiet)
                when {
                    model.gardenError != null -> TextButton(model::refresh) { Text("点滴加载失败，点此重试") }
                    model.garden == null -> Text("正在读取…")
                    notes.isEmpty() -> Text("目前没有待和解的心结。", color = Pine)
                    else -> LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(notes, key = { it.getLong("id") }) { note ->
                            Column(Modifier.fillMaxWidth().clickable { select(note.getLong("id")) }
                                .padding(vertical = 12.dp)) {
                                Text(momentTime(note.optString("created_at")), color = Pine, fontSize = 12.sp)
                                Text(note.preview(), color = Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            HorizontalDivider(color = Rule)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("取消") } }
    )
}

@Composable
internal fun SuggestionCard(
    original: AgentDraft, person: String?, current: Boolean, saved: Boolean, enabled: Boolean, open: () -> Unit
) {
    val practice = original.tool == ChatTool.Practice
    Column(Modifier.padding(start = 52.dp, top = 8.dp).fillMaxWidth()
        .background(Mint, RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (practice) "三步练习 · ${original.title}" else "和解草稿", color = Pine,
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        SelectionContainer {
            Text(if (practice) original.steps.mapIndexed { index, step -> "${index + 1}.  $step" }.joinToString("\n")
                else original.text, color = Ink, fontSize = 14.sp, lineHeight = 22.sp)
        }
        when {
            saved -> Text(if (practice) "已加入我的练习" else "已保存和解", color = Pine)
            !current -> Text(if (person != null) "请切回「$person」后编辑" else "这条建议暂时无法编辑", color = Quiet)
            else -> OutlinedButton(open, enabled = enabled) { Text(if (practice) "编辑练习" else "核对并编辑") }
        }
    }
}

@Composable
internal fun SuggestionEditor(
    model: SessionViewModel, draft: AgentDraft, note: JSONObject?, close: () -> Unit
) {
    val person = model.selected?.takeIf { it.id == draft.rid } ?: return
    val busy = model.savingSuggestion != null || model.sending
    val practice = draft.tool == ChatTool.Practice
    var happened by remember(draft.id, draft.text) { mutableStateOf(false) }
    fun change(next: AgentDraft) { model.agentDrafts[draft.id] = next }
    GardenSheet(if (practice) "编辑三步练习" else "核对和解草稿", close, { !busy }) {
        Text("「${person.name}」 · 关闭后保留本次登录的草稿", color = Quiet, fontSize = 13.sp)
        if (practice) {
            SheetInput(draft.title, "练习名称", 500, enabled = !busy) { change(draft.copy(title = it)) }
            draft.steps.forEachIndexed { index, step ->
                SheetInput(step, "第 ${index + 1} 步", 200, lines = 2, enabled = !busy) { value ->
                    change(draft.copy(steps = draft.steps.toMutableList().apply { set(index, value) }))
                }
            }
            Text("保存到「同框」里的「我的练习」，进度从 0 开始。", color = Pine)
        } else {
            if (note == null) Text("这条心结已删除、已有和解或暂时无法读取。请回到日常点滴查看。", color = Rose)
            else {
                Text("原文 · " + momentTime(note.optString("created_at")), color = Pine)
                Text(note.preview(), color = Ink)
            }
            SheetInput(draft.text, "后来发生了什么？", 2000, lines = 4, enabled = !busy) {
                change(draft.copy(text = it))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(happened, { happened = it }, enabled = !busy && note != null)
                Text("我确认这是已经发生的后续。保存会更新原点滴，梅树上的苔点也会消退。", color = Ink)
            }
        }
        model.suggestionError?.takeIf { it.first == draft.id }?.let { Text(it.second, color = Rose) }
        val targets = if (note != null) setOf(note.getLong("id")) else emptySet()
        Button({ model.saveSuggestion(draft, happened) }, Modifier.fillMaxWidth(),
            enabled = !busy && draft.tool in model.chatTools && draft.canSave(person.id, targets, happened)) {
            Text(if (busy) "请稍候…" else if (practice) "确认保存练习" else "确认保存和解")
        }
        TextButton(close, enabled = !busy) { Text("先留作草稿") }
    }
}
