package com.example.iloveyou.ui.moments

import android.graphics.Bitmap
import android.graphics.Canvas as FilmCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import com.example.iloveyou.ui.theme.*
import java.io.File
import kotlinx.coroutines.isActive
import kotlin.math.*

private class PlumPlayback(
    val session: PlumSession, val file: File, val offset: Int, val duration: Int
) : TextureView.SurfaceTextureListener {
    private var media: MediaPlayer? = null
    var ready by mutableStateOf(false)
    var hasFrame by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
    private var seeking = false
    private var desired: Int? = null

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) {
        release()
        try {
            MediaPlayer().also { player ->
                media = player
                val surface = Surface(texture)
                try { player.setSurface(surface) } finally { surface.release() }
                player.setOnPreparedListener {
                    if (media === it) {
                        ready = true
                        seek(session.playhead)
                    }
                }
                player.setOnSeekCompleteListener {
                    if (media !== it) return@setOnSeekCompleteListener
                    seeking = false
                    val next = desired
                    desired = null
                    if (next != null) seek(next)
                    else if (session.playing) start()
                }
                player.setOnCompletionListener {
                    // A completion for the old position can arrive after a paused seek.
                    if (media === it && session.playing && !seeking) {
                        session.playing = false
                        session.playhead = duration
                    }
                }
                player.setOnErrorListener { source, _, _ ->
                    if (media === source) fail()
                    true
                }
                player.setDataSource(file.path)
                player.prepareAsync()
            }
        } catch (_: Exception) { fail() }
    }

    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) = Unit
    override fun onSurfaceTextureUpdated(t: SurfaceTexture) {
        // Prepared signals decoder readiness. Only the first TextureView update
        // confirms that a frame is actually visible after opening a linked post.
        if (media != null && !hasFrame) hasFrame = true
    }
    override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
        release()
        return true
    }

    fun release() {
        ready = false
        hasFrame = false
        seeking = false
        desired = null
        media?.release()
        media = null
    }

    private fun fail() {
        session.playing = false
        failed = true
        release()
    }

    fun seek(ms: Int) {
        if (!ready) return
        if (seeking) {
            desired = ms
            return
        }
        val player = media ?: return
        val target = offset + ms.coerceIn(0, duration - 1)
        seeking = true
        if (Build.VERSION.SDK_INT >= 26) player.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST)
        else player.seekTo(target)
    }

    fun start() {
        if (!ready || seeking || !session.playing) return
        val player = media ?: return
        runCatching { player.playbackParams = player.playbackParams.setSpeed(session.speed) }
            .onFailure { session.speed = 1f }
        player.start()
    }

    fun pause() {
        if (ready && media?.isPlaying == true) media?.pause()
    }

    fun onFrame() {
        val player = media ?: return
        if (!ready || !session.playing || seeking || !player.isPlaying) return
        val ms = (player.currentPosition - offset).coerceIn(0, duration)
        session.movePlayhead(ms)
        if (ms >= duration) {
            pause()
            session.playing = false
        }
    }
}

@Composable
internal fun PlumMovie(session: PlumSession, film: PlumManifest, modifier: Modifier) {
    val export = session.output?.takeIf { session.showExport }
    val file = export?.file ?: session.source
    val duration = film.duration
    var attempt by remember(file) { mutableIntStateOf(0) }
    val clock = remember(file, attempt) {
        PlumPlayback(session, file, if (export == null) film.offset else 0, duration)
    }
    DisposableEffect(clock) { onDispose { clock.release() } }
    LaunchedEffect(clock, clock.ready, session.playing, session.speed) {
        if (!clock.ready) return@LaunchedEffect
        if (session.playing) {
            clock.start()
            // Scrolling, pausing, replay and speed changes all use the real media timestamp.
            while (isActive && session.playing) withFrameNanos { clock.onFrame() }
        } else {
            clock.pause()
            snapshotFlow { session.playhead }.collect { clock.seek(it) }
        }
    }
    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF241D22)), contentAlignment = Alignment.Center) {
            // TextureView and touch canvas share the same fitted content rectangle.
            // Letterboxing outside this Box cannot receive a card gesture.
            Box(Modifier.width(minOf(maxWidth, maxHeight * film.aspect)).aspectRatio(film.aspect)
                .clip(RoundedCornerShape(0.dp)).testTag("plumViewport")) {
                key(clock) {
                    AndroidView(factory = { context ->
                        TextureView(context).apply { surfaceTextureListener = clock }
                    }, modifier = Modifier.fillMaxSize())
                }
                if (clock.ready && clock.hasFrame && !session.showOriginal) PlumOverlay(session, film, export)
            }
            if (clock.failed) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("这台设备暂时无法播放", color = Paper)
                    TextButton(onClick = { attempt++ }) { Text("重新播放", color = Blush) }
                }
            } else if (!clock.ready || !clock.hasFrame) CircularProgressIndicator(color = Paper)
        }
        PlumTransport(session, clock)
    }
}

@Composable
private fun PlumTransport(session: PlumSession, clock: PlumPlayback) {
    val atEnd = session.playhead >= clock.duration
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton({
            if (atEnd) {
                session.playhead = 0
                clock.seek(0)
            }
            session.playing = !session.playing
        }, enabled = clock.ready, modifier = Modifier.testTag("plumPlay")) {
            Icon(when {
                session.playing -> Icons.Default.Pause
                atEnd -> Icons.Default.Replay
                else -> Icons.Default.PlayArrow
            }, if (session.playing) "暂停" else if (atEnd) "重播" else "播放", tint = Pine)
        }
        Slider(value = session.playhead.toFloat(), onValueChange = {
            session.playing = false
            session.movePlayhead(it.roundToInt())
        }, valueRange = 0f..clock.duration.toFloat(), enabled = clock.ready,
            modifier = Modifier.weight(1f).testTag("plumPlayhead"))
        Text("${plumTime(session.playhead)} / ${plumTime(clock.duration)}",
            Modifier.padding(start = 7.dp), color = Quiet, fontSize = 11.sp, maxLines = 1)
        TextButton(onClick = {
            session.speed = when (session.speed) { 1f -> .5f; .5f -> 1.5f; else -> 1f }
        }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(46.dp)) {
            Text(if (session.speed == 1f) "1×" else "${session.speed}×", fontSize = 12.sp)
        }
    }
}

@Composable
private fun PlumOverlay(session: PlumSession, film: PlumManifest, export: PlumExport?) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val trail = remember(film) { PlumTrail(film) }
    val starts = remember(session.events) {
        session.events.filter { it.gesture == "reveal" }.map { it.start }.toSet()
    }
    val petals = remember(film, starts) {
        if (film.version >= 2) PlumPetals(film.copy(pulls = film.pulls.filter { it.start in starts })) else null
    }
    val targets = remember(session.picks) { session.picks.associateBy { it.id } }
    val overlay = Modifier.fillMaxSize().pointerInput(session, export, session.picks, film) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val time = session.playhead.coerceAtMost(film.duration - 1)
            val cards = export?.events ?: session.events
            val index = cards.indexOfFirst {
                film.hits(it, time, down.position.x / size.width, down.position.y / size.height)
            }
            if (index < 0) return@awaitEachGesture
            val card = cards[index]
            var moved = false
            var zoom = 1f
            var pan = androidx.compose.ui.geometry.Offset.Zero
            do {
                val event = awaitPointerEvent()
                if (event.changes.any { it.isConsumed }) return@awaitEachGesture
                pan += event.calculatePan()
                zoom *= event.calculateZoom()
                if (!moved && (pan.getDistance() > viewConfiguration.touchSlop ||
                        abs(zoom - 1f) * size.width * card.w > viewConfiguration.touchSlop)) {
                    moved = true
                    if (export == null) {
                        session.playing = false
                        session.playhead = time
                        session.focused = index
                        session.rememberEdit()
                    }
                }
                if (moved && export == null) {
                    session.edit(index, card.transform(pan.x / size.width, pan.y / size.height, zoom))
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
            if (!moved && card in (export?.events ?: session.events)) session.openDetail(card.target)
        }
    }
    Canvas(overlay) {
        if (export != null) return@Canvas
        val ms = session.playhead.coerceAtMost(film.duration - 1)
        val canvas = drawContext.canvas.nativeCanvas
        val width = size.width
        val height = size.height
        val unit = min(width, height)
        val event = session.events.firstOrNull { it.active(ms) }
        if (petals != null) {
            petals.draw(canvas, ms, width, height, event)
            if (event != null) {
                val pick = targets[event.target] ?: return@Canvas
                canvas.unfold(paint, film.pose(event, ms), event, session.photo(event.target),
                    pick, width, height, petals)
            }
            return@Canvas
        }
        val intensity = if (event == null) 1f else .58f
        trail.flowers.forEachIndexed { i, tip ->
            val age = (ms - tip.ms) / 900f
            if (age > 0f && age < 1f) {
                val radius = unit * (.018f + .006f * (i % 3)) * smooth(age * 7)
                canvas.flower(paint, width * tip.x + sin(age + i) * age * unit * .04f,
                    height * tip.y + unit * .12f * age * age, radius, age * 60f + i * 39f,
                    ((1f - smooth((age - .24f) / .76f)) * 255 * intensity).toInt(),
                    false, pink = i % 2 == 0)
            }
        }
        for (tip in trail.tipsAt(ms)) {
            val x = width * tip.x
            val y = height * tip.y
            val radius = unit * .033f
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(radius * 2, radius * 2)
            paint.shader = halo
            paint.alpha = (intensity * 204).toInt()
            canvas.drawCircle(0f, 0f, 1f, paint)
            paint.shader = null
            canvas.restore()
            canvas.flower(paint, x, y, radius, ms * .037f, (intensity * 255).toInt(), false)
        }
        if (event == null) return@Canvas
        val pick = targets[event.target] ?: return@Canvas
        val photo = session.photo(event.target)
        val rect = RectF(event.x * width, event.y * height,
            (event.x + event.w) * width, (event.y + event.h) * height)
        val half = event.reveal(ms) * rect.width() / 2
        val alpha = (event.opacity(ms) * 255).toInt()
        canvas.save()
        if (event.reveal(ms) < 1f) {
            canvas.clipRect(rect.centerX() - half, rect.top, rect.centerX() + half, rect.bottom)
        }
        paint.color = 0xff34162b.toInt()
        paint.alpha = (alpha * .30f).toInt()
        val shade = RectF(rect).apply { offset(0f, height() * .016f) }
        canvas.drawRoundRect(shade, rect.width() * .05f, rect.width() * .05f, paint)
        canvas.paper(paint, rect, photo, pick, alpha)
        canvas.restore()
        val fade = event.opacity(ms)
        if (fade < 1f) repeat(10) { j ->
            canvas.save()
            canvas.translate(rect.left + rect.width() * (.5f + .44f * sin(j * 9f + fade * .4f)),
                rect.top + rect.height() * (.06f + (j * .371f) % .8f + .16f * (1f - fade)))
            canvas.rotate(54f * j + 130f * (1f - fade))
            canvas.scale(unit * .014f, unit * .018f)
            paint.shader = softPetal
            paint.alpha = (sin(PI * fade) * 199).toInt().coerceIn(0, 255)
            canvas.drawPath(petal, paint)
            paint.shader = null
            canvas.restore()
        }
    }
}

private fun FilmCanvas.unfold(
    paint: Paint, pose: PlumPose, event: PlumEvent, photo: Bitmap?, pick: PlumPick,
    width: Float, height: Float, petals: PlumPetals
) {
    val w = width * event.w
    val h = height * event.h
    if (pose.alpha > .001f) {
        save()
        translate(width * pose.cx, height * pose.cy)
        rotate(pose.angle)
        scale(pose.scale, pose.scale)
        if (pose.opened < 1f) {
            val half = w * pose.opened / 2
            clipRect(-half, -h / 2, half, h * .54f)
        }
        val edge = .025f * min(w, h)
        paint.color = 0xff321e2a.toInt()
        paint.alpha = (pose.alpha * 61).roundToInt()
        drawRoundRect(-w / 2, -h * .485f, w / 2, h * .515f, edge, edge, paint)
        paper(paint, RectF(-w / 2, -h / 2, w / 2, h / 2), photo, pick,
            (pose.alpha * 255).roundToInt(), modern = true)
        restore()
    }
    if (pose.seal > .001f) petals.seal(this, width * pose.sealX, height * pose.sealY,
        min(width, height) * .054f * pose.seal, pose.seal, pick.bud)
}

private fun FilmCanvas.paper(paint: Paint, rect: RectF, photo: Bitmap?, pick: PlumPick, opacity: Int,
                             modern: Boolean = false) {
    val side = min(rect.width(), rect.height())
    val margin = side * (if (modern && photo != null) .025f else .04f)
    paint.color = if (pick.bud) 0xfff7ede2.toInt() else 0xfffffaf0.toInt()
    paint.alpha = opacity
    drawRoundRect(rect, margin, margin, paint)
    val frame = RectF(rect).apply { inset(margin, margin) }
    if (photo != null) {
        val scale = if (modern) min(frame.width() / photo.width, frame.height() / photo.height)
            else max(frame.width() / photo.width, frame.height() / photo.height)
        val w = photo.width * scale / 2
        val h = photo.height * scale / 2
        save()
        val dst = RectF(frame.centerX() - w, frame.centerY() - h, frame.centerX() + w, frame.centerY() + h)
        clipPath(Path().apply { addRoundRect(if (modern) dst else frame, margin, margin, Path.Direction.CW) })
        drawBitmap(photo, null, dst, paint)
        restore()
    } else {
        paint.color = 0xff552d37.toInt()
        paint.alpha = opacity
        paint.textSize = side * .12f
        val text = pick.text.take(300).replace('\n', ' ')
        val width = frame.width() - margin * 2
        var cursor = 0
        var baseline = frame.top + paint.textSize * 1.35f
        val repair = pick.includeRepair && !pick.repair.isNullOrBlank()
        val bottom = if (modern) rect.bottom - side * (if (repair) .31f else .21f)
            else frame.bottom - side * .09f
        val limit = if (repair) 3 else 5
        val rows = ArrayList<Int>(limit)
        val leading = paint.textSize * 1.32f
        while (cursor < text.length && baseline + rows.size * leading < bottom && rows.size < limit) {
            var count = paint.breakText(text, cursor, text.length, true, width, null)
            if (count == 0) break
            if (count > 1 && cursor + count < text.length &&
                text[cursor + count] in "，。！？、,.:;!?：；）》」』】…") count--
            cursor += count
            rows.add(cursor)
        }
        if (modern) {
            baseline = max(baseline, (rect.top + bottom - (rows.size - 1) * leading) / 2 + paint.textSize * .51f)
        }
        cursor = 0
        for (end in rows) {
            drawText(text, cursor, end, frame.left + margin, baseline, paint)
            cursor = end
            baseline += leading
        }
        if (modern && !repair) {
            val base = rect.bottom - .115f * side
            paint.color = 0xffcaa57a.toInt()
            paint.alpha = (.62f * opacity).roundToInt()
            drawRect(rect.left + .09f * side, base, rect.right - .25f * side,
                base + max(.6f, .006f * side), paint)
            flower(paint, rect.right - .14f * side, base, .073f * side, -17f, opacity, pick.bud)
        }
    }
    if (pick.includeRepair && !pick.repair.isNullOrBlank()) {
        paint.color = 0xff56273c.toInt()
        paint.alpha = (.82f * opacity).toInt()
        drawRect(frame.left, frame.bottom - side * .245f, frame.right, frame.bottom, paint)
        paint.color = 0xfffff5e2.toInt()
        paint.alpha = opacity
        paint.textSize = side * .092f
        val text = "和解 · " + pick.repair.take(300).replace('\n', ' ')
        val width = rect.width() - side * .33f
        val count = paint.breakText(text, true, width, null)
        val line = if (count == text.length) text else
            text.take(paint.breakText(text, true, width - paint.measureText("…"), null)) + "…"
        drawText(line, rect.left + margin * 2, rect.bottom - side * .137f, paint)
    }
    if (!modern) flower(paint, rect.right - side * .11f, rect.bottom - side * .11f,
        side * .09f, -18f, opacity, pick.bud)
}

private fun smooth(value: Float): Float {
    val u = value.coerceIn(0f, 1f)
    return u * u * (3 - 2 * u)
}

private val halo = RadialGradient(0f, 0f, 1f, 0xffffd991.toInt(), 0x00ffda96, Shader.TileMode.CLAMP)
private val petal = Path().apply {
    moveTo(0f, 0f)
    cubicTo(-.75f, -.45f, -.54f, -1.08f, 0f, -.98f)
    cubicTo(.54f, -1.08f, .75f, -.45f, 0f, 0f)
    close()
}
private val softPetal = LinearGradient(0f, -.98f, 0f, -.01f,
    0xffffd5bf.toInt(), 0xffc82846.toInt(), Shader.TileMode.CLAMP)
private val darkPetal = LinearGradient(0f, -.98f, 0f, -.01f,
    0xffff6b77.toInt(), 0xff9c0329.toInt(), Shader.TileMode.CLAMP)

private fun FilmCanvas.flower(p: Paint, x: Float, y: Float, r: Float,
    angle: Float, a: Int, bud: Boolean, pink: Boolean = false
) {
    if (a <= 0 || r <= .2f) return
    save()
    translate(x, y)
    scale(r, r)
    rotate(angle)
    fun ink(color: Long) {
        p.color = color.toInt()
        p.alpha = a
    }
    if (bud) {
        ink(0xff875b41)
        drawOval(-.61f, -.96f, .61f, .86f, p)
        ink(0xffd99779)
        drawOval(-.51f, -.86f, .27f, .40f, p)
        ink(0xfffbc3a6)
        drawOval(-.11f, -.66f, .47f, .45f, p)
        ink(0xff697a54)
        drawCircle(0f, .55f, .27f, p)
    } else {
        p.shader = if (pink) softPetal else darkPetal
        p.alpha = a
        repeat(5) {
            rotate(72f)
            drawPath(petal, p)
        }
        p.shader = null
        ink(0xffbc1734)
        drawCircle(0f, 0f, .27f, p)
        ink(0xffffdf93)
        p.strokeWidth = .033f
        repeat(9) {
            rotate(40f)
            drawLine(0f, 0f, .05f, -.36f, p)
            drawCircle(.05f, -.36f, .057f, p)
        }
        drawCircle(0f, 0f, .076f, p)
    }
    restore()
}
