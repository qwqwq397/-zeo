package com.example.iloveyou.ui.agent

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.iloveyou.data.repository.*
import com.example.iloveyou.ui.components.PaperBars
import com.example.iloveyou.ui.moments.momentTime
import com.example.iloveyou.ui.theme.*
import java.io.IOException
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun LinkWindow(api: GardenApi, person: Relationship, close: () -> Unit) {
    key(api.userId, person.id) {
        Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            PaperBars()
            LinkContent(api, person, close)
        }
    }
}

@Composable
private fun LinkContent(api: GardenApi, person: Relationship, close: () -> Unit) {
    val path = "link/${person.id}"
    var state by remember { mutableStateOf<JSONObject?>(null) }
    var invite by rememberSaveable { mutableStateOf("") }
    var until by rememberSaveable { mutableLongStateOf(0) }
    var entering by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val pair = state?.optLong("pair_id") ?: 0L
    val partner = state?.optString("partner").orEmpty()
    val posts = state?.rows().orEmpty()
    var lastPair by rememberSaveable { mutableLongStateOf(0L) }
    var version by remember { mutableIntStateOf(0) }
    var disconnected by remember { mutableStateOf(false) }

    // A response from an older poll must never overwrite a join, revoke or partner change.
    LaunchedEffect(version) {
        val start = version
        while (isActive && start == version) {
            if (!busy) try {
                val result = api.get(path)
                if (start != version) return@LaunchedEffect
                val next = result.optLong("pair_id")
                if (lastPair != next) {
                    lastPair = next
                    text = ""
                    code = ""
                    invite = ""
                    confirm = ""
                    entering = false
                    error = ""
                }
                state = result
                disconnected = false
            } catch (_: IOException) {
                if (start == version) disconnected = true
            }
            // Network cadence is wall time, independent of the UI animation clock.
            withContext(Dispatchers.Default) { delay(if (lastPair == 0L) 4000L else 3000L) }
        }
    }

    fun run(action: String) {
        if (busy || disconnected) return
        focus.clearFocus()
        busy = true
        version++
        error = ""
        val payload = when (action) {
            "leave" -> JSONObject().put("pair_id", pair)
            "join" -> JSONObject().put("code", code)
            "message" -> JSONObject().put("text", text.trim()).put("pair_id", pair)
            else -> JSONObject()
        }
        scope.launch {
            try {
                val response = api.post("$path/$action", payload)
                when (action) {
                    "message" -> text = ""
                    "invite" -> {
                        val remaining = inviteSeconds(response.optString("expires_at"), System.currentTimeMillis())
                        until = android.os.SystemClock.elapsedRealtime() + remaining * 1000L
                        invite = response.optString("code")
                    }
                    "join", "leave" -> {
                        invite = ""
                        text = ""
                        code = ""
                        entering = false
                        state = null
                    }
                }
            } catch (e: IOException) {
                if (e is GardenHttpError) {
                    error = if (e.status == 429) "操作太频繁，请稍后再试" else e.message.orEmpty()
                    if (e.status == 404 && action == "join") {
                        error = "邀请码无效或已过期，请让对方重新生成。"
                    }
                } else {
                    disconnected = true
                    if (action == "invite" || action == "leave") invite = ""
                    error = when (action) {
                        "message" -> "还未确认发送结果，请先核对留言再重试。"
                        "invite" -> "未收到新码，请重新生成。上一次的码可能已失效。"
                        else -> "上次操作未收到回执，请核对当前状态后再试。"
                    }
                }
            } finally {
                busy = false
                version++
            }
        }
    }

    val enabled = !busy && !disconnected
    Box(Modifier.fillMaxSize().background(Paper).safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(Icons.Outlined.Close, "关闭") }
                Text(if (pair > 0) "与 $partner 共养" else "两人共养", Modifier.weight(1f).semantics { heading() },
                    maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = BrushFont, fontSize = 26.sp)
                if (pair > 0) TextButton({ confirm = "leave" }, enabled = enabled) { Text("解除共养") }
            }
            if (busy || (state == null && !disconnected)) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error.isNotEmpty() || disconnected) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (disconnected) "连接中断，正在重连…" else error,
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = Rose, fontSize = 14.sp)
                    TextButton({ if (disconnected) version++ else error = "" }) {
                        Text(if (disconnected) "重试" else "知道了")
                    }
                }
            }
            if (state == null) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    PairHeadline(person.name)
                    Text(if (disconnected) "请检查网络。重新连上后，这里会显示最新的共养状态。"
                        else "正在查看这株梅的共养状态…", color = Quiet, fontSize = 14.sp)
                }
            } else if (pair > 0) {
                Letters(person.name, partner, posts, text, enabled, { text = it; error = "" }) { run("message") }
            } else {
                InvitePage(person.name, entering, invite, until, code, enabled,
                    switch = { focus.clearFocus(); entering = it; error = "" },
                    update = { code = it; error = "" },
                    generate = { run("invite") },
                    revoke = { confirm = "revoke" },
                    join = { focus.clearFocus(); confirm = "join" })
            }
        }
    }
    if (confirm.isNotEmpty() && state != null) {
        val joining = confirm == "join"
        val leaving = confirm == "leave"
        AlertDialog(onDismissRequest = { confirm = "" },
            title = { Text(when {
                joining -> "和发码人一起养梅？"
                leaving -> "解除与 $partner 的共养？"
                else -> "撤回邀请？"
            }) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("我的选择 · ${person.name}", color = Pine)
                    if (joining) {
                        Text("邀请码  ${code.take(4)}  ${code.takeLast(4)}", color = Rose)
                        Text("加入后才能看到对方的账号。请先向本人核实这组码，确认后双方将互见用户名和共养留言，也能一起浇水。")
                        if (invite.isNotEmpty()) Text("你为这株梅发出的邀请也会失效。")
                    } else Text(if (leaving) "双方的共养留言都会被删除，无法恢复。各自的点滴、画像和梅树会保留。"
                        else "对方将无法再用这组码加入。你随时可以重新邀请。")
                }
            },
            confirmButton = { Button({
                confirm = ""
                run(if (joining) "join" else "leave")
            }, enabled = enabled) {
                Text(when { joining -> "确认加入"; leaving -> "解除并删除留言"; else -> "确认撤回" })
            } },
            dismissButton = { TextButton({ confirm = "" }) { Text("取消") } })
    }
}

@Composable
private fun ColumnScope.Letters(
    name: String, partner: String, posts: List<JSONObject>, text: String, enabled: Boolean,
    update: (String) -> Unit, send: () -> Unit
) {
    val scroll = rememberLazyListState()
    // Newest first in the layout keeps incoming messages visible above the keyboard.
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, reverseLayout = true,
        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Top)) {
        items(posts.asReversed()) { entry ->
            val mine = entry.optBoolean("mine")
            Bubble(entry.optString("text"), mine, momentTime(entry.optString("created_at")))
        }
        if (posts.isEmpty()) item {
            Text("给对方留一句话吧。", color = Quiet, modifier = Modifier.padding(vertical = 8.dp))
        }
        item {
            Surface(color = Mint, shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("和 $partner 一起照料「$name」", color = Pine)
                    Text("浇水时两棵树都会收到。只有这里的留言会送到对方手中。", color = Ink, fontSize = 14.sp)
                }
            }
        }
    }
    SendBar(text, update, "给对方留言…", enabled, send = send)
}
