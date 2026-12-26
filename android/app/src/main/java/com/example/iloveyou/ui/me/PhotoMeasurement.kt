package com.example.iloveyou.ui.me

import java.io.IOException
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/** Only transient detector output. No coordinates or pixel masks are serialized. */
internal data class FacePoint(val x: Float, val y: Float)
internal typealias Mesh = List<FacePoint>

internal data class MeasuredLook(
    val fine: FineFace, val locks: HairShape?, val skin: Int?, val hair: Int?, val cloth: Int?,
    val openMouth: Boolean, val missing: List<String>
)

/** Project onto eye-aligned axes. All distances below are in units of one cheek-to-cheek width. */
private class FaceAxes(mesh: Mesh) {
    private val x0: Float
    private val y0: Float
    private val cos: Float
    private val sin: Float
    val width: Float
    val points: Mesh
    val height get() = points[152].y

    init {
        fun invalid(): Nothing = throw IOException("面部轮廓不够清晰，请换一张更近的正面照")
        if (mesh.size < 468 || mesh.any { !it.x.isFinite() || !it.y.isFinite() }) invalid()
        val dx = mesh[263].x - mesh[33].x
        val dy = mesh[263].y - mesh[33].y
        val span = hypot(dx, dy)
        if (span < 12f) invalid()
        cos = dx / span
        sin = dy / span
        fun across(i: Int) = mesh[i].x * cos + mesh[i].y * sin
        val center = (across(454) + across(234)) * .5f
        val top = mesh[10].y * cos - mesh[10].x * sin
        x0 = center * cos - top * sin
        y0 = center * sin + top * cos
        width = max(across(454) - across(234), across(323) - across(93))
        if (width < 24f || span / width !in .33f..1.05f) invalid()
        points = mesh.map { p ->
            val x = p.x - x0
            val y = p.y - y0
            FacePoint((x * cos + y * sin) / width, (y * cos - x * sin) / width)
        }
        if (height !in .72f..1.85f || points[33].y !in .1f..(.75f * height)) invalid()
    }

    fun pixelX(x: Float, y: Float) = x0 + (x * cos - y * sin) * width
    fun pixelY(x: Float, y: Float) = y0 + (x * sin + y * cos) * width
}

private fun offset(value: Float, center: Float, reach: Float, weight: Float = 1f): Int =
    (((value - center) / reach).coerceIn(-1f, 1f) * weight * 100f).roundToInt()

/**
 * Project multiple locations to the editable control ranges. The neutral values and travel
 * are art direction for this character, not diagnostic thresholds or identity information.
 */
private fun FaceAxes.features(visible: (FacePoint) -> Boolean, warnings: MutableList<String>): FineFace {
    val p = points
    fun span(a: Int, b: Int) = abs(p[a].x - p[b].x)
    fun rise(a: Int, b: Int) = p[b].y - p[a].y
    val left = span(33, 133)
    val right = span(362, 263)
    if (left < .055f || right < .055f || abs(p[1].x) > .33f)
        throw IOException("脸部转得太侧，请换一张更正面的照片")
    val side = max(abs(p[1].x) / .22f, abs(left - right) / (left + right) / .32f)
    val confidence = (1.45f - side).coerceIn(.2f, 1f)
    if (confidence < .75f) warnings += "侧脸比例"
    val eyeWidth = (left + right) * .5f
    val gap = (span(33, 263) + span(133, 362)) * .5f
    val apertureL = (rise(159,145) + rise(158,153)) * .5f / left
    val apertureR = (rise(386,374) + rise(385,380)) * .5f / right
    val openness = if (abs(apertureL - apertureR) > .14f) max(apertureL, apertureR)
        else (apertureL + apertureR) * .5f
    val browGap = (rise(105,159) + rise(334,386) + rise(66,158) + rise(296,385)) * .25f
    val jawWidth = (span(172,397) + span(136,365) + span(150,379)) / 3f
    val eyes = if (listOf(159,386,145,374).count { visible(p[it]) } >= 2 && openness > .08f)
        confidence else { warnings += "眼形"; 0f }
    val brows = if (listOf(105,334,66,296).count { visible(p[it]) } >= 2) confidence
        else { warnings += "眉形"; 0f }
    val nose = if (visible(p[1])) confidence else { warnings += "鼻形"; 0f }
    val mouth = if (listOf(61,291,0,17).count { visible(p[it]) } >= 3) confidence
        else { warnings += "唇形"; 0f }
    return FineFace(
        faceWidth = offset(1f / height, .84f, .145f, confidence),
        jaw = offset(jawWidth, .735f, .145f, confidence),
        chin = offset(rise(17,152) / height, .16f, .065f, mouth),
        eyeSize = offset(eyeWidth, .208f, .055f, eyes),
        eyeOpen = offset(openness, .315f, .16f, eyes),
        eyeGap = offset(gap, .455f, .08f, confidence),
        eyeTilt = offset((rise(33,133) + rise(263,362)) / (2 * eyeWidth), .06f, .18f, eyes),
        browHeight = offset(browGap, .126f, .065f, brows),
        browTilt = offset((rise(70,107) + rise(300,336)) * .5f, -.014f, .075f, brows),
        noseWidth = offset(span(98,327), .245f, .085f, nose),
        noseLength = offset(rise(168,2) / height, .285f, .07f, nose),
        mouthWidth = offset(span(61,291), .36f, .13f, mouth),
        lip = offset((rise(0,13) + rise(14,17)) / height, .086f, .046f, mouth)
    )
}

private class ColorSample {
    private val histogram = Array(3) { IntArray(256) }
    private var size = 0

    fun add(color: Int) {
        for (c in 0..2) histogram[c][(color ushr (c * 8)) and 255]++
        size++
    }

    /** Channel medians suppress stray edge pixels, glare and deep shadows. Keep RGB, not an index. */
    fun median(minimum: Int): Int? {
        if (size < minimum) return null
        var rgb = 0
        for (c in 0..2) {
            var total = 0
            val part = histogram[c].indices.first { total += histogram[c][it]; 2 * total >= size }
            rgb = rgb or (part shl (c * 8))
        }
        return rgb
    }
}

// Bounded grid for each selected head, independent of the source image dimensions.
private const val SCALE = 112
private const val HALF = 96
private const val STRIDE = HALF * 2 + 1
private const val ABOVE = 64
private const val HAIR = 1
private const val SKIN = 3
private const val CLOTH = 4

private class HeadGrid(val axes: FaceAxes) {
    val kinds = ByteArray(STRIDE * (ABOVE + ((axes.height + 1.06f) * SCALE).roundToInt()))
    val rgb = IntArray(kinds.size)
    private val hair = BooleanArray(kinds.size)
    private val chin = (axes.height * SCALE).roundToInt()
    private val eyes = ((axes.points[33].y + axes.points[263].y) * .5f * SCALE).roundToInt()

    private fun cell(x: Int, y: Int) = (y + ABOVE) * STRIDE + x + HALF

    fun visible(point: FacePoint): Boolean {
        val x = (point.x * SCALE).roundToInt()
        val y = (point.y * SCALE).roundToInt()
        if (abs(x) > HALF - 2 || y !in (-ABOVE + 2)..(chin + 5)) return false
        var found = 0
        for (dy in -2..2) for (dx in -2..2)
            if (kinds[cell(x + dx, y + dy)].toInt() == SKIN) found++
        return found > 10
    }

    /** Keep hair connected to this head; ignore a second person's hair or isolated mask specks. */
    fun selectHair() {
        val queue = IntArray(kinds.size)
        var end = 0
        fun visit(i: Int) {
            if (i !in hair.indices || hair[i] || kinds[i].toInt() != HAIR) return
            hair[i] = true
            queue[end++] = i
        }
        for (y in -39..eyes) for (x in -60..60) {
            if (y <= 15 || abs(x) >= 43) visit(cell(x,y))
        }
        var next = 0
        while (next < end) {
            val i = queue[next++]
            if (i % STRIDE > 0) visit(i - 1)
            if (i % STRIDE < STRIDE - 1) visit(i + 1)
            visit(i - STRIDE)
            visit(i + STRIDE)
        }
    }

    fun colors(): Triple<Int?,Int?,Int?> {
        val hairColor = ColorSample()
        val skinColor = ColorSample()
        val clothColor = ColorSample()
        val lip = (axes.points[0].y * SCALE).roundToInt()
        for (i in kinds.indices) {
            val horizontal = abs(i % STRIDE - HALF)
            val y = i / STRIDE - ABOVE
            val kind = kinds[i].toInt()
            when {
                hair[i] && y <= chin + 10 -> hairColor.add(rgb[i])
                // Use cheeks, avoiding lips, eye sockets and the brighter nose bridge.
                kind == SKIN && horizontal in 13..37 && y in (eyes+7)..lip -> skinColor.add(rgb[i])
                kind == CLOTH && horizontal <= 64 && y in (chin+5)..(chin+109) -> clothColor.add(rgb[i])
            }
        }
        val skin = skinColor.median(95)?.takeUnless { color ->
            val channels = listOf(color shr 16, (color shr 8) and 255, color and 255)
            channels.max() < 30 || channels.min() > 246
        }
        return Triple(skin, hairColor.median(90), clothColor.median(180))
    }

    fun shape(): HairShape {
        fun median(values: List<Int>) = values.sorted()[values.size / 2]
        fun edge(x: Int, range: IntProgression): Int? {
            var run = 0
            for (y in range) {
                run = if (hair[cell(x,y)]) run + 1 else 0
                if (run >= 3) return y - 2 * range.step
            }
            return null
        }
        val crown = median((-35..35 step 3).map { x -> -(edge(x, -ABOVE..10) ?: 0) })
        val brows = ((axes.points[105].y + axes.points[334].y) * .5f * SCALE).roundToInt().coerceIn(16,60)
        val fringe = List(7) { i ->
            val center = (i - 3) * 13
            val depth = median((center-4..center+4).map { edge(it, brows downTo -12) ?: 0 })
            (depth * 100 / brows).coerceIn(0,100)
        }
        fun side(sign: Int) = List(8) { level ->
            // Match the first four rows to the head; subsequent rows follow the shoulders.
            val row = if (level < 3) (chin * (.36f + level * .213f)).roundToInt()
                else chin + (level - 3) * 24
            median((row - 5..row + 5).map { y ->
                var run = 0
                var score = 0
                for (x in HALF downTo 34) {
                    run = if (hair[cell(sign*x, y)]) run + 1 else 0
                    if (run == 3) {
                        score = ((x + 2 - .40f * SCALE) / (.45f * SCALE) * 100f).roundToInt().coerceIn(1,100)
                        break
                    }
                }
                score
            })
        }
        return HairShape((crown * 200 / SCALE).coerceIn(0,100), side(-1), side(1), fringe)
    }
}

internal fun measurePhoto(
    points: Mesh, width: Int, height: Int, rgb: IntArray, labels: ByteArray, nearby: List<Mesh> = emptyList()
): MeasuredLook {
    require(width > 0 && height > 0 && width * height == rgb.size && labels.size == rgb.size)
    val axes = FaceAxes(points)
    val grid = HeadGrid(axes)
    val others = nearby.filter { it.size >= 468 }.map {
        val x = (it[234].x + it[454].x) * .5f
        val y = (it[234].y + it[454].y) * .5f
        val radius = hypot(it[234].x - it[454].x, it[234].y - it[454].y).coerceAtLeast(1f)
        Triple(x, y, radius)
    }
    for (i in grid.kinds.indices) {
        val x = (i % STRIDE - HALF).toFloat() / SCALE
        val y = (i / STRIDE - ABOVE).toFloat() / SCALE
        val px = axes.pixelX(x,y).roundToInt()
        val py = axes.pixelY(x,y).roundToInt()
        if (px !in 0 until width || py !in 0 until height) continue
        // Where two heads touch, reserve a pixel for the closer face, accounting for scale.
        if (others.isNotEmpty()) {
            val d = x*x + (y-axes.height*.5f) * (y-axes.height*.5f)
            if (others.any { (cx, cy, scale) ->
                val dx = (px - cx) / scale
                val dy = (py - cy) / scale
                dx*dx + dy*dy < d
            }) continue
        }
        val from = py * width + px
        grid.kinds[i] = labels[from]
        grid.rgb[i] = rgb[from]
    }
    grid.selectHair()
    val warnings = mutableListOf<String>()
    val fine = axes.features(grid::visible, warnings)
    val (skin,hair,cloth) = grid.colors()
    if (hair == null) warnings += "发型与发色"
    if (skin == null) warnings += "肤色"
    if (cloth == null) warnings += "上衣颜色"
    val open = grid.visible(axes.points[17]) && axes.points[14].y - axes.points[13].y > .046f
    return MeasuredLook(fine, if (hair == null) null else grid.shape(), skin, hair, cloth, open, warnings)
}
