package com.example.iloveyou.ui.me

import android.graphics.Canvas as Surface
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.core.graphics.ColorUtils

// Palette positions are part of the saved wardrobe and photo matching format. Append only.
internal val HairPalette = listOf(
    Color(0xFF302633), Color(0xFF59362F), Color(0xFF92563B), Color(0xFFD49A5C),
    Color(0xFFC4BAC1), Color(0xFF394F77), Color(0xFF815580), Color(0xFF9C3B43)
)
internal val SkinPalette = listOf(
    Color(0xFFFFDDC3), Color(0xFFF9C59D), Color(0xFFEDB182),
    Color(0xFFD4956F), Color(0xFFA76547), Color(0xFF704232)
)
internal val ClothPalette = listOf(
    Color(0xFFBB4857), Color(0xFF3A7568), Color(0xFFCB802B), Color(0xFF8A669E),
    Color(0xFF5087B7), Color(0xFF382E36), Color(0xFFF4E3CA), Color(0xFF344665),
    Color(0xFFE4A3AC), Color(0xFF87A171), Color(0xFFA87451), Color(0xFF69616A)
)

private val ink = 0xFF302331.toInt()
private val ivory = 0xFFFFF6DF.toInt()
private val snow = 0xFFFFFFFF.toInt()
private val gold = 0xFFF2BA62.toInt()
private val camellia = 0xFFC33255.toInt()
private fun mix(a: Int, b: Int, portion: Float) = ColorUtils.blendARGB(a, b, portion)
private fun shadow(c: Int, portion: Float = .23f) = mix(c, ink, portion)
private fun light(c: Int, portion: Float = .25f) = mix(c, ivory, portion)
private fun alpha(c: Int, fraction: Float) = ColorUtils.setAlphaComponent(c, (fraction * 255).toInt())
private fun List<Color>.paint(index: Int) = getOrElse(index) { first() }.toArgb()
private fun Int.opaque() = this or 0xFF000000.toInt()
private fun Int?.offset() = (this ?: 0).coerceIn(-100, 100) / 100f

/** A single joint system anchors all three drawings at the feet. Preferred width / height = 0.8. */
@Composable
fun CharacterArt(look: Look, modifier: Modifier = Modifier) =
    DrawFigure(look, modifier, closeUp = false)

/** Use the exact same head geometry and styling in the mirror and the frame. */
@Composable
internal fun HeadStudy(look: Look, modifier: Modifier = Modifier) =
    DrawFigure(look, modifier.clipToBounds(), closeUp = true)

@Composable
private fun DrawFigure(look: Look, modifier: Modifier, closeUp: Boolean) {
    // Static SVG strings are shared across redraws. Each dynamic curve replaces its predecessor.
    val paths = remember { mutableMapOf<String, Path>() }
    val locks = remember(look.locks, look.hat, look.style) {
        look.locks?.let { CutLines(it, look.hat >= 2, look.style == "chibi") }
    }
    val outline = remember(look.fine, look.face, look.style) {
        look.fine?.let { faceOutline(it, look.face, look.style == "manga") }
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawIntoCanvas { Figure(it.nativeCanvas, look, paths, locks, outline).draw(w, h, closeUp) }
    }
}

private class Figure(
    val canvas: Surface,
    val look: Look,
    val paths: MutableMap<String, Path>,
    val locks: CutLines?,
    val outline: Path?
) {
    private val manga = look.style == "manga"
    private val chibi = look.style == "chibi"
    private val emoji = look.style == "emoji"
    private val line = when {
        manga -> 3.6f
        chibi || emoji -> 1.8f
        else -> 1.5f
    }
    private val pigment = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val detail = look.fine
    private val eyeX = 37f + detail?.eyeGap.offset() * 6.5f
    private val hair = look.hairRgb?.opaque() ?: HairPalette.paint(look.hairColor)
    private val skin = look.skinRgb?.opaque() ?: SkinPalette.paint(look.skin)
    private val cheek = mix(skin, 0xFFDE574C.toInt(), .52f)
    private val cloth = look.topRgb?.opaque() ?: ClothPalette.paint(look.color)
    private val pants = ClothPalette.paint(look.pantsColor)
    private val coat = when (look.jacket) {
        1 -> 0xFF446D95.toInt()
        2 -> 0xFFB9875B.toInt()
        3 -> pants
        else -> cloth
    }
    private val trim = if (look.topRgb != null) {
        if (ColorUtils.calculateLuminance(cloth) > .47) shadow(cloth, .72f) else ivory
    } else if (look.color in listOf(2, 6, 8, 9)) shadow(cloth, .64f) else ivory
    private val belt = mix(pants, gold, .75f)
    private val edge = if (manga) ink else alpha(ink, .46f)

    private fun paint(tone: Int, width: Float = 0f): Paint = pigment.apply {
        color = tone
        style = if (width == 0f) Paint.Style.FILL else Paint.Style.STROKE
        strokeWidth = width
    }

    private fun shape(data: String): Path = paths.getOrPut(data) {
        PathParser().parsePathString(data).toPath().asAndroidPath()
    }

    private fun fill(data: String, tone: Int) = canvas.drawPath(shape(data), paint(tone))
    private fun line(data: String, tone: Int, width: Float = line) = canvas.drawPath(shape(data), paint(tone, width))
    private fun piece(data: String, tone: Int, outline: Int = edge, weight: Float = line) {
        fill(data, tone)
        line(data, outline, weight)
    }
    private fun wash(data: String, a: Int, b: Int, y0: Float, y1: Float) =
        wash(shape(data), a, b, y0, y1)
    private fun wash(data: Path, a: Int, b: Int, y0: Float, y1: Float) {
        val p = paint(snow)
        p.shader = LinearGradient(-35f, y0, 50f, y1, a, b, Shader.TileMode.CLAMP)
        canvas.drawPath(data, p)
        p.shader = null
    }
    private fun oval(x: Float, y: Float, rx: Float, ry: Float, tone: Int, width: Float = 0f) =
        canvas.drawOval(x - rx, y - ry, x + rx, y + ry, paint(tone, width))

    private fun dot(x: Float, y: Float, r: Float, tone: Int) = canvas.drawCircle(x, y, r, paint(tone))

    private inline fun layer(
        x: Float = 0f, y: Float = 0f, angle: Float = 0f,
        sx: Float = 1f, sy: Float = 1f, content: () -> Unit
    ) {
        val count = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angle)
        canvas.scale(sx, sy)
        content()
        canvas.restoreToCount(count)
    }

    private inline fun mirror(content: (Boolean) -> Unit) {
        content(false)
        layer(sx = -1f) { content(true) }
    }

    private fun plum(x: Float, y: Float, scale: Float, shade: Int) {
        layer(x, y, -17f, scale, scale) {
            repeat(5) {
                oval(0f, -8f, 6.2f, 7.1f, shade)
                canvas.rotate(72f)
            }
            dot(0f, 0f, 4f, gold)
            repeat(5) {
                line("M0 -2 L0 -7", ivory, 1.1f)
                dot(0f, -7f, 1.2f, ivory)
                canvas.rotate(72f)
            }
        }
    }

    fun draw(width: Float, height: Float, closeUp: Boolean) {
        if (width <= 0f || height <= 0f) return
        val scale = minOf(width / 368f, height / 480f)
        val heightScale = when {
            chibi -> .74f
            emoji -> .77f
            manga -> 1.22f
            else -> 1.07f
        } + (look.heightStep.coerceIn(1, 5) - 3) * .037f
        val breadth = when {
            chibi || emoji -> 1.17f
            manga -> .98f
            else -> 1.04f
        } * (1f + (look.widthStep.coerceIn(1, 5) - 3) * .063f)
        val headSize = when {
            chibi || emoji -> 1.22f
            manga -> .685f
            else -> .842f
        }
        val tilt = if (look.prop == "book") -3f else 2f
        val headWidth = if (emoji) headSize else headSize * (1f + detail?.faceWidth.offset() * .112f)
        val zoom = if (closeUp) minOf(width / 291f, height / 260f) / headSize else scale
        val bottom = if (closeUp) height * .5f + 80f * headSize * zoom else height - 13f * scale
        layer(width / 2f, bottom, sx = zoom, sy = zoom) {
            if (!closeUp) {
                oval(0f, 0f, 100f * breadth, 10f, 0x252D2129)
                oval(0f, 0f, 61f * breadth, 6f, 0x162D2129)
                canvas.translate(0f, -240f * heightScale)
            }
            if (!emoji) layer(angle = tilt, sx = headWidth, sy = headSize) { backHair() }
            layer(sx = breadth, sy = heightScale) {
                if (!closeUp) legs()
                clothes()
                arms(breadth)
                if (look.motif.length == 64) embroidery(breadth, heightScale)
                // Keep the lens and book upright when a short character has a broad torso.
                canvas.save()
                canvas.scale(1f, (breadth / heightScale).coerceIn(.89f, 1.48f), 0f, 72f)
                objects()
                canvas.restore()
            }
            layer(angle = tilt, sx = headWidth, sy = headSize) {
                if (emoji) {
                    val p = paint(ink)
                    p.textSize = 168f
                    p.textAlign = Paint.Align.CENTER
                    canvas.drawText(look.emoji.ifBlank { "🐰" }, 0f, -69f - (p.ascent() + p.descent()) / 2, p)
                    if (look.hat == 1) plum(-71f, -120f, 1.2f, camellia)
                    if (look.hat >= 2) hat()
                } else {
                    face()
                    fringe()
                    spectacles()
                    hat()
                }
            }
        }
    }

    private fun legs() {
        mirror {
            piece("M4 100 L47 104 L42 221 L17 221 Q9 175 4 100 Z", skin)
            fill("M9 134 L46 134 L45 156 L11 152 Z", alpha(ink, .11f))
            fill("M14 195 L43 192 L42 222 L17 223 Z", ivory)
            line("M15 199 L42 197", cloth, 3f)
            if (look.bottom == 0 || look.bottom !in 0..3) {
                piece("M0 96 L49 96 Q52 136 47 153 L51 211 L10 214 L-1 122 Z", pants)
                fill("M0 112 L16 126 L17 190 L30 202 L12 201 Z", shadow(pants))
                line("M42 154 L41 190 M14 208 L47 205", light(pants), 2.3f)
            }
            if ((chibi || emoji) && look.top == 3 && look.shoes == 0) {
                piece("M12 208 L46 207 L48 215 Q67 219 63 233 Q57 242 29 240 Q10 238 10 228Z", ink)
                line("M42 218 Q51 220 55 225", light(ink), 3f)
            } else when (look.shoes) {
                1 -> {
                    piece("M13 199 L44 199 L46 219 Q72 223 64 238 L12 238 Z", ink)
                    line("M14 207 L42 207 M13 232 L64 232", gold, 3f)
                    line("M24 212 L25 227", light(ink), 3f)
                }
                else -> {
                    piece("M14 215 Q25 218 45 213 L50 222 Q72 223 67 238 Q52 241 11 238 Z",
                        if (look.shoes == 2) cloth else ivory)
                    fill("M12 224 L38 225 L20 233 L12 232 Z", if (look.shoes == 2) ivory else coat)
                    line("M11 234 L66 234", ink, 3f)
                    line("M40 220 L42 225 M46 220 L49 224", if (look.shoes == 2) ivory else ink, 2f)
                }
            }
        }
        when (look.bottom) {
            1 -> {
                piece("M-53 90 L53 90 L71 155 Q0 171 -71 155 Z", pants)
                repeat(7) { n ->
                    val x = (n - 3) * 16f
                    layer(x, 108f, -x / 4f) {
                        fill("M-7 0 L0 0 L5 46 L-5 46Z", shadow(pants))
                    }
                }
                line("M-67 150 Q0 164 67 150", light(pants), 3f)
            }
            2 -> {
                piece("M-54 95 L54 95 L59 151 L8 154 L0 135 L-6 154 L-59 151 Z", pants)
                line("M-58 143 L-13 146 M13 146 L58 143", light(pants), 4f)
                line("M-32 114 Q-37 127 -54 130 M32 114 Q37 127 54 130", shadow(pants), 3f)
            }
            3 -> {
                val skirt = "M-46 88 L46 88 Q52 144 80 211 Q22 229 -82 214 Q-53 151 -46 88Z"
                wash(skirt, light(pants), shadow(pants), 96f, 219f)
                line(skirt, edge)
                fill("M-14 103 Q-16 141 -42 216 L-12 219 Q-15 151 4 102 Z", alpha(ink, .16f))
                line("M-78 204 Q-5 220 77 203", belt, 4f)
                plum(43f, 185f, .67f, ivory)
                plum(28f, 192f, .31f, ivory)
            }
        }
    }

    private fun clothes() {
        val shape = "M-19 -3 Q-51 1 -61 18 L-53 80 L-57 108 Q-12 122 57 108 L53 81 L62 17 Q48 1 19 -3 Z"
        wash(shape, light(cloth, .15f), shadow(cloth), 0f, 114f)
        line(shape, edge)
        fill("M-55 40 L-30 86 L-51 98 L-28 108 L-53 104 Z M52 41 L42 96 L33 108 L51 104Z",
            alpha(ink, .13f))
        piece("M-19 -19 L-22 4 Q-10 23 0 23 Q9 23 23 4 L19 -19 Z", skin)
        when (look.top) {
            1 -> {
                fill("M-31 1 L-2 25 L30 1 L27 17 L1 33 L-23 18 Z", trim)
                line("M-22 11 L0 27 L22 11", cloth, 1.8f)
                repeat(8) { n ->
                    layer((n - 4) * 10f + 5f, 38f) {
                        line("M-2 0 L2 5 L-2 11 L2 17 L-2 23 L2 29 L-2 35 L2 41 L-2 47",
                            alpha(trim, .26f), 2f)
                    }
                }
                line("M-50 98 Q0 105 50 98", trim, 4f)
            }
            2 -> {
                line("M-27 6 Q0 39 27 6", trim, 5f)
                line("M-46 19 L-40 97 M46 19 L40 97", trim, 5f)
                layer(x = -7f, y = 38f) {
                    fill("M-13 0 L25 0 L21 9 L-1 44 L-14 44 L10 11 L-13 11 Z", trim)
                }
            }
            3 -> {
                fill("M-26 0 L17 58 L27 58 L-15 -5Z", ivory)
                line("M-27 0 L18 59", gold, 3f)
                fill("M25 -2 L-26 65 L-14 68 L34 2Z", ivory)
                line("M33 3 L-17 69", gold, 3f)
                fill("M-54 58 Q0 65 55 57 L54 78 Q-4 86 -54 78 Z", belt)
                line("M24 68 Q37 65 29 103", gold, 4f)
                plum(22f, 68f, .76f, camellia)
                plum(-34f, 92f, .52f, ivory)
            }
            4 -> {
                line("M-27 6 Q0 39 27 6", trim, 6f)
                repeat(5) { n ->
                    layer(y = 34f + n * 15f) {
                        line("M-51 0 Q0 6 51 0", trim, 7f)
                    }
                }
            }
            else -> {
                piece("M-53 14 Q-62 -7 -27 -8 L0 24 L27 -8 Q59 -5 54 14 L10 34 L-10 34 Z",
                    light(cloth, .22f))
                line("M-12 30 L-14 61 M12 30 L14 53", ivory, 3.6f)
                mirror { dot(12f, 31f, 3f, ink) }
                fill("M-36 96 Q-18 80 -17 73 L17 73 Q21 84 37 96Z", shadow(cloth))
                line("M-17 74 L-33 94 M17 74 L33 94", light(cloth), 2.5f)
            }
        }
        if (look.jacket in 1..3) mirror {
            when (look.jacket) {
                1 -> {
                    piece("M28 -2 L56 7 L65 39 L58 111 L21 114 L19 40 Z", coat)
                    piece("M28 -2 L43 3 L37 27 L22 20Z", light(coat))
                    fill("M23 42 L54 41 L54 67 L39 73 L24 68 Z", shadow(coat))
                    line("M25 50 L39 55 L51 50 M30 79 L29 107", light(coat), 2f)
                    dot(39f, 54f, 2.7f, gold)
                }
                2 -> {
                    piece("M29 -2 L65 11 L54 76 L79 155 L20 164 L21 88 Z", coat)
                    fill("M29 4 L48 27 L33 31 L46 42 L20 73Z", light(coat))
                    dot(34f, 85f, 4.6f, ink)
                    dot(34f, 106f, 4.6f, ink)
                    line("M42 121 L62 111", shadow(coat, .45f), 4f)
                }
                3 -> {
                    piece("M28 -6 L60 14 L60 94 L54 114 L13 113 L16 82 L17 26 Z", coat)
                    line("M22 6 L19 32 L15 100 M19 105 L54 105", ivory, 5f)
                    plum(41f, 40f, .78f, gold)
                }
            }
        }
    }

    /** 8 by 8 user stitches. Camera straps leave a smaller, off-centre pocket available. */
    private fun embroidery(breadth: Float, heightScale: Float) {
        if ('1' !in look.motif) return
        val small = look.prop == "camera" || look.jacket in 1..3
        val x = if (!small) 0f else if (look.prop == "book") 36f else -36f
        val y = if (look.prop == "camera") 34f else 63f
        val size = if (small) 2.9f else 4.6f
        val backing = if (ColorUtils.calculateLuminance(coat) < .38) ivory else ink
        val thread = if (backing == ivory) ink else ivory
        layer(x, y, sx = size, sy = size * (breadth / heightScale).coerceIn(.72f, 1.37f)) {
            canvas.drawRoundRect(-4.8f, -4.8f, 4.8f, 4.8f, .95f, .95f, paint(backing))
            canvas.drawRoundRect(-4.8f, -4.8f, 4.8f, 4.8f, .95f, .95f, paint(gold, .38f))
            look.motif.forEachIndexed { i, value ->
                if (value == '1') {
                    val col = i % 8 - 4f
                    val row = i / 8 - 4f
                    canvas.drawRoundRect(col, row, col + 1.03f, row + 1.03f, .08f, .08f, paint(thread))
                }
            }
        }
    }

    private fun arms(breadth: Float) {
        val robe = look.top == 3 && look.jacket == 0
        val sleeve = if (look.jacket == 3) ivory else coat
        mirror { left ->
            val holding = (left && look.prop == "book") || (!left && look.prop == "coffee")
            val waving = look.pose == 1 && left == (look.prop == "coffee")
            if (!holding && (waving || look.pose == 2)) {
                // Keep the shoulder fixed and fit the fingertips inside the shared portrait.
                layer(x = 48f, sx = (1.1f / breadth).coerceIn(.75f, 1.1f)) {
                    if (waving) wave(sleeve, robe) else reach(sleeve, robe)
                }
                return@mirror
            }
            val shape = if (robe)
                "M51 8 Q73 17 101 80 L111 110 Q84 122 66 119 L58 91 L51 47"
            else "M51 8 C71 13 74 33 76 41 L94 93 L68 104 L53 67 L43 41"
            fill(shape, sleeve)
            line(shape, edge)
            if (robe) {
                line("M61 89 L100 80", gold, 5f)
                plum(82f, 99f, .59f, ivory)
            } else {
                fill("M67 91 L90 82 L97 97 L72 108 Z", shadow(sleeve, .41f))
                if (look.top == 2 || look.jacket == 3)
                    line("M56 17 Q66 19 79 69", if (look.jacket == 3) coat else trim, 5f)
                line("M71 96 L93 88", light(sleeve), 2f)
            }
            if (!holding) {
                layer(81f, if (robe) 101f else 104f, -11f) {
                    if (chibi || emoji) canvas.scale(1f, 1.49f)
                    piece("M-10 -5 Q0 -9 10 -6 L10 4 C9 19 -8 18 -10 7 L-14 1 Q-15 -6 -10 -5Z", skin)
                    line("M-11 1 L-6 3", cheek, 2.6f)
                }
            }
        }
    }

    private fun wave(sleeve: Int, robe: Boolean) {
        piece("M-5 6 Q10 -3 25 20 L34 32 L46 3 L74 7 Q70 60 51 71 Q36 80 20 64 L-2 43Z", sleeve)
        fill("M30 38 L17 26 Q21 47 39 53 L50 42Z", shadow(sleeve))
        if (robe) {
            piece("M8 37 L36 34 L70 36 L69 90 Q43 106 6 92Z", sleeve)
            line("M18 83 Q39 94 65 81", gold, 4f)
            plum(44f, 61f, .82f, ivory)
        }
        piece("M45 1 L77 5 L75 20 L40 16Z", shadow(sleeve, .41f))
        line("M46 12 L72 15", if (robe) gold else light(sleeve), 3f)
        layer(61f, 4f, 12f, sy = if (chibi || emoji) 1.35f else 1f) {
            piece("M-8 0 L-10 -9 L-19 -18 Q-23 -26 -16 -24 L-10 -19 L-11 -34 Q-10 -40 -6 -37 L-4 -24 L-2 -40 Q1 -44 4 -39 L4 -24 L8 -36 Q13 -38 13 -32 L10 -20 L15 -28 Q19 -30 19 -24 L15 -8 L9 0Z", skin)
            line("M-9 -14 Q-2 -15 2 -9", cheek, 2f)
        }
    }

    private fun reach(sleeve: Int, robe: Boolean) {
        piece("M-4 10 Q9 6 31 19 L70 29 L61 58 L19 50 L-3 42Z", sleeve)
        if (robe) {
            piece("M6 38 L65 42 L59 88 Q38 98 5 88Z", sleeve)
            line("M9 77 Q38 87 59 77", gold, 4f)
            plum(42f, 61f, .68f, ivory)
        }
        piece("M58 24 L73 28 L65 60 L51 58Z", shadow(sleeve, .41f))
        line("M62 31 L57 51", if (robe) gold else light(sleeve), 3f)
        piece("M71 33 Q87 12 89 22 L86 31 Q105 29 97 38 Q99 51 85 52 L67 51Z", skin)
        line("M85 33 L80 40 M88 40 L96 39", cheek, 2.5f)
    }

    private fun objects() {
        when (look.prop) {
            "camera" -> layer(1f, 72f, 7f) {
                line("M-31 -54 L-18 -6 L18 -6 L23 -58", ink, 5f)
                canvas.drawRoundRect(-35f, -17f, 35f, 25f, 6f, 6f, paint(ink))
                fill("M-34 -17 L-18 -17 L-13 -25 L8 -25 L14 -17 L34 -17 L34 -9 L-34 -9Z", gold)
                dot(0f, 4f, 20f, ivory)
                dot(0f, 4f, 17f, ink)
                dot(0f, 4f, 10f, 0xFF52728C.toInt())
                dot(-4f, 1f, 4f, snow)
                dot(6f, 10f, 2f, snow)
                dot(26f, -2f, 3f, camellia)
            }
            "book" -> layer(-63f, 74f, -13f) {
                piece("M-22 -31 L22 -31 L22 32 L-22 32 Z", gold)
                line("M-13 -31 L-13 32 M12 -31 L12 37", camellia, 4f)
                line("M-7 -18 L7 -18 M-7 -10 L4 -10", ink, 2f)
                piece("M-28 6 C-41 9 -39 34 -23 34 Q-10 35 -11 21 Q-12 7 -28 6Z", skin)
                line("M-15 17 L-23 20", cheek, 2.8f)
            }
            "coffee" -> layer(78f, 64f, 8f) {
                piece("M-20 -27 L20 -27 L15 32 L-15 32 Z", ivory)
                fill("M-19 -13 L19 -13 L17 20 L-17 20Z", 0xFF8A583B.toInt())
                plum(0f, 1f, .84f, gold)
                fill("M-24 -23 L24 -23 L21 -34 L-20 -34Z", ink)
                piece("M10 18 C28 7 34 35 18 40 Q2 46 -2 36 Q-6 24 10 18Z", skin)
                line("M3 24 L12 26", cheek, 3f)
            }
        }
    }

    private fun backHair() {
        if (locks != null) {
            wash(locks.back, hair, shadow(hair, .44f), -95f, 100f)
            canvas.drawPath(locks.back, paint(edge, line))
            val clip = canvas.save()
            canvas.clipPath(locks.back)
            canvas.drawPath(locks.strands, paint(light(hair, .17f), 4f))
            canvas.restoreToCount(clip)
            return
        }
        when (look.hair) {
            1 -> {
                piece("M-91 -82 Q-97 -14 -108 -2 Q-85 24 -15 17 L72 22 Q96 22 105 5 L93 -85 Z", hair)
                line("M-86 -46 Q-91 -4 -99 -1 M87 -36 L94 8", light(hair), 3f)
            }
            2 -> {
                piece("M-91 -82 Q-95 67 -122 92 Q-81 122 -33 103 L47 90 Q103 132 122 97 Q96 60 91 -82Z", hair)
                line("M90 -13 Q92 75 110 93 M-87 -21 Q-92 50 -108 75", light(hair, .18f), 4f)
            }
            3 -> {
                if (look.hat < 2) {
                    oval(-52f, -167f, 34f, 32f, hair)
                    line("M-80 -166 C-77 -190 -56 -196 -47 -189 M-69 -166 Q-63 -183 -44 -181", light(hair), 4.5f)
                    line("M-80 -145 Q-51 -163 -28 -150", camellia, 12f)
                }
                piece("M-93 -96 L-88 -27 Q-91 11 -102 20 Q-88 35 -19 15 L19 8 Q62 24 108 20 Q91 0 90 -81Z", hair)
            }
            4 -> {
                piece("M-90 -99 Q-117 -68 -97 -44 C-139 -3 -95 16 -104 25 C-126 51 -93 78 -57 63 L63 51 C100 83 127 35 97 12 C128 -3 102 -32 95 -43 Q114 -65 83 -103Z", hair)
                line("M-96 1 Q-111 9 -91 24 Q-84 33 -95 39 M97 4 Q112 -12 93 -24", light(hair), 4f)
            }
            5 -> {
                piece("M62 -112 Q134 -144 114 -55 Q104 3 128 48 Q77 43 79 0 L68 -18 Z", hair)
                line("M103 -92 C112 -63 90 -24 111 20", light(hair, .24f), 5f)
                oval(93f, -111f, 9f, 21f, gold)
            }
        }
    }

    private fun face() {
        val contour = outline ?: shape(when (look.face) {
            1 -> "M-83 -71 C-88 0 -47 9 0 10 C47 9 88 0 83 -71 Q80 -145 0 -149 Q-80 -145 -83 -71Z"
            2 -> "M-81 -83 Q-83 -35 -64 -22 C-51 -10 -15 12 0 14 C15 12 51 -10 64 -22 Q83 -35 81 -83 Q73 -150 0 -150 Q-73 -150 -81 -83Z"
            3 -> "M-85 -81 L-80 -28 Q-77 5 -36 8 L34 8 Q77 5 80 -28 L85 -81 Q83 -148 0 -148 Q-83 -148 -85 -81Z"
            else -> if (manga) "M-81 -90 L-75 -41 Q-70 -13 0 15 Q70 -13 75 -41 L81 -90 Q70 -151 0 -151 Q-70 -151 -81 -90Z"
                else "M-82 -79 C-85 -17 -46 5 0 11 C46 5 85 -17 82 -79 Q79 -149 0 -150 Q-79 -149 -82 -79Z"
        })
        mirror {
            oval(82f, -49f, 15f, 19f, skin)
            oval(82f, -49f, 15f, 19f, edge, line)
            line("M83 -55 Q95 -61 87 -43", cheek, 4f)
        }
        wash(contour, light(skin, .13f), skin, -99f, -38f)
        canvas.drawPath(contour, paint(if (manga) ink else alpha(shadow(skin, .5f), .7f), line))
        val checkpoint = canvas.save()
        canvas.clipPath(contour)
        fill("M-85 -102 Q-67 -19 -43 -12 Q-69 -17 -89 -29Z", alpha(shadow(skin, .52f), .25f))
        if (locks != null) {
            layer(y = 5f) { canvas.drawPath(locks.front, paint(alpha(cheek, .22f))) }
        } else if (look.hair < 6) {
            fill("M-83 -136 L80 -136 L86 -64 Q69 -70 58 -91 Q44 -82 27 -82 L36 -98 Q4 -78 -28 -77 L-17 -94 Q-49 -69 -72 -67 L-81 -45Z", alpha(cheek, .18f))
        }
        canvas.restoreToCount(checkpoint)
        mirror { left ->
            oval(54f, -29f, 15f, if (chibi) 7f else 5f, alpha(cheek, .66f))
            if (!chibi) line("M49 -29 L51 -33 M56 -29 L58 -33 M63 -29 L65 -33", cheek, 1.8f)
            layer(x = eyeX, y = if (chibi) -48f else -52f) {
                val size = 1f + detail?.eyeSize.offset() * .197f
                val opening = size * (1f + detail?.eyeOpen.offset() * .29f)
                layer(angle = detail?.eyeTilt.offset() * -14f, sx = size, sy = opening) { eye(left) }
                val clearance = if (opening > 1f) (opening - 1f) * -10f else 0f
                layer(y = clearance - detail?.browHeight.offset() * 6f,
                    angle = detail?.browTilt.offset() * -15f, sx = 1f + (size - 1f) * .66f) {
                    brow()
                }
            }
        }
        if (detail != null) {
            val noseScale = if (chibi) .67f else 1f
            val tip = -32f + 5f * detail.noseLength.offset()
            layer(y = tip, sx = noseScale * (1f + .49f * detail.noseWidth.offset()), sy = noseScale) {
                val tint = shadow(skin, .47f)
                if (manga) {
                    line("M-1 -15 L-6 -1 Q-3 3 0 2", tint, 2.2f)
                    line("M4 1 L6 0", tint, 1.8f)
                } else {
                    fill("M0 -10 L-7 0 Q-1 5 7 0 L4 -1 Q1 -2 0 -10Z", alpha(cheek, .75f))
                    line("M-5 0 Q0 4 5 0", alpha(tint, .79f), 1.75f)
                }
                line("M1 -4 L3 -1", alpha(snow, .68f), 2f)
            }
            layer(y = -16f + 2f * detail.chin.offset(),
                sx = 1f + .36f * detail.mouthWidth.offset(), sy = 1f + .37f * detail.lip.offset()) {
                canvas.translate(0f, 16f)
                mouth()
            }
        } else {
            if (!chibi) classicNose()
            mouth()
        }
    }

    private fun classicNose() {
        if (manga) line("M-1 -49 L-6 -33 L0 -30", shadow(skin, .44f), 2.2f)
        else fill("M0 -43 L-5 -32 Q0 -28 4 -32Z", cheek)
        line("M1 -36 L3 -33", alpha(snow, .67f), 2f)
    }

    private fun mouth() {
        when (look.expression) {
            1 -> {
                piece("M-14 -23 Q0 -20 14 -23 C10 -1 -10 -1 -14 -23Z", ink, shadow(skin, .65f), 2f)
                fill("M-9 -12 Q-2 -21 10 -13 Q0 -1 -9 -12", 0xFFEA797B.toInt())
                fill("M-11 -22 Q0 -20 11 -22 Q4 -15 -10 -19Z", ivory)
            }
            2 -> line("M-12 -20 Q-5 -11 0 -18 Q5 -11 12 -20", ink, 3.5f)
            3 -> line("M-8 -15 Q0 -17 8 -15", ink, 3.2f)
            else -> line("M-12 -19 Q-2 -8 12 -19", ink, if (chibi) 4f else 3.2f)
        }
        if (manga) line("M-4 -8 L5 -8", alpha(cheek, .75f), 2.3f)
    }

    private fun eye(left: Boolean) {
        if (look.expression == 2 && left) {
            line("M-14 0 Q-6 -11 13 -1 L18 -3", ink, 5.5f)
        } else if (chibi) {
            when (look.eyes) {
                2 -> line("M-11 0 Q0 -10 12 0", ink, 5.2f)
                3 -> line("M-13 -5 Q-3 10 13 2", ink, 5.2f)
                else -> {
                    val iris = if (look.eyes == 1) 12.4f else 10f
                    oval(0f, 0f, iris, 15f, ink)
                    oval(0f, 8f, iris * .66f, 5f, light(ink, .22f))
                    dot(if (left) 3.8f else -3.8f, -6f, 4.2f, snow)
                    dot(if (left) -3.5f else 3.5f, 5f, 1.8f, ivory)
                }
            }
        } else {
            val angle = when (look.eyes) {
                2 -> -12f
                3 -> 11f
                else -> 0f
            }
            val scale = when (look.eyes) {
                1 -> 1.23f
                2 -> .62f
                else -> 1f
            }
            layer(angle = angle, sy = scale) {
                val rim = if (manga) "M-18 0 Q-14 -17 17 -11 L13 5 Q-4 19 -18 0Z"
                    else "M-16 -2 Q0 -23 18 -4 Q6 20 -16 4Z"
                fill(rim, snow)
                val checkpoint = canvas.save()
                canvas.clipPath(shape(rim))
                oval(0f, -2f, 12f, 16f, ink)
                oval(0f, 1f, 9f, 10f, mix(hair, gold, .32f))
                oval(0f, -3f, 6.5f, 9f, ink)
                dot(if (left) 4f else -4f, -6f, 4.1f, snow)
                dot(if (left) -3f else 3f, 5f, 2.2f, snow)
                canvas.restoreToCount(checkpoint)
                val lid = if (manga) "M-18 0 Q-14 -17 17 -11 L24 -15" else "M-16 -1 Q-3 -23 18 -4 L21 -7"
                line(lid, ink, if (manga) 5.6f else 3.7f)
                if (manga) {
                    line("M12 -12 L19 -19 M-11 6 Q-4 10 3 10 M-15 -14 Q-4 -21 11 -19", ink, 1.7f)
                }
            }
        }
    }

    private fun brow() {
        val brow = shadow(hair, .54f)
        when (look.brows) {
            1 -> line("M-14 -25 Q-4 -36 13 -24", brow, 4.8f)
            2 -> line("M-14 -21 L10 -30 L17 -27", brow, 5f)
            3 -> fill("M-15 -21 L-15 -29 Q6 -36 20 -24 L14 -21 Q5 -25 -15 -21Z", brow)
            else -> line("M-13 -25 Q-2 -29 14 -25", brow, 4.6f)
        }
    }

    private fun fringe() {
        if (locks != null) {
            wash(locks.front, light(hair, .09f), shadow(hair, .18f), -165f, -68f)
            canvas.drawPath(locks.front, paint(edge, line))
            val clip = canvas.save()
            canvas.clipPath(locks.front)
            canvas.drawPath(locks.parting, paint(shadow(hair, if (manga) .71f else .39f), 2.6f))
            canvas.drawPath(locks.highlights, paint(light(hair, if (manga) .35f else .22f), 7f))
            canvas.restoreToCount(clip)
            return
        }
        if (look.hair == 7) return
        val shape = when (look.hair) {
            1 -> "M-86 -21 C-111 -100 -78 -164 -4 -164 Q93 -165 95 -71 L86 -18 L70 -91 Q45 -82 3 -87 L-5 -107 L-10 -87 Q-65 -86 -67 -92 L-75 -36Z"
            2 -> "M-83 -13 Q-113 -161 -12 -166 Q73 -178 91 -96 L83 -6 Q70 -33 67 -81 Q18 -91 0 -139 Q-7 -109 -65 -76 L-80 -27 Z"
            3 -> "M-84 -30 Q-113 -153 -23 -167 C56 -180 103 -137 89 -53 L84 -30 Q54 -42 29 -112 Q-4 -79 -61 -83 L-40 -96 Q-69 -94 -79 -46 Z"
            4 -> "M-84 -30 Q-115 -52 -95 -96 C-113 -131 -86 -142 -68 -149 Q-63 -178 -27 -165 Q6 -191 28 -167 Q63 -182 78 -151 Q109 -146 94 -110 Q113 -79 84 -36 L74 -68 Q48 -77 49 -115 Q25 -80 -10 -90 Q15 -113 -7 -120 Q-30 -80 -59 -87 L-75 -66 Z"
            5 -> "M-82 -32 Q-115 -161 -2 -166 Q86 -176 91 -77 L83 -32 L67 -88 Q20 -74 -45 -128 Q-39 -79 -73 -75Z"
            6 -> "M-85 -55 Q-101 -161 -8 -163 Q86 -170 89 -84 L82 -55 L65 -104 L29 -117 L0 -109 L-33 -116 L-66 -102Z"
            else -> "M-84 -41 Q-100 -74 -87 -95 L-106 -108 L-81 -110 L-93 -139 L-63 -134 Q-44 -167 9 -158 L24 -174 L37 -157 Q66 -158 79 -131 L98 -133 L89 -112 L103 -96 L87 -93 L84 -38 L71 -81 L58 -69 L37 -111 L41 -83 L9 -102 Q-10 -83 -44 -86 L-30 -103 Q-57 -84 -64 -85 L-77 -51Z"
        }
        wash(shape, light(hair, .095f), shadow(hair, .17f), -155f, -58f)
        line(shape, edge)
        val checkpoint = canvas.save()
        canvas.clipPath(this.shape(shape))
        if (look.hair == 6) {
            repeat(14) { n ->
                val angle = n * 4f - 26f
                layer(angle = angle) {
                    line("M-3 -138 L0 -126", alpha(ink, .45f), 1.8f)
                }
            }
        } else {
            val gleam = light(hair, if (manga) .34f else .23f)
            if (manga) {
                fill("M-88 -122 Q-60 -136 -10 -133 L-25 -124 L-45 -123 L-38 -128 L-64 -123 L-71 -115Z M40 -126 L55 -122 L62 -119 L78 -109 L63 -113 L60 -109Z", gleam)
                line("M-72 -80 Q-24 -97 -16 -124 M62 -64 Q26 -108 24 -145 M-41 -88 Q-19 -94 -4 -119", shadow(hair, .74f), 2.9f)
            } else {
                line("M-57 -122 Q-44 -144 -3 -143 M10 -142 L17 -140", gleam, 8f)
                line("M-69 -112 L-66 -115 M46 -132 Q58 -126 66 -110", gleam, 5f)
                line("M-71 -88 Q-41 -98 -28 -110 M28 -135 Q53 -112 61 -78", shadow(hair, .46f), 3.8f)
            }
        }
        canvas.restoreToCount(checkpoint)
        if (manga && look.hair < 6) {
            line("M-66 -112 Q-88 -95 -69 -50 M62 -109 Q78 -86 66 -37", shadow(hair, .55f), 2.8f)
        }
    }

    private fun spectacles() {
        if (look.glasses !in 1..3) return
        val y = if (chibi) -47f else -51f
        val rim = if (look.glasses == 3) ink else mix(ink, hair, .35f)
        layer(y = y, sx = 1f + detail?.eyeGap.offset() * .09f) {
            line("M-12 -3 Q0 -11 12 -3 M-64 -4 L-88 -12 M64 -4 L88 -12", rim, 4f)
            mirror {
                val path = "M10 -13 Q12 -22 37 -22 Q62 -22 65 -15 Q67 0 61 15 Q57 24 27 20 Q10 18 10 -13Z"
                when (look.glasses) {
                    1 -> oval(37f, 1f, 26f, 26f, rim, 4.7f)
                    2 -> line(path, rim, 4.8f)
                    3 -> {
                        wash(path, 0xFF493C51.toInt(), 0xFF242339.toInt(), -22f, 17f)
                        line(path, rim, 4.5f)
                        line("M44 -16 L20 7 M56 -17 L43 -4", alpha(snow, .35f), 3f)
                    }
                }
            }
        }
    }

    private fun hat() {
        when (look.hat) {
            1 -> {
                val x = if (look.hair == 5) 78f else -75f
                line(if (x < 0) "M-99 -96 L-49 -131" else "M54 -126 L103 -97", gold, 4.5f)
                line(if (x < 0) "M-87 -102 L-90 -69" else "M92 -101 L92 -71", gold, 2f)
                dot(if (x < 0) -90f else 92f, -69f, 4.5f, gold)
                plum(x, -109f, 1.47f, camellia)
                plum(x + 15f, -128f, .77f, ivory)
            }
            2 -> layer(0f, -4f, -10f) {
                fill("M-8 -164 L-4 -189 L4 -191 L9 -166Z", shadow(cloth))
                piece("M-83 -95 C-146 -169 -18 -197 26 -180 C69 -173 105 -156 86 -123 Q5 -135 -83 -95Z", cloth)
                fill("M-84 -95 Q-78 -113 83 -127 L85 -110 Q-11 -112 -83 -84Z", shadow(cloth))
                line("M-86 -130 Q-80 -153 -36 -164", light(cloth), 5f)
                plum(-69f, -107f, 1.2f, gold)
            }
            3 -> {
                piece("M-94 -106 Q-87 -193 5 -183 Q89 -185 90 -101 L-5 -94Z", cloth)
                line("M-13 -181 Q4 -156 -9 -116", light(cloth), 3f)
                piece("M-95 -110 Q-11 -142 92 -109 Q76 -84 54 -90 Q-3 -103 -79 -85Z", shadow(cloth))
                line("M-83 -91 Q-16 -113 60 -95", ivory, 3f)
                plum(23f, -148f, 1.15f, ivory)
            }
        }
    }
}
