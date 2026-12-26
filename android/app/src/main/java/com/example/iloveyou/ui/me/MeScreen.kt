package com.example.iloveyou.ui.me

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.example.iloveyou.R
import com.example.iloveyou.ui.components.*
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.data.repository.words
import com.example.iloveyou.viewmodel.SessionViewModel
import kotlinx.coroutines.launch
import org.json.*
import java.io.IOException

private val fabrics = linkedMapOf("朱砂" to Rose, "松青" to Pine, "琥珀" to Color(0xFFBD7228),
    "藤紫" to Color(0xFF785984), "天青" to Color(0xFF42789A), "墨色" to Ink)
private val faces = listOf("🐰","🦊","🐱","🐼","🐯","🐻","🐶","🐹","🐨","🐸","🦁","🐥",
    "😊","😌","🥰","😎","🥹","🤔","🧑🏻","👩🏻","👧🏽","👦🏻","👩🏽‍🦱","🧑🏻‍🎨")

@Composable
private fun Avatar(emoji: String, outfit: String, modifier: Modifier = Modifier) {
    val fabric = fabrics[outfit] ?: Rose
    val loop = rememberInfiniteTransition(label = "呼吸")
    val sway by loop.animateFloat(-1f, 1f, infiniteRepeatable(tween(1750), RepeatMode.Reverse), label = "衣摆")
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Canvas(Modifier.fillMaxSize()) {
            scale(size.width / 120f, size.height / 120f, Offset.Zero) {
                drawOval(Ink.copy(.16f), Offset(24f,107f), Size(77f,9f))
                drawPath(Path().apply {
                    moveTo(47f,60f)
                    quadraticTo(23f,66f,14f,93f)
                    lineTo(34f,101f)
                    lineTo(39f,91f)
                    lineTo(32f,108f)
                    quadraticTo(63f,117f,91f,108f)
                    lineTo(83f,90f)
                    lineTo(90f,98f)
                    lineTo(107f,84f)
                    quadraticTo(89f,64f,72f,60f)
                    close()
                }, Brush.linearGradient(listOf(lerp(fabric, Color.White, .36f),fabric,lerp(fabric, Ink, .27f)),
                    Offset(15f,65f), Offset(85f,110f)))
                val gold = Color(0xFFFFD59A)
                drawLine(Paper, Offset(48f,63f),Offset(66f,83f),6f)
                drawLine(Paper, Offset(73f,63f),Offset(51f,88f),7f)
                drawLine(gold, Offset(42f,88f),Offset(82f,88f),6f)
                drawLine(gold, Offset(67f,87f), Offset(70f+2f*sway,104f),2f)
                for ((x,y) in listOf(31f to 80f,80f to 99f,49f to 98f,92f to 83f)) {
                    repeat(5) { rotate(it*72f, Offset(x,y)) { drawCircle(Paper.copy(.85f),1.5f, Offset(x,y-2.4f)) } }
                    drawCircle(gold, 1.2f, Offset(x,y))
                }
            }
        }
        Text(emoji, Modifier.graphicsLayer { rotationZ = 3*sway; translationY = sway * 1.dp.toPx() },
            fontSize = 61.sp, lineHeight = 71.sp, maxLines = 1)
    }
}

@Composable
fun ProfilePage(model: SessionViewModel, name: String, id: Long, ideal: Boolean, profile: JSONObject) {
    val mine = id == 0L
    val emoji = profile.optString("emoji").ifBlank { if (mine) "🐰" else if (ideal) "🦊" else "🐱" }
    val outfit = profile.optString("outfit").ifBlank { if (mine) "朱砂" else "松青" }
    var editing by rememberSaveable(id) { mutableStateOf(false) }
    val first = if (mine) "我的闪光点" else if (ideal) "想拥有的特质" else "我欣赏的你"
    val second = if (mine) "我想练习的事" else if (ideal) "从今天开始" else "还在磨合的地方"
    val bio = profile.optString("bio")
    val hero = profile.optString("ideal")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 17.dp)
        .padding(top = 7.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(27.dp)).background(Milk)
            .border(.8.dp, Rule, RoundedCornerShape(27.dp)).clickable { editing = true }) {
            Box(Modifier.fillMaxWidth().height(194.dp), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.valley), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                FallingPetals(Modifier.matchParentSize())
                Avatar(emoji, outfit, Modifier.size(120.dp).align(Alignment.BottomCenter).offset(y = (-10).dp))
                Row(Modifier.align(Alignment.TopEnd).padding(12.dp)
                    .background(Milk.copy(.92f), CircleShape).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp), tint = Ink)
                    Text(" 编辑画像", fontSize = 13.sp, color = Ink)
                }
            }
            Column(Modifier.padding(19.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f, false), fontFamily = BrushFont, fontSize = 29.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (mine) "此刻的我" else if (ideal) "未来的我" else "我在意的人",
                        Modifier.padding(start = 9.dp).background(Blush, CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
                        fontSize = 12.sp, color = Rose)
                }
                Text(bio.ifBlank {
                    when {
                        mine -> "写下今天的自己，哪怕只是一个小小的心愿。"
                        ideal -> "未来的我会过着怎样的生活？"
                        else -> "你眼中的${name}是个怎样的人？"
                    }
                }, color = if (bio.isBlank()) Quiet else Ink, fontSize = 15.sp, lineHeight = 24.sp)
                if (hero.isNotBlank() || ideal) {
                    HorizontalDivider(color = Rule)
                    Text((if (ideal) "我的榜样  ·  " else if (mine) "我需要  ·  " else "我想记住  ·  ") +
                        hero.ifBlank { "写一位喜欢的明星，或心里的理想模样" }, color = Pine, fontSize = 14.sp)
                }
            }
        }
        TagPaper(first, profile.words("strengths"), Pine, Mint) { editing = true }
        TagPaper(second, profile.words("growth"), Rose, Blush) { editing = true }
        if (mine) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { model.tab = MainTab.Agent }
                .padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
                PlumBuddy(Modifier.size(54.dp))
                Text("想和我聊聊今天的你吗？", Modifier.padding(start = 10.dp).weight(1f), color = Quiet)
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, "和梅团聊聊", tint = Rose)
            }
        }
    }
    if (editing) ProfileEditor(model, id, profile, emoji, outfit, ideal, first, second) { editing = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagPaper(title: String, values: List<String>, ink: Color, tint: Color, edit: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Milk)
        .border(.8.dp, Rule, RoundedCornerShape(22.dp)).clickable(onClick = edit).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (ink == Pine) Icons.Outlined.Spa else Icons.Outlined.LocalFlorist, null, tint = ink)
            Text(title, Modifier.weight(1f).padding(start = 9.dp), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            Icon(Icons.Outlined.Add, "添加标签", tint = ink)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            values.ifEmpty { listOf("点这里添加标签") }.forEach {
                Text(it, Modifier.background(tint, CircleShape).padding(horizontal = 14.dp, vertical = 7.dp),
                    color = ink, fontSize = 14.sp)
            }
        }
    }
}

private const val MAX_TRAITS = 32

private fun List<String>.including(input: String): List<String> {
    val tag = input.trim()
    return if (tag.isEmpty() || tag in this) this else this + tag
}

@Composable
private fun ProfileEditor(model: SessionViewModel, id: Long, profile: JSONObject, initialEmoji: String,
                          initialOutfit: String, ideal: Boolean, first: String, second: String, close: () -> Unit) {
    var emoji by rememberSaveable { mutableStateOf(initialEmoji) }
    var outfit by rememberSaveable { mutableStateOf(initialOutfit) }
    var bio by rememberSaveable { mutableStateOf(profile.optString("bio")) }
    var hero by rememberSaveable { mutableStateOf(profile.optString("ideal")) }
    var strengths by rememberSaveable { mutableStateOf(profile.words("strengths")) }
    var growth by rememberSaveable { mutableStateOf(profile.words("growth")) }
    var strengthInput by rememberSaveable { mutableStateOf("") }
    var growthInput by rememberSaveable { mutableStateOf("") }
    var discard by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val allStrengths = strengths.including(strengthInput)
    val allGrowth = growth.including(growthInput)
    val tooMany = allStrengths.size > MAX_TRAITS || allGrowth.size > MAX_TRAITS
    GardenSheet("编辑画像", close, canDismiss = {
        if (saving) false else {
            discard = emoji != initialEmoji || outfit != initialOutfit ||
                bio != profile.optString("bio") || hero != profile.optString("ideal") ||
                strengths != profile.words("strengths") || growth != profile.words("growth") ||
                strengthInput.isNotBlank() || growthInput.isNotBlank()
            !discard
        }
    }) {
        Box(Modifier.fillMaxWidth().height(139.dp).clip(RoundedCornerShape(22.dp)), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.valley), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Avatar(emoji, outfit, Modifier.size(120.dp))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            faces.forEach {
                Text(it, Modifier.clip(CircleShape).background(if (emoji == it) Blush else Milk)
                    .clickable(enabled = !saving) { emoji = it }.padding(9.dp), fontSize = 27.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            fabrics.forEach { (name, tint) ->
                Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = !saving) { outfit = name }.padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(31.dp).background(tint, CircleShape), contentAlignment = Alignment.Center) {
                        if (name == outfit) Icon(Icons.Outlined.Check, "当前衣裳", tint = Color.White)
                    }
                    Text(name, fontSize = 12.sp, color = Quiet)
                }
            }
        }
        SheetInput(bio, when { ideal -> "我最想成为的样子"; id == 0L -> "最近的我与我的感受"; else -> "我眼中的你" },
            3000, 2, enabled = !saving) { bio = it }
        SheetInput(hero, when { ideal -> "喜欢的明星或榜样"; id == 0L -> "此刻我需要"; else -> "我想记住的小事" },
            2000, enabled = !saving) { hero = it }
        Traits(first, strengths, listOf("真诚","自律","有幽默感","温柔","勇敢","好奇","善于倾听","有创造力"),
            strengthInput, { strengthInput = it }, enabled = !saving) { strengths = it }
        Traits(second, growth, listOf("少些内耗","好好休息","先听再说","表达需要","慢一点","多点耐心"),
            growthInput, { growthInput = it }, enabled = !saving) { growth = it }
        if (tooMany) Text("每组最多 $MAX_TRAITS 个标签，请先取消一个已选标签或清空输入框。", color = Rose)
        if (error.isNotEmpty()) Text(error, color = Rose)
        Button(onClick = {
            if (saving) return@Button
            error = ""
            saving = true
            scope.launch {
                try {
                    val body = JSONObject().put("emoji", emoji).put("outfit", outfit)
                        .put("bio", bio).put("ideal", hero).put("strengths", JSONArray(allStrengths))
                        .put("growth", JSONArray(allGrowth))
                    model.updatePortrait(id, body)
                    close()
                } catch (e: IOException) {
                    error = e.message ?: "保存失败，请稍后重试"
                } finally { saving = false }
            }
        }, enabled = !saving && !tooMany, modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Text(if (saving) "保存中…" else "保存画像")
        }
        if (discard) AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("放弃这次修改？") },
            text = { Text("画像和标签还没有保存。") },
            confirmButton = { TextButton(onClick = close) { Text("放弃修改", color = Rose) } },
            dismissButton = { TextButton({ discard = false }) { Text("继续编辑") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Traits(title: String, selected: List<String>, options: List<String>, input: String,
                   onInput: (String) -> Unit, enabled: Boolean, change: (List<String>) -> Unit) {
    Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (options + selected).distinct().forEach { tag ->
            val on = tag in selected
            FilterChip(on, { change(if (on) selected - tag else selected + tag) }, { Text(tag) },
                enabled = enabled && (on || selected.size < MAX_TRAITS), shape = CircleShape)
        }
    }
    OutlinedTextField(input, { if (it.length <= 80) onInput(it) }, Modifier.fillMaxWidth(), enabled = enabled,
        shape = RoundedCornerShape(16.dp), singleLine = true, placeholder = { Text("自定义标签") },
        trailingIcon = { TextButton({
            change(selected.including(input))
            onInput("")
        }, enabled = enabled && input.isNotBlank() && selected.size < MAX_TRAITS) { Text("添加") } })
}
