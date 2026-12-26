package com.example.iloveyou.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.example.iloveyou.R
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.viewmodel.SessionViewModel
import kotlinx.coroutines.launch
import java.io.IOException

@Composable
fun AccountDrawer(model: SessionViewModel, close: () -> Unit, onInfo: (Int) -> Unit, link: () -> Unit) {
    val account = model.account ?: return
    var expanded by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    ModalDrawerSheet(Modifier.widthIn(max = 325.dp), drawerContainerColor = Paper) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(157.dp)) {
                Image(painterResource(R.drawable.plum_cover), null, Modifier.matchParentSize(),
                    alignment = Alignment.BottomCenter, contentScale = ContentScale.Crop)
                Text("梅间", Modifier.padding(20.dp), color = Ink, fontSize = 38.sp, fontFamily = BrushFont)
            }
            Column(Modifier.padding(14.dp)) {
                Text(if (model.isDemo) "示例花园 · 阿梨" else stringResource(R.string.signed_in, account.username),
                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyMedium, color = Quiet)
                Surface(color = Blush, shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.FavoriteBorder, null, tint = Rose)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("切换「你」", color = Rose, fontWeight = FontWeight.Bold)
                                if (!expanded) Text(model.selected?.name ?: "添加对象", color = Ink,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = Rose)
                        }
                        if (expanded) {
                            RelationshipOptions(model, select = {
                                expanded = false
                                close()
                            }, add = { adding = true })
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                NavigationDrawerItem(label = { Text("两人共养") }, selected = false, onClick = link,
                    icon = { Icon(Icons.Outlined.PeopleAlt, null, tint = Pine) })
                HorizontalDivider(color = Rule, modifier = Modifier.padding(vertical = 12.dp))
                listOf(R.string.settings to Icons.Outlined.Settings, R.string.help to Icons.AutoMirrored.Outlined.HelpOutline,
                    R.string.tutorial to Icons.AutoMirrored.Outlined.MenuBook).forEach { (label, icon) ->
                    NavigationDrawerItem(label = { Text(stringResource(label)) }, selected = false,
                        icon = { Icon(icon, null, tint = Quiet) }, onClick = { onInfo(label) })
                }
            }
        }
        TextButton(onClick = model::logout, modifier = Modifier.padding(16.dp)) {
            Icon(Icons.AutoMirrored.Outlined.Logout, null)
            Spacer(Modifier.width(10.dp))
            Text("退出登录")
        }
    }
    if (adding) AddPerson(model, { adding = false }, close)
}

@Composable
fun RelationshipOptions(model: SessionViewModel, select: () -> Unit, add: () -> Unit) {
    if (model.items.isEmpty()) Text("暂无关系对象", Modifier.padding(16.dp))
    model.items.forEach { item ->
        val chosen = model.selectedId == item.id
        NavigationDrawerItem(label = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            icon = { Icon(if (item.kind == "ideal_self") Icons.Outlined.AutoAwesome else Icons.Outlined.PersonOutline, null) },
            badge = { if (chosen) Icon(Icons.Outlined.Check, null) },
            selected = chosen, onClick = { model.select(item.id); select() })
    }
    TextButton(add, Modifier.padding(horizontal = 10.dp)) {
        Icon(Icons.Outlined.Add, null)
        Text("添加一个你")
    }
}

@Composable
fun AddPerson(model: SessionViewModel, close: () -> Unit, done: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var ideal by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    GardenSheet("添加一个你", close) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(!ideal, { ideal = false }, { Text("在意的人") })
            FilterChip(ideal, { ideal = true }, { Text("理想中的自己") })
        }
        SheetInput(name, if (ideal) "想成为的样子" else "怎么称呼对方？", 64) { name = it }
        if (error.isNotEmpty()) Text(error, color = Rose)
        Button(onClick = {
            busy = true
            scope.launch {
                try {
                    model.addPerson(name, if (ideal) "ideal_self" else "other")
                    close()
                    done()
                } catch (e: IOException) {
                    error = e.message.orEmpty()
                } finally { busy = false }
            }
        }, enabled = !busy && name.isNotBlank(), modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Text("种下梅树")
        }
    }
}

@Composable
fun InfoDialog(label: Int, model: SessionViewModel, onClose: () -> Unit) {
    val body = when (label) {
        R.string.settings -> stringResource(R.string.settings_body,
            model.displayName, model.selected?.name ?: "暂无")
        R.string.help -> stringResource(R.string.help_body)
        else -> "在左上角切换或添加一个你。\n\n写下日常，留下照片或短片。对一场矛盾有了新的理解，可以在原记录下写下后续。\n\n打开植物页，碰碰梅枝和花，看看哪些记录让它长大。点梅团可以和它聊聊。"
    }
    AlertDialog(onDismissRequest = onClose, title = { Text(stringResource(label)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(body)
                if (label == R.string.settings) {
                    if (model.isDemo) Text("这是独立示例。退出后无法再次登录这个花园。", color = Rose)
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("月下赏梅", Modifier.weight(1f))
                        Switch(model.night, { model.night = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("梅园微风与落花", Modifier.weight(1f))
                        Switch(model.breeze, { model.breeze = it })
                    }
                    Text("本次登录期间生效。关闭微风后仍可触碰树枝。", color = Quiet, fontSize = 12.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("关闭") } })
}
