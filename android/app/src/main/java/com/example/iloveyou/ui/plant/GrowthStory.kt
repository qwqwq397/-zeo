package com.example.iloveyou.ui.plant

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.Relationship
import com.example.iloveyou.data.repository.rows
import com.example.iloveyou.ui.components.PaperBars
import com.example.iloveyou.ui.theme.*
import java.io.IOException
import kotlinx.coroutines.*
import org.json.JSONObject
import kotlin.math.roundToInt

private class Chapter(val page: JSONObject, val art: GardenPrint)

@Composable
internal fun GrowthStory(
    api: GardenApi, person: Relationship, night: Boolean, breeze: Boolean, close: () -> Unit
) {
    var pages by remember { mutableStateOf(emptyList<JSONObject>()) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var playing by rememberSaveable { mutableStateOf(true) }
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(person.id, attempt) {
        error = ""
        try {
            pages = api.get("garden/${person.id}/history").rows()
            index = index.coerceIn(0, pages.lastIndex.coerceAtLeast(0))
            if (pages.isEmpty()) error = "还没有生长记录"
        } catch (e: IOException) {
            error = e.message ?: "暂时无法加载"
        }
    }
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        PaperBars()
        Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(Icons.Outlined.Close, "关闭回放") }
                Text("生长回放", Modifier.weight(1f), fontFamily = BrushFont, fontSize = 26.sp)
                if (pages.isNotEmpty()) Text("${index + 1}  /  ${pages.size}", Modifier.padding(end = 14.dp),
                    color = Pine, fontWeight = FontWeight.Medium)
            }
            val page = pages.getOrNull(index)
            if (page == null) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (error.isBlank()) CircularProgressIndicator()
                    else TextButton({ attempt++ }) { Text("$error · 重试") }
                }
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val width = with(LocalDensity.current) { maxWidth.roundToPx().coerceIn(320, 950) }
                    val rendered by produceState<Chapter?>(null, page, width) {
                        val tree = page.getJSONObject("tree")
                        val art = withContext(Dispatchers.Default) {
                            paintGarden(width, night, tree.getInt("care"), tree.getInt("flowers"),
                                tree.getInt("leaves"), tree.getInt("moss"), person.id)
                        }
                        value = Chapter(page, art)
                    }
                    LaunchedEffect(rendered, playing, index) {
                        if (playing && rendered?.page === page) {
                            if (index == pages.lastIndex) playing = false
                            else {
                                delay(2450)
                                index++
                            }
                        }
                    }
                    val scene = rendered
                    if (scene == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Crossfade(scene, animationSpec = tween(if (breeze) 540 else 0), label = "梅花日历") { chapter ->
                            Box(Modifier.widthIn(max = 470.dp).fillMaxWidth().aspectRatio(GARDEN_WIDTH / GARDEN_HEIGHT)) {
                                GardenMotion(chapter.art, false, 0, 0, Modifier.matchParentSize(), breeze) { _, _ -> }
                                Text(chapter.page.optString("date").ifEmpty { "我爱你 · 梅间" },
                                    Modifier.align(Alignment.TopStart).padding(20.dp),
                                    fontFamily = BrushFont, fontSize = 24.sp, color = if (night) Paper else Ink)
                            }
                        }
                        val row = scene.page
                        val tree = row.getJSONObject("tree")
                        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(row.optString("title"), color = Ink, fontFamily = BrushFont, fontSize = 27.sp)
                            Text(row.optString("text"), color = Quiet, lineHeight = 23.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.fillMaxWidth().background(Milk, RoundedCornerShape(15.dp))
                                .padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                                for ((name, key) in listOf("用心" to "care", "亲密" to "intimacy", "花" to "flowers", "苔" to "moss")) {
                                    Text("$name ${tree.optInt(key)}", color = if (key == "flowers") Rose else Pine, fontSize = 14.sp)
                                }
                            }
                        }
                    }
                }
                if (pages.size > 1) Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledIconButton(onClick = {
                        if (index == pages.lastIndex) { index = 0; playing = true }
                        else playing = !playing
                    }, modifier = Modifier.size(46.dp)) {
                        when {
                            index == pages.lastIndex -> Icon(Icons.Filled.Replay, "再看一遍")
                            playing -> Icon(Icons.Filled.Pause, "暂停")
                            else -> Icon(Icons.Filled.PlayArrow, "继续")
                        }
                    }
                    Slider(index.toFloat(), onValueChange = {
                        playing = false
                        index = it.roundToInt()
                    }, steps = pages.size - 2, valueRange = 0f..pages.lastIndex.toFloat(),
                        modifier = Modifier.weight(1f))
                }
                Text("按记录日期回看，使用当前画像和和解状态。", Modifier.padding(12.dp), fontSize = 12.sp, color = Quiet)
            }
        }
    }
}
