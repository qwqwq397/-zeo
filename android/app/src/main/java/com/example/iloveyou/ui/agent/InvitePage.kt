package com.example.iloveyou.ui.agent

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import com.example.iloveyou.R
import com.example.iloveyou.ui.theme.*
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
internal fun PairHeadline(name: String, keyboard: Boolean = false) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Mint)) {
        Image(painterResource(R.drawable.valley), null, Modifier.matchParentSize(),
            contentScale = ContentScale.Crop, alignment = Alignment.CenterEnd)
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            listOf(Paper, Paper.copy(.86f), Color.Transparent))))
        Column(Modifier.padding(18.dp).fillMaxWidth(.78f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!keyboard) Text("一起养梅", fontFamily = BrushFont, fontSize = 26.sp,
                lineHeight = 32.sp, color = Ink)
            Text("我的选择 · $name", color = Pine, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun InvitePage(
    name: String, entering: Boolean, invite: String, until: Long, code: String, enabled: Boolean,
    switch: (Boolean) -> Unit, update: (String) -> Unit, generate: () -> Unit,
    revoke: () -> Unit, join: () -> Unit
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var hint by remember(entering, invite) { mutableStateOf("") }
    // A rejected paste must not leave the previous code ready to submit.
    var rejected by rememberSaveable { mutableStateOf(false) }
    val invalid = rejected || code.length > 8
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val scroll = rememberScrollState()
    LaunchedEffect(entering) { scroll.scrollTo(0) }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PairHeadline(name, keyboard)
        Row(Modifier.fillMaxWidth().selectableGroup().clip(RoundedCornerShape(18.dp))
            .background(Blush).padding(4.dp)) {
            listOf("发出邀请", "输入邀请码").forEachIndexed { i, title ->
                val selected = (i == 1) == entering
                Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(15.dp))
                    .background(if (selected) Milk else Color.Transparent)
                    .selectable(selected, role = Role.Tab, onClick = { switch(i == 1) })
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(if (i == 0) Icons.Outlined.PersonAdd else Icons.Outlined.Dialpad, null,
                        Modifier.size(18.dp), tint = if (selected) Rose else Quiet)
                    Spacer(Modifier.width(5.dp))
                    Text(title, fontSize = 15.sp, color = if (selected) Rose else Ink,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }

        if (entering) {
            if (!keyboard) Text("确认你选的是发来邀请的人，再输入对方的 8 位邀请码。", color = Ink)
            OutlinedTextField(
                code, { raw ->
                    val next = invitationDigits(raw, partial = true)
                    rejected = next == null
                    if (next != null) update(next)
                    hint = ""
                },
                Modifier.fillMaxWidth(), label = { Text("对方的 8 位邀请码") },
                singleLine = true, isError = invalid, shape = RoundedCornerShape(18.dp),
                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace,
                    fontSize = 21.sp, letterSpacing = 1.sp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                trailingIcon = {
                    if (code.isNotEmpty()) IconButton({ update(""); rejected = false; hint = "" }) {
                        Icon(Icons.Outlined.Clear, "清空邀请码")
                    } else TextButton({
                        val next = runCatching {
                            clipboard?.primaryClip?.getItemAt(0)?.text?.toString()?.let { invitationDigits(it) }
                        }.getOrNull()
                        if (next == null) hint = "未找到完整的 8 位邀请码，请手动输入"
                        else {
                            rejected = false
                            update(next)
                            hint = "已粘贴，请核对邀请码"
                            focus.clearFocus()
                        }
                    }) {
                        Icon(Icons.Outlined.ContentPaste, null, Modifier.size(17.dp), tint = Pine)
                        Spacer(Modifier.width(4.dp))
                        Text("粘贴", color = Pine)
                    }
                }
            )
            if (invalid) Text("请核对并输入 8 位数字", color = Rose, fontSize = 14.sp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Button(join, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                enabled = enabled && !invalid && code.length == 8) { Text("加入共养") }
        } else if (invite.isEmpty()) {
            Text("把邀请码发给对方。请对方登录自己的账号，选中你的名字，在「两人共养」里点「输入邀请码」。", color = Ink)
            Button(generate, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled) {
                Icon(Icons.Outlined.LocalFlorist, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("生成邀请码")
            }
            Text("15 分钟内有效，仅能使用一次。请私下发给本人。", color = Quiet, fontSize = 14.sp)
        } else {
            Ticket(invite, until, enabled, generate, revoke, copy = {
                hint = runCatching {
                    val clip = ClipData.newPlainText("梅间共养邀请码", invite)
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                    }
                    requireNotNull(clipboard).setPrimaryClip(clip)
                    "已复制，请私下发给本人"
                }.getOrDefault("复制失败，请手动输入")
            }, share = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, shareInvitation(invite))
                }
                hint = runCatching {
                    context.startActivity(Intent.createChooser(send, "把邀请码发给对方"))
                    ""
                }.getOrDefault("无法打开分享，请复制邀请码")
            })
        }
        if (hint.isNotBlank()) Text(hint, color = Pine, fontSize = 14.sp,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (!keyboard) {
            Surface(color = Milk, shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, Rule)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Lock, null, Modifier.size(18.dp), tint = Pine)
                        Spacer(Modifier.width(7.dp))
                        Text("哪些内容会共享？", color = Pine, fontWeight = FontWeight.SemiBold)
                    }
                    Text("你们会看到彼此的用户名，可以互相留言。给其中一棵树浇水，两棵树都会收到。",
                        fontSize = 14.sp, lineHeight = 21.sp)
                    Text("各自的画像、点滴、影像和梅团对话仍然私密。想换一个人，请先关闭此页，再从右上角切换。",
                        fontSize = 14.sp, lineHeight = 21.sp, color = Quiet)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun Ticket(code: String, until: Long, enabled: Boolean, renew: () -> Unit,
                   revoke: () -> Unit, copy: () -> Unit, share: () -> Unit) {
    fun left() = ((until - SystemClock.elapsedRealtime() + 999L) / 1000L).coerceIn(0, 900).toInt()
    var seconds by remember(until) { mutableIntStateOf(left()) }
    LaunchedEffect(until) {
        while (seconds > 0) {
            delay(500)
            seconds = left()
        }
    }
    Surface(color = Mint, shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (seconds > 0) {
                Text("等待对方加入  ·  仅限一次", color = Pine, fontSize = 14.sp)
                BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val size = with(LocalDensity.current) { (maxWidth / 6.5f).toSp().value.coerceAtMost(42f).sp }
                    Text(code.take(4) + " " + code.takeLast(4), fontSize = size,
                        lineHeight = size * 1.2f, letterSpacing = 0.sp, fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace, color = Pine,
                        modifier = Modifier.clearAndSetSemantics {
                            contentDescription = "邀请码 " + code.toList().joinToString(" ")
                        })
                }
                Text(String.format(Locale.ROOT, "剩余 %02d:%02d", seconds / 60, seconds % 60), color = Pine)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ if (left() > 0) copy() }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = enabled,
                        colors = ButtonDefaults.buttonColors(containerColor = Pine)) {
                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("复制")
                    }
                    OutlinedButton({ if (left() > 0) share() }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = enabled) {
                        Icon(Icons.Outlined.Share, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("分享")
                    }
                }
                TextButton(revoke, enabled = enabled) { Text("撤回邀请") }
            } else {
                Text("邀请码已过期", color = Ink, fontSize = 20.sp)
                Button(renew, enabled = enabled) { Text("重新生成邀请码") }
            }
        }
    }
    if (seconds > 0) Text("请先复制或分享。关闭后无法再查看这组码，重新生成会让旧码失效。",
        color = Quiet, fontSize = 14.sp)
}
