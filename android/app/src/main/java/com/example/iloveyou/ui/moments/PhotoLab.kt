package com.example.iloveyou.ui.moments

import android.graphics.*
import androidx.exifinterface.media.ExifInterface
import android.media.FaceDetector
import androidx.compose.ui.geometry.Offset
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class Tone(val label: String) {
    Clean("原图"), Auto("一键修复"), Comic("漫画"), Plum("梅染"), Jade("青禾"), Film("暖胶片"), Mono("水墨")
}

internal enum class Sticker(val label: String) {
    None("无"), Plum("花冠"), Cat("小猫"), Shade("墨镜"), Hearts("爱心眼")
}

// Position of the midpoint between the eyes, and interocular distance as a
// fraction of the image's shorter edge. The same coordinates drive preview and export.
internal data class Face(val x: Float, val y: Float, val size: Float)

internal data class PhotoEdit(
    val tone: Tone = Tone.Auto,
    val sticker: Sticker = Sticker.None,
    val face: Face = Face(.5f, .47f, .23f)
)

// Decode before decorating a photo. Partial pixels must never be baked into a new JPEG.
internal fun decodeCompletePhoto(file: File, maxSide: Int): Bitmap {
    if (android.os.Build.VERSION.SDK_INT < 28) return decodePhoto(file, maxSide)
    return try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setOnPartialImageListener { false }
            val size = info.size
            val scale = maxSide.toFloat() / max(size.width, size.height)
            if (scale < 1f) decoder.setTargetSize(max(1, (size.width * scale).roundToInt()),
                max(1, (size.height * scale).roundToInt()))
        }
    } catch (e: ImageDecoder.DecodeException) {
        throw IOException("照片读取不完整，请下载原图后重新选择", e)
    }
}

internal fun decodePhoto(file: File, maxSide: Int): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val dim = max(bounds.outWidth, bounds.outHeight)
    if (dim <= 0) throw IOException("读取照片失败，请换一张")
    val options = BitmapFactory.Options().apply {
        inSampleSize = Integer.highestOneBit(max(1, dim / maxSide))
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val raw = BitmapFactory.decodeFile(file.path, options) ?: throw IOException("照片格式不支持")
    // System pickers may hand back mirrored or rotated camera JPEGs.
    val orientation = runCatching {
        ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
    }.getOrDefault(1)
    val transform = Matrix().apply {
        when (orientation) {
            2 -> postScale(-1f, 1f)
            3 -> postRotate(180f)
            4 -> postScale(1f, -1f)
            5 -> { postRotate(90f); postScale(-1f, 1f) }
            6 -> postRotate(90f)
            7 -> { postRotate(90f); postScale(1f, -1f) }
            8 -> postRotate(-90f)
        }
        val scale = min(1f, maxSide.toFloat() / max(raw.width, raw.height))
        postScale(scale, scale)
    }
    if (transform.isIdentity) return raw
    return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, transform, true)
        .also { if (it !== raw) raw.recycle() }
}

internal fun detectFace(source: Bitmap): Face? = runCatching {
    val scale = min(1f, 540f / max(source.width, source.height))
    val w = (source.width * scale).roundToInt() and -2
    val h = (source.height * scale).roundToInt()
    if (min(w, h) < 48) return null
    val target = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
    try {
        Canvas(target).drawBitmap(source, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        val faces = arrayOfNulls<FaceDetector.Face>(3)
        FaceDetector(w, h, faces.size).findFaces(target, faces)
        val main = faces.filterNotNull().maxByOrNull { it.eyesDistance() } ?: return null
        val point = PointF()
        main.getMidPoint(point)
        Face(point.x / w, point.y / h, (main.eyesDistance() / min(w, h)).coerceIn(.06f, .5f))
    } finally {
        target.recycle()
    }
}.getOrNull()

// Robust black/white points avoid stretching noise in a nearly flat scene.
// A luminance-dependent gain lifts backlit shadows but leaves highlights intact.
private fun enhance(source: Bitmap): Bitmap {
    val histogram = IntArray(256)
    val w = source.width
    val h = source.height
    val pixels = IntArray(w * h)
    source.getPixels(pixels, 0, w, 0, 0, w, h)
    fun luma(c: Int) = (54 * Color.red(c) + 183 * Color.green(c) + 19 * Color.blue(c)) shr 8
    for (pixel in pixels) histogram[luma(pixel)]++
    fun percentile(fraction: Float): Int {
        var remaining = max(1, (pixels.size * fraction).roundToInt())
        for (i in histogram.indices) {
            remaining -= histogram[i]
            if (remaining <= 0) return i
        }
        return 255
    }
    val median = percentile(.5f)
    val low = min(median / 5, min(30, percentile(.015f)))
    val high = max(195, percentile(.985f))
    val lift = (118f - median).coerceIn(-18f, 50f)
    val curve = FloatArray(256) { light ->
        val base = ((light - low) / (high - low).toFloat()).coerceIn(0f, 1f)
        val boosted = 7 + base * 241 + lift * 4 * base * (1f - base)
        light * .28f + boosted * .72f
    }
    for (i in pixels.indices) {
        val c = pixels[i]
        val l = luma(c)
        val offset = curve[l] - 1.07f * l
        val r = (1.07f * Color.red(c) + offset).roundToInt().coerceIn(0, 255)
        val g = (1.07f * Color.green(c) + offset).roundToInt().coerceIn(0, 255)
        val b = (1.07f * Color.blue(c) + offset).roundToInt().coerceIn(0, 255)
        pixels[i] = Color.argb(Color.alpha(c), r, g, b)
    }
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
}

internal fun develop(source: Bitmap, tone: Tone): Bitmap {
    val corrected = when (tone) {
        Tone.Auto -> enhance(source)
        Tone.Comic -> storybook(source)
        else -> source
    }
    val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    canvas.drawColor(Color.rgb(255, 249, 241))
    val matrix = when (tone) {
        Tone.Plum -> floatArrayOf(1.03f,.05f,0f,0f,10f, .02f,.90f,.02f,0f,4f, .05f,.03f,.90f,0f,12f, 0f,0f,0f,1f,0f)
        Tone.Jade -> floatArrayOf(.89f,.03f,0f,0f,2f, 0f,1.04f,.01f,0f,3f, .02f,.04f,.92f,0f,7f, 0f,0f,0f,1f,0f)
        Tone.Film -> floatArrayOf(.98f,.04f,0f,0f,9f, .02f,.92f,0f,0f,7f, .02f,.02f,.79f,0f,11f, 0f,0f,0f,1f,0f)
        Tone.Mono -> floatArrayOf(.31f,.55f,.12f,0f,6f, .30f,.55f,.12f,0f,4f, .28f,.54f,.11f,0f,3f, 0f,0f,0f,1f,0f)
        else -> null
    }
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    if (matrix != null) paint.colorFilter = ColorMatrixColorFilter(matrix)
    canvas.drawBitmap(corrected, null, Rect(0, 0, result.width, result.height), paint)
    if (corrected !== source) corrected.recycle()
    return result
}

internal fun stamp(photo: Bitmap, edit: PhotoEdit, inPlace: Boolean = false): Bitmap {
    if (edit.sticker == Sticker.None) return photo
    val target = if (inPlace) photo else photo.copy(Bitmap.Config.ARGB_8888, true)
    drawSticker(Canvas(target), edit)
    return target
}

private fun drawSticker(canvas: Canvas, edit: PhotoEdit) = with(canvas) {
    save()
    translate(edit.face.x * width, edit.face.y * height)
    val scale = edit.face.size * min(width, height) / 100f
    scale(scale, scale)
    val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    val dark = Color.rgb(59, 40, 42)
    val red = Color.rgb(205, 51, 80)
    val pink = Color.rgb(255, 164, 175)
    fun oval(x: Float, y: Float, rx: Float, ry: Float, tint: Int) {
        pen.color = tint
        drawOval(x-rx, y-ry, x+rx, y+ry, pen)
    }
    fun line(x: Float, y: Float, toX: Float, toY: Float, stroke: Float, tint: Int) {
        pen.color = tint
        pen.strokeWidth = stroke
        drawLine(x, y, toX, toY, pen)
    }
    when (edit.sticker) {
        Sticker.Plum -> {
            for (i in -2..2) {
                save()
                translate(i * 42f, -77f + i * i * 5f)
                rotate(i * 18f)
                val petal = if (i % 2 == 0) red else pink
                repeat(5) {
                    oval(0f, -14f, 11f, 15f, petal)
                    rotate(72f)
                }
                oval(0f, 0f, 6f, 6f, Color.rgb(255, 221, 114))
                restore()
            }
            for (sign in listOf(-1, 1)) {
                oval(sign * 72f, 34f, 26f, 12f, 0x88FF6688.toInt())
                for (i in -1..1) line(sign*72f+i*8,30f,sign*72f+i*8-4,38f,2f,Color.WHITE)
            }
        }
        Sticker.Cat -> {
            for (sign in listOf(-1, 1)) {
                save()
                scale(sign.toFloat(), 1f)
                val ear = Path().apply {
                    moveTo(40f, -76f)
                    quadTo(78f, -145f, 88f, -138f)
                    quadTo(100f, -134f, 108f, -53f)
                    close()
                }
                pen.color = dark
                drawPath(ear, pen)
                translate(34f, -34f)
                scale(.58f, .58f)
                pen.color = pink
                drawPath(ear, pen)
                restore()
                for (i in -1..1) line(sign*70f,43f+i*10,sign*118f,43f+i*22,4f,dark)
            }
            oval(0f, 45f, 12f, 8f, red)
        }
        Sticker.Shade -> {
            line(-100f,-19f,100f,-19f,7f,dark)
            line(-24f,0f,24f,0f,6f,dark)
            for (x in listOf(-50f, 50f)) {
                pen.color = dark
                drawRoundRect(x-43f, -22f, x+43f, 30f, 25f, 25f, pen)
                line(x-9f, -11f, x-23f, 10f, 6f, Color.WHITE)
                line(x+5f, -11f, x-2f, 0f, 3f, Color.WHITE)
            }
        }
        Sticker.Hearts -> {
            for (x in listOf(-50f, 50f)) {
                save()
                translate(x, 0f)
                val heart = Path().apply {
                    moveTo(0f, 29f)
                    cubicTo(-70f, -19f, -13f, -46f, 0f, -19f)
                    cubicTo(13f, -46f, 70f, -19f, 0f, 29f)
                }
                pen.color = red
                drawPath(heart, pen)
                oval(-18f, -15f, 5f, 4f, Color.WHITE)
                restore()
            }
        }
        Sticker.None -> Unit
    }
    restore()
}

