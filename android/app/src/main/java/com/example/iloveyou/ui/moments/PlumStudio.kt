package com.example.iloveyou.ui.moments

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.Relationship
import com.example.iloveyou.ui.components.PaperBars
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.viewmodel.SessionViewModel
import org.json.JSONObject

private tailrec fun Context.hostActivity(): ComponentActivity = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.hostActivity()
    else -> error("无法打开指尖开梅")
}

@Composable
internal fun PlumStudio(
    api: GardenApi, person: Relationship, notes: List<JSONObject>, video: JSONObject, close: () -> Unit
) = key(api, person.id, video.getLong("id")) {
    val activity = LocalContext.current.hostActivity()
    val owner = remember(activity) { ViewModelProvider(activity)[PlumOwner::class.java] }
    val session = remember { owner.open(activity, api, person, video) }
    // Use the active login, never a mutable user name or a relationship label.
    val canPresent = if (BuildConfig.BUILD_TYPE == "pai" || BuildConfig.BUILD_TYPE == "beta") {
        val login = remember(activity) { ViewModelProvider(activity)[SessionViewModel::class.java] }
        login.isDemo && login.account?.id == api.userId && login.gardenApi === api
    } else false
    val save = rememberLauncherForActivityResult(CreateDocument("video/mp4")) { uri ->
        if (uri != null) session.save(uri)
    }
    var exiting by remember { mutableStateOf(false) }
    var foreground by remember { mutableStateOf(true) }
    DisposableEffect(activity, session) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> session.playing = false
                Lifecycle.Event.ON_STOP -> {
                    foreground = false
                    session.playing = false
                }
                Lifecycle.Event.ON_START -> {
                    if (!foreground) {
                        if (session.manifest != null) session.verify() else session.queryRevision++
                    }
                    foreground = true
                }
                else -> Unit
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            if (!activity.isChangingConfigurations) owner.release(session)
        }
    }
    LaunchedEffect(session.manifest, foreground) {
        if (foreground && session.manifest != null) session.monitor()
    }

    fun leave() {
        if (session.busy?.cancellable == false) return
        if (session.expanded) {
            session.expanded = false
        } else if (session.busy != null || session.manifest != null) {
            session.playing = false
            exiting = true
        } else close()
    }
    Dialog(onDismissRequest = ::leave, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = if (canPresent) SecureFlagPolicy.Inherit else SecureFlagPolicy.SecureOn
    )) {
        PaperBars()
        Surface(Modifier.fillMaxSize(), color = Paper) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                val film = session.manifest
                val progress = session.busy
                Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (film != null && progress == null && !session.expanded) {
                        IconButton({ session.playing = false; exiting = true }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "重选回忆")
                        }
                    } else IconButton(::leave) { Icon(Icons.Outlined.Close, "关闭指尖开梅") }
                    Text("指尖开梅", fontFamily = BrushFont, fontSize = 26.sp)
                    Text("  ·  ${person.name}", Modifier.weight(1f), color = Quiet, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (film != null && progress == null) {
                        IconButton({ session.expanded = !session.expanded }) {
                            Icon(if (session.expanded) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                                if (session.expanded) "退出全屏" else "全屏预览", tint = Pine)
                        }
                        if (!session.expanded) IconButton(::leave) { Icon(Icons.Outlined.Close, "关闭指尖开梅") }
                    } else Text("${session.picks.size} / 30", Modifier.padding(end = 14.dp), color = Pine)
                }
                if (session.message.isNotBlank()) {
                    Row(Modifier.fillMaxWidth().background(Mint).padding(start = 15.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(session.message, Modifier.weight(1f), color = Pine, fontSize = 13.sp)
                        IconButton({ session.message = "" }) { Icon(Icons.Outlined.Close, "收起消息", tint = Pine) }
                    }
                }
                when {
                    !foreground -> Unit
                    progress != null -> PlumWaiting(progress, session::backToPicks)
                    session.unavailable -> TextButton(close) { Text("返回日常点滴") }
                    session.blocked -> TextButton({ session.verify() }) { Text("重新核对预览权限") }
                    film == null -> PlumSelection(session, notes)
                    session.expanded -> PlumMovie(session, film, Modifier.fillMaxSize().padding(horizontal = 6.dp))
                    else -> PlumEditor(session, film) {
                        session.playing = false
                        save.launch("指尖开梅.mp4")
                    }
                }
            }
        }
        session.failure?.let { error ->
            AlertDialog(onDismissRequest = { session.failure = null },
                title = { Text("暂时没有完成") },
                text = { Text(error.message) },
                confirmButton = { TextButton(error.retry) { Text("重试") } },
                dismissButton = { TextButton({
                    session.failure = null
                    if (session.blocked) session.backToPicks()
                }) { Text(if (session.blocked) "重选回忆" else "返回") } })
        }
        if (exiting) AlertDialog(
            onDismissRequest = { exiting = false },
            title = { Text("离开指尖开梅？") },
            text = { Text("离开会清除临时预览，未保存的调整将丢失。已保存的互动版、原片和另存的视频会保留。") },
            confirmButton = { TextButton({ exiting = false; close() }) { Text("离开") } },
            dismissButton = {
                Row {
                    TextButton({ exiting = false }) { Text("继续") }
                    TextButton({ exiting = false; session.backToPicks() }) { Text("重选回忆") }
                }
            })
        session.detail?.let { id ->
            MomentDetail(api, person.id, id, onUnavailable = { session.removeUnavailable(id) }) {
                session.closeDetail()
            }
        }
    }
}

@Composable
private fun ColumnScope.PlumWaiting(progress: PlumProgress, cancel: () -> Unit) {
    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 34.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.LocalFlorist, null, Modifier.size(58.dp).background(Blush, CircleShape)
            .padding(12.dp), tint = Rose)
        Text(progress.message, Modifier.padding(vertical = 18.dp), color = Ink, fontSize = 17.sp)
        if (progress.percent != null) {
            LinearProgressIndicator(progress = { progress.percent / 100f }, modifier = Modifier.fillMaxWidth())
            Text("${progress.percent}%", Modifier.padding(7.dp), color = Rose)
        } else LinearProgressIndicator(Modifier.fillMaxWidth())
        if (progress.cancellable) {
            Text("临时预览最长保留 24 小时。取消不会删除原帖。", Modifier.padding(vertical = 14.dp),
                color = Quiet, fontSize = 13.sp)
            OutlinedButton(cancel, Modifier.testTag("plumCancel")) { Text("取消并返回选择") }
        }
    }
}
