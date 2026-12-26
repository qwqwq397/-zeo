package com.example.iloveyou.ui.plant

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Color as Ink
import androidx.compose.ui.geometry.Offset
import kotlin.math.sin
import kotlin.random.Random

// All the layers share one painting coordinate system. The animation loop only
// composites the finished paintings, drifting petals and touch highlights.
internal const val GARDEN_WIDTH = 400f
internal const val GARDEN_HEIGHT = 418f
internal const val SHORE = 347f

internal data class GardenPrint(
    val valley: Bitmap,
    val tree: Bitmap,
    val blooms: List<Offset>,
    val lichen: List<Offset>,
    val night: Boolean,
)

internal fun paintGarden(
    width: Int,
    night: Boolean,
    growth: Int,
    flowers: Int,
    leaves: Int,
    moss: Int,
    seed: Long,
): GardenPrint {
    val w = width.coerceIn(400, 1280)
    fun layer(draw: Wash.() -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(w, (w * GARDEN_HEIGHT / GARDEN_WIDTH).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(w / GARDEN_WIDTH, w / GARDEN_WIDTH)
        Wash(canvas, night).draw()
        return bitmap
    }

    val valley = layer { landscape() }
    val branches = PlumPainting(growth, flowers, leaves, moss, seed)
    val tree = layer {
        branches.paint(this)
        island()
    }

    // A compressed reflection slips beneath the island.
    val reflection = Canvas(valley)
    reflection.scale(1f, -.4f, 0f, SHORE * w / GARDEN_WIDTH)
    reflection.drawBitmap(tree, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 42 })
    return GardenPrint(valley, tree, branches.blooms, branches.lichen, night)
}

internal fun alpha(color: Int, opacity: Int): Int =
    (opacity.coerceIn(0, 255) shl 24) or (color and 0x00ffffff)

internal class Wash(val canvas: Canvas, val night: Boolean) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).also {
        it.strokeCap = Paint.Cap.ROUND
        it.strokeJoin = Paint.Join.ROUND
    }

    fun tone(sun: Int, moon: Int): Int = if (night) moon else sun

    private fun brush(color: Int, width: Float = 0f): Paint {
        paint.shader = null
        paint.color = color
        paint.style = if (width > 0f) Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth = width
        return paint
    }

    fun line(x: Float, y: Float, x2: Float, y2: Float, color: Int, width: Float) =
        canvas.drawLine(x, y, x2, y2, brush(color, width))

    fun oval(x: Float, y: Float, rx: Float, ry: Float, color: Int) =
        canvas.drawOval(x - rx, y - ry, x + rx, y + ry, brush(color))

    fun dot(x: Float, y: Float, radius: Float, color: Int) =
        canvas.drawCircle(x, y, radius, brush(color))

    fun path(color: Int, width: Float = 0f, draw: Path.() -> Unit) =
        canvas.drawPath(Path().apply(draw), brush(color, width))

    fun path(path: Path, color: Int, width: Float = 0f) =
        canvas.drawPath(path, brush(color, width))

    fun fill(top: Float, bottom: Float, vararg colors: Int) {
        val ink = brush(Ink.WHITE)
        ink.shader = LinearGradient(0f, top, 0f, bottom, colors, null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, top, GARDEN_WIDTH, bottom, ink)
    }

    fun glow(x: Float, y: Float, radius: Float, color: Int) {
        val ink = brush(Ink.WHITE)
        ink.shader = RadialGradient(x, y, radius, color, alpha(color, 0), Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, radius, ink)
    }
}

private fun Wash.landscape() {
    val random = Random(807)
    val cream = 0xfffff9f1.toInt()
    val haze = tone(0xffffe0c2.toInt(), 0xff62838f.toInt())
    if (night) {
        fill(0f, SHORE, 0xff222644.toInt(), 0xff34496a.toInt(), 0xff7f9e9e.toInt(), 0xffeaa98d.toInt())
    } else {
        fill(0f, SHORE, cream, 0xffffe9dd.toInt(), 0xffffdfc9.toInt(), 0xfffff0cf.toInt())
    }

    // Halo, moon and translucent horizontal veils of mist.
    glow(300f, 137f, 145f, tone(0xcaffb67f.toInt(), 0x7daae1ff))
    glow(300f, 137f, 80f, 0xa8ffefbd.toInt())
    dot(300f, 137f, 56f, tone(0xfffff9db.toInt(), 0xfffff5d1.toInt()))
    dot(300f, 137f, 55.2f, tone(0xfffff5d1.toInt(), 0xfffffae4.toInt()))
    repeat(25) {
        val x = random.nextFloat() * 410
        val y = random.nextFloat() * 177 + 39
        oval(x, y, random.nextFloat() * 70 + 8, random.nextFloat() * 2 + .35f, alpha(cream, if (night) 13 else 76))
    }
    if (night) repeat(89) {
        dot(random.nextFloat() * 400f, random.nextFloat() * 220f, random.nextFloat() * .8f + .28f,
            alpha(cream, random.nextInt(50, 218)))
    }

    // Each ridge is hand composed and then feathered with dry brush strokes.
    val far = tone(0xffefbda8.toInt(), 0xff796987.toInt())
    ridge(random, far, 194, 185, 210, 201, 233, 221, 238, 214, 224, 211, 185, 198)
    fill(201f, SHORE, alpha(haze, 0), alpha(haze, 215))
    val middle = tone(0xffbaaaa3.toInt(), 0xff435a76.toInt())
    ridge(random, middle, 229, 239, 222, 258, 275, 256, 272, 256, 226, 235, 204, 219)
    fill(225f, SHORE, alpha(haze, 0), alpha(haze, 245))
    val ridge = tone(0xff879e94.toInt(), 0xff2a4357.toInt())
    ridge(random, ridge, 236, 249, 275, 287, 295, 291, 305, 296, 277, 269, 251, 227)
    fill(264f, SHORE, alpha(haze, 0), alpha(haze, 215))
    // Silhouettes of sparse pines at the edge of the far bank.
    val pine = tone(0xff687d75.toInt(), 0xff17394a.toInt())
    path(pine) {
        moveTo(0f, 285f)
        quadTo(18f, 284f, 43f, 300f)
        lineTo(86f, 312f)
        lineTo(0f, 313f)
        close()
        moveTo(400f, 263f)
        quadTo(379f, 284f, 330f, 298f)
        lineTo(305f, 306f)
        lineTo(400f, 310f)
        close()
    }
    repeat(79) {
        val x = random.nextFloat() * 75
        littlePine(x - 2, 286 + x * .36f, random.nextFloat() * 21 + 3, pine)
        littlePine(399 - x, 269 + x * .45f, random.nextFloat() * 29 + 4, pine)
    }
    fill(295f, 317f, alpha(haze, 0), haze)
    val water = tone(0xffb5cec0.toInt(), 0xff285064.toInt())
    fill(317f, GARDEN_HEIGHT, haze, water, water, tone(cream, 0xff192e44.toInt()))

    // Peach-coloured pathway of reflected light toward the viewer.
    repeat(115) {
        val y = random.nextFloat() * 94
        oval(300 + random.nextFloat() * 27 + .2f * y, 318 + y,
            random.nextFloat() * (y + 2) * .4f + 1, random.nextFloat() * 1.6f, alpha(cream, random.nextInt(16, 122)))
    }
    repeat(190) {
        val x = random.nextFloat() * 412 - 12
        val y = 318 + random.nextFloat() * 102
        val color = if (it % 3 == 0) pine else cream
        line(x, y, x + 3 + random.nextFloat() * 37, y, alpha(color, random.nextInt(26, 135)), .55f)
    }
    val birds = tone(0xaa643b39.toInt(), 0xd92a394c.toInt())
    for ((x, y, span) in listOf(Triple(76f, 107f, 7f), Triple(65f, 117f, 4f), Triple(88f, 114f, 4.8f))) {
        path(birds, .85f) {
            moveTo(x - span, y - span * .5f)
            quadTo(x - 1, y - 2, x, y + 1)
            quadTo(x + 2, y - 4, x + span, y - 4)
        }
    }
    // Sharp mottled pastel marks on the paper rather than a repeating texture.
    repeat(5400) {
        val x = random.nextFloat() * GARDEN_WIDTH
        val y = random.nextFloat() * GARDEN_HEIGHT
        line(x, y, x + random.nextFloat() * 1.45f, y - .28f, alpha(if (it % 2 == 0) Ink.BLACK else Ink.WHITE, 11), .52f)
    }
}

private fun Wash.ridge(random: Random, color: Int, vararg heights: Int) {
    val step = GARDEN_WIDTH / (heights.size - 1)
    val outline = Path()
    for (x in 0..400) {
        val cell = (x / step).toInt().coerceAtMost(heights.size - 2)
        val y = heights[cell] + (heights[cell + 1] - heights[cell]) * (x / step - cell) +
            3 * sin(x * .16f) + sin(x * .43f) + random.nextFloat() * 3
        if (x == 0) outline.moveTo(0f, y) else outline.lineTo(x.toFloat(), y)
        if (random.nextBoolean()) {
            line(x.toFloat(), y, x - random.nextFloat() * 15, y + random.nextFloat() * 21, alpha(color, 128), 1f)
        }
    }
    outline.lineTo(400f, 327f)
    outline.lineTo(0f, 327f)
    outline.close()
    path(outline, alpha(color, 145))
}

private fun Wash.littlePine(x: Float, y: Float, height: Float, color: Int) {
    line(x, y, x + 1, y - height, color, .65f)
    for (i in 1..7) {
        val offset = height * i / 9f
        val top = y - height + offset
        line(x - offset * .2f, top, x + offset * .25f, top + 2, alpha(color, 175), 1.65f)
    }
}

private fun Wash.island() {
    val random = Random(916)
    val deep = tone(0xff443635.toInt(), 0xff202332.toInt())
    val slate = tone(0xff745344.toInt(), 0xff424257.toInt())
    val grass = tone(0xff829460.toInt(), 0xff598679.toInt())
    val light = tone(0xffdfb55d.toInt(), 0xffb0c68c.toInt())
    val glimmer = tone(0xfffbf3c3.toInt(), 0xffc3dbcb.toInt())
    oval(194f, 351f, 126f, 5f, alpha(deep, 49))
    path(deep) {
        moveTo(71f, 350f)
        lineTo(112f, 345f)
        lineTo(139f, 329f)
        quadTo(171f, 334f, 177f, 331f)
        lineTo(226f, 336f)
        quadTo(259f, 329f, 266f, 339f)
        lineTo(314f, 349f)
        quadTo(206f, 356f, 71f, 350f)
    }
    repeat(55) {
        val x = 75 + random.nextFloat() * 228
        val mound = sin((x - 75) / 228 * 3.14159f)
        val y = 349 - mound * random.nextFloat() * 9
        val size = 2 + 15 * random.nextFloat() * mound
        oval(x, y, size, size * .48f, if (it % 3 == 0) slate else deep)
        oval(x, y - size * .29f, size * .74f, size * .28f, if (it % 2 == 0) grass else slate)
    }
    for (i in 1..420) {
        val x = 95 + random.nextFloat() * 191
        val y = 348 - sin((x - 82) / 225 * 3.14159f) * 13 + random.nextFloat() * 3
        if (x in 157f..230f && i % 6 > 0) continue
        val color = when (i % 7) {
            0 -> glimmer
            1 -> light
            else -> grass
        }
        val length = random.nextFloat() * 7
        line(x, y, x - random.nextFloat() * length, y - length, color, .8f)
        if (i % 8 == 0) dot(x, y - length, 1.26f, glimmer)
    }
    for (i in 0..30) {
        val x = 60 + random.nextFloat() * 270
        val y = 350 + random.nextFloat() * 7
        line(x, y, x + 18 * random.nextFloat(), y, alpha(glimmer, 178), .82f)
    }
}
