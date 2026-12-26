package com.example.iloveyou.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
    Dialog(onClose, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = secure
    )) {
        PaperBars()
        Surface(Modifier.fillMaxSize(), color = Paper) {
            Column(Modifier.safeDrawingPadding().widthIn(max = 600.dp).fillMaxWidth()
                .padding(horizontal = 18.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(label), Modifier.weight(1f).semantics { heading() },
                        fontFamily = BrushFont, fontSize = 30.sp, lineHeight = 36.sp)
                    TextButton(onClose) { Text("关闭") }
                }
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    if (label == R.string.settings) Preferences(model) else Help(showGuide)
                }
            }
        }
    }
}

@Composable
private fun Preferences(model: SessionViewModel) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), color = Blush, shape = RoundedCornerShape(24.dp)) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(if (model.isDemo) "阿梨 · 示例花园" else model.displayName,
                    fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold)
                Text(model.selected?.let { "正在照料 · ${it.name}" } ?: "还没有种下第一株梅", color = Rose, fontSize = 14.sp)
                if (model.isDemo) Detail("退出后无法再回到这个示例花园。")
            }
            Image(painterResource(R.drawable.buddy), null, Modifier.padding(start = 12.dp).size(64.dp))
        }
    }
    Panel("打开梅间") {
        Row(Modifier.fillMaxWidth().clickable { choosing = true }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Home, null, tint = Pine)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("登录后的首页", fontWeight = FontWeight.Medium)
                Detail("下次登录时生效")
            }
            Text(model.startTab?.let { stringResource(it.label) } ?: "自动", color = Pine, fontSize = 14.sp,
                modifier = Modifier.widthIn(max = 88.dp))
            Icon(Icons.Outlined.ChevronRight, null, tint = Quiet)
        }
        DividerLine()
        SwitchRow(Icons.Outlined.Animation, "减少启动动效", "简化开屏和新手指南的动画",
            model.reduceMotion) { model.reduceMotion = it }
    }
    Panel("梅园风景") {
        SwitchRow(Icons.Outlined.DarkMode, "月下赏梅", "梅园和同框场景切换到夜色",
            model.night) { model.night = it }
        DividerLine()
        SwitchRow(Icons.Outlined.Air, "梅园微风与落花", "关闭后仍可以触碰梅枝",
            model.breeze) { model.breeze = it }
    }
    Panel("隐私") {
        SwitchRow(Icons.Outlined.Lock, "屏幕保护", "请系统限制截屏和录屏，演示前可关闭",
            model.protectScreen) { model.protectScreen = it }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Detail("偏好自动保存在这台设备，所有账号共用。退出登录会清除当前会话，保留这些设置。")
        val edition = when (BuildConfig.BUILD_TYPE) {
            "beta" -> "安卓内测版"
            "debug" -> "本机调试版"
            "pai" -> "服务器联调版"
            else -> "安卓版"
        }
        Detail("我爱你 · 梅间　$edition　${BuildConfig.VERSION_NAME}")
    }
    if (choosing) StartTabPicker(model.startTab, { model.chooseStartTab(it); choosing = false }, { choosing = false })
}

@Composable
private fun StartTabPicker(selected: MainTab?, select: (MainTab?) -> Unit, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close, title = { Text("登录后的首页") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                (listOf(null) + MainTab.entries).forEach { tab ->
                    val chosen = selected == tab
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(chosen,
                        role = Role.RadioButton, onClick = { select(tab) }),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(chosen, null)
                        Spacer(Modifier.width(14.dp))
                        Text(tab?.let { stringResource(it.label) } ?: "自动")
                    }
                }
                Detail("自动模式下，注册账号从「我」开始，示例花园从「植物」开始。")
            }
        },
        confirmButton = { TextButton(close) { Text("取消") } }
    )
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, hint: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value, role = Role.Switch, onValueChange = change)
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Pine)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            Detail(hint)
        }
        Switch(value, onCheckedChange = null)
    }
}

@Composable
private fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, Modifier.padding(start = 4.dp).semantics { heading() }, color = Pine,
            fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Surface(Modifier.fillMaxWidth(), color = Milk, border = BorderStroke(.8.dp, Rule),
            shape = RoundedCornerShape(21.dp)) {
            Column(content = content)
        }
    }
}

@Composable
private fun Detail(text: String) {
    Text(text, fontSize = 13.sp, lineHeight = 20.sp, color = Quiet)
}

@Composable
private fun DividerLine() {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Rule)
}

@Composable
private fun Help(showGuide: () -> Unit) {
    Surface(onClick = showGuide, modifier = Modifier.fillMaxWidth(),
        color = Mint, shape = RoundedCornerShape(22.dp)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.buddy), null, Modifier.size(58.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("重看新手指南", fontFamily = BrushFont, fontSize = 24.sp, lineHeight = 30.sp, color = Pine)
                Text("跟着梅团，从第一株梅开始", fontSize = 13.sp, lineHeight = 20.sp)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = Pine)
        }
    }
    Panel("从第一篇点滴开始") {
        Question("需要先邀请对方吗？",
            "一个人就可以开始。点右上角的名字或「切换你」，选「添加一个你」。可以写在意的人的昵称，也可以选「理想中的自己」。这一步不会通知对方。")
        DividerLine()
        Question("怎样记下一天，回看某一件事？",
            "选好右上角的名字，在「植物」点「记一笔」。写一句话，也可以附上一张照片或一段短片。发布后，到「日常点滴」翻看，或点梅树上的亮处回到原文。")
        DividerLine()
        Question("梅枝上的苔点是什么意思？",
            "它记着一次还没有后续的冲突。点开苔点，或在「日常点滴」找到原文，选「补写和解」。保存后苔点会消退，原文和后续都会留下。")
    }
    Panel("人物和影像") {
        Question("怎样用照片做一个小人？",
            "在「我」或「你」打开「换装」，从照片生成造型。选一张脸部清晰的照片，合照先选人，再选画风和衣服。照片在手机上分析，保存的是造型。")
        DividerLine()
        Question("怎样让回忆出现在短片里？",
            "在同一个人名下先发布点滴和原片，每篇附件最大 48 MB。在原片下点「指尖开梅」，选回忆。让双手在镜头里捏合后向两边拉开，动作放在前 10 秒。没有识别到手势也能手动排版。")
        DividerLine()
        Question("三维时光档案能生成真人吗？",
            "已获授权的账号可在「日常点滴」点「立体」，选照片并裁剪。确认后，梅间会将框选的照片发送给腾讯云混元，生成可能产生费用。AI 会推测看不到的部分。示例花园只展示固定陶俑。")
    }
    Panel("账号与隐私") {
        Question("切换「你」之后，哪些内容会跟着变？",
            "每个「你」都有独立的画像、梅树和点滴。我的画像、梅团对话跟随登录账号。要删除这个账号的对话，进入「智能体」，点输入框上方的垃圾桶，再确认清空。")
        DividerLine()
        Question("两人共养时，对方可以看到什么？",
            "打开菜单里的「两人共养」，把 8 位邀请码交给同一服务中的另一位用户。邀请码 15 分钟内有效，只能使用一次。双方共享用户名、共养留言和浇水，彼此看不到私人点滴、画像和梅团对话。解除共养会删除双方留言。")
        DividerLine()
        Question("重新打开后还能找到记录吗？",
            "请记好用户名和密码，应用进程结束后需重新登录。示例花园每次参观都会新建，离开后无法找回。测试期间请只使用虚构资料，避免上传隐私照片。")
        DividerLine()
        Question("连接不上时怎么办？", when (BuildConfig.BUILD_TYPE) {
            "debug" -> "在 Mac 上重新打开「启动梅间」，检查模拟器的附近设备权限，然后重试。"
            "pai" -> "在 Mac 上重新打开「启动服务器联调」，检查模拟器的附近设备权限，然后重试。"
            else -> "请先检查网络，切换 Wi-Fi 或移动数据后重试。如果提示操作太频繁，请稍后再试。仍有问题时，请记录版本和出错的步骤，反馈时不要附上密码或私人内容。"
        })
    }
}

@Composable
private fun Question(title: String, answer: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .clickable(role = Role.Button) { expanded = !expanded }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = Pine)
        }
        if (expanded) Text(answer, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            fontSize = 14.sp, lineHeight = 23.sp, color = Quiet)
    }
}
