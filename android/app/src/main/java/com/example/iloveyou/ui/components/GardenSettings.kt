package com.example.iloveyou.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.R
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.viewmodel.SessionViewModel

@Composable
fun InfoDialog(label: Int, model: SessionViewModel, showGuide: () -> Unit, onClose: () -> Unit) {
    val secure = if (model.protectScreen) SecureFlagPolicy.SecureOn else SecureFlagPolicy.SecureOff
    var nestedHelp by rememberSaveable(label) { mutableStateOf(false) }
    val title = stringResource(if (nestedHelp) R.string.help else label)
    val settingsScroll = rememberScrollState()
    Dialog(onDismissRequest = { if (nestedHelp) nestedHelp = false else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = secure)
    ) {
        PaperBars()
        BackHandler(enabled = nestedHelp) { nestedHelp = false }
        Surface(Modifier.fillMaxSize(), color = Paper) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 600.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (nestedHelp) IconButton({ nestedHelp = false }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回设置", tint = Ink)
                        }
                        Text(title, Modifier.weight(1f).semantics { heading(); paneTitle = title },
                            fontFamily = BrushFont, fontSize = 29.sp, lineHeight = 36.sp)
                        TextButton(onClose) { Text("关闭", fontSize = 15.sp) }
                    }
                    if (label == R.string.settings && !nestedHelp) {
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(settingsScroll).padding(bottom = 26.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Preferences(model) { nestedHelp = true }
                        }
                    } else GardenHelp(showGuide)
                }
            }
        }
    }
}

@Composable
private fun Preferences(model: SessionViewModel, help: () -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    val demo = model.isDemo
    Surface(Modifier.fillMaxWidth(), color = Mint, shape = RoundedCornerShape(22.dp)) {
        Box {
            Image(painterResource(R.drawable.valley), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                listOf(Milk, Milk.copy(.95f), Milk.copy(.51f)))))
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (demo) Icons.Outlined.LocalFlorist else Icons.Outlined.PersonOutline, null,
                        tint = Pine, modifier = Modifier.size(18.dp))
                    Text(if (demo) "示例花园" else "我的账号", Modifier.padding(start = 6.dp),
                        fontSize = 14.sp, lineHeight = 21.sp, color = Pine, fontWeight = FontWeight.SemiBold)
                }
                Text(model.displayName.ifBlank { "梅间" }, fontWeight = FontWeight.SemiBold,
                    color = Ink, fontSize = 21.sp, lineHeight = 28.sp)
                Text(model.selected?.let { "正在照料「${it.name}」的梅树" } ?: "还没有种下第一株梅",
                    color = Ink, fontSize = 14.sp, lineHeight = 22.sp)
                if (demo) Text("退出后找不回这里的记录。想长期保存，请注册自己的账号。", color = Rose,
                    fontSize = 14.sp, lineHeight = 21.sp)
            }
        }
    }
    SettingsPanel("打开梅间") {
        PreferenceRow(Icons.Outlined.Home, "登录后的首页",
            model.startTab?.let { "下次登录打开「${stringResource(it.label)}」" } ?: "自动 · 根据账号类型选择",
            Modifier.clickable(role = Role.Button) { choosing = true }) {
            Icon(Icons.Outlined.ChevronRight, null, tint = Quiet)
        }
        DividerLine()
        SwitchRow(Icons.Outlined.Animation, "减少启动动效", "简化开屏和新手指南的动画",
            model.reduceMotion) { model.reduceMotion = it }
    }
    SettingsPanel("梅园风景") {
        SwitchRow(Icons.Outlined.DarkMode, "月下赏梅", "让梅园和同框画面换上夜色",
            model.night) { model.night = it }
        DividerLine()
        SwitchRow(Icons.Outlined.Air, "梅园微风与落花", "关闭后仍能触碰梅枝",
            model.breeze) { model.breeze = it }
    }
    SettingsPanel("隐私与资料") {
        SwitchRow(Icons.Outlined.Lock, "屏幕保护", "请系统限制截屏和录屏。需要分享屏幕时，可暂时关闭。",
            model.protectScreen) { model.protectScreen = it }
        DividerLine()
        PreferenceRow(Icons.Outlined.Cloud, "资料保存在哪里？", "查看设备、账号和共养的区别",
            Modifier.semantics { stateDescription = if (details) "已展开" else "已收起" }
                .clickable(role = Role.Button) { details = !details }) {
            Icon(if (details) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = Pine)
        }
        if (details) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrivacyLine("这台手机", "这里的设置自动保存在本机，其他账号也会沿用。退出登录后仍然生效。")
            if (!demo) PrivacyLine("登录与草稿", if (model.canResume)
                "本机加密保存登录凭证和未发送的文字，不保存密码。退出账号会清除凭证和草稿。"
                else "本机暂时无法保存登录状态。请及时发布或另存草稿，关闭后可能需要重新登录。")
            PrivacyLine("梅间服务器", "账号、画像、点滴、附件和梅团对话会保存在服务器。退出不会删除记录。请勿上传私密资料。")
            PrivacyLine("共养伙伴", "对方能看到你的用户名、共养留言和浇水。个人画像、点滴和梅团对话不会共享。")
            PrivacyLine("立体形象", "同意生成后，框选的照片区域会发给腾讯云混元。请先征得照片中人物的同意。")
        }
    }
    Surface(onClick = help, modifier = Modifier.fillMaxWidth(), color = Mint, shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Outlined.HelpOutline, null, tint = Pine)
            Text(stringResource(R.string.help), Modifier.weight(1f).padding(horizontal = 12.dp), color = Pine)
            Icon(Icons.Outlined.ChevronRight, null, tint = Pine)
        }
    }
    Detail("这些设置自动保存在本机，所有账号共用。")
    Detail("我爱你 · 梅间　${BuildConfig.VERSION_NAME.substringBefore('-')}　(${BuildConfig.VERSION_CODE})")
    if (choosing) StartTabPicker(model.startTab, { model.chooseStartTab(it); choosing = false }, { choosing = false })
}

@Composable
private fun PrivacyLine(title: String, text: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(title, fontSize = 14.sp, color = Pine, fontWeight = FontWeight.SemiBold)
        Text(text, color = Ink, fontSize = 14.sp, lineHeight = 22.sp)
    }
}

@Composable
private fun StartTabPicker(selected: MainTab?, select: (MainTab?) -> Unit, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close, title = { Text("登录后的首页") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                (listOf(null) + MainTab.entries).forEach { tab ->
                    val chosen = selected == tab
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(chosen,
                        role = Role.RadioButton, onClick = { select(tab) }),
                        verticalAlignment = Alignment.CenterVertically) {
                        when (tab) {
                            null -> Icon(Icons.Outlined.AutoAwesome, null, tint = if (chosen) Rose else Pine)
                            MainTab.Agent -> Image(painterResource(R.drawable.buddy), null, Modifier.size(24.dp))
                            else -> GardenMark(tab, if (chosen) Rose else Pine, if (chosen) 1f else 0f)
                        }
                        Text(tab?.let { stringResource(it.label) } ?: "自动",
                            Modifier.weight(1f).padding(horizontal = 14.dp))
                        RadioButton(chosen, null)
                    }
                }
                Detail("自动恢复登录时回到上次的页面。手动登录选「自动」会打开「我的」，参观示例花园会打开「梅园」。")
            }
        },
        confirmButton = { TextButton(close) { Text("取消") } }
    )
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, hint: String, value: Boolean, change: (Boolean) -> Unit) {
    PreferenceRow(icon, title, hint, Modifier.toggleable(value, role = Role.Switch, onValueChange = change)) {
        Switch(value, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = Pine))
    }
}

@Composable
private fun PreferenceRow(icon: ImageVector, title: String, hint: String, modifier: Modifier, end: @Composable () -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp)) {
        val compact = maxWidth < 270.dp || LocalDensity.current.fontScale > 1.25f
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!compact) GardenMark(icon)
                Column(Modifier.weight(1f).padding(start = if (compact) 0.dp else 12.dp, end = 8.dp)) {
                    Text(title, fontWeight = FontWeight.Medium, color = Ink)
                    if (!compact) Detail(hint)
                }
                end()
            }
            if (compact) Detail(hint)
        }
    }
}

@Composable
internal fun SettingsPanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, Modifier.padding(start = 4.dp).semantics { heading() }, color = Pine,
            fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp)
        Surface(Modifier.fillMaxWidth(), color = Milk, border = BorderStroke(.8.dp, Rule),
            shape = RoundedCornerShape(20.dp)) {
            Column(content = content)
        }
    }
}

@Composable
private fun Detail(text: String) {
    Text(text, fontSize = 13.sp, lineHeight = 20.sp, color = Quiet)
}

@Composable
internal fun DividerLine() {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Rule)
}
