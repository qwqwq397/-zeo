package com.example.iloveyou.ui.agent

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.iloveyou.R
import com.example.iloveyou.data.repository.*
import com.example.iloveyou.ui.components.SheetInput
import com.example.iloveyou.ui.theme.*
import java.io.IOException
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun LinkWindow(api: GardenApi, person: Relationship, close: () -> Unit) {
    val path = "link/${person.id}"
    var state by remember { mutableStateOf<JSONObject?>(null) }
    var invite by rememberSaveable(path) { mutableStateOf("") }
    var code by rememberSaveable(path) { mutableStateOf("") }
    var text by rememberSaveable(path) { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    val pair = state?.optLong("pair_id") ?: 0
    val partner = state?.optString("partner").orEmpty()
    val posts = state?.rows().orEmpty()
    var lastPair by rememberSaveable(path) { mutableLongStateOf(0) }
    var version by remember { mutableIntStateOf(0) }
    var disconnected by remember { mutableStateOf(false) }
    suspend fun poll() {
        val start = version
        val result = api.get(path)
        if (start != version) return
        val next = result.getLong("pair_id")
        if (lastPair != next) {
            lastPair = next
            text = ""
            code = ""
            invite = ""
            confirm = false
        }
        state = result
        disconnected = false
    }
    LaunchedEffect(path) {
        while (isActive) {
            if (!busy) try { poll() } catch (_: IOException) { disconnected = true }
            delay(4000)
        }
    }
    LaunchedEffect(posts.size, pair) {
        if (posts.isNotEmpty()) scroll.scrollToItem(posts.lastIndex)
    }
    fun run(action: String) {
        if (busy) return
        busy = true
        version++
        error = ""
        scope.launch {
            try {
                val payload = when (action) {
                    "leave" -> JSONObject().put("pair_id", pair)
                    "join" -> JSONObject().put("code", code)
                    "message" -> JSONObject().put("text", text.trim()).put("pair_id", pair)
                    else -> JSONObject()
                }
                val response = api.post("$path/$action", payload)
                if (action == "message") text = ""
                if (action == "leave") {
                    invite = ""
                    state = null
                    text = ""
                }
                if (action == "invite") invite = response.getString("code")
                poll()
            } catch (e: IOException) {
                error = e.message.orEmpty()
            } finally { busy = false }
        }
    }
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        com.example.iloveyou.ui.components.PaperBars()
        Surface(Modifier.fillMaxSize(), color = Paper) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(close) { Icon(Icons.Outlined.Close, "关闭") }
                    Text(if (pair > 0) "与 $partner 共养" else "两人共养", Modifier.weight(1f),
                        maxLines = 1, fontFamily = BrushFont, fontSize = 26.sp)
                    if (pair > 0) TextButton({ confirm = true }, enabled = !busy) { Text("解除共养") }
                }
                if (error.isNotEmpty() || disconnected) Text(if (disconnected) "连接中断，正在重连…" else error,
                    Modifier.padding(horizontal = 18.dp), color = Rose)
                if (state == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if (pair > 0) {
                    Text("给「${person.name}」浇水时，两棵树都会收到。", Modifier.padding(horizontal = 20.dp),
                        fontSize = 14.sp, color = Pine)
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(13.dp)) {
                        if (posts.isEmpty()) item { Text("写一封短信给对方吧。", color = Quiet) }
                        items(posts) { Bubble(it.optString("text"), it.optBoolean("mine")) }
                    }
                    SendBar(text, { text = it }, "给对方留言…", !busy && !disconnected) { run("message") }
                } else Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Image(painterResource(R.drawable.valley), null,
                        Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(25.dp)),
                        contentScale = ContentScale.Crop)
                    Text("邀请一个人，和你一起养梅", fontFamily = BrushFont, fontSize = 26.sp)
                    Text("为「${person.name}」生成邀请码，交给同一服务里的另一位用户。双方能互相留言、一起浇水。画像、私人点滴和梅团对话只对自己可见。",
                        lineHeight = 24.sp, color = Quiet)
                    if (invite.isBlank()) Button({ run("invite") }, Modifier.fillMaxWidth().height(50.dp), enabled = !busy) {
                        Text("生成邀请码")
                    } else Surface(color = Mint, shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            SelectionContainer { Text(invite, fontSize = 32.sp, fontWeight = FontWeight.Bold,
                                letterSpacing = 5.sp, color = Pine) }
                            Text("15 分钟内有效 · 仅限一次", fontSize = 13.sp)
                            TextButton({ run("leave") }, enabled = !busy) { Text("撤回邀请") }
                        }
                    }
                    HorizontalDivider(color = Rule)
                    SheetInput(code, "对方的 8 位邀请码", 8) { code = it.filter(Char::isDigit) }
                    OutlinedButton({ run("join") }, Modifier.fillMaxWidth().height(50.dp), enabled = !busy && code.length == 8) {
                        Text("加入共养")
                    }
                }
            }
        }
        if (confirm) AlertDialog(onDismissRequest = { confirm = false },
            title = { Text("解除与 $partner 的共养？") },
            text = { Text("双方的共养留言会一并删除。私人日常和梅树会继续保留。") },
            confirmButton = { Button({ confirm = false; run("leave") }) { Text("解除并删除留言") } },
            dismissButton = { TextButton({ confirm = false }) { Text("取消") } })
    }
}
