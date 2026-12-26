package com.example.iloveyou.ui.me

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.iloveyou.ui.theme.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.math.abs
import kotlin.math.roundToInt

private val styleLabels = linkedMapOf(
    "illustration" to "插画", "manga" to "漫画", "chibi" to "Q 版", "emoji" to "Emoji"
)
private val emojiOptions = listOf(
    "🐰", "🦊", "🐱", "🐼", "🐯", "🐻", "🐶", "🐹", "🐨", "🐸", "🦁", "🐥",
    "😊", "😌", "🥰", "😎", "🥹", "🤔", "🧑🏻", "👩🏻", "👧🏽", "👦🏻", "👩🏽‍🦱", "🧑🏻‍🎨"
)
private val fabricNames = listOf("朱砂","松青","琥珀","藤紫","天青","墨色","奶油","靛蓝","藕粉","草青","杏棕","炭灰")
private val skinNames = listOf("杏白","暖白","蜜色","小麦","古铜","深棕")
private val hairNames = listOf("墨黑","栗棕","茶色","暖金","银灰","夜蓝","葡萄","酒红")
private val propChoices = linkedMapOf("" to "空手", "camera" to "相机", "book" to "手帐", "coffee" to "咖啡")
private val wardrobePreset = linkedMapOf(
    "周末小憩" to Look(top = 0, bottom = 1, pantsColor = 7),
    "春日散步" to Look(top = 4, bottom = 0, jacket = 1, color = 1, pantsColor = 6),
    "球场见" to Look(top = 2, bottom = 2, shoes = 2, hat = 3, color = 4, pantsColor = 7),
    "折梅" to Look(top = 3, bottom = 3, hat = 1, color = 0, pantsColor = 0),
    "月下听风" to Look(top = 3, bottom = 0, color = 1, pantsColor = 1)
)

@Serializable
private data class Fitting(val look: Look, val named: Map<String, Look>)

private val historySaver = Saver<List<Fitting>, String>(
    save = { frameJson.encodeToString(it) },
    restore = { frameJson.decodeFromString<List<Fitting>>(it).takeIf { stack -> stack.isNotEmpty() } }
)

@Composable
fun Wardrobe(
    initial: Look,
    named: Map<String, Look>,
    copyFrom: Look?,
    onClose: () -> Unit,
    onSave: (Look, Map<String, Look>) -> Unit
) {
    val start = Fitting(initial, named)
    var history by rememberSaveable(stateSaver = historySaver) { mutableStateOf(listOf(start)) }
    val edit = history.last()
    val look = edit.look
    var page by rememberSaveable { mutableIntStateOf(0) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var photo by rememberSaveable { mutableStateOf(false) }
    var fine by rememberSaveable { mutableStateOf(false) }
    var badge by rememberSaveable { mutableStateOf(false) }
    // The reference stores drawing options only. It lives for this fitting session.
    var reference by rememberSaveable { mutableStateOf(frameJson.encodeToString(initial)) }
    val sample = remember(reference) { frameJson.decodeFromString<Look>(reference) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var measures by rememberSaveable { mutableStateOf(false) }
    fun change(next: Fitting) {
        if (edit != next) history = history.takeLast(16) + next
    }
    fun wear(next: Look) = change(edit.copy(look = next.upgraded()))
    fun close() {
        if (edit != start) discard = true else onClose()
    }

    Dialog(onDismissRequest = ::close, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        Surface(Modifier.fillMaxSize(), color = Paper) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::close) { Icon(Icons.Outlined.Close, "关闭换装") }
                    Text("换装", Modifier.weight(1f), color = Ink, fontFamily = BrushFont, fontSize = 28.sp)
                    IconButton(onClick = { history = history.dropLast(1) }, enabled = history.size > 1) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, "撤销上一步")
                    }
                    TextButton(onClick = { wear(initial) }, enabled = look != initial) { Text("还原") }
                    Button(onClick = { onSave(look, edit.named) },
                        contentPadding = PaddingValues(horizontal = 17.dp, vertical = 8.dp)) {
                        Text("保存造型")
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val controls: @Composable (Modifier) -> Unit = { modifier ->
                        DressingControls(
                            edit = edit, page = page, modifier = modifier,
                            changePage = { page = it },
                            wear = ::wear, makePhoto = { photo = true },
                            sample = sample, fine = { fine = true }, badge = { badge = true },
                            measure = { measures = true }, name = { naming = true },
                            delete = { deleting = it }
                        )
                    }
                    val copyAction: (() -> Unit)? = if (copyFrom == null) null else {
                        { wear(copyFrom.copy(propTagId = "")) }
                    }
                    if (maxWidth >= 620.dp || (maxWidth > maxHeight && maxHeight < 410.dp)) {
                        Row(Modifier.fillMaxSize()) {
                            DressingMirror(look, copyAction, Modifier.fillMaxHeight().weight(.39f))
                            controls(Modifier.fillMaxHeight().weight(.61f))
                        }
                    } else {
                        val previewHeight = (maxHeight * .36f).coerceAtMost(320.dp)
                        Column(Modifier.fillMaxSize()) {
                            DressingMirror(look, copyAction, Modifier.fillMaxWidth().height(previewHeight))
                            controls(Modifier.fillMaxWidth().weight(1f))
                        }
                    }
                }
            }
        }
        if (measures) MeasureDialog(onClose = { measures = false }) { height, width ->
            wear(look.copy(heightStep = height ?: look.heightStep, widthStep = width ?: look.widthStep))
            measures = false
        }
        if (naming) NamingDialog(edit.named, { naming = false }) { title ->
            change(edit.copy(named = edit.named + (title to Look().wearing(look))))
            naming = false
        }
        deleting?.let { title ->
            AlertDialog(onDismissRequest = { deleting = null },
                title = { Text("移出衣橱？") },
                text = { Text("当前造型会保留，移除「$title」后仍可撤销。") },
                confirmButton = {
                    TextButton(onClick = {
                        change(edit.copy(named = edit.named - title))
                        deleting = null
                    }) { Text("移除搭配") }
                },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }
            )
        }
        if (discard) {
            AlertDialog(onDismissRequest = { discard = false },
                title = { Text("放弃这次换装？") },
                text = { Text("人物和衣橱的改动还没有保存。") },
                confirmButton = { TextButton(onClick = onClose) { Text("放弃修改") } },
                dismissButton = { TextButton(onClick = { discard = false }) { Text("继续换装") } }
            )
        }
    }
    // Share the editor's saved-state owner. The dialog itself is recreated on rotation.
    if (photo) {
        PhotoMaker(seed = look, onClose = { photo = false }, onSelect = { picked ->
            reference = frameJson.encodeToString(picked)
            wear(picked)
            photo = false
            page = 0
        })
    }
    if (fine) FaceStudio(look, close = { fine = false }) {
        wear(it)
        fine = false
    }
    if (badge) MotifStudio(look, close = { badge = false }) {
        wear(look.copy(motif = it))
        badge = false
    }
}

@Composable
private fun DressingMirror(look: Look, copy: (() -> Unit)?, modifier: Modifier) {
    Box(modifier.padding(horizontal = 12.dp).clip(RoundedCornerShape(22.dp))
        .background(Color(0xFFF3E3CF))) {
        BloomScene(Modifier.matchParentSize(), night = false)
        CharacterArt(look, Modifier.align(Alignment.BottomCenter).fillMaxSize().padding(6.dp)
            .semantics { contentDescription = (styleLabels[look.style] ?: "人物") + "造型预览" })
        if (copy != null) {
            TextButton(onClick = copy, modifier = Modifier.align(Alignment.TopStart).padding(7.dp),
                colors = ButtonDefaults.textButtonColors(containerColor = Milk, contentColor = Pine),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)) {
                Text("照着我捏", fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun DressingControls(
    edit: Fitting, page: Int, modifier: Modifier, changePage: (Int) -> Unit,
    wear: (Look) -> Unit, makePhoto: () -> Unit,
    sample: Look, fine: () -> Unit, badge: () -> Unit,
    measure: () -> Unit, name: () -> Unit, delete: (String) -> Unit
) {
    val look = edit.look
    val scroll = rememberScrollState()
    LaunchedEffect(page) { scroll.scrollTo(0) }
    Column(modifier.verticalScroll(scroll).padding(horizontal = 15.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(onClick = { changePage(0) }, modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(8.dp), colors =
                    ButtonDefaults.filledTonalButtonColors(containerColor = Blush, contentColor = Rose)) {
                Icon(Icons.Outlined.Face, null, Modifier.size(19.dp))
                Spacer(Modifier.width(6.dp))
                Text("自己捏")
            }
            FilledTonalButton(onClick = makePhoto, modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(8.dp), colors =
                    ButtonDefaults.filledTonalButtonColors(containerColor = Mint, contentColor = Pine)) {
                Icon(Icons.Outlined.AddAPhoto, null, Modifier.size(19.dp))
                Spacer(Modifier.width(6.dp))
                Text("照片生成")
            }
        }
        PickRow(null, styleLabels.values.toList(), styleLabels.keys.indexOf(look.style)) { index ->
            wear(look.copy(style = styleLabels.keys.elementAt(index)))
        }
        HorizontalDivider(color = Rule)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            listOf("模样", "身形", "穿搭", "配饰", "衣橱").forEachIndexed { index, title ->
                val active = page == index
                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .selectable(selected = active, role = Role.Tab) { changePage(index) }
                    .heightIn(min = 44.dp).padding(top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(title, color = if (active) Rose else Quiet,
                        fontSize = 15.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.width(22.dp).height(3.dp).clip(CircleShape)
                        .background(if (active) Rose else Color.Transparent))
                }
            }
        }
        when (page) {
            0 -> FaceOptions(look, sample, wear, fine)
            1 -> BodyOptions(look, wear, measure)
            2 -> ClothingOptions(look, sample, wear, badge)
            3 -> Accessories(look, wear)
            else -> OutfitList(edit, wear, name, delete)
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun PickRow(title: String?, options: List<String>, index: Int, select: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        title?.let { Text(it, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEachIndexed { i, label ->
                val active = index == i
                Box(Modifier.clip(CircleShape)
                    .background(if (active) Rose else Milk)
                    .border(1.dp, if (active) Rose else Rule, CircleShape)
                    .selectable(selected = active, role = Role.RadioButton) { select(i) }
                    .defaultMinSize(minWidth = 48.dp, minHeight = 42.dp)
                    .padding(horizontal = 13.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Text(label, fontSize = 14.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) Color.White else Ink, maxLines = 1)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Swatches(
    title: String, index: Int, colors: List<Color>, names: List<String>,
    rgb: Int? = null, original: Int? = null, select: (Int) -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(if (rgb == null) names.getOrNull(index).orEmpty() else "照片取色",
                Modifier.padding(start = 10.dp), color = Quiet, fontSize = 13.sp)
        }
        FlowRow(Modifier.fillMaxWidth().selectableGroup()) {
            val custom = rgb ?: original
            if (custom != null) {
                val shade = Color(custom or 0xff000000.toInt())
                Box(Modifier.size(46.dp).clip(CircleShape)
                    .selectable(selected = rgb != null, role = Role.RadioButton) { select(-1) }
                    .semantics { contentDescription = title + "照片取色" }.padding(3.dp)
                    .border(2.dp, if (rgb != null) Rose else Rule, CircleShape)
                    .padding(4.dp).background(shade, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(17.dp),
                        tint = if (shade.luminance() > .42f) Ink else Color.White)
                }
            }
            colors.forEachIndexed { i, color ->
                val active = rgb == null && i == index
                Box(Modifier.size(46.dp).clip(CircleShape)
                    .selectable(selected = active, role = Role.RadioButton) { select(i) }
                    .semantics { contentDescription = title + names[i] }
                    .padding(3.dp)
                    .border(2.dp, if (active) Rose else Color.Transparent, CircleShape)
                    .padding(4.dp).background(color, CircleShape)
                    .border(1.dp, inkRing(color), CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (active) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp),
                        tint = if (color.luminance() > .39f) Ink else Color.White)
                }
            }
        }
    }
}

private fun inkRing(color: Color) = if (color.luminance() > .52f) Ink.copy(.16f) else Color.Transparent

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FaceOptions(look: Look, sample: Look, wear: (Look) -> Unit, fine: () -> Unit) {
    if (look.style == "emoji") {
        Text("表情", color = Ink, fontWeight = FontWeight.SemiBold)
        FlowRow(Modifier.fillMaxWidth().selectableGroup()) {
            emojiOptions.forEach { emoji ->
                val active = emoji == look.emoji
                Box(Modifier.size(48.dp).clip(CircleShape)
                    .background(if (active) Blush else Color.Transparent)
                    .border(1.dp, if (active) Rose else Color.Transparent, CircleShape)
                    .selectable(selected = active, role = Role.RadioButton) { wear(look.copy(emoji = emoji)) },
                    contentAlignment = Alignment.Center) { Text(emoji, fontSize = 27.sp) }
            }
        }
        Text("换成插画、漫画或 Q 版后，可继续调整脸型、发型和五官。", color = Quiet, fontSize = 13.sp)
    } else {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Blush)
            .clickable { fine() }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Tune, null, tint = Rose)
            Text("精细捏脸", Modifier.padding(start = 10.dp).weight(1f), color = Rose,
                fontWeight = FontWeight.SemiBold)
            Text(if (look.locks == null) "放大看五官" else "五官与发型轮廓", color = Quiet, fontSize = 13.sp)
            Icon(Icons.Outlined.ChevronRight, null, tint = Rose)
        }
        PickRow("脸型", listOf("鹅蛋脸", "圆脸", "瓜子脸", "方脸"), look.face) { wear(look.copy(face = it)) }
        val presetHair = listOf("轻短发", "齐肩发", "长直发", "丸子头", "微卷", "马尾", "寸头", "光头")
        val custom = look.locks ?: sample.locks
        val offset = if (custom == null) 0 else 1
        PickRow("发型", if (custom == null) presetHair else listOf("照片轮廓") + presetHair,
            if (look.locks != null) 0 else look.hair + offset) { index ->
            if (index < offset) wear(look.copy(hair = sample.hair, locks = custom))
            else wear(look.copy(hair = index - offset, locks = null))
        }
        Swatches("发色", look.hairColor, HairPalette, hairNames, look.hairRgb, sample.hairRgb) {
            wear(if (it < 0) look.copy(hairColor = sample.hairColor, hairRgb = sample.hairRgb ?: look.hairRgb)
                else look.copy(hairColor = it, hairRgb = null))
        }
        Swatches("肤色", look.skin, SkinPalette, skinNames, look.skinRgb, sample.skinRgb) {
            wear(if (it < 0) look.copy(skin = sample.skin, skinRgb = sample.skinRgb ?: look.skinRgb)
                else look.copy(skin = it, skinRgb = null))
        }
        PickRow("眼睛", listOf("杏眼", "圆眼", "细长眼", "下垂眼"), look.eyes) { wear(look.copy(eyes = it)) }
        PickRow("眉形", listOf("平眉", "弯眉", "挑眉", "浓眉"), look.brows) { wear(look.copy(brows = it)) }
        PickRow("表情", listOf("微笑", "开怀", "眨眼", "淡然"), look.expression) { wear(look.copy(expression = it)) }
    }
}

@Composable
private fun BodyOptions(look: Look, wear: (Look) -> Unit, measure: () -> Unit) {
    PickRow("姿势", listOf("自然站立", "挥手", "张开双臂"), look.pose) { wear(look.copy(pose = it)) }
    BodySlider("身高比例", look.heightStep) { wear(look.copy(heightStep = it)) }
    BodySlider("轮廓宽度", look.widthStep) { wear(look.copy(widthStep = it)) }
    Text("身形只影响画面。你也可以临时填一个数字，看看推荐的初始档位。",
        color = Quiet, fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = measure) { Text("用身高体重试试") }
        TextButton(onClick = { wear(look.copy(heightStep = 3, widthStep = 3)) }) { Text("恢复中档") }
    }
}

@Composable
private fun BodySlider(title: String, step: Int, change: (Int) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("第 $step 档", color = Pine, fontSize = 13.sp)
        }
        Slider(
            value = step.toFloat(), valueRange = 1f..5f, steps = 3,
            modifier = Modifier.semantics { contentDescription = title },
            onValueChange = { value ->
                val next = value.roundToInt()
                if (next != step) change(next)
            }
        )
    }
}

@Composable
private fun ClothingOptions(look: Look, sample: Look, wear: (Look) -> Unit, badge: () -> Unit) {
    OutlinedButton(onClick = badge, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.Draw, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (look.motif.isEmpty()) "画一枚衣纹" else "编辑衣纹")
    }
    Text("整套试穿", color = Ink, fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        wardrobePreset.forEach { (name, item) ->
            val proposed = look.wearing(item, withAccessories = false)
            Column(Modifier.clip(RoundedCornerShape(16.dp)).background(Milk)
                .border(1.dp, if (look == proposed) Rose else Rule, RoundedCornerShape(16.dp))
                .clickable { wear(proposed) }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CharacterArt(proposed, Modifier.size(78.dp, 100.dp))
                Text(name, fontSize = 13.sp, color = if (look == proposed) Rose else Ink)
            }
        }
    }
    PickRow("上衣", listOf("卫衣", "针织衫", "运动衫", "交领衫", "条纹衫"), look.top) {
        wear(look.copy(top = it))
    }
    Swatches("上衣颜色", look.color, ClothPalette, fabricNames, look.topRgb, sample.topRgb) {
        wear(if (it < 0) look.copy(color = sample.color, topRgb = sample.topRgb ?: look.topRgb)
            else look.copy(color = it, topRgb = null))
    }
    PickRow("下装", listOf("长裤", "百褶裙", "短裤", "长裙"), look.bottom) { wear(look.copy(bottom = it)) }
    Swatches("下装颜色", look.pantsColor, ClothPalette, fabricNames) { wear(look.copy(pantsColor = it)) }
    PickRow("外套", listOf("不穿外套", "牛仔", "风衣", "棒球服"), look.jacket) { wear(look.copy(jacket = it)) }
    PickRow("鞋子", listOf("小白鞋", "短靴", "跑鞋"), look.shoes) { wear(look.copy(shoes = it)) }
}

@Composable
private fun Accessories(look: Look, wear: (Look) -> Unit) {
    PickRow("头饰", listOf("无", "梅簪", "贝雷帽", "棒球帽"), look.hat) { wear(look.copy(hat = it)) }
    if (look.style != "emoji") {
        PickRow("眼镜", listOf("无", "圆框", "方框", "墨镜"), look.glasses) { wear(look.copy(glasses = it)) }
    } else if (look.glasses > 0) {
        Text("Emoji 造型会暂时收起眼镜，切回原画风即可恢复。", fontSize = 13.sp, color = Quiet)
    }
    if (look.hat >= 2 && look.hair == 3 && look.style != "emoji")
        Text("帽子会遮住发髻。摘掉帽子即可恢复。", fontSize = 13.sp, color = Quiet)
    PickRow("随身物", propChoices.values.toList(), propChoices.keys.indexOf(look.prop)) {
        val prop = propChoices.keys.elementAt(it)
        wear(look.copy(prop = prop, propTagId = if (prop == look.prop) look.propTagId else ""))
    }
    Text("更换随身物会解除原标签与物件的关联，原标签仍然保留。",
        color = Quiet, fontSize = 13.sp)
}

@Composable
private fun OutfitList(edit: Fitting, wear: (Look) -> Unit, name: () -> Unit, delete: (String) -> Unit) {
    Button(onClick = name, enabled = edit.named.size < 6, modifier = Modifier.fillMaxWidth()) {
        Text("收进衣橱  ·  ${edit.named.size}/6")
    }
    Text("只收藏衣服和配饰。点击右上角「保存造型」后同步衣橱。",
        color = Quiet, fontSize = 13.sp)
    edit.named.forEach { (title, item) ->
        val proposed = edit.look.wearing(item)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Milk)
            .border(1.dp, if (edit.look == proposed) Rose else Rule, RoundedCornerShape(18.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            CharacterArt(proposed, Modifier.size(67.dp, 84.dp))
            Text(title, Modifier.weight(1f).padding(horizontal = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { wear(proposed) }) { Text("穿上") }
            IconButton(onClick = { delete(title) }) {
                Icon(Icons.Outlined.DeleteOutline, "移除$title", tint = Quiet)
            }
        }
    }
}

@Composable
private fun NamingDialog(named: Map<String, Look>, onClose: () -> Unit, save: (String) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    val safe = title.trim()
    val duplicate = safe in named
    AlertDialog(onDismissRequest = onClose,
        title = { Text("给这套搭配起个名字") },
        text = {
            OutlinedTextField(title, { if (it.length <= 12) title = it }, singleLine = true,
                label = { Text("例如，秋日散步") }, modifier = Modifier.fillMaxWidth(),
                isError = duplicate, supportingText = {
                    Text(if (duplicate) "这个名字已经用过了" else "${title.length}/12")
                })
        },
        confirmButton = {
            TextButton(onClick = { save(safe) }, enabled = safe.isNotBlank() && !duplicate) { Text("收好") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } }
    )
}

// These art settings intentionally do not form a ratio or a health metric.
private fun suggestedStep(value: String, stops: List<Int>): Int? {
    val number = value.toFloatOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return null
    return stops.indices.minBy { abs(stops[it] - number) } + 1
}

@Composable
private fun MeasureDialog(onClose: () -> Unit, apply: (Int?, Int?) -> Unit) {
    // No rememberSaveable: only confirmed stops may survive screen recreation.
    var height by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf("") }
    val h = suggestedStep(height, listOf(145, 155, 165, 175, 185))
    val w = suggestedStep(weight, listOf(45, 55, 65, 75, 85))
    val valid = (h != null || height.isBlank()) && (w != null || weight.isBlank()) && (h != null || w != null)
    AlertDialog(onDismissRequest = onClose,
        title = { Text("试一试身形") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("可以只填一项。仅保留试穿档位，不保存具体数字。", color = Quiet, fontSize = 14.sp)
                OutlinedTextField(height, { if (it.length <= 6) height = it },
                    label = { Text("身高（厘米）") }, singleLine = true,
                    isError = height.isNotEmpty() && h == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(weight, { if (it.length <= 6) weight = it },
                    label = { Text("体重（千克）") }, singleLine = true,
                    isError = weight.isNotEmpty() && w == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (valid) Text("身高比例 ${h ?: "不变"}　·　轮廓宽度 ${w ?: "不变"}", color = Pine)
            }
        },
        confirmButton = { TextButton(onClick = { apply(h, w) }, enabled = valid) { Text("试穿") } },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } }
    )
}
