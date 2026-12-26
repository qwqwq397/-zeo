package com.example.iloveyou.ui.me

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.iloveyou.ui.theme.*
import kotlin.math.roundToInt
import kotlinx.serialization.encodeToString

// The draft belongs to the fitting session. Applying is a single undoable wardrobe action.
@Composable
internal fun StudioWindow(
    title: String, accept: String, changed: Boolean, close: () -> Unit, undo: () -> Unit,
    apply: () -> Unit, preview: @Composable (Modifier) -> Unit, controls: @Composable (Modifier) -> Unit
) {
    var confirmExit by remember { mutableStateOf(false) }
    fun back() { if (changed) confirmExit = true else close() }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        Surface(Modifier.fillMaxSize(), color = Paper) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::back) { Icon(Icons.Outlined.Close, "关闭$title") }
                    Text(title, Modifier.weight(1f), color = Ink, fontFamily = BrushFont,
                        fontSize = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(undo, enabled = changed) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, "撤销本次调整")
                    }
                    Button(apply, contentPadding = PaddingValues(horizontal = 13.dp, vertical = 9.dp)) {
                        Text(accept, fontSize = 14.sp)
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
                    if (maxWidth > maxHeight || maxWidth >= 700.dp) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            preview(Modifier.weight(1f).fillMaxHeight().padding(bottom = 12.dp))
                            controls(Modifier.weight(1.22f).fillMaxHeight())
                        }
                    } else {
                        val h = (maxHeight * .38f).coerceAtMost(372.dp)
                        Column(Modifier.fillMaxSize()) {
                            preview(Modifier.fillMaxWidth().height(h))
                            controls(Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                }
            }
        }
        if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false },
            title = { Text("放弃这次调整？") },
            confirmButton = { TextButton(close) { Text("放弃调整") } },
            dismissButton = { TextButton({ confirmExit = false }) { Text("继续修改") } })
    }
}

private val studioHistory = Saver<List<Look>, String>(
    save = { frameJson.encodeToString(it) }, restore = { frameJson.decodeFromString<List<Look>>(it) }
)

@Composable
internal fun FaceStudio(initial: Look, close: () -> Unit, apply: (Look) -> Unit) {
    var past by rememberSaveable(stateSaver = studioHistory) { mutableStateOf(listOf(initial)) }
    var live by remember { mutableStateOf<Look?>(null) }
    val look = live ?: past.last()
    var section by rememberSaveable { mutableIntStateOf(0) }
    var compare by rememberSaveable { mutableStateOf(false) }
    val hasPhoto = initial.locks != null || initial.fine != null || initial.skinRgb != null
    fun commit(next: Look) {
        if (past.last() != next) past = past.takeLast(24) + next
        live = null
    }
    StudioWindow(
        title = "精细捏脸", accept = "用这个模样", changed = look != initial, close = close,
        undo = { if (live != null) live = null else if (past.size > 1) past = past.dropLast(1) },
        apply = { apply(look) },
        preview = { modifier ->
            Box(modifier.clip(RoundedCornerShape(24.dp)).background(Blush)) {
                if (compare) {
                    Row(Modifier.matchParentSize()) {
                        StudyPanel(if (hasPhoto) initial.basicFeatures() else initial,
                            if (hasPhoto) "基础部件" else "调整前", Modifier.weight(1f).fillMaxHeight())
                        StudyPanel(look, "当前模样", Modifier.weight(1f).fillMaxHeight().background(Mint))
                    }
                } else {
                    HeadStudy(look, Modifier.matchParentSize().padding(top = 4.dp))
                }
                TextButton(onClick = { compare = !compare }, modifier = Modifier.align(Alignment.TopEnd)
                    .padding(8.dp).background(Milk, CircleShape).heightIn(min = 37.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                    Icon(Icons.Outlined.Compare, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (compare) "单人" else "对照", fontSize = 13.sp)
                }
            }
        }
    ) { modifier ->
        val names = listOf("脸型", "眼睛", "眉毛", "鼻口") + if (look.locks == null) emptyList() else listOf("头发")
        Column(modifier) {
            Row(Modifier.fillMaxWidth().selectableGroup().padding(top = 14.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                names.forEachIndexed { index, label ->
                    val current = section == index
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .background(if (current) Rose else Milk)
                        .selectable(current, role = Role.Tab) { section = index }
                        .heightIn(min = 43.dp), contentAlignment = Alignment.Center) {
                        Text(label, color = if (current) Milk else Ink, fontSize = 15.sp,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
            key(section) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 18.dp)) {
                    val face = look.fine ?: FineFace()
                    val original = initial.fine ?: FineFace()
                    val finish = { live?.let(::commit); Unit }
                    val locks = look.locks
                    if (section == 4 && locks != null) {
                        HairStudio(locks, requireNotNull(initial.locks), finish) { next ->
                            live = look.copy(locks = next)
                        }
                    } else {
                        val sliders = faceSliders[section]
                        sliders.forEach { axis ->
                            Adjustment(axis.title, axis.key, axis.read(face), axis.read(original),
                                axis.low, axis.high, -100, finish) { n ->
                                val new = axis.replace(face, n)
                                live = look.copy(fine = new.takeUnless { initial.fine == null && it == FineFace() })
                            }
                        }
                    }
                    TextButton({ commit(initial) }, Modifier.align(Alignment.CenterHorizontally),
                        enabled = look != initial) { Text("恢复进来时的模样") }
                }
            }
        }
    }
}

@Composable
private fun StudyPanel(look: Look, title: String, modifier: Modifier) {
    Column(modifier.padding(top = 31.dp, bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        HeadStudy(look, Modifier.fillMaxWidth().weight(1f))
        Text(title, fontSize = 14.sp, color = Ink, fontWeight = FontWeight.Medium)
    }
}

internal data class FaceAxis(
    val key: String, val title: String, val low: String, val high: String,
    val read: (FineFace) -> Int, val replace: (FineFace, Int) -> FineFace
)

internal val faceSliders = listOf(
    listOf(
        FaceAxis("faceWidth","脸宽","窄","宽", FineFace::faceWidth) { f, n -> f.copy(faceWidth = n) },
        FaceAxis("jaw","下颌","收窄","宽阔", FineFace::jaw) { f, n -> f.copy(jaw = n) },
        FaceAxis("chin","下巴","短","长", FineFace::chin) { f, n -> f.copy(chin = n) }
    ),
    listOf(
        FaceAxis("eyeSize","眼睛大小","小","大", FineFace::eyeSize) { f, n -> f.copy(eyeSize = n) },
        FaceAxis("eyeOpen","眼睛开合","细长","圆润", FineFace::eyeOpen) { f, n -> f.copy(eyeOpen = n) },
        FaceAxis("eyeGap","眼距","近","远", FineFace::eyeGap) { f, n -> f.copy(eyeGap = n) },
        FaceAxis("eyeTilt","眼尾","向下","上扬", FineFace::eyeTilt) { f, n -> f.copy(eyeTilt = n) }
    ),
    listOf(
        FaceAxis("browHeight","眉毛高度","低","高", FineFace::browHeight) { f, n -> f.copy(browHeight = n) },
        FaceAxis("browTilt","眉尾","向下","上扬", FineFace::browTilt) { f, n -> f.copy(browTilt = n) }
    ),
    listOf(
        FaceAxis("noseWidth","鼻翼","窄","宽", FineFace::noseWidth) { f, n -> f.copy(noseWidth = n) },
        FaceAxis("noseLength","鼻子长度","短","长", FineFace::noseLength) { f, n -> f.copy(noseLength = n) },
        FaceAxis("mouthWidth","嘴宽","窄","宽", FineFace::mouthWidth) { f, n -> f.copy(mouthWidth = n) },
        FaceAxis("lip","下唇","薄","厚", FineFace::lip) { f, n -> f.copy(lip = n) }
    )
)

@Composable
private fun Adjustment(
    label: String, key: String, value: Int, origin: Int, low: String, high: String, min: Int,
    finish: () -> Unit, update: (Int) -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text(value.toString(), Modifier.padding(start = 9.dp).background(Mint, CircleShape)
            .padding(horizontal = 9.dp, vertical = 2.dp), color = Pine, fontSize = 13.sp)
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { update(origin); finish() }, enabled = value != origin,
            modifier = Modifier.testTag("reset_$key")) { Text("复位", fontSize = 13.sp) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(low, fontSize = 13.sp, color = Quiet)
        Slider(value.toFloat(), { update(it.roundToInt()) },
            Modifier.weight(1f).padding(horizontal = 9.dp).testTag("fine_$key")
                .semantics { contentDescription = label },
            valueRange = min.toFloat()..100f, onValueChangeFinished = finish)
        Text(high, fontSize = 13.sp, color = Quiet)
    }
}

@Composable
private fun HairStudio(shape: HairShape, original: HairShape, finish: () -> Unit, update: (HairShape) -> Unit) {
    var row by rememberSaveable { mutableIntStateOf(0) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("发顶", "左侧", "右侧", "发际线").forEachIndexed { index, label ->
            FilterChip(row == index, { row = index }, { Text(label) })
        }
    }
    if (row == 0) {
        Adjustment("发顶高度", "crown", shape.crown, original.crown, "贴合", "蓬松", 0, finish) {
            update(shape.copy(crown = it))
        }
    } else {
        fun values(s: HairShape) = when (row) { 1 -> s.left; 2 -> s.right; else -> s.fringe }
        val points = values(shape)
        val names = if (row == 3) listOf("左额角", "左侧", "左中", "额心", "右中", "右侧", "右额角")
            else listOf("太阳穴", "耳上", "耳中", "耳下", "下巴", "颈侧", "肩上", "肩下")
        points.forEachIndexed { index, current ->
            Adjustment(names[index], "hair_${row}_$index", current, values(original)[index],
                if (row == 3) "露额" else "收窄", if (row == 3) "盖额" else "加宽", 0, finish) { n ->
                val next = points.toMutableList().apply { set(index, n) }
                update(when (row) {
                    1 -> shape.copy(left = next)
                    2 -> shape.copy(right = next)
                    else -> shape.copy(fringe = next)
                })
            }
        }
    }
}
