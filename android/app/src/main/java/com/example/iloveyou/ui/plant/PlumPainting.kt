package com.example.iloveyou.ui.plant

import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import kotlin.math.min
import kotlin.random.Random

/**
 * A deliberately asymmetric silhouette: one old trunk leans into the wind,
 * three broad limbs and one ascending crown. Coordinates are in painting space.
 * Flower positions are stable across visits; growth opens the next set of buds.
 */
internal class PlumPainting(
    care: Int,
    private val flowers: Int,
    private val leaves: Int,
    private val moss: Int,
    seed: Long,
) {
    private val random = Random(seed)
    private val scale = .56f + .44f * care.coerceIn(0, 100) / 100f
    // Reveal the primary limbs before the smaller twigs. Every pair of leaves
    // has an existing supporting stem, even on the youngest plant.
    private val exposed = maxOf(8 + care * 32 / 100, flowers, (leaves + 1) / 2)
    private val canopy = Random(seed + 41)
    private val lean = (random.nextFloat() - .5f) * .09f
    val blooms = mutableListOf<Offset>()
    val lichen = mutableListOf<Offset>()

    private fun mark(at: Offset): Offset {
        val y = at.y - 339
        return Offset(
            192 + (at.x - 192 + y * lean) * scale,
            339 + y * scale
        )
    }

    private fun branch(width: Int, vararg values: Int): Limb {
        val joints = List(values.size / 2) { i ->
            Offset(values[i * 2].toFloat(), values[i * 2 + 1].toFloat())
        }
        return Limb(width.toFloat(), joints)
    }

    private data class Limb(val width: Float, val joints: List<Offset>)

    // The first 8 form a complete little tree, later blossoms fill in between.
    private val stems = listOf(
        branch(5, 215, 143, 197, 120, 191, 96, 177, 89, 167, 72),
        branch(4, 94, 202, 78, 185, 50, 186, 38, 164),
        branch(6, 280, 233, 289, 204, 310, 183, 303, 160),
        branch(4, 126, 215, 129, 178, 115, 167, 106, 144),
        branch(5, 291, 119, 316, 114, 337, 88, 364, 83),
        branch(4, 99, 283, 78, 272, 61, 274, 44, 262),
        branch(5, 308, 219, 338, 219, 351, 203, 381, 207),
        branch(4, 242, 108, 239, 83, 249, 67, 248, 38),

        branch(6, 84, 248, 71, 230, 39, 224, 18, 206),
        branch(4, 179, 171, 172, 148, 161, 139, 154, 119),
        branch(5, 218, 165, 238, 157, 250, 142, 271, 137),
        branch(4, 298, 228, 320, 243, 350, 237, 373, 246),
        branch(3, 189, 93, 178, 71, 183, 47, 169, 36),
        branch(3, 310, 185, 333, 172, 339, 145, 356, 132),
        branch(3, 107, 226, 75, 212, 56, 211, 48, 197),
        branch(4, 244, 103, 272, 85, 292, 87, 307, 72),

        branch(4, 181, 184, 157, 186, 143, 174, 141, 153),
        branch(4, 170, 246, 157, 228, 160, 212, 153, 195),
        branch(4, 224, 243, 245, 266, 260, 268, 278, 284),
        branch(3, 79, 185, 71, 164, 72, 149, 60, 138),
        branch(3, 334, 90, 353, 103, 375, 97),
        branch(3, 197, 121, 207, 94, 207, 73, 221, 60),
        branch(4, 286, 205, 273, 185, 258, 175, 255, 162),
        branch(4, 137, 284, 113, 297, 84, 297, 71, 308),

        branch(3, 294, 118, 302, 107, 300, 96, 286, 85),
        branch(3, 347, 205, 356, 186, 376, 167),
        branch(2, 141, 173, 131, 141, 135, 120, 120, 99),
        branch(3, 92, 205, 94, 168, 86, 150),
        branch(4, 245, 235, 253, 221, 244, 205, 252, 192),
        branch(3, 159, 137, 139, 99, 121, 80),
        branch(3, 201, 196, 180, 166, 185, 136),
        branch(3, 303, 226, 311, 247, 330, 264, 336, 281),

        branch(3, 218, 144, 242, 133, 261, 121, 265, 107),
        branch(3, 46, 226, 27, 243, 13, 244),
        branch(2, 173, 87, 151, 82, 136, 58),
        branch(3, 253, 102, 266, 76, 281, 51, 301, 44),
        branch(2, 328, 176, 330, 159, 308, 128),
        branch(3, 104, 257, 93, 243, 89, 217),
        branch(3, 234, 262, 258, 252, 287, 251, 307, 270),
        branch(3, 209, 230, 227, 207, 225, 181, 211, 163)
    )

    fun paint(wash: Wash) = with(wash) {
        canvas.save()
        canvas.scale(scale, scale, 192f, 339f)
        canvas.skew(lean, 0f)
        canvas.translate(-339f * lean, 0f)
        // Transparent colour behind buds gives the effect of wet paint bleeding.
        stems.take(exposed).forEach { stem ->
            val joint = stem.joints.last()
            glow(joint.x, joint.y, 28f, tone(0x45fe7880, 0x38ff8699))
        }
        val limbs = listOf(
            branch(13, 177, 258, 191, 209, 176, 174, 179, 162),
            branch(12, 173, 276, 136, 285, 114, 280, 91, 284),
            branch(16, 198, 237, 249, 235, 271, 239, 303, 225, 318, 211),
            branch(13, 183, 249, 138, 231, 116, 202, 86, 202),
            branch(7, 139, 229, 107, 257, 84, 248, 64, 233),
            branch(11, 211, 196, 218, 146, 244, 103, 269, 91),
            branch(7, 217, 159, 257, 138, 291, 119, 305, 109),
            branch(6, 119, 206, 105, 228, 79, 214),
            branch(5, 225, 244, 236, 263, 255, 271)
        )
        limbs.forEach { inkLimb(it) }
        trunk()
        stems.take(exposed).forEach { stem ->
            inkLimb(stem)
            with(stem.joints) {
                subList(1, size).forEachIndexed { index, node ->
                    val direction = if (node.x < get(index).x) -1f else 1f
                    val end = node + Offset(direction * (random.nextFloat() * 19 - 6), -3 - random.nextFloat() * 17)
                    val mid = lerp(node, end, .5f) + Offset(random.nextFloat() * 6 - 3, 0f)
                    inkLimb(Limb(random.nextFloat() + .95f, listOf(node, mid, end)))
                    bud(end, 1.3f + random.nextFloat() * 2.3f)
                    if (random.nextBoolean()) bud(mid, 1.4f + random.nextFloat() * 2f)
                }
                bud(last(), 2.8f)
            }
        }
        // Attach each leaf to a twig. Generate all outlines on every visit so
        // newly acquired leaves never reshuffle the earlier petals.
        repeat(72) { index ->
            val stem = stems[index / 2]
            val start = index % 2
            val at = lerp(stem.joints[start], stem.joints[start + 1], canopy.nextFloat())
            val angle = canopy.nextFloat() * 130 - 65
            val size = 6 + canopy.nextFloat() * 11
            if (index < leaves) leaf(at, angle, size, index)
        }
        stems.forEachIndexed { index, limb ->
            val joints = limb.joints
            val at = lerp(joints[joints.lastIndex - 1], joints.last(), .54f)
            val size = when {
                index < 8 -> 12f + canopy.nextFloat() * 4
                index < 20 -> 10.5f + canopy.nextFloat() * 2
                else -> 7.5f + canopy.nextFloat() * 4
            }
            val angle = canopy.nextFloat() * 360f
            if (index < flowers) {
                blossom(at, size, angle, index)
                blooms.add(mark(at))
            }
        }
        mossSpots()
        canvas.restore()
    }

    private fun Wash.inkLimb(limb: Limb) {
        val ink = tone(0xff44272a.toInt(), 0xff2b1929.toInt())
        val auburn = tone(0xff885039.toInt(), 0xff5c3941.toInt())
        val edge = tone(0xffb87958.toInt(), 0xff936961.toInt())
        var width = limb.width
        limb.joints.zipWithNext { a, b ->
            val radius = width / 2f
            val diff = b - a
            val normal = Offset(diff.y, -diff.x) / diff.getDistance().coerceAtLeast(1f)
            val factor = if (limb.width > 6) .71f else .62f
            val start = a + normal * radius
            val tip = b + normal * (radius * factor)
            val end = b - normal * (radius * factor)
            val back = a - normal * radius
            val dent = lerp(start, tip, .42f) + normal * (radius * .3f)
            path(ink) {
                moveTo(start.x, start.y)
                lineTo(dent.x, dent.y)
                lineTo(tip.x, tip.y)
                lineTo(end.x, end.y)
                lineTo(back.x, back.y)
                close()
            }
            dot(a.x, a.y, radius, ink)
            dot(b.x, b.y, radius * factor, ink)
            if (width > 2) {
                val sheen = normal * (.22f * radius)
                line(a.x + sheen.x, a.y + sheen.y, b.x, b.y, auburn, width * .31f)
                line(dent.x, dent.y, tip.x, tip.y, edge, width * .082f)
            }
            width *= factor
        }
    }

    private fun Wash.trunk() {
        val bark = tone(0xff38242a.toInt(), 0xff211a29.toInt())
        val wood = tone(0xff6a3931.toInt(), 0xff533547.toInt())
        val warm = tone(0xff9d6046.toInt(), 0xff9a6265.toInt())
        val rim = tone(0xffde975b.toInt(), 0xffce9583.toInt())

        // A bent weathered trunk painted as nested flowing ribbons of bark.
        path(bark) {
            moveTo(132f, 344f)
            quadTo(186f, 330f, 158f, 296f)
            cubicTo(125f, 255f, 165f, 236f, 185f, 221f)
            quadTo(208f, 204f, 198f, 174f)
            quadTo(184f, 152f, 202f, 129f)
            lineTo(220f, 102f)
            quadTo(209f, 126f, 205f, 144f)
            quadTo(203f, 151f, 215f, 171f)
            cubicTo(234f, 209f, 218f, 234f, 198f, 251f)
            cubicTo(163f, 277f, 234f, 299f, 207f, 329f)
            quadTo(208f, 333f, 254f, 342f)
            lineTo(205f, 340f)
            lineTo(183f, 347f)
            lineTo(187f, 335f)
            close()
        }
        path(wood) {
            moveTo(149f, 339f)
            quadTo(188f, 324f, 163f, 293f)
            cubicTo(137f, 265f, 161f, 245f, 189f, 223f)
            quadTo(212f, 199f, 199f, 161f)
            quadTo(224f, 206f, 201f, 229f)
            cubicTo(181f, 253f, 159f, 255f, 186f, 289f)
            quadTo(219f, 319f, 174f, 337f)
            close()
        }
        path(warm) {
            moveTo(171f, 332f)
            quadTo(188f, 320f, 179f, 302f)
            cubicTo(183f, 309f, 147f, 273f, 158f, 257f)
            quadTo(162f, 247f, 184f, 231f)
            quadTo(149f, 266f, 180f, 294f)
            quadTo(205f, 322f, 171f, 332f)
        }
        path(wood) {
            moveTo(221f, 338f)
            quadTo(198f, 334f, 201f, 325f)
            cubicTo(215f, 299f, 162f, 276f, 198f, 247f)
            cubicTo(176f, 281f, 226f, 280f, 207f, 326f)
            close()
        }
        path(rim, 1.18f) {
            moveTo(212f, 164f)
            cubicTo(239f, 212f, 206f, 236f, 184f, 260f)
            moveTo(198f, 294f)
            quadTo(207f, 308f, 199f, 324f)
            moveTo(138f, 342f)
            quadTo(180f, 326f, 171f, 309f)
        }
        path(bark, 1.54f) {
            moveTo(161f, 337f)
            quadTo(186f, 315f, 167f, 294f)
            moveTo(197f, 306f)
            quadTo(163f, 274f, 171f, 259f)
            moveTo(176f, 247f)
            quadTo(205f, 221f, 209f, 210f)
        }
        // Whorls of exposed heartwood.
        canvas.save()
        canvas.rotate(-22f, 190f, 304f)
        oval(190f, 304f, 5f, 13f, warm)
        oval(190f, 304f, 3.5f, 10f, bark)
        oval(190f, 307f, 2f, 5f, wood)
        canvas.restore()
    }

    private fun Wash.bud(at: Offset, size: Float) {
        val shade = random.nextInt(3)
        val color = when (shade) {
            0 -> 0xffc82e49.toInt()
            1 -> 0xfff96974.toInt()
            else -> 0xffffa2a5.toInt()
        }
        dot(at.x, at.y, size * 1.14f, tone(0xff9e3c3e.toInt(), 0xff992d46.toInt()))
        dot(at.x + size * .21f, at.y - size * .42f, size, color)
        dot(at.x + size * .57f, at.y - size * .82f, size * .35f, 0xffffdfbe.toInt())
    }

    private fun Wash.leaf(at: Offset, angle: Float, size: Float, index: Int) {
        val green = if (index % 3 == 0) tone(0xff779353.toInt(), 0xff77a885.toInt())
            else tone(0xff2f6957.toInt(), 0xff29716c.toInt())
        val midrib = tone(0xffc3c773.toInt(), 0xffa9c594.toInt())
        canvas.save()
        canvas.translate(at.x, at.y)
        canvas.rotate(angle + if (index % 2 == 0) -60f else 45f)
        path(green) {
            moveTo(0f, 0f)
            quadTo(-size * .41f, -size * .47f, 1f, -size)
            quadTo(size * .37f, -size * .48f, 0f, 0f)
        }
        path(midrib, .55f) {
            moveTo(0f, 0f)
            quadTo(-1f, -size * .3f, .62f, -size * .8f)
        }
        canvas.restore()
    }

    private fun Wash.blossom(at: Offset, size: Float, angle: Float, index: Int) {
        val pale = index % 5 == 1 || index % 7 == 6
        val dark = index % 4 == 0
        val rim = when {
            pale -> 0xfffffaeb.toInt()
            dark -> 0xffff8c93.toInt()
            else -> 0xffffd1be.toInt()
        }
        val petal = when {
            pale -> 0xffffdfda.toInt()
            dark -> 0xffdf204d.toInt()
            else -> 0xffff7181.toInt()
        }
        val centre = if (pale) 0xffec7589.toInt() else 0xffb11a41.toInt()
        canvas.save()
        canvas.translate(at.x, at.y)
        canvas.rotate(angle)
        canvas.scale(size / 10f, size / 10f * if (index % 6 == 0) .75f else 1f)
        glow(0f, 0f, 18f, alpha(rim, 129))
        repeat(5) { petalIndex ->
            canvas.rotate(72f)
            canvas.save()
            if (petalIndex == 1 || petalIndex == 4) canvas.scale(.92f, .86f)
            path(rim) {
                moveTo(0f, 1f)
                cubicTo(-8f, -4f, -4.1f, -11.7f, -.4f, -9.8f)
                cubicTo(4.9f, -11f, 6.3f, -3.5f, 0f, 1f)
            }
            path(petal) {
                moveTo(0f, 0f)
                cubicTo(-6.8f, -4f, -4f, -10.4f, 1f, -9.1f)
                cubicTo(3.4f, -9.7f, 5f, -3.4f, 0f, 0f)
            }
            oval(.25f, -2.5f, 1.65f, 3.05f, alpha(centre, 88))
            line(-.4f, -1.5f, -1.55f, -6.7f, alpha(rim, 142), .45f)
            line(.1f, -1.1f, 1.15f, -5.4f, alpha(rim, 135), .45f)
            canvas.restore()
        }
        dot(0f, 0f, 2.3f, centre)
        repeat(11) { i ->
            canvas.rotate(360f / 11)
            val length = if (i % 2 == 0) -4.6f else -3.4f
            line(0f, 0f, 0f, length, 0xffffe08c.toInt(), .4f)
            dot(0f, length, .62f, 0xffffed95.toInt())
        }
        dot(0f, 0f, .9f, 0xffffd16a.toInt())
        canvas.restore()
    }

    private fun Wash.mossSpots() {
        val locations = listOf(
            Offset(163f, 266f), Offset(193f, 302f), Offset(206f, 214f),
            Offset(186f, 322f), Offset(210f, 190f), Offset(178f, 246f),
            Offset(181f, 286f), Offset(199f, 231f)
        )
        repeat(min(moss, 45)) { i ->
            val cluster = locations[i % locations.size]
            val spot = if (i < locations.size) cluster else cluster + Offset(
                canopy.nextFloat() * 19 - 9, canopy.nextFloat() * 21 - 10)
            lichen.add(mark(spot))
            canvas.save()
            canvas.translate(spot.x, spot.y)
            if (i >= locations.size) canvas.scale(.56f, .56f)
            glow(0f, 0f, 24f, 0x9961ad85.toInt())
            repeat(18) { j ->
                val x = canopy.nextFloat() * 13 - 6
                val y = canopy.nextFloat() * 13 - 6
                val radius = .6f + canopy.nextFloat() * 3
                dot(x, y, radius, if (j % 2 == 0) 0xff14594f.toInt() else 0xff538862.toInt())
                dot(x, y - 1, radius * .62f, 0xffa0bc69.toInt())
            }
            dot(0f, 0f, 2f, Color.WHITE)
            canvas.restore()
        }
    }
}
