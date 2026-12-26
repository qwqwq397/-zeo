package com.example.iloveyou.ui.plant

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import com.example.iloveyou.R
import com.example.iloveyou.ui.theme.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

private const val JPG_WIDTH = 1280
private const val MAX_LETTERS = 28

// Freeze just the drawing inputs. Revalidating the garden on return from the
// system picker must not change the tree or date the user agreed to save.
private data class CardScene(
    val seed: Long, val night: Boolean, val care: Int, val flowers: Int, val leaves: Int, val moss: Int,
    val achievement: String, val date: String
) {
    val verse get() = when (achievement) {
        "执笔" -> "把今天，轻轻写进花里。"
        "春信" -> "一枝递春信，字字有回音。"
        "和好如初" -> "风停了，枝头又开一朵。"
        "细水长流" -> "一点一滴，都是来日的花。"
        "双人花园" -> "这一庭春色，分你一半。"
        "满枝梅" -> "攒了一树花，送你一整个春天。"
        else -> "幸会，愿与你慢慢看花。"
    }

    companion object {
        val saver = listSaver<CardScene, Any>(
            save = { listOf(it.seed, it.night, it.care, it.flowers, it.leaves, it.moss, it.achievement, it.date) },
            restore = { CardScene(it[0] as Long, it[1] as Boolean, it[2] as Int, it[3] as Int,
                it[4] as Int, it[5] as Int, it[6] as String, it[7] as String) }
        )
    }
}

// The single in-flight encoder belongs to the activity, not the dialog's
// composition. Rotation never launches a second writer on the same document.
internal class PlumCardExport : ViewModel() {
    var ticket by mutableStateOf("")
        private set
    var saving by mutableStateOf(false)
        private set
    var notice by mutableStateOf("")
        private set
    var saved by mutableStateOf(false)
        private set

    fun save(id: String, write: () -> Unit) {
        if (saving) return
        saving = true
        saved = false
        ticket = id
        notice = ""
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { write() }
                saved = true
                notice = "花笺已保存到你选择的位置"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = "保存失败，请检查剩余空间或更换位置"
            } finally {
                saving = false
            }
        }
    }
}

@Composable
internal fun PlumCard(
    personId: Long, tree: JSONObject, night: Boolean, achievement: String, close: () -> Unit
) = key(personId, achievement) {
    val app = LocalContext.current.applicationContext
    val owner = LocalActivity.current as ViewModelStoreOwner
    val writer = remember(owner) { ViewModelProvider(owner)[PlumCardExport::class.java] }
    val scene = rememberSaveable(saver = CardScene.saver) {
        CardScene(personId, night, tree.optInt("care"), tree.optInt("flowers", 8), tree.optInt("leaves", 6),
            tree.optInt("moss"), achievement, SimpleDateFormat("yyyy.MM.dd", Locale.CHINA).format(Date()))
    }
    var message by rememberSaveable { mutableStateOf("") }
    var ticket by rememberSaveable { mutableStateOf("") }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var warning by rememberSaveable { mutableStateOf("") }
    var discard by rememberSaveable { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val art by produceState<CardArt?>(null, scene, attempt) {
        try {
            failed = false
            value = withContext(Dispatchers.Default) { scene.paint(app, 800) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val inscription = message.trim().ifBlank { scene.verse }
    val launcher = rememberLauncherForActivityResult(CreateDocument("image/jpeg")) { target ->
        choosing = false
        if (target != null) {
            ticket = UUID.randomUUID().toString()
            writer.save(ticket) {
                val full = scene.paint(app, JPG_WIDTH)
                try {
                    full.drawMessage(Canvas(full.bitmap), full.layout(inscription), JPG_WIDTH.toFloat())
                    val output = app.contentResolver.openOutputStream(target) ?: throw IOException()
                    output.use { if (!full.bitmap.compress(Bitmap.CompressFormat.JPEG, 96, it)) throw IOException() }
                } finally {
                    full.bitmap.recycle()
                }
            }
        }
    }
    val busy = choosing || writer.saving
    val notice = if (ticket.isNotEmpty() && ticket == writer.ticket) writer.notice else ""
    fun leave() {
        if (busy) return
        if (message.isNotBlank() && (ticket != writer.ticket || !writer.saved)) discard = true else close()
    }
    Dialog(onDismissRequest = ::leave,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val focus = LocalFocusManager.current
        com.example.iloveyou.ui.components.PaperBars()
        Surface(Modifier.fillMaxSize(), color = Paper) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 18.dp, top = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::leave, enabled = !busy) { Icon(Icons.Outlined.Close, "关闭花笺") }
                    Text("梅间花笺", Modifier.weight(1f), fontFamily = BrushFont, color = Ink, fontSize = 27.sp)
                    Text("JPG  ·  1280 × 1920", fontSize = 12.sp, color = Quiet)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    // The keyboard changes the available height. Keep the field
                    // mounted and focused until the device actually rotates.
                    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                    val preview: @Composable (Modifier) -> Unit = { bounds ->
                        Box(bounds.padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
                            val paper = art
                            when {
                                paper != null -> Image(
                                    paper.bitmap.asImageBitmap(), "花笺，$achievement，$inscription，${scene.date}",
                                    Modifier.aspectRatio(2f / 3f).shadow(10.dp, RoundedCornerShape(3.dp)).drawWithCache {
                                        val lines = paper.layout(inscription)
                                        onDrawWithContent {
                                            drawContent()
                                            drawIntoCanvas { paper.drawMessage(it.nativeCanvas, lines, size.width) }
                                        }
                                    }
                                )
                                failed -> TextButton({ attempt++ }) { Text("花笺绘制失败，点此重试") }
                                else -> CircularProgressIndicator(Modifier.size(30.dp))
                            }
                        }
                    }
                    val controls: @Composable (Modifier) -> Unit = { bounds ->
                        Column(bounds.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = message, onValueChange = { input ->
                                    val oneLine = input.replace(Regex("[\\r\\n]+"), " ")
                                    if (oneLine.codePointCount(0, oneLine.length) <= MAX_LETTERS) {
                                        message = oneLine
                                        warning = ""
                                        ticket = ""
                                    }
                                }, enabled = !busy, singleLine = true,
                                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                                label = { Text("写一句寄语（选填）") }, placeholder = { Text(scene.verse) },
                                trailingIcon = {
                                    Text("${message.codePointCount(0, message.length)}/$MAX_LETTERS",
                                        Modifier.padding(end = 12.dp), color = Quiet, fontSize = 12.sp)
                                }
                            )
                            Text(warning.ifEmpty { notice.ifEmpty { "留空沿用笺上的诗句。花笺不会自动附上姓名或点滴。" } },
                                color = if (warning.isNotEmpty()) Rose else Quiet, fontSize = 12.sp, lineHeight = 17.sp)
                            Button(onClick = {
                                if (!choosing && !writer.saving) {
                                    focus.clearFocus()
                                    choosing = true
                                    warning = ""
                                    try {
                                        launcher.launch("梅间花笺-$achievement-${scene.date}.jpg")
                                    } catch (_: Exception) {
                                        choosing = false
                                        warning = "未能打开文件选择器，请稍后再试"
                                    }
                                }
                            }, modifier = Modifier.fillMaxWidth().height(49.dp), enabled = art != null && !busy) {
                                Icon(Icons.Outlined.Download, null, Modifier.size(20.dp))
                                Text(if (busy) "  保存中…" else "  保存花笺")
                            }
                        }
                    }
                    if (wide) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        preview(Modifier.weight(.85f).fillMaxHeight())
                        controls(Modifier.weight(1f))
                    } else Column(Modifier.fillMaxSize()) {
                        preview(Modifier.weight(1f).fillMaxWidth())
                        controls(Modifier.fillMaxWidth())
                    }
                }
            }
        }
        if (discard) AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("寄语还没有保存") },
            text = { Text("关闭花笺后，这句寄语会消失。") },
            confirmButton = { TextButton(close) { Text("放弃寄语", color = Rose) } },
            dismissButton = { TextButton({ discard = false }) { Text("继续编辑") } }
        )
    }
}

// The caption is typeset at export resolution even in the live preview. Input
// changes only invalidate this text layer, never the paintGarden bitmaps.
private class CardArt(val bitmap: Bitmap, private val brush: Typeface, private val ink: Int) {
    fun layout(text: String): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = brush
            color = ink
        }
        val width = 1040
        var px = 81
        while (true) {
            paint.textSize = px.toFloat()
            val lines = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .apply {
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED)
                    }
                }
                .setIncludePad(false)
                .build()
            if (px <= 36 || (lines.lineCount <= 2 && lines.height <= 205)) return lines
            px -= 3
        }
    }

    fun drawMessage(canvas: Canvas, lines: StaticLayout, width: Float) {
        val zoom = width / JPG_WIDTH
        canvas.save()
        canvas.scale(zoom, zoom)
        canvas.translate((JPG_WIDTH - lines.width) * .5f, 1622f - lines.height * .5f)
        lines.draw(canvas)
        canvas.restore()
    }
}

private fun CardScene.paint(context: Context, width: Int): CardArt = try {
    val font = ResourcesCompat.getFont(context, R.font.mashanzheng) ?: Typeface.SERIF
    val sheet = Bitmap.createBitmap(width, width * 3 / 2, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(sheet)
    val wash = Wash(canvas, night)
    val zoom = width / GARDEN_WIDTH
    val upper = wash.tone(0xfffff9f1.toInt(), 0xff222644.toInt())
    val lower = wash.tone(0xfffff9f1.toInt(), 0xff192e44.toInt())
    val ink = wash.tone(0xff40262a.toInt(), 0xfffff1d6.toInt())
    val foil = wash.tone(0xffae7343.toInt(), 0xfff8cf91.toInt())
    val seal = wash.tone(0xffb63747.toInt(), 0xffd24a54.toInt())
    val offset = 62f
    canvas.drawColor(upper)

    val garden = paintGarden(width, night, care, flowers, leaves, moss, seed)
    try {
        canvas.drawBitmap(garden.valley, 0f, offset * zoom, null)
        canvas.drawBitmap(garden.tree, 0f, offset * zoom, null)
    } finally {
        garden.tree.recycle()
        garden.valley.recycle()
    }
    canvas.scale(zoom, zoom)
    with(wash) {
        fill(offset - 1, offset + 25, upper, alpha(upper, 0))
        fill(433f, 479f, alpha(lower, 0), lower)
        fill(478f, 600f, lower, tone(0xffffebdc.toInt(), 0xff222641.toInt()))
        val random = Random(seed + achievement.hashCode())
        repeat(1700) {
            val x = random.nextFloat() * 400
            val y = random.nextFloat() * 600
            line(x, y, x + random.nextFloat() * 1.4f, y - .4f, alpha(foil, random.nextInt(7, 40)), .45f)
        }
        // A scatter of airborne petals and a few petals resting on the lake.
        repeat(29) {
            val x = random.nextFloat() * 366 + 17
            val y = random.nextFloat() * 326 + 112
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(if (y > 405) -10f else random.nextFloat() * 360)
            val size = random.nextFloat() * .75f + .38f
            canvas.scale(size, if (y > 405) .4f else size)
            path(alpha(if (it % 3 == 0) 0xfffa5272.toInt() else 0xffff9b9d.toInt(), 206)) {
                moveTo(-4f, 0f)
                cubicTo(0f, -5f, 5f, -3f, 3f, -.6f)
                cubicTo(5f, 2f, 0f, 4f, -4f, 0f)
            }
            canvas.restore()
        }

        path(alpha(foil, 180), .74f) { addRect(11f, 11f, 389f, 589f, android.graphics.Path.Direction.CW) }
        // Folded fretwork in each corner, traced in two weights of gold.
        for (x in listOf(0f, 400f)) for (y in listOf(0f, 600f)) {
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(if (x == 0f) 1f else -1f, if (y == 0f) 1f else -1f)
            path(foil, .85f) {
                moveTo(52f, 15f)
                lineTo(24f, 15f)
                lineTo(24f, 24f)
                lineTo(15f, 24f)
                lineTo(15f, 52f)
            }
            dot(17.5f, 17.5f, 2f, foil)
            canvas.restore()
        }
        // Plum insignia above a centred calligraphic title and vermilion chop.
        for (side in listOf(-1f, 1f)) {
            line(200 + side * 13, 30f, 200 + side * 48, 30f, alpha(foil, 160), .55f)
            dot(200 + side * 51, 30f, 1.25f, foil)
            line(200 + side * 62, 559f, 200 + side * 100, 559f, alpha(foil, 175), .62f)
            dot(200 + side * 58, 559f, 1.55f, foil)
        }
        repeat(5) {
            canvas.save()
            canvas.rotate(it * 72f, 200f, 30f)
            oval(200f, 25.6f, 3.1f, 3.55f, foil)
            canvas.restore()
        }
        dot(200f, 30f, 2.1f, upper)
        dot(200f, 30f, 1.2f, foil)
    }
    val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = ink
        textAlign = Paint.Align.CENTER
        textSize = 46f
        typeface = font
        letterSpacing = .06f
    }
    fun label(s: String, x: Float, centerY: Float) {
        canvas.drawText(s, x, centerY - (text.ascent() + text.descent()) * .5f, text)
    }
    val stamp = 196f + text.measureText(achievement) * .5f
    label(achievement, 186f, 69f)
    text.color = seal
    canvas.save()
    canvas.rotate(3f, stamp + 10, 70f)
    canvas.drawRoundRect(stamp, 51f, stamp + 20, 88f, 3.4f, 3.4f, text)
    text.color = 0xffffefd5.toInt()
    text.style = Paint.Style.STROKE
    text.strokeWidth = .55f
    canvas.drawRoundRect(stamp + 1.8f, 52.8f, stamp + 18.2f, 86.2f, 2.7f, 2.7f, text)
    text.style = Paint.Style.FILL
    text.letterSpacing = 0f
    text.textSize = 14.5f
    label("梅", stamp + 10, 62f)
    label("间", stamp + 10, 77f)
    canvas.restore()
    text.color = ink
    text.typeface = Typeface.SERIF
    text.letterSpacing = .13f
    text.textSize = 13f
    label(date, 200f, 559f)
    CardArt(sheet, font, ink)
} catch (e: OutOfMemoryError) {
    throw IOException("无法分配花笺画布", e)
}
