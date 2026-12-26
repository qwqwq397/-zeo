package com.example.iloveyou.ui.me

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.ui.moments.decodePhoto
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*
import kotlin.math.*

private data class Scan(val bitmap:Bitmap, val faces: List<Mesh>)
@Serializable
internal data class PhotoLook(val look:Look, val defaults:List<String>, val elapsed:Long)

private val previewSaver = Saver<PhotoLook?, String>(
    save = { it?.let { result -> frameJson.encodeToString(result) } },
    restore = { frameJson.decodeFromString<PhotoLook>(it) }
)

private suspend fun selectedBitmap(context:Context, uri:Uri):Bitmap = withContext(Dispatchers.IO) {
    val f=File.createTempFile("pair-", ".photo",context.cacheDir)
    try {
        // Unlink immediately after the bounded import/decode, including cancelled editors.
        val stream=context.contentResolver.openInputStream(uri) ?: throw IOException()
        stream.use { input ->
            f.outputStream().use { out ->
                val buf=ByteArray(32768)
                var size=0
                while(true) {
                    ensureActive()
                    val n=input.read(buf)
                    if(n<0)break
                    size+=n
                    if(size>48*1024*1024)throw IOException("请换一张小于 48 MB 的照片")
                    out.write(buf,0,n)
                }
            }
        }
        decodePhoto(f,1280)
    } finally { f.delete() }
}

internal fun meshes(context:Context, bitmap:Bitmap):List<Mesh> {
    val opts=FaceLandmarker.FaceLandmarkerOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
        .setNumFaces(8).setMinFaceDetectionConfidence(.4f).build()
    return FaceLandmarker.createFromOptions(context,opts).use { task ->
        BitmapImageBuilder(bitmap.copy(Bitmap.Config.ARGB_8888,false)).build().use { input ->
            task.detect(input).faceLandmarks().filter { it.size>=468 }.map { face ->
                face.map { FacePoint(it.x()*bitmap.width, it.y()*bitmap.height) }
            }.sortedBy { it[1].x }
        }
    }
}

private fun crop(photo:Bitmap, points:Mesh, extent:Float, below:Float):Pair<Bitmap, Mesh> {
    val w=(points.maxOf { it.x }-points.minOf { it.x }).coerceAtLeast(10f)
    val x=(points.minOf { it.x }+points.maxOf { it.x })/2
    val y=points[10].y
    val l=(x-extent*w).toInt().coerceIn(0,photo.width-1)
    val r=(x+extent*w).toInt().coerceIn(l+1,photo.width)
    val t=(y-.65f*w).toInt().coerceIn(0,photo.height-1)
    val b=(points[152].y+below*w).toInt().coerceIn(t+1,photo.height)
    val part = Bitmap.createBitmap(photo,l,t,r-l,b-t)
    return part to points.map { FacePoint(it.x - l, it.y - t) }
}

// Re-detecting after cropping could select a neighbour in a close group portrait.
internal suspend fun makeSelectedLook(
    context: Context, photo: Bitmap, points: Mesh, seed: Look, otherFaces: List<Mesh> = emptyList()
) = withContext(photoQueue) {
    val begin = SystemClock.elapsedRealtime()
    val (region, local) = crop(photo, points, .91f, 1.14f)
    try {
        ensureActive()
        val dx = local[1].x - points[1].x
        val dy = local[1].y - points[1].y
        val nearby = otherFaces.map { mesh -> mesh.map { FacePoint(it.x + dx, it.y + dy) } }
        appearance(context, region, local, seed, begin, nearby)
    } finally {
        if (region !== photo) region.recycle()
    }
}

// Selfie multiclass IDs are 0 background, 1 hair, 2 body, 3 face, 4 clothes, 5 accessories.
private suspend fun appearance(
    context: Context, photo: Bitmap, points: Mesh, seed: Look, start: Long, nearby: List<Mesh> = emptyList()
): PhotoLook {
    val opts=ImageSegmenter.ImageSegmenterOptions.builder().setOutputCategoryMask(true)
        .setOutputConfidenceMasks(false)
        .setBaseOptions(BaseOptions.builder().setModelAssetPath("selfie_multiclass.tflite").build()).build()
    val w=photo.width
    val h=photo.height
    val labels=ImageSegmenter.createFromOptions(context,opts).use { task ->
        BitmapImageBuilder(photo.copy(Bitmap.Config.ARGB_8888,false)).build().use { input ->
            task.segment(input).categoryMask().get().use { mask ->
                require(mask.width==w && mask.height==h)
                ByteArray(w*h).also { ByteBufferExtractor.extract(mask).apply { rewind() }.get(it) }
            }
        }
    }
    currentCoroutineContext().ensureActive()
    val rgb = IntArray(w*h)
    photo.getPixels(rgb,0,w,0,0,w,h)
    val sample = measurePhoto(points, w, h, rgb, labels, nearby)
    val look = seed.fit(sample)
    return PhotoLook(look, sample.missing, SystemClock.elapsedRealtime() - start)
}

// The nearest swatches and preset numbers provide a fallback for the basic style controls.
// Rendering v2 uses the actual RGB values, individual curves and proportions.
internal fun Look.fit(sample: MeasuredLook): Look {
    fun nearest(target: Int?, palette: List<Color>, fallback: Int): Int {
        if (target == null) return fallback
        return palette.indices.minBy { j ->
            val c = palette[j].toArgb()
            (0..2).sumOf { k ->
                val d = ((target ushr (8*k)) and 255) - ((c ushr (8*k)) and 255)
                d*d
            }
        }
    }
    val cut = sample.locks
    val details = sample.fine
    val hairPreset = when {
        cut == null -> hair
        cut.left.drop(5).any { it > 0 } || cut.right.drop(5).any { it > 0 } -> 2
        cut.left.drop(3).any { it > 0 } || cut.right.drop(3).any { it > 0 } -> 1
        cut.crown > 76 -> 3
        cut.crown < 12 -> 6
        else -> 0
    }
    return copy(
        version = 2, style = "illustration", fine = details, locks = cut ?: locks,
        face = when {
            details.jaw > 64 -> 3
            details.faceWidth > 41 -> 1
            details.jaw < -55 -> 2
            else -> 0
        },
        eyes = when {
            details.eyeOpen > 43 -> 1
            details.eyeOpen < -59 -> 2
            details.eyeTilt < -56 -> 3
            else -> 0
        },
        brows = when {
            details.browTilt > 45 -> 2
            details.browHeight > 22 -> 1
            else -> 0
        },
        expression = if (sample.openMouth) 1 else 0, hair = hairPreset,
        skin = nearest(sample.skin, SkinPalette, skin), skinRgb = sample.skin ?: skinRgb,
        hairColor = nearest(sample.hair, HairPalette, hairColor), hairRgb = sample.hair ?: hairRgb,
        color = nearest(sample.cloth, ClothPalette, color), topRgb = sample.cloth ?: topRgb
    )
}

private val photoQueue=Dispatchers.Default.limitedParallelism(1)
internal suspend fun makeSingleLook(context:Context,photo:Bitmap,seed:Look):PhotoLook=withContext(photoQueue) {
    val begin=SystemClock.elapsedRealtime()
    val face=meshes(context,photo).singleOrNull() ?: throw IOException("请选一张面部清晰的单人照片")
    ensureActive()
    appearance(context,photo,face,seed,begin)
}

@Composable
fun PhotoMaker(seed:Look,onClose:()->Unit,onSelect:(Look)->Unit) {
    val context=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var scan by remember { mutableStateOf<Scan?>(null) }
    var preview by rememberSaveable(stateSaver = previewSaver) { mutableStateOf<PhotoLook?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var style by rememberSaveable { mutableStateOf("illustration") }
    var keepColor by rememberSaveable { mutableStateOf(false) }
    fun process(block:suspend ()->Unit){
        if(busy)return
        busy=true
        message=""
        scope.launch {
            try {block()}
            catch(c:CancellationException){throw c}
            catch(e:LinkageError){message="这台设备暂不支持照片生成，可以返回手动捏人"}
            catch(e:Exception){message=if(e is IOException && e.message?.any{it in '一'..'龥'}==true)e.message!! else "读取失败，请另选照片或手动捏人"}
            finally {busy=false}
        }
    }
    val picker=rememberLauncherForActivityResult(PickVisualMedia()){ uri ->
        if(uri!=null)process {
            preview=null;scan=null;keepColor=false
            val begin=SystemClock.elapsedRealtime()
            val bitmap=selectedBitmap(context,uri)
            val faces=withContext(photoQueue){meshes(context,bitmap)}
            when(faces.size){
                0->message="没找到清晰的脸，试试光线充足的正面照"
                1->preview=withContext(photoQueue){appearance(context,bitmap,faces.first(),seed,begin)}
                else->scan=Scan(bitmap,faces)
            }
        }
    }
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxWidth().padding(14.dp).widthIn(max=560.dp),shape=RoundedCornerShape(26.dp),color=Paper){
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("从照片遇见你",fontFamily=BrushFont,fontSize=28.sp)
                Text("选择有权使用的照片。仅在这台设备生成，保存造型时不会上传原照。",color=Quiet,fontSize=14.sp)
                if(busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("正在描绘轮廓、发色和衣服…",color=Pine)
                }
                if(message.isNotBlank())Text(message,color=Rose)
                scan?.let { frame->
                    Text("想画哪一位？")
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        frame.faces.forEachIndexed { i,face->
                            val thumb=remember(frame,i){crop(frame.bitmap,face,.65f,.1f).first}
                            Image(thumb.asImageBitmap(),"选择第 ${i+1} 位",
                                Modifier.size(83.dp).clip(RoundedCornerShape(14.dp)).clickable(!busy){
                                    process {
                                        preview = makeSelectedLook(
                                            context, frame.bitmap, face, seed, frame.faces.filterIndexed { j, _ -> i != j }
                                        )
                                        scan=null
                                    }
                                })
                        }
                    }
                }
                preview?.let { sample ->
                    val fitted = if (keepColor) sample.look.copy(color = seed.color, topRgb = seed.topRgb)
                        else sample.look
                    val choice = fitted.copy(style = style)
                    HeadStudy(choice, Modifier.fillMaxWidth().height(164.dp)
                        .clip(RoundedCornerShape(18.dp)).background(Milk))
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        for ((kind,title) in listOf("illustration" to "日常插画","manga" to "漫画线稿","chibi" to "Q 版")) {
                            val selected = style == kind
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                .background(if(selected) Mint else Milk).clickable { style=kind }.padding(vertical=7.dp),
                                horizontalAlignment=Alignment.CenterHorizontally) {
                                CharacterArt(fitted.copy(style=kind),Modifier.fillMaxWidth().height(112.dp))
                                Spacer(Modifier.height(4.dp))
                                Text((if(selected)"✓ " else "")+title,color=if(selected)Pine else Quiet,
                                    fontSize=12.sp,textAlign=TextAlign.Center)
                            }
                        }
                    }
                    if ("上衣颜色" !in sample.defaults) {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { keepColor = !keepColor }, verticalAlignment=Alignment.CenterVertically) {
                            Text("保留原来的上衣颜色", Modifier.weight(1f), fontSize=14.sp, color=Ink)
                            Switch(keepColor, onCheckedChange = { keepColor = it })
                        }
                    }
                    Text(if (sample.defaults.isEmpty()) "已保留穿搭款式，可继续细调五官和发型。" else
                        sample.defaults.joinToString("、")+"仅作参考，选好画风后可手动调整。",
                        color=Quiet, fontSize=13.sp)
                    Button({ onSelect(choice) },Modifier.fillMaxWidth()) { Text("选用这张，继续搭配") }
                }
                if(!busy) OutlinedButton({picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))},Modifier.fillMaxWidth()){
                    Text(if(preview==null && scan==null)"选择照片" else "换一张照片")
                }
                TextButton(onClose,Modifier.align(Alignment.End)){Text(if(busy)"取消生成" else "返回手捏")}
            }
        }
    }
}
