package com.example.iloveyou.ui.moments

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.GardenHttpError
import com.example.iloveyou.ui.components.PaperBars
import com.example.iloveyou.ui.theme.*
import java.io.File
import org.json.JSONObject

/** Read-only even for an unresolved conflict. A filtered/cached feed is never the source of truth. */
@Composable
internal fun MomentDetail(
    api: GardenApi, rid: Long, mid: Long,
    onUnavailable: (() -> Unit)? = null, allowPortrait: Boolean = true, onClose: () -> Unit
) = key(api, rid, mid) {
    var note by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var viewing by remember { mutableStateOf<MediaFile?>(null) }
    var portrait by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    var active by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    val unavailable by rememberUpdatedState(onUnavailable)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                active = false
                viewing = null
                note = null
            }
            if (event == Lifecycle.Event.ON_START) active = true
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(revision, active) {
        if (!active) return@LaunchedEffect
        note = null
        error = null
        try {
            val result = api.get("relationships/$rid/moments/$mid")
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) note = result
        } catch (e: Exception) {
            if (e is GardenHttpError && e.status == 404) {
                error = "这条点滴已不可用"
                unavailable?.invoke()
            } else error = e.messageForUser("暂时无法读取这条点滴")
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        PaperBars()
        Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Ink) }
                Text("点滴原帖", fontSize = 19.sp, color = Ink, fontWeight = FontWeight.SemiBold)
            }
            val row = note
            if (row == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (error == null) CircularProgressIndicator(color = Pine)
                    else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error.orEmpty(), color = Quiet)
                        TextButton(onClick = { revision++ }) { Text("重新读取", color = Pine) }
                    }
                }
            } else {
                val mood = Mood.entries.firstOrNull { it.key == row.optString("kind") } ?: Mood.Daily
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(mood.icon, null, Modifier.size(20.dp), tint = mood.tint)
                        Text("  " + mood.title, color = mood.tint, fontWeight = FontWeight.Medium)
                        Text(momentTime(row.optString("created_at")), Modifier.padding(start = 16.dp),
                            fontSize = 13.sp, color = Quiet)
                    }
                    if (row.optString("text").isNotBlank()) {
                        Text(row.getString("text"), color = Ink, fontSize = 18.sp, lineHeight = 29.sp)
                    }
                    val mediaId = row.optLong("media_id")
                    if (mediaId > 0) {
                        val folder = rememberMediaDirectory(api, rid)
                        MediaPreview(api, rid, row, File(folder, mediaId.toString())) { viewing = it }
                        if (allowPortrait && row.optString("media_type") == "image") {
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Mint)
                                .clickable { portrait = true }.padding(15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Default.ViewInAr, null, tint = Pine)
                                Text("立体回忆", Modifier.weight(1f), color = Pine,
                                    fontWeight = FontWeight.SemiBold)
                                Icon(Icons.Default.ChevronRight, "打开三维时光档案", tint = Pine)
                            }
                        }
                    }
                    if (row.optString("repair").isNotBlank()) {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                            .background(Color.White).padding(16.dp)) {
                            Text("后来的我们", color = Pine, fontWeight = FontWeight.SemiBold)
                            Text(row.getString("repair"), Modifier.padding(top = 8.dp),
                                color = Ink, fontSize = 16.sp, lineHeight = 25.sp)
                        }
                    }
                }
            }
        }
        viewing?.let { media -> Viewer(media) { viewing = null } }
        if (portrait) PortraitStudio(api, rid, mid) { portrait = false }
    }
}
