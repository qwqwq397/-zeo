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

internal data class FacePoint(val x:Float,val y:Float)
internal typealias Mesh = List<FacePoint>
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
internal suspend fun makeSelectedLook(context:Context,photo:Bitmap,points:Mesh,seed:Look) = withContext(photoQueue) {
    val begin = SystemClock.elapsedRealtime()
    val (region, local) = crop(photo, points, .85f, 1.1f)
    try {
        ensureActive()
        appearance(context, region, local, seed, begin)
    } finally {
        if (region !== photo) region.recycle()
    }
}

// Selfie multiclass IDs are 0 background, 1 hair, 2 body, 3 face, 4 clothes, 5 accessories.
private fun appearance(context:Context, photo:Bitmap, points:Mesh, seed:Look, start:Long):PhotoLook {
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
    val rgb=IntArray(w*h)
    photo.getPixels(rgb,0,w,0,0,w,h)
    fun distance(i:Int,j:Int)=hypot(points[i].x-points[j].x,points[i].y-points[j].y).coerceAtLeast(1f)
    val width=distance(234,454)
    val ratio=width/distance(10,152)
    val jaw=distance(172,397)/width
    val eye=(distance(159,145)/distance(33,133)+distance(386,374)/distance(362,263))/2
    val center=(points[234].x+points[454].x)*.5f
    val top=points[10].y
    val chin=points[152].y
    val hist=Array(5){ Array(3){IntArray(256)} }
    val counts=IntArray(5)
    var longHair=0
    var above=0
    var temples=0
    for (y in 0 until h step 2) for(x in 0 until w step 2){
        val i=y*w+x
        val k=labels[i].toInt()
        if (k!=1 && k!=3 && k!=4)continue
        if (k==4 && (y < chin-.2f*width || y > chin+1.1f*width))continue
        if (k==3 && (y < top-.12f*width || y > chin+.08f*width))continue
        val dx=abs(x-center)/width
        if(dx>(if(k==3) .48f else .88f))continue
        if(k==1){
            if(y>chin+.06f*width)longHair++
            if(y<top-.27f*width)above++
            if(y>top && dx>.42f)temples++
        }
        val c=rgb[i]
        for(channel in 0..2)hist[k][channel][(c shr (16-channel*8)) and 255]++
        counts[k]++
    }
    fun nearest(type:Int, palette:List<Color>, fallback:Int):Int {
        if(counts[type]<24)return fallback
        val target=hist[type].map { channel ->
            var n=0
            channel.indices.first { n+=channel[it]; n*2>=counts[type] }
        }
        return palette.indices.minBy { j->
            val c=palette[j].toArgb()
            (0..2).sumOf { k->
                val d=target[k]-((c shr (16-8*k)) and 255)
                d*d
            }
        }
    }
    val missing=mutableListOf<String>()
    val hair=when {
        counts[1]<24->{missing.add("发型与发色");seed.hair}
        longHair>counts[1]*.15->2
        longHair>counts[1]*.04->1
        above>counts[1]*.3->3
        temples>counts[1]*.35->4
        counts[1]<counts[3]*.12->6
        else->0
    }
    if(counts[3]<24)missing.add("肤色")
    if(counts[4]<24)missing.add("上衣颜色")
    val look=seed.copy(style="illustration",face=when { jaw>.88f->3; ratio>.88f->1; jaw<.72f->2;else->0 },
        eyes=when {eye>.37f->1;eye<.24f->2;points[33].y>points[133].y+.025f*width->3;else->0},
        brows=when {distance(105,66)/width>.14f->0;points[70].y<points[107].y-.03f*width->2;else->1},
        expression=if(distance(13,14)>.046f*width)1 else 0, hair=hair, hat=0,
        skin=nearest(3,SkinPalette,seed.skin),hairColor=nearest(1,HairPalette,seed.hairColor),
        color=nearest(4,ClothPalette,seed.color),top=0,jacket=0)
    return PhotoLook(look,missing,SystemClock.elapsedRealtime()-start)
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
            preview=null;scan=null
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
                                        preview=makeSelectedLook(context,frame.bitmap,face,seed)
                                        scan=null
                                    }
                                })
                        }
                    }
                }
                preview?.let { sample->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        for((kind,title) in listOf("illustration" to "日常插画","manga" to "漫画线稿","chibi" to "Q 版")){
                            val selected=style==kind
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                .background(if(selected) Mint else Milk).clickable { style=kind }.padding(vertical=10.dp),
                                horizontalAlignment=Alignment.CenterHorizontally){
                                CharacterArt(sample.look.copy(style=kind),Modifier.fillMaxWidth().aspectRatio(.8f))
                                Text((if(selected)"✓ " else "")+title,color=if(selected)Pine else Quiet,fontSize=12.sp,textAlign=TextAlign.Center)
                            }
                        }
                    }
                    Text(if(sample.defaults.isEmpty())"选一种画风，再试试不同搭配。" else
                        sample.defaults.joinToString("、")+"没看清，先沿用默认搭配，可继续修改。",color=Quiet,fontSize=13.sp)
                    Button({ onSelect(sample.look.copy(style=style)) },Modifier.fillMaxWidth()){ Text("选用这张，继续搭配") }
                }
                if(!busy) OutlinedButton({picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))},Modifier.fillMaxWidth()){
                    Text(if(preview==null && scan==null)"选择照片" else "换一张照片")
                }
                TextButton(onClose,Modifier.align(Alignment.End)){Text(if(busy)"取消生成" else "返回手捏")}
            }
        }
    }
}
