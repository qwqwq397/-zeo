package com.example.iloveyou.ui.plant

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val TAU = (2 * PI).toFloat()
private val champagne = Color(0xFFFFEDBC)
private val lily = Color(0xFFFFFBF0)
private val petals = listOf(Color(0xFFDA3655), Color(0xFFFF7887), Color(0xFFFF9C9E), Color(0xFFFFD1C1))
private val spring = Offset(188f, 329f)

@Composable
internal fun GardenMotion(
    print: GardenPrint,
    watered: Boolean,
    memoryCount: Int,
    knotCount: Int,
    modifier: Modifier,
    moving: Boolean,
    read: (knot: Boolean, index: Int) -> Unit,
) {
    val phase = if (moving) {
        val breeze = rememberInfiniteTransition(label = "枝头微风")
        breeze.animateFloat(
            0f, 1f, infiniteRepeatable(tween(16_000, easing = LinearEasing)),
            label = "流光与花雨"
        )
    } else null
    val water = remember { Animatable(1f) }
    var previousWatered by remember { mutableStateOf(watered) }
    LaunchedEffect(watered) {
        val celebrate = watered && !previousWatered
        previousWatered = watered
        if (celebrate) {
            water.snapTo(0f)
            water.animateTo(1f, tween(2550, easing = LinearEasing))
        }
    }
    val wave = remember { Animatable(1f) }
    var touch by remember { mutableStateOf(Offset.Zero) }
    var taps by remember { mutableIntStateOf(0) }
    LaunchedEffect(taps) {
        if (taps > 0) {
            wave.snapTo(0f)
            wave.animateTo(1f, tween(1730, easing = LinearEasing))
        }
    }
    val valley = remember(print.valley) { print.valley.asImageBitmap() }
    val tree = remember(print.tree) { print.tree.asImageBitmap() }
    val feedback = LocalHapticFeedback.current
    val openMemory by rememberUpdatedState(read)
    val flowers = print.blooms.take(memoryCount)
    val knots = print.lichen.take(knotCount)

    fun tap(at: Offset) {
        taps++
        touch = at
        feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        fun nearby(points: List<Offset>) = points.indices.minByOrNull { (points[it] - at).getDistance() }
            ?.takeIf { (points[it] - at).getDistance() < 25 }
        val knot = nearby(knots)
        val flower = nearby(flowers)
        if (knot != null) openMemory(true, knot)
        else if (flower != null) openMemory(false, flower)
    }
    Canvas(
        modifier.clipToBounds().semantics {
            contentDescription = "梅花树，轻触树枝摇落花瓣，点亮处读回忆"
            onClick(label = "轻触树枝") { tap(Offset(200f, 180f)); true }
        }.pointerInput(print, memoryCount, knotCount) {
            detectTapGestures { point -> tap(point * (GARDEN_WIDTH / size.width)) }
        }
    ) {
        val t = phase?.value ?: .25f
        val wind = sin(TAU * 3 * t)
        val shake = sin(TAU * 3.5f * wave.value) * (1f - wave.value) * 1.5f
        val zoom = size.width / GARDEN_WIDTH
        scale(zoom, zoom, Offset.Zero) {
            paintLayer(valley)
            repeat(9) {
                val progress = (t * 3 + it * .367f) % 1
                val radius = 12 + progress * (16 + (it % 5) * 6)
                val x = 45 + (it * 37) % 327
                drawOval(
                    lily.copy(alpha = .78f * sin(PI.toFloat() * progress)),
                    Offset(x - radius, 323 + it * 7 - radius * .11f),
                    Size(radius * 2, radius * .22f), style = Stroke(.78f)
                )
            }

            rotate(wind * .42f + shake, spring) {
                paintLayer(tree)
                flowers.forEachIndexed { i, center ->
                    lantern(center, t, i, champagne)
                }
                knots.forEachIndexed { i, center ->
                    lantern(center, t, i, Color(0xFFE9FF80))
                }
            }
            for (i in 0..26) {
                val progress = (t * (if (i % 3 == 0) 2 else 1) + i * .46f) % 1
                val x = 12 + i * 23 % 356 + 47 * sin(TAU * progress + i)
                val y = 39 + progress * 338
                petal(Offset(x, y), i * 18 + progress * 520, 2f + i % 3, i, sin(PI.toFloat() * progress) * .77f)
            }
            if (print.night) {
                repeat(53) { i ->
                    val x = i * 23 % 408 + 13f * sin(t * TAU + i)
                    val y = i * 71 % 273 + 51f + 11f * cos(t * TAU * 2 + i)
                    val brightness = .5f * (1f + sin(t * TAU * 4 + i))
                    drawCircle(champagne.copy(alpha = brightness * .2f), 2.7f, Offset(x, y))
                    drawCircle(lily.copy(alpha = brightness), 1f, Offset(x, y))
                }
            }
            if (wave.value < 1f) bloomBurst(touch, wave.value)
            if (water.value < 1f) waterShower(water.value)
        }
    }
}

private fun DrawScope.paintLayer(image: ImageBitmap) {
    drawImage(image, dstSize = IntSize(GARDEN_WIDTH.toInt(), GARDEN_HEIGHT.toInt()))
}

private fun DrawScope.petal(at: Offset, degrees: Float, radius: Float, i: Int, fade: Float) {
    val width = radius * (.16f + abs(sin(degrees * .01745f)) * .58f)
    rotate(degrees, at) {
        drawOval(
            petals[i % petals.size].copy(alpha = fade.coerceIn(0f, 1f)),
            Offset(at.x - width, at.y - radius),
            Size(width * 2, radius * 2)
        )
    }
}

private fun DrawScope.lantern(point: Offset, t: Float, index: Int, glow: Color) {
    val pulse = (t * 7 + index * .19f) % 1
    drawCircle(glow.copy(alpha = .8f * (1 - pulse)), 8 + 16 * pulse, point, style = Stroke(1.4f))
    drawCircle(lily.copy(alpha = .94f), 2.8f, point)
}

private fun DrawScope.bloomBurst(point: Offset, t: Float) {
    repeat(28) { index ->
        val velocity = 24 * (index % 6) + 50
        val angle = index * TAU / 28
        val x = cos(angle) * velocity * t + 6f * sin(angle + 9 * t)
        val y = sin(angle) * velocity * t + 246f * t * t - 117f * t
        val center = point + Offset(x, y)
        petal(center, t * 660 + index * 36, 3f + (index % 4), index, 1f - t)
    }
}

private fun DrawScope.waterShower(t: Float) {
    for (i in 0..82) {
        val start = ((i * 13) % 65) / 100f
        val progress = (t - start) / .35f
        if (progress !in 0f..1f) continue
        val center = Offset(49 + (i * 31) % 305 - progress * 9, 68 + 265 * progress)
        drawLine(Color(0xfff7ffff).copy(alpha = 1f - progress * .5f), center, center + Offset(-1f, 12f), 1.45f)
        drawCircle(Color(0xff539da7), 2.5f, center + Offset(-1f, 12f))
        drawCircle(Color.White, 1.65f, center + Offset(-1f, 11f))
    }
    val glow = sin(TAU * .5f * t).coerceAtLeast(0f)
    drawCircle(champagne.copy(alpha = glow), 212 * t, spring, style = Stroke(1.5f))
    if (t > .42f) bloomBurst(Offset(200f, 174f), (t - .42f) / .58f)
}
