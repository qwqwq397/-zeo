package com.example.iloveyou.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.example.iloveyou.R
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.viewmodel.SessionViewModel
import kotlinx.coroutines.launch
import java.io.IOException

@Composable
internal fun GardenMark(icon: ImageVector, accent: Boolean = false) {
    Box(Modifier.size(36.dp).background(if (accent) Blush else Mint, CircleShape),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(21.dp), tint = if (accent) Rose else Pine)
    }
}

@Composable
fun AccountDrawer(model: SessionViewModel, close: () -> Unit, onInfo: (Int) -> Unit, link: () -> Unit) {
    val account = model.account ?: return
    var expanded by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    ModalDrawerSheet(Modifier.widthIn(max = 334.dp), drawerContainerColor = Paper) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth()) {
                Image(painterResource(R.drawable.plum_cover), null, Modifier.matchParentSize(),
                    alignment = Alignment.BottomCenter, contentScale = ContentScale.Crop)
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                    listOf(Paper, Paper.copy(.90f), Paper.copy(.2f)))))
                Column(Modifier.padding(start = 24.dp, top = 18.dp, end = 64.dp, bottom = 18.dp)) {
                    Text("梅间", fontSize = 36.sp, lineHeight = 44.sp, color = Ink, fontFamily = BrushFont)
                    Text(if (model.isDemo) "示例花园 · 阿梨" else stringResource(R.string.signed_in, account.username),
                        maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 21.sp, fontSize = 14.sp, color = Ink)
                }
                IconButton(close, Modifier.align(Alignment.TopEnd).padding(8.dp).background(Paper.copy(.92f), CircleShape)) {
                    Icon(Icons.Outlined.Close, "关闭菜单", tint = Ink)
                }
            }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Surface(color = Milk, border = BorderStroke(1.dp, Rule), shape = RoundedCornerShape(21.dp)) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().semantics {
                            stateDescription = if (expanded) "已展开" else "已收起"
                        }.clickable(role = Role.Button) { expanded = !expanded }.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            GardenMark(Icons.Outlined.FavoriteBorder, accent = true)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text("切换对象", color = Rose, fontSize = 14.sp, lineHeight = 21.sp)
                                if (!expanded) Text(model.selected?.name ?: "种下第一株梅",
                                    color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    fontWeight = FontWeight.SemiBold)
                            }
                            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = Rose)
                        }
                        if (expanded) {
                            HorizontalDivider(color = Rule)
                            RelationshipOptions(model, select = { expanded = false; close() }, add = { adding = true })
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                MenuEntry("两人共养", Icons.Outlined.PeopleAlt, link,
                    if (model.selected == null) "先添加对象，再邀请对方" else "邀请、留言和一起浇水")
                HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 10.dp), color = Rule)
                MenuEntry(stringResource(R.string.settings), Icons.Outlined.Settings, { onInfo(R.string.settings) })
                MenuEntry(stringResource(R.string.help), Icons.AutoMirrored.Outlined.HelpOutline, { onInfo(R.string.help) })
                MenuEntry(stringResource(R.string.tutorial), Icons.AutoMirrored.Outlined.MenuBook, { onInfo(R.string.tutorial) })
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 24.dp), color = Rule)
        TextButton(onClick = { leaving = true }, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            .fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.Logout, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.logout), fontSize = 15.sp)
        }
    }
    if (adding) AddPerson(model, { adding = false }, { expanded = false; close() })
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text(if (model.isDemo) "离开示例花园？" else "退出当前账号？") },
        text = {
            Text(when {
                model.isDemo -> "每次参观都会打开新的花园。退出后，这里的记录就找不回来了。"
                model.chatDraft.isNotBlank() -> "还有一条没发给梅团的草稿。退出后草稿会丢失，已保存的记录仍在账号里。"
                else -> "下次用同一个用户名和密码登录，就能继续照料你的梅树。"
            }, Modifier.verticalScroll(rememberScrollState()))
        },
        dismissButton = { TextButton({ leaving = false }) { Text("取消") } },
        confirmButton = { Button({ leaving = false; model.logout() }) { Text("确认退出") } }
    )
}

@Composable
private fun MenuEntry(title: String, icon: ImageVector, action: () -> Unit, caption: String? = null) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = action)
        .heightIn(min = 58.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        GardenMark(icon, accent = caption != null)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, color = Ink, fontWeight = FontWeight.Medium)
            if (caption != null) Text(caption, color = Quiet, fontSize = 13.sp, lineHeight = 20.sp)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = Quiet)
    }
}

@Composable
fun RelationshipOptions(model: SessionViewModel, select: () -> Unit, add: () -> Unit) {
    if (model.items.isEmpty()) Text("给在意的人或理想中的自己种一株梅。", Modifier.padding(16.dp), color = Quiet)
    Column(Modifier.selectableGroup()) {
        model.items.forEach { item ->
            val chosen = model.selectedId == item.id
            NavigationDrawerItem(label = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(if (item.kind == "ideal_self") Icons.Outlined.AutoAwesome else Icons.Outlined.PersonOutline, null) },
                badge = { if (chosen) Icon(Icons.Outlined.Check, null) },
                selected = chosen, onClick = { model.select(item.id); select() })
        }
    }
    TextButton(add, Modifier.padding(horizontal = 10.dp).fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(Icons.Outlined.Add, null)
        Text("添加对象")
    }
}

@Composable
fun AddPerson(model: SessionViewModel, close: () -> Unit, done: () -> Unit, forPair: Boolean = false) {
    var name by rememberSaveable { mutableStateOf("") }
    var ideal by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    GardenSheet("添加对象", close, canDismiss = { !busy }) {
        val focus = LocalFocusManager.current
        Text(if (forPair) "先给对方取个昵称。种好梅树后，就能发出邀请或输入邀请码。"
            else "每个对象都有独立的点滴和梅树。取个名字就好，对方不会收到通知。",
            color = Quiet, fontSize = 14.sp, lineHeight = 22.sp)
        if (!forPair) Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("在意的人", "理想中的自己").forEachIndexed { index, label ->
                val active = ideal == (index == 1)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (active) Blush else Milk)
                    .selectable(active, enabled = !busy, role = Role.RadioButton) { ideal = index == 1; error = "" }
                    .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (index == 0) Icons.Outlined.FavoriteBorder else Icons.Outlined.AutoAwesome, null,
                        tint = if (active) Rose else Quiet)
                    Text(label, Modifier.weight(1f).padding(horizontal = 12.dp))
                    RadioButton(active, onClick = null, enabled = !busy)
                }
            }
        }
        OutlinedTextField(name, { if (it.length <= 64) { name = it; error = "" } },
            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
            label = { Text(if (ideal) "想成为的样子" else "怎么称呼对方？") },
            placeholder = { Text(if (ideal) "例如，更坦率的我" else "例如，小林") },
            shape = RoundedCornerShape(17.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
        if (error.isNotBlank()) Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Rose)
        Button(onClick = {
            focus.clearFocus()
            busy = true
            scope.launch {
                try {
                    model.addPerson(name, if (ideal) "ideal_self" else "other")
                    close()
                    done()
                } catch (e: IOException) {
                    error = e.message?.takeIf { it.isNotBlank() } ?: "暂时没能种下梅树，请检查网络后重试。"
                } finally { busy = false }
            }
        }, enabled = !busy && name.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
            Text(if (busy) "正在种树…" else "种下梅树")
        }
    }
}
