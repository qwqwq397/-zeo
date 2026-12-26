package com.example.iloveyou.ui.plant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.iloveyou.data.repository.Relationship
import com.example.iloveyou.ui.components.PlumBuddy
import com.example.iloveyou.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val stages = listOf("初见", "新枝", "含苞", "花信", "满庭芳")
private val milestones = linkedMapOf(
    "初见" to "遇见一株梅树",
    "执笔" to "留下第一条日常点滴",
    "春信" to "在三个不同的日子记录",
    "和好如初" to "给一次矛盾写下后续",
    "细水长流" to "累计浇水五次",
    "双人花园" to "与另一位用户结成共养",
    "满枝梅" to "用心度达到 80"
)

private class Growth(tree: JSONObject) {
    val care = tree.optInt("care").coerceIn(0, 100)
    val intimacy = tree.optInt("intimacy", 40).coerceIn(0, 100)
    val level = tree.optInt("level", 1).coerceIn(1, 5)
    val buds = tree.optInt("flowers", 8)
    val leaves = tree.optInt("leaves", 6)
    val moss = tree.optInt("moss")
    val watered = tree.optBoolean("watered")
    val reasons = tree.strings("reasons")
    val rewards = tree.strings("rewards")

    private fun JSONObject.strings(name: String): List<String> {
        val values = optJSONArray(name) ?: return emptyList()
        return List(values.length()) { values.optString(it) }
    }
}

@Composable
fun PlantScreen(
    person: Relationship,
    api: com.example.iloveyou.data.repository.GardenApi,
    tree: JSONObject,
    moments: List<JSONObject>,
    onWater: () -> Unit,
    onWrite: () -> Unit,
    onMoments: (Long) -> Unit,
    onCompanion: () -> Unit,
    onLink: () -> Unit,
    onDiscuss: (String) -> Unit,
    night: Boolean, breeze: Boolean, switchNight: () -> Unit,
) {
    key(person.id) {
        val growth = remember(tree) { Growth(tree) }
        val (knots, memories) = remember(moments) {
            moments.partition { it.optString("kind") == "conflict" && it.optString("repair").isBlank() }
        }
        var opened by remember { mutableStateOf<JSONObject?>(null) }
        var original by rememberSaveable(api.userId, person.id) { mutableStateOf<Long?>(null) }
        var playing by rememberSaveable { mutableStateOf(false) }
        if (playing) GrowthStory(api, person, night, breeze) { playing = false }
        var details by rememberSaveable { mutableStateOf(false) }
        var watering by remember { mutableStateOf(false) }
        var celebrated by remember { mutableStateOf(false) }
        LaunchedEffect(growth.watered, watering) {
            if (!watering) return@LaunchedEffect
            if (growth.watered) {
                celebrated = true
                delay(3200)
                celebrated = false
            } else {
                delay(6500)
            }
            watering = false
        }

        Column(
            Modifier.fillMaxSize().background(Paper).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 548.dp).fillMaxWidth()) {
                Landscape(
                    person, growth, night, breeze, celebrated, memories.size, knots.size,
                    switchNight = switchNight, history = { playing = true },
                    onCompanion = onCompanion,
                    read = { needsAttention, i ->
                        opened = (if (needsAttention) knots else memories).getOrNull(i)
                    }
                )
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 7.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TreeStats(growth, details) { details = !details }
                    Actions(growth.watered, watering, {
                        watering = true
                        onWater()
                    }, onWrite, onLink)
                    AnimatedVisibility(visible = details) { CareDetails(growth) }
                    TrophyCase(growth, person.id, tree, night)
                }
            }
        }

        opened?.let { note ->
            MemoryDialog(
                note = note,
                onDismiss = { opened = null },
                onDiscuss = { draft -> opened = null; onDiscuss(draft) },
                onReview = { opened = null; original = note.getLong("id") },
                onRepair = { opened = null; onMoments(note.getLong("id")) }
            )
        }
        original?.let { mid ->
            com.example.iloveyou.ui.moments.MomentDetail(api, person.id, mid) { original = null }
        }
    }
}

@Composable
private fun Landscape(
    person: Relationship,
    growth: Growth,
    night: Boolean,
    breeze: Boolean,
    celebrated: Boolean,
    memories: Int,
    knots: Int,
    switchNight: () -> Unit,
    history: () -> Unit,
    onCompanion: () -> Unit,
    read: (Boolean, Int) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(GARDEN_WIDTH / GARDEN_HEIGHT)) {
        val width = with(LocalDensity.current) { maxWidth.roundToPx() }
        val painting by produceState<GardenPrint?>(
            null, width, night, growth.care, growth.buds, growth.leaves, growth.moss,
        ) {
            value = withContext(Dispatchers.Default) {
                paintGarden(
                    width, night, growth.care, growth.buds, growth.leaves, growth.moss, person.id
                )
            }
        }
        val dark = painting?.night ?: false
        painting?.let {
            GardenMotion(
                it, growth.watered, memories, knots,
                Modifier.matchParentSize(), breeze, read
            )
        }

        Row(
            Modifier.align(Alignment.TopStart).padding(start = 22.dp, top = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stages[growth.level - 1],
                color = if (dark) Paper else Ink,
                fontFamily = BrushFont,
                fontSize = 34.sp,
                lineHeight = 39.sp
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "Lv.${growth.level}", fontSize = 11.sp, lineHeight = 16.sp,
                color = Paper, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(Rose, RoundedCornerShape(5.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        IconButton(onClick = history,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 58.dp, top = 6.dp)) {
            Box(Modifier.size(36.dp).background(Milk.copy(alpha = .87f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.History, "生长回放", tint = Ink, modifier = Modifier.size(22.dp))
            }
        }
        IconButton(
            onClick = switchNight,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 6.dp)
        ) {
            Box(
                Modifier.size(36.dp).background(Milk.copy(alpha = .87f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (dark) Icons.Outlined.WbSunny else Icons.Outlined.DarkMode,
                    if (dark) "切换白昼" else "月下赏梅",
                    modifier = Modifier.size(21.dp),
                    tint = if (dark) Rose else Ink
                )
            }
        }

        val tip = when {
            celebrated -> "喝到水啦！明天再来看看我吧。"
            knots > 0 -> "点亮着的青苔，看看没说完的话。"
            memories > 0 -> "点枝头的光，重读那些小事。"
            growth.watered -> "风来了，碰一碰树枝吧。"
            else -> "给我一滴水，陪你等花开。"
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(start = 15.dp, end = 18.dp, bottom = 4.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = "和梅团聊聊", onClick = onCompanion),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlumBuddy(Modifier.size(56.dp))
            Spacer(Modifier.width(7.dp))
            Row(
                modifier = Modifier.weight(1f).background(Milk.copy(alpha = .93f), RoundedCornerShape(19.dp))
                    .padding(start = 14.dp, top = 11.dp, bottom = 11.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    tip, fontSize = 13.sp, lineHeight = 17.sp, color = Ink,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Filled.ChevronRight, null, Modifier.size(17.dp), tint = Rose)
            }
        }
    }
}

@Composable
private fun TreeStats(growth: Growth, expanded: Boolean, toggle: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Milk)
            .border(1.dp, Rule, shape)
            .clickable(role = Role.Button, onClickLabel = "查看生长详情", onClick = toggle)
            .padding(start = 17.dp, end = 17.dp, top = 14.dp, bottom = 12.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(23.dp)) {
            Box(Modifier.weight(1f)) { Score("用心度", growth.care, Pine, Mint) }
            Box(Modifier.weight(1f)) { Score("亲密度", growth.intimacy, Rose, Blush) }
        }
        Spacer(Modifier.height(13.dp))
        HorizontalDivider(color = Rule, thickness = .7.dp)
        Spacer(Modifier.height(11.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Count(Icons.Outlined.LocalFlorist, Rose, "${growth.buds} 朵")
            Spacer(Modifier.width(16.dp))
            Count(Icons.Outlined.Eco, Pine, "${growth.leaves} 叶")
            Spacer(Modifier.width(16.dp))
            Count(Icons.Outlined.Grain, Quiet, "${growth.moss} 苔")
            Spacer(Modifier.weight(1f))
            Text(if (expanded) "收起" else "生长详情", color = Quiet, fontSize = 12.sp)
            Icon(if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                null, tint = Quiet, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun Score(label: String, amount: Int, color: Color, track: Color) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Spacer(Modifier.weight(1f))
            Text(amount.toString(), color = color, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(7.dp))
        val progress by animateFloatAsState(amount / 100f, label = label)
        Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(track)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(color, CircleShape))
        }
    }
}

@Composable
private fun Count(icon: ImageVector, color: Color, value: String) {
    Icon(icon, null, Modifier.size(17.dp), tint = color)
    Spacer(Modifier.width(4.dp))
    Text(value, color = Ink, fontSize = 13.sp, lineHeight = 16.sp)
}

@Composable
private fun Actions(
    watered: Boolean,
    busy: Boolean,
    onWater: () -> Unit,
    onWrite: () -> Unit,
    onLink: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Action(Icons.Outlined.PeopleAlt, "共养", Ink, Milk, Modifier.weight(.84f), onLink)
        Action(
            if (watered) Icons.Filled.Done else Icons.Filled.WaterDrop,
            if (watered) "已浇水" else if (busy) "浇水中" else "浇水",
            if (watered) Pine else Milk,
            if (watered) Mint else Pine,
            Modifier.weight(1f),
            onWater, enabled = !watered && !busy
        )
        Action(Icons.Outlined.Edit, "记一笔", Milk, Rose, Modifier.weight(1.13f), onWrite)
    }
}

@Composable
private fun Action(
    icon: ImageVector, title: String, textColor: Color, fill: Color,
    modifier: Modifier, click: () -> Unit, enabled: Boolean = true
) {
    Row(
        modifier.heightIn(min = 49.dp).clip(CircleShape).background(fill)
            .border(.7.dp, if (fill == Milk) Rule else Color.Transparent, CircleShape)
            .clickable(role = Role.Button, enabled = enabled, onClick = click),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(19.dp), tint = textColor)
        Spacer(Modifier.width(5.dp))
        Text(title, color = textColor, fontWeight = FontWeight.Medium, fontSize = 14.sp)
    }
}

@Composable
private fun CareDetails(growth: Growth) {
    Column(
        modifier = Modifier.background(Mint.copy(alpha = .8f), RoundedCornerShape(20.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val milestone = if (growth.level < 5) {
            "还差 ${growth.level * 20 - growth.care} 点用心度，迎来「${stages[growth.level]}」"
        } else "花开满庭，也要记得浇水"
        Text(milestone, fontWeight = FontWeight.SemiBold, color = Pine)
        growth.reasons.forEach { Text(it, fontSize = 14.sp, color = Ink) }
        HorizontalDivider(color = Pine.copy(alpha = .16f))
        Text(
            "枝叶随用心度生长。两份画像共 32 点，记录深度 40 点，分日记录 16 点，浇水 12 点。一天的记录深度最多 12 点，同一天重复写下相同文字不会加分。",
            fontSize = 13.sp, color = Ink, lineHeight = 20.sp
        )
        Text(
            "花朵随用心与亲密度绽放。每条没解开的矛盾对应一处苔点，补上和解就能褪去。数字只反映你写下的片段。",
            fontSize = 13.sp, color = Ink, lineHeight = 20.sp
        )
    }
}

@Composable
private fun TrophyCase(growth: Growth, personId: Long, tree: JSONObject, night: Boolean) {
    var card by rememberSaveable { mutableStateOf<String?>(null) }
    card?.let { achievement ->
        PlumCard(personId, tree, night, achievement) { card = null }
    }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.padding(vertical = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("花笺收藏", fontSize = 18.sp, color = Ink, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("已收集 ${growth.rewards.size} / ${milestones.size}", color = Quiet, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        milestones.keys.chunked(4).forEach { names ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                names.forEach { name ->
                    val earned = name in growth.rewards
                    val tint = if (earned) Rose else Quiet
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                            .background(if (earned) Blush else Milk)
                            .clickable(role = Role.Button) { selected = name }.padding(vertical = 11.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (earned) {
                            Text(name.first().toString(), color = tint, fontFamily = BrushFont,
                                fontSize = 24.sp, lineHeight = 30.sp)
                        } else {
                            Icon(Icons.Outlined.Lock, null, Modifier.size(30.dp).padding(6.dp), tint = tint)
                        }
                        Text(name, fontSize = 12.sp, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (names.size < 4) Spacer(Modifier.weight((4 - names.size).toFloat()))
            }
            Spacer(Modifier.height(7.dp))
        }
    }
    selected?.let { name ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(name, fontFamily = BrushFont, fontSize = 32.sp) },
            text = { Text(milestones.getValue(name) + if (name in growth.rewards) " · 已获得" else "") },
            dismissButton = {
                if (name in growth.rewards) TextButton({ selected = null }) { Text("收起") }
            },
            confirmButton = {
                if (name in growth.rewards) Button({ card = name; selected = null }) { Text("制作花笺") }
                else TextButton({ selected = null }) { Text("知道了") }
            }
        )
    }
}

@Composable
private fun MemoryDialog(
    note: JSONObject, onDismiss: () -> Unit, onReview: () -> Unit,
    onRepair: () -> Unit, onDiscuss: (String) -> Unit
) {
    val isKnot = note.optString("kind") == "conflict" && note.optString("repair").isBlank()
    val date = com.example.iloveyou.ui.moments.momentTime(note.optString("created_at")).take(10).replace(".", " · ")
    val preview = note.optString("text").ifBlank {
        if (note.optString("media_type") == "video") "那天拍下的一小段时光" else "一张珍藏的照片"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isKnot) "苔下的心结" else "花间小记", fontFamily = BrushFont, fontSize = 30.sp)
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(date, fontSize = 12.sp, color = Quiet)
                Text(preview, maxLines = 8, overflow = TextOverflow.Ellipsis, color = Ink)
                if (isKnot) TextButton(onClick = onRepair) { Text("去写后续") }
                if (isKnot && note.optString("text").isNotBlank()) {
                    TextButton(onClick = {
                        val quote = preview.take(1800)
                        onDiscuss("我写下了一件还没有想通的事。\n「$quote」\n我该怎么说出自己的感受，又不把它变成指责？")
                    }) {
                        Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(17.dp))
                        Text("  请梅团帮我想想", fontSize = 14.sp)
                    }
                }
                note.optString("repair").takeIf { it.isNotBlank() }?.let { Text("后来  ·  $it", color = Pine) }
            }
        },
        confirmButton = { TextButton(onClick = onReview) { Text("回看原帖") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("收起") } }
    )
}
