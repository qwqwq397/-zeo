package com.example.iloveyou.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.R
import com.example.iloveyou.data.repository.MomentLimits
import com.example.iloveyou.ui.theme.*

private data class Answer(val section: String, val title: String, val text: String)

private val questions = listOf(
    Answer("初次见面", "需要先邀请对方吗？",
        "一个人就可以开始。点右上角的名字，选「添加对象」。可以是在意的人，也可以是理想中的自己。给梅树取个名字，对方不会收到通知。"),
    Answer("初次见面", "怎样写下第一篇点滴？",
        "看一眼右上角，确认当前对象。去「梅园」点「记一笔」，写一句话，选好心情后发布。可以附一张照片（${MomentLimits.PHOTO_MIB} MB 内）或一段短片（${MomentLimits.VIDEO_MIB} MB 内）。以后到「点滴」翻看，或点梅树上的亮处回到原文。"),
    Answer("初次见面", "梅枝上的苔点是什么意思？",
        "每个苔点记着一次还没有后续的冲突。点开苔点，或在「点滴」找到原文，选「补写和解」。保存后苔点会消退，原文和后续都会留下。"),
    Answer("初次见面", "切换对象后，什么会跟着变？",
        "每个对象都有自己的画像、点滴和梅树。切换后看到的是新对象的记录。你的画像和梅团对话始终跟随账号。"),
    Answer("两人共养", "怎样邀请对方，或使用收到的码？",
        "双方先各自登录，选好要一起照料的对象。打开左上角菜单，进入「两人共养」。一方点「发出邀请」，将 8 位邀请码私下交给对方。另一方点「输入邀请码」，填好后加入。"),
    Answer("两人共养", "邀请码为什么用不了？",
        "邀请码在 15 分钟内有效，只能使用一次。重新生成后，旧码就失效了。请确认是两个人的不同账号，并让对方发来最新的 8 位数字。"),
    Answer("两人共养", "共养后，对方能看到什么？",
        "双方共享用户名、共养留言和浇水。对方看不到你的私人点滴、照片、画像和梅团对话。解除共养会删除双方的共养留言，私人记录和梅树仍会保留。"),
    Answer("照片与短片", "怎样用照片换个造型？",
        "在「我的」或「同框」打开「换装」，选一张脸部清晰的照片。合照先选人，再选画风和衣服。造型在手机上分析，保存后会与账号同步。"),
    Answer("照片与短片", "怎样让回忆出现在短片里？",
        "在同一对象下发布点滴和原片，点「指尖开梅」选择最长 ${MomentLimits.CLIP_SECONDS} 秒的片段。单指划过能画梅，双手靠近停一拍再拉开能展开照片。等两秒，再张掌向画面左侧挥动翻页。没拉开时可以手动排版。"),
    Answer("照片与短片", "怎样生成立体形象？",
        "登录自己的账号，在「点滴」点「立体」，选择已发布的照片，框住一个人。请先征得照片中人物的同意。确认后，框选区域会发给腾讯云混元。生成优先使用共享免费额度，用完后继续生成可能按量计费，费用由梅间服务方承担。回看免费。示例花园只展示小陶俑。"),
    Answer("账号与隐私", "重新打开梅间，还能找到记录吗？",
        "用注册时的用户名和密码重新登录，选回原来的对象。请记好这两项信息。示例花园每次参观都会新建，退出后无法找回，也不能把这里的记录转到自己的账号。"),
    Answer("账号与隐私", "切到后台后还要重新登录吗？",
        "普通账号会在本机加密保存登录凭证。重新打开时，联网验证后会回到上次的对象和页面。断网时请先重试。长时间未使用、登录失效或主动退出后，需要重新登录。示例花园不会自动恢复。"),
    Answer("账号与隐私", "没写完的点滴在哪里？",
        "普通账号的文字草稿按对象留在这台手机上。切回对应的对象，在「点滴」点「继续写」。照片和短片要重新选择。梅团输入框也会保留未发出的文字。退出账号或登录失效会清除草稿。"),
    Answer("账号与隐私", "哪些资料会保存在服务器？",
        "账号、画像、点滴、照片和短片、梅团对话及共养留言会保存在梅间服务器。退出登录不会删除这些内容。请使用独立密码，不要上传私密资料，重要文件另留一份。"),
    Answer("账号与隐私", "怎么清空和梅团的对话？",
        "进入「梅团」，点输入框上方的垃圾桶，再确认清空。这会删除当前账号与梅团的全部对话，切换对象也无法恢复。"),
    Answer("账号与隐私", "截屏或录屏为什么是黑屏？",
        "在左上角菜单打开「设置」，查看「屏幕保护」。需要分享时可以暂时关闭，先检查画面里有没有不想公开的内容。"),
    Answer("账号与隐私", "连接不上时怎么办？", when (BuildConfig.BUILD_TYPE) {
        "debug" -> "在 Mac 上重新打开「启动梅间」，检查模拟器的附近设备权限，然后重试。"
        "pai" -> "在 Mac 上重新打开「启动服务器联调」，检查模拟器的附近设备权限，然后重试。"
        else -> "试着切换 Wi-Fi 和移动数据。如果提示操作太频繁，请稍后再试。仍有问题时，可以记下设置页底部的版本号和出错步骤。反馈时请勿附上密码或私人内容。"
    })
)

@Composable
internal fun ColumnScope.GardenHelp(showGuide: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val terms = search.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
    val matches = questions.filter { answer ->
        terms.all { word -> (answer.section + answer.title + answer.text).contains(word, ignoreCase = true) }
    }
    val focus = LocalFocusManager.current
    val scroll = rememberScrollState()
    LaunchedEffect(search) { scroll.scrollTo(0) }
    OutlinedTextField(search, { search = it.take(64) }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        label = { Text("搜索帮助") }, singleLine = true,
        shape = RoundedCornerShape(20.dp), leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = {
            if (search.isNotEmpty()) IconButton({ search = ""; focus.clearFocus() }) {
                Icon(Icons.Outlined.Close, "清空搜索")
            }
        }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(top = 6.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (terms.isEmpty()) {
            Surface(onClick = { focus.clearFocus(); showGuide() }, modifier = Modifier.fillMaxWidth(),
                color = Mint, shape = RoundedCornerShape(22.dp)) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.buddy), null, Modifier.size(52.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("重看新手指南", fontFamily = BrushFont, fontSize = 24.sp, lineHeight = 30.sp, color = Pine)
                        Text("跟着梅团，种下第一株梅", fontSize = 13.sp, lineHeight = 20.sp, color = Ink)
                    }
                    Icon(Icons.Outlined.ChevronRight, null, tint = Pine)
                }
            }
        } else {
            Text(if (matches.isEmpty()) "没有找到相关问题，试试「共养」「照片」或「账号」。"
                else "找到 ${matches.size} 个相关问题",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Quiet, fontSize = 14.sp)
            if (matches.isEmpty()) OutlinedButton({ search = ""; focus.clearFocus() }) { Text("查看全部问题") }
        }
        matches.groupBy { it.section }.forEach { (section, group) ->
            key(section) {
                SettingsPanel(section) {
                    group.forEachIndexed { index, question ->
                        if (index > 0) DividerLine()
                        key(question.title) { Question(question) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Question(question: Answer) {
    val focus = LocalFocusManager.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .clickable(role = Role.Button) { focus.clearFocus(); expanded = !expanded }
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(question.title, Modifier.weight(1f).padding(end = 8.dp), fontSize = 15.sp,
                lineHeight = 23.sp, fontWeight = FontWeight.Medium, color = if (expanded) Rose else Ink)
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = Pine)
        }
        if (expanded) Text(question.text, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
            fontSize = 15.sp, lineHeight = 25.sp, color = Ink)
    }
}
