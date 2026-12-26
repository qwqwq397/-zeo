package com.example.iloveyou.ui.moments

import android.app.DatePickerDialog
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.iloveyou.ui.theme.*
import java.util.Calendar
import java.util.Locale

/** Fractions of the EXIF-corrected photo after the clockwise quarter turns. */
internal data class PortraitFrame(
    val rotation: Int = 0,
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    fun clockwise() = PortraitFrame((rotation + 90) % 360, 1f - bottom, left, 1f - top, right)

    fun window(image: Rect) = Rect(
        image.left + left * image.width, image.top + top * image.height,
        image.left + right * image.width, image.top + bottom * image.height
    )
}

private val dateShape = Regex("[0-9]{4}(-[0-9]{2}-[0-9]{2})?")

internal fun portraitDateValid(date: String): Boolean {
    if (date.isEmpty()) return true
    if (!dateShape.matches(date)) return false
    val year = date.take(4).toInt()
    if (year == 0) return false
    if (date.length == 4) return true
    val days = when (date.substring(5, 7).toInt()) {
        2 -> if (year % 400 == 0 || (year % 4 == 0 && year % 100 != 0)) 29 else 28
        4, 6, 9, 11 -> 30
        1, 3, 5, 7, 8, 10, 12 -> 31
        else -> return false
    }
    return date.takeLast(2).toInt() in 1..days
}

@Composable
internal fun PortraitFraming(
    photo: Bitmap, frame: PortraitFrame, onFrame: (PortraitFrame) -> Unit,
    date: String, onDate: (String) -> Unit, modifier: Modifier = Modifier
) {
    var preview by remember(photo) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (preview) "选中画面" else "留下一个人", Modifier.weight(1f),
                color = Ink, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { preview = !preview }) {
                Text(if (preview) "继续调整" else "预览构图", color = Pine)
            }
        }
        val stage = Modifier.fillMaxWidth().height(282.dp)
            .clip(RoundedCornerShape(18.dp)).background(Ink)
        if (preview) {
            PortraitCropPreview(photo, frame, stage)
            Text("这是从点滴照片中选取的范围。原帖照片会保留。", color = Quiet, fontSize = 13.sp)
        } else {
            FrameCanvas(photo, frame, stage, onFrame)
            Text("拖动四角调整大小，拖动框内移动。框外的暗色区域会被裁掉。", color = Quiet, fontSize = 13.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { onFrame(frame.clockwise()) }) { Text("顺时针转 90°", color = Pine) }
                TextButton(onClick = {
                    onFrame(PortraitFrame(frame.rotation, .25f, .07f, .75f, .93f))
                }) { Text("居中裁剪", color = Pine) }
                TextButton(onClick = { onFrame(PortraitFrame()) }) { Text("恢复原图", color = Pine) }
            }
        }
        key(photo) { PortraitDate(date, onDate) }
    }
}

/** The time-axis preview and framing editor share the same rotation and viewport math. */
@Composable
internal fun PortraitCropPreview(photo: Bitmap, frame: PortraitFrame, modifier: Modifier = Modifier) {
    FrameCanvas(photo, frame, modifier, null)
}

// Fit the selected region in the available space, keeping the entire image's coordinates.
private fun fittedImage(photo: Bitmap, viewport: PortraitFrame, width: Float, height: Float, pad: Float): Rect {
    val sideways = viewport.rotation % 180 != 0
    val w = if (sideways) photo.height else photo.width
    val h = if (sideways) photo.width else photo.height
    val scale = minOf(
        (width - 2 * pad).coerceAtLeast(1f) / ((viewport.right - viewport.left) * w),
        (height - 2 * pad).coerceAtLeast(1f) / ((viewport.bottom - viewport.top) * h)
    )
    val x = (width - (viewport.left + viewport.right) * w * scale) / 2
    val y = (height - (viewport.top + viewport.bottom) * h * scale) / 2
    return Rect(x, y, x + w * scale, y + h * scale)
}

private fun Rect.handles() = listOf(topLeft, topRight, bottomLeft, bottomRight)

// Corner indices follow handles(). A null index means the entire selection moves.
private fun PortraitFrame.drag(corner: Int?, dx: Float, dy: Float): PortraitFrame {
    if (corner == null) {
        val x = dx.coerceIn(-left, 1f - right)
        val y = dy.coerceIn(-top, 1f - bottom)
        return copy(left = left + x, right = right + x, top = top + y, bottom = bottom + y)
    }
    // Keep drag bounds valid even after rotations of a selection flush with an edge.
    val minSize = .125f
    return copy(
        left = if (corner % 2 == 0) (left + dx).coerceIn(0f, maxOf(0f, right - minSize)) else left,
        top = if (corner < 2) (top + dy).coerceIn(0f, maxOf(0f, bottom - minSize)) else top,
        right = if (corner % 2 == 1) (right + dx).coerceIn(minOf(1f, left + minSize), 1f) else right,
        bottom = if (corner >= 2) (bottom + dy).coerceIn(minOf(1f, top + minSize), 1f) else bottom
    )
}

@Composable
private fun FrameCanvas(
    photo: Bitmap, frame: PortraitFrame, modifier: Modifier, onFrame: ((PortraitFrame) -> Unit)?
) {
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val latest by rememberUpdatedState(frame)
    val submit by rememberUpdatedState(onFrame)
    val editing = onFrame != null
    val gestures = if (!editing) Modifier else Modifier.pointerInput(photo, frame.rotation) {
        var drag: ((Offset) -> Unit)? = null
        detectDragGestures(
            onDragStart = { start ->
                val origin = latest
                val image = fittedImage(photo, PortraitFrame(origin.rotation),
                    size.width.toFloat(), size.height.toFloat(), 12.dp.toPx())
                val box = origin.window(image)
                val radius = minOf(24.dp.toPx(), box.width * .4f, box.height * .4f)
                val corner = box.handles().indexOfFirst { (it - start).getDistance() <= radius }
                    .takeIf { it >= 0 }
                drag = null
                if (corner != null || box.contains(start)) {
                    drag = { point ->
                        val delta = point - start
                        submit?.invoke(origin.drag(corner, delta.x / image.width, delta.y / image.height))
                    }
                }
            },
            onDrag = { change, _ -> change.consume(); drag?.invoke(change.position) }
        )
    }
    Canvas(modifier.then(gestures).semantics {
        contentDescription = if (editing) "照片裁剪框，拖动四角调整构图" else "选中范围的照片"
    }) {
        val viewport = if (editing) PortraitFrame(frame.rotation) else frame
        val image = fittedImage(photo, viewport, size.width, size.height, if (editing) 12.dp.toPx() else 0f)
        val box = frame.window(image)
        val sideways = frame.rotation % 180 != 0
        val halfW = (if (sideways) image.height else image.width) / 2
        val halfH = (if (sideways) image.width else image.height) / 2
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val checkpoint = native.save()
            if (!editing) native.clipRect(box.left, box.top, box.right, box.bottom)
            native.translate(image.center.x, image.center.y)
            native.rotate(frame.rotation.toFloat())
            native.drawBitmap(photo, null, RectF(-halfW, -halfH, halfW, halfH), paint)
            native.restoreToCount(checkpoint)
        }
        if (editing) {
            drawPath(Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(image)
                addRect(box)
            }, Color.Black.copy(alpha = .6f))
            drawRect(Color.White, box.topLeft, box.size, style = Stroke(1.4.dp.toPx()))
            box.handles().forEach {
                drawCircle(Color.White, 7.dp.toPx(), it)
                drawCircle(Pine, 4.dp.toPx(), it)
            }
        }
    }
}

@Composable
private fun PortraitDate(date: String, onDate: (String) -> Unit) {
    val context = LocalContext.current
    val update by rememberUpdatedState(onDate)
    var calendarOpen by remember { mutableStateOf(false) }
    var yearOpen by remember { mutableStateOf(false) }
    val valid = portraitDateValid(date)
    val label = when {
        !valid -> "请重新选日期"
        date.isEmpty() -> "待确认"
        date.length == 4 -> "${date}年"
        else -> date.replace('-', '.')
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Milk).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("拍摄时间", Modifier.weight(1f), color = Ink, fontWeight = FontWeight.SemiBold)
            Text(label, color = if (valid) Pine else Rose)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { calendarOpen = true }) { Text("选日期") }
            TextButton(onClick = { yearOpen = true }) { Text("只记年份") }
            TextButton(onClick = { onDate("") }) { Text("待确认") }
        }
        Text("用于排列立体回忆，原帖时间保持不变。", color = Quiet, fontSize = 13.sp)
    }
    if (calendarOpen) {
        DisposableEffect(context) {
            val now = Calendar.getInstance()
            val initial = date.takeIf { valid && it.isNotEmpty() }.orEmpty()
            val dialog = DatePickerDialog(context, { _, year, month, day ->
                update(String.format(Locale.ROOT, "%04d-%02d-%02d", year, month + 1, day))
            }, initial.take(4).toIntOrNull() ?: now[Calendar.YEAR],
                if (initial.length == 10) initial.substring(5, 7).toInt() - 1 else now[Calendar.MONTH],
                if (initial.length == 10) initial.takeLast(2).toInt() else 1)
            dialog.setOnDismissListener { calendarOpen = false }
            dialog.show()
            onDispose {
                dialog.setOnDismissListener(null)
                dialog.dismiss()
            }
        }
    }
    if (yearOpen) {
        var year by remember { mutableStateOf(if (valid) date.take(4) else "") }
        val canSave = year.length == 4 && portraitDateValid(year)
        AlertDialog(
            onDismissRequest = { yearOpen = false },
            title = { Text("填写拍摄年份") },
            text = {
                OutlinedTextField(
                    value = year,
                    onValueChange = { year = it.filter { c -> c in '0'..'9' }.take(4) },
                    label = { Text("四位年份") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = year.length == 4 && !canSave
                )
            },
            confirmButton = {
                TextButton(enabled = canSave, onClick = { onDate(year); yearOpen = false }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { yearOpen = false }) { Text("取消") } }
        )
    }
}
