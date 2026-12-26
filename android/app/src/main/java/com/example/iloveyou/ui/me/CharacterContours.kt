package com.example.iloveyou.ui.me

import android.graphics.Path
import android.graphics.PointF

/**
 * Logical head space: eye line y=-52, jaw y=-17, chin y=11.
 * Each discrete cheek preset supplies an initial curve. Continuous measurements adjust
 * the corner of the jaw, the sweep to the chin and its height independently.
 */
internal fun faceOutline(face: FineFace, preset: Int, manga: Boolean): Path {
    val jaw = face.jaw.coerceIn(-100, 100) * .119f
    val chin = face.chin.coerceIn(-100, 100) * .097f
    val cheek = when (preset) {
        1 -> 73f
        2 -> 62f
        3 -> 78f
        else -> if (manga) 64f else 68f
    }
    val angle = (cheek + jaw).coerceIn(48f, 82f)
    val flat = when (preset) {
        1 -> 48f
        2 -> 15f
        3 -> 61f
        else -> if (manga) 18f else 34f
    }
    val base = (flat + jaw * .5f).coerceIn(8f, angle - 6f)
    val bottom = (if (preset == 2 || manga) 14f else 11f) + chin
    val y = (if (preset == 3) -14f else -20f) + chin * .43f
    val cheekbone = if (preset == 3) 85f else 82f
    return Path().apply {
        moveTo(0f, -150f)
        cubicTo(-79f, -150f, -cheekbone, -107f, -cheekbone, -74f)
        cubicTo(-cheekbone, -51f, -angle - 5f, y - 9f, -angle, y)
        cubicTo(-angle + 7f, y + 12f, -base, bottom, 0f, bottom)
        cubicTo(base, bottom, angle - 7f, y + 12f, angle, y)
        cubicTo(angle + 5f, y - 9f, cheekbone, -51f, cheekbone, -74f)
        cubicTo(cheekbone, -107f, 79f, -150f, 0f, -150f)
        close()
    }
}

/** A sequence of cubic segments through the sampled points. No image or landmark data. */
private fun Path.trace(samples: List<PointF>) {
    for (i in 0 until samples.lastIndex) {
        val a = samples[(i - 1).coerceAtLeast(0)]
        val b = samples[i]
        val c = samples[i + 1]
        val d = samples[(i + 2).coerceAtMost(samples.lastIndex)]
        cubicTo(
            b.x + (c.x - a.x) / 6f, b.y + (c.y - a.y) / 6f,
            c.x - (d.x - b.x) / 6f, c.y - (d.y - b.y) / 6f, c.x, c.y
        )
    }
}

/**
 * A crown and two independent curtains of hair. Eight samples run down each side of the
 * head. Seven samples run across the forehead, in screen order. Clamp the fringe above
 * the brows and shorten straight lengths on rounder characters to leave clothing visible.
 */
internal class CutLines(shape: HairShape, covered: Boolean, chibi: Boolean) {
    val back = Path()
    val strands = Path()
    val front = Path()
    val highlights = Path()
    val parting = Path()

    private val drop = if (chibi) 22f else 31f

    private fun radius(sample: Int) = (68f + sample.coerceIn(0, 100) * .67f).coerceAtMost(122f)

    private fun side(samples: List<Int>, direction: Float): Float {
        val widths = samples.take(8)
        val last = widths.indexOfLast { it > 0 }
        val temple = radius(widths.firstOrNull() ?: 0).coerceIn(87f, 111f)
        if (last < 1) return temple
        val curve = (0..last).map { i ->
            // Shoulders can cause a one-row hole in a long lock. Bridge that gap softly.
            val width = if (i == 0) temple else if (widths[i] > 0) radius(widths[i])
                else radius((widths[i - 1] + widths[i + 1]) / 2)
            PointF(width * direction, -92f + drop * i)
        }
        val end = curve.last()
        back.apply {
            moveTo(0f, -119f)
            quadTo(direction * (temple - 12f), -148f, curve.first().x, curve.first().y)
            trace(curve)
            quadTo(end.x + 4f * direction, end.y + 14f, end.x - 7f * direction, end.y + 22f)
            quadTo(end.x - 17f * direction, end.y + 27f, end.x - 21f * direction, end.y + 14f)
            // Feather the tips rather than closing the silhouette with a straight line.
            quadTo(end.x - 28f * direction, end.y + 24f, end.x - 44f * direction, end.y + 26f)
            quadTo(direction * 3f, end.y - 10f, 0f, -65f)
            close()
        }
        val sheen = curve.map { PointF(it.x - 10f * direction, it.y) }
        strands.moveTo(sheen.first().x, sheen.first().y)
        strands.trace(sheen)
        return temple
    }

    init {
        val l = side(shape.left, -1f)
        val r = side(shape.right, 1f)
        val top = if (covered) -158f else -157f - shape.crown.coerceIn(0, 100) * .32f
        val fringe = List(7) { i ->
            // The closed crown path travels right-to-left here, opposite to the samples.
            val depth = (shape.fringe.getOrNull(6 - i) ?: 48).coerceIn(0, 100)
            PointF(57f - i * 19f, -129f + depth * .418f)
        }
        val split = fringe.minBy { it.y }.x * .55f
        val leftTip = if ((shape.left.getOrNull(2) ?: 0) > 0) -17f else -39f
        val rightTip = if ((shape.right.getOrNull(2) ?: 0) > 0) -17f else -39f
        front.apply {
            moveTo(-82f, leftTip)
            quadTo(-l - 4f, -65f, -l, -93f)
            cubicTo(-l + 2f, top + 26f, split - 48f, top - 8f, split, top + 3f)
            cubicTo(split + 47f, top - 9f, r - 4f, top + 27f, r, -93f)
            quadTo(r + 4f, -65f, 82f, rightTip)
            cubicTo(66f, -49f, 78f, fringe.first().y + 12f, 57f, fringe.first().y)
            trace(fringe)
            cubicTo(-78f, fringe.last().y + 12f, -66f, -49f, -82f, leftTip)
            close()
        }
        // Use the same part as the fitted fringe so highlights follow asymmetrical styles.
        highlights.apply {
            moveTo(-l + 20f, -110f)
            quadTo(-l + 31f, top + 16f, split - 15f, top + 18f)
            moveTo(split + 15f, top + 17f)
            quadTo(r - 39f, top + 17f, r - 22f, -121f)
        }
        parting.apply {
            moveTo(split, top + 4f)
            quadTo(split - 4f, top + 19f, split - 21f, top + 28f)
            moveTo(split + 1f, top + 4f)
            quadTo(split + 4f, top + 19f, split + 29f, top + 31f)
            moveTo(-l + 6f, -57f)
            quadTo(-l + 16f, -120f, split - 22f, top + 36f)
            moveTo(r - 9f, -71f)
            quadTo(r - 24f, -121f, split + 30f, top + 39f)
        }
    }
}
