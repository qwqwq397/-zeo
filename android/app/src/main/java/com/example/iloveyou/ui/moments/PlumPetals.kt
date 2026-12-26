package com.example.iloveyou.ui.moments

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.*

/**
 * Time-addressable twin of plum_engine/petals.py. A short side of 1000 means the
 * same branch appears in the preview, full-screen editing and the exported file.
 * All strokes are planned once. There is no animation state to drift on a seek.
 */
internal class PlumPetals(film: PlumManifest) {
    private data class Point(val ms: Int, val x: Float, val y: Float) {
        fun gap(b: Point) = hypot(x - b.x, y - b.y)
    }
    private data class Spray(
        val wood: List<Point>, val root: Point, val angle: Float, val length: Float, val bloom: Point
    )
    private data class Opening(
        val origin: Point, val progress: List<Pair<Int, Float>>, val seed: Point?
    )

    private val unit = min(film.width, film.height) / 1000f
    private val w = film.width / unit
    private val h = film.height / unit
    private val lines = tracks(film.tips.map { Point(it.ms, it.x * w, it.y * h) })
    private val sprays = sprouts(film.pulls)
    private val pulls = film.pulls.map { p ->
        val origin = Point(p.start, p.x * w, p.y * h)
        val seed = sprays.map { it.bloom }.filter { origin.ms - it.ms in 340..1650 }
            .maxWithOrNull(compareBy(Point::ms, Point::x, Point::y))
        Opening(origin, p.progress, seed)
    }

    private fun tracks(samples: List<Point>): List<List<Point>> {
        val lines = mutableListOf<MutableList<Point>>()
        var active = mutableListOf<MutableList<Point>>()
        for ((ms, tips) in samples.groupBy { it.ms }.toSortedMap()) {
            val current = mutableListOf<MutableList<Point>>()
            for (tip in tips.sortedBy { it.x }) {
                val near = active.minByOrNull { it.last().gap(tip) }
                val line = if (near != null && ms - near.last().ms <= 145 && near.last().gap(tip) < 255f) {
                    active.remove(near)
                    near
                } else mutableListOf<Point>().also { lines.add(it) }
                line.add(tip)
                current.add(line)
            }
            active = current
        }
        return lines
    }

    private fun sprouts(actions: List<PlumPull>): List<Spray> = buildList {
        for (line in lines) {
            var i = 0
            while (i < line.size) {
                val first = line[i++]
                if (actions.any { first.ms in (it.start - 470)..(it.progress.last().first + 1350) }) continue
                val wood = mutableListOf(first)
                var distance = 0f
                var last = first
                while (i < line.size && line[i].ms - first.ms <= 600 && distance < 470f) {
                    last = line[i++]
                    val gap = last.gap(wood.last())
                    if (gap >= 25f) {
                        distance += gap
                        wood.add(last)
                    }
                }
                if (last.ms - first.ms < 125 && distance < 70f) continue
                if (wood.size == 2) {
                    val a = wood.first()
                    val b = wood.last()
                    wood.add(1, Point((a.ms + b.ms) / 2, (a.x + b.x) / 2, (a.y + b.y) / 2))
                }
                // Prefer a turn in the stroke. At rest, put the flower beside the fingertip.
                val at = (1 until wood.lastIndex).maxByOrNull { j ->
                    val a = wood[j - 1]
                    val b = wood[j]
                    val c = wood[j + 1]
                    val bend = a.gap(b) + b.gap(c) - a.gap(c) - 6f * abs(j - wood.lastIndex / 2f)
                    round(bend * 100)
                } ?: 0
                val root = wood[at]
                val side = if (root.x < w / 2) 1 else -1
                val up = if (root.y < 115) 1 else -1
                val dx = side * if (distance < 80) 68 else 27
                val dy = up * if (distance < 80) 34 else 41
                val bx = (root.x + dx).coerceIn(66f, w - 66)
                val by = (root.y + dy).coerceIn(66f, h - 66)
                val bloom = Point(max(first.ms + 125, root.ms), bx, by)
                val angle = atan2(by - root.y, bx - root.x) * (180f / PI.toFloat())
                add(Spray(wood, root, angle, root.gap(bloom), bloom))
                // A held fingertip can drift without planting the same flower again.
                while (i < line.size && (line[i].ms - first.ms < 920 || line[i].gap(last) < 115f)) i++
            }
        }
    }

    private fun ease(v: Float): Float {
        val u = v.coerceIn(0f, 1f)
        return u * u * (3 - 2 * u)
    }

    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).also { it.strokeCap = Paint.Cap.ROUND }
    private fun tint(rgb: Int, opacity: Float, stroke: Float = 0f) = brush.apply {
        shader = null
        color = rgb or ((255 * opacity.coerceIn(0f, 1f)).roundToInt() shl 24)
        style = if (stroke > 0f) Paint.Style.STROKE else Paint.Style.FILL
        strokeWidth = stroke
    }
    private fun wash(watercolor: Shader, opacity: Float) = brush.apply {
        shader = watercolor
        alpha = (255 * opacity.coerceIn(0f, 1f)).roundToInt()
        style = Paint.Style.FILL
    }
    private val petal = Path().apply {
        moveTo(0f, 5f)
        cubicTo(-12f, -6f, -31f, -17f, -24f, -37f)
        cubicTo(-17f, -58f, 16f, -54f, 23f, -36f)
        cubicTo(30f, -19f, 9f, -3f, 0f, 5f)
        close()
    }
    private val rim = Path().apply {
        moveTo(-24f, -34f)
        cubicTo(-18f, -55f, 11f, -55f, 21f, -36f)
    }
    private val vein = Path().apply { moveTo(-12f, -37f); quadTo(-15f, -23f, 0f, -3f) }
    private val fold = Path().apply {
        moveTo(1f, -4f)
        quadTo(5f, -25f, 19f, -38f)
        quadTo(20f, -24f, 1f, -4f)
        close()
    }
    private val hues = arrayOf(
        intArrayOf(0xffffdacf.toInt(), 0xffff8a8e.toInt(), 0xffe93558.toInt(), 0xff981137.toInt()),
        intArrayOf(0xffffeecc.toInt(), 0xffffb9a6.toInt(), 0xfffb6380.toInt(), 0xffb21848.toInt())
    ).map { LinearGradient(-7f, -51f, 4f, -3f, it, null, Shader.TileMode.CLAMP) }
    private val halo = RadialGradient(0f, 0f, 1f,
        intArrayOf(0xffffe9aa.toInt(), 0x6affb357, 0x00ff9f71), null, Shader.TileMode.CLAMP)
    private val edge = arrayOf(
        intArrayOf(0xaffa8c75.toInt(), 0x6effbc82, 0x00ffad91),
        intArrayOf(0xa67ec8bb.toInt(), 0x6badc8cd, 0x00aec8d1)
    ).map { RadialGradient(0f, 0f, 1f, it, null, Shader.TileMode.CLAMP) }
    private val leaf = Path().apply {
        moveTo(-10f, 0f); quadTo(1f, -12f, 23f, -8f); quadTo(10f, 4f, -10f, 0f)
    }
    private val calyx = Path().apply {
        moveTo(-33f, 5f); quadTo(-27f, 40f, -3f, 39f)
        lineTo(0f, 50f); lineTo(3f, 39f); quadTo(29f, 38f, 33f, 2f)
        lineTo(11f, 21f); lineTo(0f, 5f); lineTo(-8f, 21f); close()
    }
    private val spark = Path().apply {
        moveTo(0f, -16f); quadTo(2f, -2f, 12f, 0f); quadTo(2f, 2f, 0f, 16f)
        quadTo(-2f, 2f, -12f, 0f); quadTo(-2f, -2f, 0f, -16f)
    }
    private val filament = Path()
    private val angles = floatArrayOf(0f, 143f, 291f, 73f, 216f)

    private fun glow(c: Canvas, x: Float, y: Float, radius: Float, alpha: Float) {
        if (radius <= 0f || alpha <= 0f) return
        c.save()
        c.translate(x, y)
        c.scale(radius, radius)
        c.drawCircle(0f, 0f, 1f, wash(halo, alpha))
        c.restore()
    }

    private fun flower(c: Canvas, x: Float, y: Float, r: Float, alpha: Float, angle: Float,
                       opened: Float = 1f, bud: Boolean = false) {
        if (alpha < .01f || r < .2f || opened <= 0f) return
        c.save()
        c.translate(x, y)
        c.rotate(angle)
        c.scale(r / 50, r / 50)
        if (bud) {
            c.drawOval(-32f, -46f, 32f, 37f, tint(0x823342, alpha))
            c.drawOval(-29f, -43f, 26f, 26f, wash(hues[0], alpha))
            c.drawOval(-25f, -40f, 7f, 10f, wash(hues[1], alpha))
            c.drawOval(-18f, -34f, -7f, -23f, tint(0xffeac1, alpha))
            c.drawPath(calyx, tint(0x4f6543, alpha))
            c.drawLine(0f, 17f, 0f, 43f, tint(0xd0b761, .8f * alpha, 2f))
        } else {
            for (i in angles.indices) {
                val u = ease((opened - i * .10f) / .60f)
                if (u <= 0) continue
                c.save()
                c.rotate(angles[i] + 15f * (1 - u))
                c.scale((.30f + .70f*u) * (1 + (i%3) * .032f), (.23f + .77f*u) * (1 - .042f * (i%2)))
                c.drawPath(petal, wash(hues[i%2], alpha))
                c.drawPath(fold, tint(0x8d1035, .31f * alpha))
                c.drawPath(petal, tint(0x981635, .73f * alpha, 1.75f))
                c.drawPath(rim, tint(0xfff4d5, .85f * alpha, 1.85f))
                c.drawPath(vein, tint(0xffdcc6, .46f * alpha, 1.25f))
                c.restore()
            }
            val center = ease((opened - .41f) / .48f)
            if (center > 0) {
                c.drawCircle(0f, 0f, 14f * center, tint(0x930d36, alpha))
                c.drawCircle(0f, 0f, 7f * center, tint(0xff8340, alpha))
                repeat(11) { j ->
                    c.rotate(360f/11)
                    val length = (23 - j%3*4) * center
                    c.drawLine(0f, 0f, 2f, -length, tint(0xffce6a, alpha, 1.45f))
                    c.drawCircle(2f, -length, 2.45f * center, tint(0xfff5b0, alpha))
                }
                c.drawCircle(0f, 0f, 4f * center, tint(0xfff5b0, alpha))
            }
        }
        c.restore()
    }

    // Project the turning petal onto its midrib. The reverse catches more light.
    private fun drift(c: Canvas, x: Float, y: Float, angle: Float, alpha: Float,
                      size: Float, roll: Float, pale: Boolean = false) {
        if (alpha < .014f) return
        val depth = cos(roll)
        c.save()
        c.translate(x, y)
        c.rotate(angle)
        c.scale(size * (.16f + .62f * abs(depth)) / 50, size / 50)
        c.translate(0f, 24f)
        c.drawPath(petal, wash(hues[if (pale || depth < 0) 1 else 0], alpha))
        c.drawPath(fold, tint(0xa6214b, .5f * alpha))
        c.drawPath(rim, tint(0xffedd0, .82f * alpha, 3.1f))
        c.restore()
    }

    private fun spill(c: Canvas, x: Float, y: Float, age: Int, direction: Int, opacity: Float,
                      count: Int, reach: Float, bud: Boolean = false) {
        repeat(count) { j ->
            val near = j % 3 == 0
            val u = (age - j * 58) / (if (near) 1070f else 1430f)
            if (u <= 0 || u >= 1) return@repeat
            val alpha = opacity * (if (near) .91f else .66f) * ease(u * 5) * ease((1 - u) * 3)
            val v = 1 - u
            val gust = (1 - v*v*v) * (.44f + .17f * (j % 4))
            val dx = direction * reach * gust + 26 * sin(u * 7 + j) * u
            val dy = (if (near) 245 else 194) * u*u - (45 + 32*(j % 4)) * sin(PI.toFloat()*u)
            drift(c, x + dx, y + dy, j * 63 + direction * u * 189, alpha,
                if (near) 37f else 17f + (j % 2) * 5, u * 8 + j * 2, bud)
            if (near) glow(c, x + dx*.78f, y + dy*.67f - 16, 12f, alpha*.8f)
        }
    }

    fun seal(canvas: Canvas, x: Float, y: Float, radius: Float, opacity: Float, bud: Boolean) {
        glow(canvas, x, y, radius * 1.55f, opacity * .8f)
        flower(canvas, x, y, radius, opacity, -17f, bud = bud)
    }

    // Use the quieter edge opposite the card. Keep the centre untouched during reading.
    private fun atmosphere(c: Canvas, ms: Int, event: PlumEvent) {
        val age = ms - event.start
        val left = event.end - ms
        if (age <= 0 || left <= 0) return
        val alpha = ease(age / 420f) * ease(left / 520f)
        val side = if (event.x + event.w * .5f < .5f) 1 else -1
        val edgeX = if (side > 0) w else 0f
        val edgeY = h * .77f + 36 * sin(ms / 1200f)
        c.save()
        c.translate(edgeX, edgeY)
        c.scale(275f, 407f)
        c.drawCircle(0f, 0f, 1f, wash(edge[if (event.bud) 1 else 0],
            alpha * (.29f + .06f * sin(ms / 850f))))
        c.restore()
        repeat(3) { j ->
            val period = 2910 + j * 514
            val u = ((ms + j * 1253) % period).toFloat() / period
            val x = edgeX - side * (50 + j*38 + 31*sin(5*u+j))
            val y = h * (.45f + .25f*u + .35f*u*u) + 38 * sin(6*u + j)
            val a = alpha * sin(PI.toFloat()*u)
            if (j == 1) glow(c, x, y, 19f, a * .64f)
            else drift(c, x, y, 23 + u * 160 + j * 74, a * .52f, 19f + 5*j, 7*u + j, event.bud)
        }
        val direction = when (event.gesture) {
            "swipe_next" -> -1
            "swipe_prev" -> 1
            else -> return
        }
        if (age < 1800) {
            val y = (event.y + event.h * .67f).coerceIn(.58f, .81f)
            spill(c, w * (.5f + .14f * direction), y * h, age, direction,
                ease(left / 350f), 6, min(.34f * w, 408f), event.bud)
        }
    }

    private fun sprig(c: Canvas, ms: Int, s: Spray, alpha: Float) {
        val t = s.bloom.ms
        for (i in 0 until s.wood.lastIndex) {
            val a = s.wood[i]
            val b = s.wood[i + 1]
            if (a.ms >= ms) break
            val q = min(1f, (ms - a.ms).toFloat() / (b.ms - a.ms))
            val width = 5.6f - 3.8f * (a.ms - s.wood.first().ms) / 600
            val xx = a.x + (b.x-a.x)*q
            val yy = a.y + (b.y-a.y)*q
            c.drawLine(a.x, a.y, xx, yy, tint(0x572331, .92f * alpha, width + 1.5f))
            c.drawLine(a.x, a.y-1, xx, yy-1, tint(0xffc680, .57f * alpha, width*.4f))
        }
        val age = ms - t
        if (age <= 0) return
        val grow = ease(age / 290f)
        val x = s.root.x + (s.bloom.x-s.root.x)*grow
        val y = s.root.y + (s.bloom.y-s.root.y)*grow
        c.save()
        c.translate(s.root.x, s.root.y)
        c.rotate(s.angle)
        c.scale(grow, grow)
        c.drawLine(0f, 0f, s.length, 0f, tint(0x572a38, alpha, 5f))
        repeat(2) { n ->
            val u = s.length + if (n == 0) -17f else 36f
            val dy = if (n == 0) -97f else 72f
            val q = ease((age - (if (dy < 0) 120 else 218)) / 300f)
            if (q <= 0) return@repeat
            c.save()
            c.translate(14f, 0f)
            c.scale(q, q)
            c.translate(-14f, 0f)
            filament.rewind()
            filament.moveTo(14f, 0f)
            filament.quadTo(u - 24, dy * .36f, u, dy)
            c.drawPath(filament, tint(0x572a38, alpha, 4f))
            c.drawPath(filament, tint(0xf9bc80, alpha * .65f, 1.4f))
            c.translate(u, dy)
            c.rotate(if (dy > 0) 72f else -28f)
            c.drawLine(-3f, 0f, -20f, 17f, tint(0x572a38, alpha, 2f))
            c.drawPath(leaf, tint(0x546947, alpha))
            c.drawLine(0f, 0f, 16f, -6f, tint(0xe5d282, alpha * .86f, 1.6f))
            flower(c, 0f, -10f, if (dy < 0) 22f else 17f, alpha, 10f, bud = true)
            if (dy < 0) flower(c, -20f, 17f, 12f, alpha * .88f, -46f, bud = true)
            c.restore()
        }
        c.restore()
        glow(c, x, y, 96f, .54f * grow * alpha)
        val swell = 1 + .075f * sin(PI.toFloat() * ease((age - 290) / 455f))
        flower(c, x, y, 62 * swell, alpha, s.angle * .15f + 6*sin(age/370f), min(1f, age/475f))
        val side = if (s.wood.last().x > s.wood.first().x) 1 else -1
        spill(c, x, y, age - 405, side, alpha, 4, 113f)
    }

    private fun opening(c: Canvas, ms: Int, p: Opening, fingers: List<Point>) {
        val (t, x, y) = p.origin
        val g = ease((ms - t + 460) / 460f)
        val tail = 1 - ease((ms - p.progress.last().first) / 450f)
        var openBy = 0f
        for (i in 0 until p.progress.lastIndex) {
            val (a, u) = p.progress[i]
            val (b, v) = p.progress[i+1]
            if (ms < a) break
            openBy = u + (v-u) * min(1f, (ms-a).toFloat()/(b-a))
        }
        if (g < 1) repeat(6) { k ->
            val theta = k * PI.toFloat() / 3
            var ax = 154*cos(theta)
            var ay = 119*sin(theta)
            if (p.seed != null && p.seed.gap(p.origin) < 590) {
                ax = p.seed.x-x+ax*.35f
                ay = p.seed.y-y+ay*.35f
            }
            val arc = sin(PI.toFloat()*g)
            drift(c, x+ax*(1-g)+arc*45*sin(theta), y+ay*(1-g)-arc*66, 60*k+228*g,
                .94f*arc, 19f + 7 * (k % 2), k + 4*g)
        }
        if (fingers.size == 2) {
            val a = if (fingers[0].x < fingers[1].x) fingers[0] else fingers[1]
            val b = if (a === fingers[0]) fingers[1] else fingers[0]
            filament.rewind()
            filament.moveTo(a.x, a.y)
            filament.quadTo((a.x+b.x)/2, (a.y+b.y)/2+39, b.x, b.y)
            c.drawPath(filament, tint(0x853733, .55f*g*tail, 4f))
            c.drawPath(filament, tint(0xffda88, .94f*g*tail, 2.2f))
            flower(c, a.x - 27, a.y - 41, 39f, tail, -33f, ease(openBy*2))
            flower(c, b.x + 27, b.y - 41, 39f, tail, 33f, ease(openBy*2))
            for (side in -1..1 step 2) repeat(2) { j ->
                val t = openBy * 1.24f - j*.2f
                if (t > 0 && t < 1) {
                    val k = .5f + side*.5f*t
                    val px = a.x + (b.x - a.x)*k
                    val py = a.y + (b.y - a.y)*k + 78*k*(1-k)
                    val opacity = sin(PI.toFloat()*t) * tail
                    glow(c, px, py, 16f, opacity)
                    c.drawCircle(px, py, 3f, tint(0xfff7d2, opacity))
                }
            }
        }
        glow(c, x, y, 98f, g*(1-openBy))
        flower(c, x, y, 55f, (1-openBy)*tail, -28+g*26, g)
    }

    fun draw(canvas: Canvas, ms: Int, width: Float, height: Float, event: PlumEvent? = null) {
        val scale = min(width, height) / 1000f
        if (scale <= 0f) return
        canvas.save()
        canvas.scale(scale, scale)
        if (event != null) atmosphere(canvas, ms, event)
        val fingers = mutableListOf<Point>()
        for (line in lines) {
            if (ms !in line.first().ms..(line.last().ms+108)) continue
            val index = line.indexOfLast { it.ms <= ms }
            val a = line[index]
            if (index < line.lastIndex) {
                val b = line[index+1]
                val u = (ms-a.ms).toFloat()/(b.ms-a.ms)
                fingers.add(Point(ms, a.x+(b.x-a.x)*u, a.y+(b.y-a.y)*u))
            } else fingers.add(a)
        }
        for (s in sprays) {
            if (ms < s.wood.first().ms || ms >= s.bloom.ms+1480) continue
            var alpha = 1 - ease((ms - s.bloom.ms - 850) / 630f)
            for (p in pulls) if (p.origin.ms > s.wood.first().ms) {
                alpha *= 1 - ease((ms - p.origin.ms + 460) / 380f)
            }
            if (alpha > .01f) sprig(canvas, ms, s, alpha)
        }
        pulls.firstOrNull { ms in (it.origin.ms-460)..(it.progress.last().first+450) }?.let {
            opening(canvas, ms, it, fingers)
        }
        for (p in fingers) {
            val a = 1 - ease((ms - p.ms) / 108f)
            glow(canvas, p.x, p.y, 37f, a)
            canvas.save()
            canvas.translate(p.x, p.y)
            canvas.rotate(12*sin(ms/150f))
            canvas.drawPath(spark, tint(0xc23847, a * .78f, 3.5f))
            canvas.drawPath(spark, tint(0xfff3be, a))
            canvas.restore()
        }
        canvas.restore()
    }
}
