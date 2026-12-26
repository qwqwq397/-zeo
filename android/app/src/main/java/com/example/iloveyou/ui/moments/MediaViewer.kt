package com.example.iloveyou.ui.moments

import android.graphics.Bitmap
import android.graphics.Paint
import android.media.MediaPlayer
import android.os.Build
import android.widget.VideoView
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.exp
import kotlin.math.min

private const val MESH = 36

// A single-image relief, not stereo reconstruction. Brighter surfaces near the
// focal point rise off the paper; a soft edge taper keeps the frame stationary.
private fun relief(image: Bitmap, focus: Offset): FloatArray {
    val small = Bitmap.createScaledBitmap(image, MESH + 1, MESH + 1, true)
    val heightMap = FloatArray((MESH + 1) * (MESH + 1))
    for (i in heightMap.indices) {
        val col = i % (MESH + 1)
        val row = i / (MESH + 1)
        val x = col.toFloat() / MESH
        val y = row.toFloat() / MESH
        val pixel = small.getPixel(col, row)
        val light = ((pixel shr 16 and 255) + 2 * (pixel shr 8 and 255) + (pixel and 255)) / 1020f
        val dx = x - focus.x
        val dy = y - focus.y
        val portrait = exp(-9f * (dx * dx + dy * dy))
        val edge = 16f * x * (1f - x) * y * (1f - y)
        heightMap[i] = edge * (portrait * .72f + light * .28f)
    }
    if (small !== image) small.recycle()
    return heightMap
}

@Composable
internal fun PhotoStage(
    image: Bitmap,
    depth: Boolean,
    modifier: Modifier = Modifier,
    zoom: Boolean = false,
    place: ((Offset) -> Unit)? = null
) {
    val handleTap by rememberUpdatedState(place)
    var angle by remember { mutableStateOf(Offset.Zero) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var magnification by remember { mutableFloatStateOf(1f) }
    var focus by remember { mutableStateOf(Offset(.5f, .46f)) }
    val tiltX by animateFloatAsState(angle.x, spring(stiffness = Spring.StiffnessLow), label = "水平")
    val tiltY by animateFloatAsState(angle.y, spring(stiffness = Spring.StiffnessLow), label = "纵向")
    val tap = Modifier.pointerInput(depth, place != null) {
        if (place != null || depth) detectTapGestures { p ->
            val point = Offset(p.x / size.width, p.y / size.height)
            if (place != null) handleTap?.invoke(point) else focus = point
        }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val aspect = image.width.toFloat() / image.height
        val area = Modifier.width(minOf(maxWidth, maxHeight * aspect)).aspectRatio(aspect).then(tap)
        if (depth) {
            val depthMap = remember(image, focus) { relief(image, focus) }
            val points = remember { FloatArray(depthMap.size * 2) }
            val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
            Canvas(area
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = { angle = Offset.Zero },
                        onDragCancel = { angle = Offset.Zero }
                    ) { change, _ ->
                        change.consume()
                        angle = Offset(
                            (change.position.x * 2f / size.width - 1).coerceIn(-1f, 1f),
                            (change.position.y * 2f / size.height - 1).coerceIn(-1f, 1f)
                        )
                    }
                }
                .graphicsLayer {
                    cameraDistance = 12 * density
                    rotationY = tiltX * 16
                    rotationX = -tiltY * 13
                    scaleX = .94f
                    scaleY = .94f
                    shape = RoundedCornerShape(14.dp)
                    clip = true
                    shadowElevation = 10.dp.toPx()
                }
            ) {
                val shift = min(size.width, size.height) * .065f
                for (i in depthMap.indices) {
                    val projected = depthMap[i] * shift
                    points[2*i] = (i % (MESH + 1)) * size.width / MESH + projected * tiltX
                    points[2*i + 1] = (i / (MESH + 1)) * size.height / MESH + projected * tiltY
                }
                drawIntoCanvas {
                    it.nativeCanvas.drawBitmapMesh(image, MESH, MESH, points, 0, null, 0, paint)
                }
            }
        } else {
            val gesture = if (zoom) Modifier.pointerInput(Unit) {
                detectTransformGestures { _, delta, scale, _ ->
                    magnification = (magnification * scale).coerceIn(1f, 5f)
                    val maxX = size.width * (magnification - 1) / 2
                    val maxY = size.height * (magnification - 1) / 2
                    pan = Offset((pan.x + delta.x).coerceIn(-maxX, maxX),
                        (pan.y + delta.y).coerceIn(-maxY, maxY))
                }
            }.pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    magnification = if (magnification > 1f) 1f else 2f
                    pan = Offset.Zero
                })
            } else Modifier
            Image(image.asImageBitmap(), "照片", area.then(gesture).graphicsLayer {
                translationX = pan.x
                translationY = pan.y
                scaleX = magnification
                scaleY = magnification
            }, contentScale = ContentScale.Fit)
        }
    }
}

internal data class MediaFile(val file: File, val video: Boolean, val depth: Boolean = false)

@Composable
internal fun Viewer(media: MediaFile, onClose: () -> Unit) {
    var depth by rememberSaveable { mutableStateOf(media.depth) }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    if (!media.video) LaunchedEffect(media) {
        photo = withContext(Dispatchers.IO) { runCatching { decodePhoto(media.file, 2048) }.getOrNull() }
        failed = photo == null
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        Column(Modifier.fillMaxSize().background(Color(0xFF1B161A)).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, "关闭", tint = Color.White) }
                Spacer(Modifier.weight(1f))
                if (!media.video) TextButton(
                    onClick = { depth = !depth },
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = if (depth) Color.White else Color.White.copy(.14f),
                        contentColor = if (depth) Color.Black else Color.White
                    )
                ) {
                    Icon(Icons.Default.Layers, null, Modifier.size(17.dp))
                    Text("  3D 景深")
                }
            }
            if (media.video) Player(media.file)
            else {
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(0.dp)),
                    contentAlignment = Alignment.Center) {
                    if (failed) Text("读取失败，请重新打开", color = Color.White)
                    else photo?.let {
                        PhotoStage(it, depth, Modifier.fillMaxSize(), zoom = true)
                    } ?: CircularProgressIndicator(color = Color.White)
                }
                Text(if (depth) "轻点选择焦点 · 拖动感受景深" else "双指缩放 · 双击放大或还原",
                    Modifier.align(Alignment.CenterHorizontally).padding(24.dp),
                    fontSize = 13.sp, color = Color.White.copy(.8f))
            }
        }
    }
}

@Composable
private fun ColumnScope.Player(file: File) {
    var video by remember { mutableStateOf<VideoView?>(null) }
    var decoder by remember { mutableStateOf<MediaPlayer?>(null) }
    var ratio by remember { mutableFloatStateOf(1f) }
    var position by rememberSaveable { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(1) }
    var ready by remember { mutableStateOf(false) }
    var playing by rememberSaveable { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var seeking by remember { mutableStateOf(false) }
    fun seek(ms: Int) {
        val target = ms.coerceIn(0, duration - 1)
        val active = decoder
        if (Build.VERSION.SDK_INT >= 26 && active != null) {
            active.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST)
        } else video?.seekTo(target)
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                if (ready && !seeking) video?.currentPosition?.takeIf { it >= 0 }?.let { position = it }
                playing = false
                video?.pause()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            decoder = null
            video?.stopPlayback()
        }
    }
    LaunchedEffect(ready, playing, seeking) {
        if (!ready) return@LaunchedEffect
        if (playing && !seeking) {
            video?.start()
            while (playing && !seeking) {
                delay(250)
                video?.currentPosition?.takeIf { it >= 0 }?.let { position = it }
            }
        } else video?.pause()
    }
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        if (failed) {
            Text("设备无法播放这段视频", color = Color.White)
        } else {
            AndroidView(
                modifier = Modifier.aspectRatio(ratio),
                factory = { context ->
                    VideoView(context).apply {
                        video = this
                        setOnPreparedListener { player ->
                            decoder = player
                            if (player.videoHeight > 0 && player.videoWidth > 0) {
                                ratio = player.videoWidth.toFloat() / player.videoHeight
                            }
                            duration = player.duration.coerceAtLeast(1)
                            if (position > 0) seek(position)
                            ready = true
                            if (playing) start()
                        }
                        setOnCompletionListener {
                            playing = false
                            position = 0
                            seekTo(0)
                        }
                        setOnErrorListener { _, _, _ ->
                            decoder = null
                            failed = true
                            playing = false
                            ready = false
                            true
                        }
                        setVideoPath(file.path)
                    }
                }
            )
            if (!ready) CircularProgressIndicator(color = Color.White)
        }
    }
    if (!failed) Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IconButton(onClick = { playing = !playing }, enabled = ready,
            modifier = Modifier.background(Color.White.copy(.12f), CircleShape)) {
            Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (playing) "暂停" else "播放", tint = Color.White)
        }
        Slider(
            modifier = Modifier.weight(1f),
            enabled = ready,
            value = position.toFloat().coerceIn(0f, duration.toFloat()),
            valueRange = 0f..duration.toFloat(),
            onValueChange = { seeking = true; position = it.toInt() },
            onValueChangeFinished = { seek(position); seeking = false }
        )
        Text(clipTime(position.toLong()) + " / " + clipTime(duration.toLong()),
            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

