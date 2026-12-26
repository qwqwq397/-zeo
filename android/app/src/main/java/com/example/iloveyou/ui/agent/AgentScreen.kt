package com.example.iloveyou.ui.agent

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.example.iloveyou.R
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.ui.components.*
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.viewmodel.SessionViewModel

@Composable
fun AgentScreen(model: SessionViewModel) {
    val items = model.chatHistory
    val state = rememberLazyListState()
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { model.chat() }
    val viewportHeight by remember { derivedStateOf { state.layoutInfo.viewportSize.height } }
    LaunchedEffect(items, model.sending, viewportHeight) {
        if (items.isNotEmpty() || model.sending) state.scrollToItem(items.size + if (model.sending) 1 else 0)
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(17.dp)) {
            item {
                Box(Modifier.fillMaxWidth().height(156.dp).clip(RoundedCornerShape(26.dp))) {
                    Image(painterResource(R.drawable.valley), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                        listOf(Paper.copy(.79f), Paper.copy(.45f), Color.Transparent))))
                    PlumBuddy(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(107.dp))
                    Column(Modifier.align(Alignment.CenterStart).padding(start = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("见字如晤", fontFamily = BrushFont, fontSize = 32.sp, color = Ink)
                        Text("想说的话，在这里慢慢说。", fontSize = 14.sp, color = Ink)
                        Text(when (model.provider) {
                            "DeepSeek" -> "DeepSeek · 在线对话"
                            "本机 Qwen" -> "Qwen 3 · 本机对话"
                            else -> if (BuildConfig.BUILD_TYPE == "beta") "预设回应 · 需联网" else "本地陪伴 · 离线回应"
                        }, color = Pine,
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            items(items) { row ->
                val mine = row.optString("role") == "user"
                Bubble(row.optString("text"), mine, if (mine) "" else row.optString("source"), bird = true)
            }
            if (model.sending) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlumBuddy(Modifier.size(44.dp))
                    Text("  正在整理…", color = Quiet)
                }
            }
            if (items.isEmpty() && !model.sending) item {
                Text("从一句话开始", color = Quiet, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                listOf("一等不到回复，我就开始胡思乱想", "今天有件开心的事想分享", "我想好好表达自己的需要").forEach {
                    Surface(onClick = { model.chatDraft = it }, modifier = Modifier.padding(vertical = 5.dp),
                        color = Milk, border = BorderStroke(1.dp, Rule), shape = RoundedCornerShape(17.dp)) {
                        Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(it, Modifier.weight(1f), fontSize = 14.sp)
                            Icon(Icons.Outlined.NorthWest, "填入", tint = Rose, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        if (model.chatStatus.isNotEmpty()) {
            TextButton({ model.chat() }) { Text(model.chatStatus + " · 刷新") }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(when {
                model.provider == "DeepSeek" -> "发送内容和最近对话将交给 DeepSeek"
                BuildConfig.BUILD_TYPE == "beta" -> "对话保存在服务器上，只有你能在这里查看和清空。"
                else -> "切换对象后也可以继续这段对话"
            },
                Modifier.weight(1f), fontSize = 12.sp, color = Quiet)
            if (items.isNotEmpty()) IconButton({ confirm = true }, enabled = !model.sending) {
                Icon(Icons.Outlined.DeleteOutline, "清空对话", tint = Quiet, modifier = Modifier.size(21.dp))
            }
        }
        SendBar(model.chatDraft, { model.chatDraft = it }, "告诉梅团…", !model.sending) { model.chat("send") }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("清空和梅团的对话？") }, text = { Text("这个账号和梅团的所有对话都会删除，清空后无法恢复。") },
        dismissButton = { TextButton({ confirm = false }) { Text("取消") } },
        confirmButton = { Button({ model.chat("clear"); confirm = false }) { Text("清空") } })
}

@Composable
internal fun Bubble(text: String, mine: Boolean, footer: String = "", bird: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        if (bird && !mine) PlumBuddy(Modifier.padding(end = 6.dp).size(38.dp))
        Column(Modifier.fillMaxWidth(if (mine) .80f else .90f),
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            Surface(shape = RoundedCornerShape(if (mine) 21.dp else 5.dp, if (mine) 5.dp else 21.dp, 21.dp, 21.dp),
                color = if (mine) Rose else Milk, border = if (mine) null else BorderStroke(.8.dp, Rule)) {
                SelectionContainer {
                    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        color = if (mine) Color.White else Ink, fontSize = 16.sp, lineHeight = 25.sp)
                }
            }
            if (footer.isNotBlank()) Text(footer, Modifier.padding(start = 6.dp, top = 4.dp), color = Quiet, fontSize = 11.sp)
        }
    }
}

@Composable
internal fun SendBar(value: String, change: (String) -> Unit, placeholder: String, enabled: Boolean, send: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(value, { if (it.length <= 3000) change(it) }, Modifier.weight(1f),
            maxLines = 4, enabled = enabled, shape = RoundedCornerShape(25.dp), placeholder = { Text(placeholder) },
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Rule, unfocusedContainerColor = Milk))
        FilledIconButton(send, Modifier.size(48.dp), enabled = enabled && value.isNotBlank()) {
            Icon(Icons.AutoMirrored.Filled.Send, "发送")
        }
    }
}
