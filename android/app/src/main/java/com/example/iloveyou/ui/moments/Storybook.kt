package com.example.iloveyou.ui.moments

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// A small, edge-aware cel shader. Quantize lightness, retain skin hues and lay down
// aubergine ink at luminance edges. Pixel distances scale with export resolution.
internal fun storybook(source: Bitmap): Bitmap {
    val w = source.width
    val h = source.height
    val px = IntArray(w * h)
    source.getPixels(px, 0, w, 0, 0, w, h)
    val light = ByteArray(px.size)
    for (i in px.indices) {
        val c = px[i]
        light[i] = ((Color.red(c) * 77 + Color.green(c) * 150 + Color.blue(c) * 29) shr 8).toByte()
    }
    val d = max(1, max(w, h) / 580)
    fun value(index: Int) = light[index].toInt() and 255
    val result = IntArray(w*h)
    fun paint(channel: Int, mid: Int, tone: Int, ink: Int, pen: Int): Int {
        val fill = (tone + (channel - mid) * 11 / 10).coerceIn(0, 255)
        return (fill * (256 - ink) + pen * ink) shr 8
    }
    for (y in 0 until h) {
        val above = max(0, y - d) * w
        val below = min(h - 1, y + d) * w
        for (x in 0 until w) {
            val i = y*w + x
            val l = y*w + max(0, x - d)
            val r = y*w + min(w - 1, x + d)
            val t = above + x
            val b = below + x
            val c = px[i]
            val mid = value(i)
            val edge = abs(value(l) - value(r)) + abs(value(t) - value(b))
            val ink = ((edge - 32) * 2).coerceIn(0, 206)
            val blur = (mid * 4 + value(l) + value(r) + value(t) + value(b)) shr 3
            val band = ((blur + 16) / 32 * 32).coerceIn(25, 250)
            val tone = (3*band + mid) / 4
            result[i] = Color.argb(Color.alpha(c),
                paint(Color.red(c), mid, tone + 8, ink, 57),
                paint(Color.green(c), mid, tone, ink, 32),
                paint(Color.blue(c), mid, tone + 2, ink, 45))
        }
    }
    return Bitmap.createBitmap(result, w, h, Bitmap.Config.ARGB_8888)
}
