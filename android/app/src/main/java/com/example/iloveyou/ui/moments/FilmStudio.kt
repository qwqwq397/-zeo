package com.example.iloveyou.ui.moments

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.example.iloveyou.R
import com.example.iloveyou.data.repository.*
import com.example.iloveyou.ui.components.SheetInput
import com.example.iloveyou.ui.theme.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*
import org.json.*

@Composable
internal fun FilmStudio(api: GardenApi, person: Relationship, notes: List<JSONObject>, close: () -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var title by rememberSaveable { mutableStateOf("我和" + person.name.take(16) + "的小影") }
    var captions by rememberSaveable { mutableStateOf(true) }
    var result by rememberSaveable { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var notice by rememberSaveable { mutableStateOf("") }
    var savingUri by rememberSaveable { mutableStateOf<String?>(null) }
    val saving = savingUri != null
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val save = rememberLauncherForActivityResult(CreateDocument("video/mp4")) { uri ->
        savingUri = uri?.toString()
    }
    LaunchedEffect(savingUri) {
        val uri = savingUri?.let(android.net.Uri::parse) ?: return@LaunchedEffect
        val file = result
        try {
            withContext(Dispatchers.IO) {
                if (file == null || file.length() < 1) throw IOException("临时小影已失效，请重新生成")
                val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                stream.use { output -> file.inputStream().use { it.copyTo(output) } }
            }
            notice = "已保存到你选择的位置"
        } catch (e: Exception) {
            notice = e.messageForUser("保存失败，请选择其他位置")
        }
        savingUri = null
    }
    fun reset() {
        result?.delete()
        result = null
        notice = ""
    }
    fun dismiss() {
        if (saving) return
        reset()
        close()
    }
    fun produce() {
        busy = true
        notice = ""
        scope.launch {
            try {
                val body = JSONObject().put("ids", JSONArray(chosen)).put("title", title.trim())
                    .put("captions", captions)
                val temp = withContext(Dispatchers.IO) {
                    val directory = File(context.cacheDir, "story-output").apply { mkdirs() }
                    directory.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86400000 }
                        ?.forEach { it.delete() }
                    File.createTempFile("story-", ".mp4", directory)
                }
                try {
                    api.film(person.id, body, temp)
                } catch (e: Exception) {
                    temp.delete()
                    throw e
                }
                result = temp
                preview = true
            } catch (e: Exception) {
                notice = e.messageForUser("没有完成制作，请稍后重试")
            } finally { busy = false }
        }
    }
    Dialog(onDismissRequest = ::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        com.example.iloveyou.ui.components.PaperBars()
        Surface(Modifier.fillMaxSize(), color = Paper) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::dismiss, enabled = !saving) { Icon(Icons.Outlined.Close, "关闭") }
                    Text("梅间小影", fontFamily = BrushFont, fontSize = 27.sp, modifier = Modifier.weight(1f))
                    Text("已选 ${chosen.size} / 5", Modifier.padding(end = 12.dp), color = Pine)
                }
                val edit = !busy && result == null
                LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(17.dp, 5.dp, 17.dp, 17.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Box(Modifier.fillMaxWidth().height(156.dp).clip(RoundedCornerShape(24.dp))) {
                            Image(painterResource(R.drawable.valley), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                            Text(title.ifBlank { "梅间小影" }, Modifier.align(Alignment.Center).padding(24.dp),
                                fontFamily = BrushFont, fontSize = 27.sp, maxLines = 2)
                        }
                    }
                    if (edit) {
                        item { SheetInput(title, "片名", 24) { title = it } }
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("附上点滴文字", Modifier.weight(1f))
                                Switch(captions, { captions = it })
                            }
                            Text("按点选顺序，把 1–5 条回忆做成无声竖屏短片。", fontSize = 14.sp, color = Quiet)
                        }
                    }
                    val rows = if (edit) notes else chosen.mapNotNull { id -> notes.find { it.optLong("id") == id } }
                    items(rows, key = { it.getLong("id") }) { note ->
                        val id = note.getLong("id")
                        val index = chosen.indexOf(id)
                        val tint = if (index >= 0) Rose else Quiet
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp))
                            .background(if (index >= 0) Blush else Milk)
                            .clickable(enabled = edit) {
                                notice = ""
                                if (index >= 0) chosen = chosen - id
                                else if (chosen.size < 5) chosen = chosen + id
                                else notice = "最多选择五条。再点一次可以取消选择。"
                            }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(29.dp).background(if (index >= 0) Rose else Paper, CircleShape)
                                .border(1.dp, tint, CircleShape), contentAlignment = Alignment.Center) {
                                if (index >= 0) Text((index + 1).toString(), color = Milk, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(momentTime(note.optString("created_at")).take(10), color = tint, fontSize = 12.sp)
                                Text(note.optString("text").ifBlank { if (note.optString("media_type") == "video") "短片" else "照片" },
                                    fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(when (note.optString("media_type")) {
                                "video" -> Icons.Outlined.Movie
                                "image" -> Icons.Outlined.Photo
                                else -> Icons.AutoMirrored.Outlined.Notes
                            }, null, tint = tint)
                        }
                    }
                }
                if (notice.isNotEmpty()) Text(notice, Modifier.padding(horizontal = 20.dp), color = Rose)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (result == null) {
                        Button(::produce, Modifier.weight(1f).height(50.dp), enabled = !busy && chosen.isNotEmpty()) {
                            Text(if (busy) "正在制作小影…" else "生成小影")
                        }
                    } else {
                        TextButton(::reset, enabled = !saving) { Text("重选") }
                        OutlinedButton({ preview = true }, Modifier.weight(1f), enabled = !saving) { Text("播放") }
                        Button({ save.launch("梅间小影.mp4") }, Modifier.weight(1.3f), enabled = !saving) { Text("保存视频") }
                    }
                }
            }
        }
    }
    if (preview) result?.let { Viewer(MediaFile(it, video = true)) { preview = false } }
}
