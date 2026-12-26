package com.example.iloveyou.ui.moments

import android.app.ActivityManager
import android.content.Context
import android.opengl.Matrix
import android.view.Choreographer
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.iloveyou.ui.theme.*
import com.google.android.filament.Camera
import com.google.android.filament.IndirectLight
import com.google.android.filament.Skybox
import com.google.android.filament.utils.Manipulator
import com.google.android.filament.utils.ModelViewer
import com.google.android.filament.utils.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.atan
import kotlin.math.min
import kotlin.math.sqrt

/** Only self-contained GLB 2.0 files are passed to the native decoder. */
private fun localGlb(bytes: ByteArray): ByteBuffer {
    require(bytes.size in 32..24 * 1024 * 1024)
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    require(data.int == 0x46546C67 && data.int == 2 && data.int == bytes.size)
    val length = data.int
    require(data.int == 0x4E4F534A && length in 4..bytes.size - 28 && length % 4 == 0)
    val json = JSONObject(String(bytes, 20, length, Charsets.UTF_8))
    val buffers = json.getJSONArray("buffers")
    require(buffers.length() == 1 && !buffers.getJSONObject(0).has("uri"))
    val images = json.optJSONArray("images")
    if (images != null) for (i in 0 until images.length()) {
        val image = images.getJSONObject(i)
        require(!image.has("uri") && image.has("bufferView"))
    }
    val bin = data.getInt(20 + length)
    require(data.getInt(24 + length) == 0x004E4942 && bin == bytes.size - length - 28)
    require(bin > 0 && bin % 4 == 0 && buffers.getJSONObject(0).getInt("byteLength") in bin - 3..bin)
    return ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
        put(bytes)
        rewind()
    }
}

@Composable
internal fun PortraitViewer(model: ByteArray, modifier: Modifier = Modifier, onRendered: () -> Unit = {}) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val rendered by rememberUpdatedState(onRendered)
    key(model, lifecycle) {
        var stage by remember { mutableStateOf<PortraitStage?>(null) }
        var ready by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        val buffer by produceState<ByteBuffer?>(null) {
            try {
                value = withContext(Dispatchers.Default) { localGlb(model) }
            } catch (_: IllegalArgumentException) {
                error = "模型内容不完整，暂时无法打开"
            } catch (_: org.json.JSONException) {
                error = "无法读取模型，请切回照片"
            }
        }

        Column(modifier.fillMaxWidth().height(340.dp).clip(RoundedCornerShape(18.dp)).background(Paper)) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                val source = buffer
                if (source != null && error == null) {
                    AndroidView(
                        factory = { context ->
                            PortraitStage(context, source, lifecycle, {
                                ready = true
                                rendered()
                            }, { error = it })
                                .also { stage = it }
                        },
                        modifier = Modifier.matchParentSize()
                    )
                    Box(Modifier.matchParentSize().semantics {
                        contentDescription = "立体肖像，单指旋转，双指缩放"
                    }.pointerInput(stage) {
                        detectTransformGestures { _, pan, scale, _ ->
                            stage?.move(pan.x, pan.y, scale)
                        }
                    })
                }
                val message = error
                if (message != null) {
                    Text(message, Modifier.padding(20.dp), color = Quiet, textAlign = TextAlign.Center)
                } else if (!ready) {
                    Box(Modifier.matchParentSize().background(Paper), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(26.dp), color = Pine, strokeWidth = 2.dp)
                    }
                }
            }
            if (error == null) {
                Row(
                    Modifier.fillMaxWidth().background(Milk).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("单指旋转 · 双指缩放", Modifier.weight(1f), fontSize = 12.sp, color = Quiet)
                    TextButton(onClick = { stage?.reset() }, enabled = ready,
                        colors = ButtonDefaults.textButtonColors(contentColor = Pine)) {
                        Icon(Icons.Default.RestartAlt, null, Modifier.size(18.dp))
                        Text(" 回正")
                    }
                }
            }
        }
    }
}

// ModelViewer owns its engine and releases it when its TextureView detaches.
// Reattach with a fresh TextureView so that native handles are never reused.
private class PortraitStage(
    context: Context,
    private val source: ByteBuffer,
    private val lifecycle: Lifecycle,
    private val onReady: () -> Unit,
    private val onError: (String) -> Unit
) : FrameLayout(context), LifecycleEventObserver, Choreographer.FrameCallback {
    private val clock = Choreographer.getInstance()
    private var viewer: ModelViewer? = null
    private var texture: TextureView? = null
    private var scheduled = false
    private var loaded = false
    private var started = 0L
    private var framesLeft = 0
    private var center = FloatArray(3)
    private val transform = FloatArray(16)
    private var scale = 1f
    private var yaw = 0f
    private var pitch = 0f
    private var zoom = 1f

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val gl = context.getSystemService(ActivityManager::class.java)?.deviceConfigurationInfo
        if (!isHardwareAccelerated || (gl != null && gl.reqGlEsVersion < 0x30000)) {
            onError("此设备暂不支持立体查看，请切回照片")
            return
        }
        loaded = false
        started = 0L
        try {
            Utils.init()
            val surface = TextureView(context)
            texture = surface
            addView(surface)
            // Release our custom lighting before ModelViewer's own detach callback.
            surface.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    val current = viewer ?: return
                    viewer = null
                    current.scene.indirectLight?.let {
                        current.scene.indirectLight = null
                        current.engine.destroyIndirectLight(it)
                    }
                    current.scene.skybox?.let {
                        current.scene.skybox = null
                        current.engine.destroySkybox(it)
                    }
                }
            })
            val camera = Manipulator.Builder().targetPosition(0f, 0f, 0f)
                .orbitHomePosition(0f, 0f, 4f).viewport(1, 1).build(Manipulator.Mode.ORBIT)
            val current = ModelViewer(surface, manipulator = camera)
            viewer = current
            current.scene.indirectLight = IndirectLight.Builder()
                .irradiance(1, floatArrayOf(1f, .97f, .94f)).intensity(22_000f).build(current.engine)
            current.scene.skybox = Skybox.Builder().color(1f, .94f, .86f, 1f).build(current.engine)
            current.engine.lightManager.apply {
                val sun = getInstance(current.light)
                setDirection(sun, .45f, -.7f, -.68f)
                setIntensity(sun, 62_000f)
            }
            current.loadModelGlb(source.duplicate().order(ByteOrder.nativeOrder()))
            val asset = requireNotNull(current.asset)
            require(asset.renderableEntities.isNotEmpty())
            val bounds = asset.boundingBox
            center = bounds.center
            val half = bounds.halfExtent
            val radius = sqrt(half[0] * half[0] + half[1] * half[1] + half[2] * half[2])
            require(center.all { it.isFinite() } && radius.isFinite() && radius > 0.000001f)
            // At z = 4, a bounding sphere of radius 1.35 fits at all rotations.
            scale = 1.35f / radius
            lifecycle.addObserver(this)
            refresh()
        } catch (_: LinkageError) {
            onError("此设备缺少三维渲染支持，请切回照片")
        } catch (_: Exception) {
            onError("立体肖像加载失败，请切回照片")
        }
    }

    override fun onDetachedFromWindow() {
        lifecycle.removeObserver(this)
        stopFrames()
        // ViewGroup has already detached its children. removeAllViews() can dispatch
        // detach again while this parent is still attached, destroying Filament twice.
        texture?.let { removeView(it) }
        texture = null
        super.onDetachedFromWindow()
    }

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        if (event == Lifecycle.Event.ON_RESUME) refresh()
        if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_DESTROY) stopFrames()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) refresh()
    }

    fun reset() {
        yaw = 0f
        pitch = 0f
        zoom = 1f
        refresh()
    }

    fun move(dx: Float, dy: Float, factor: Float) {
        if (width <= 0 || height <= 0) return
        yaw = (yaw + dx * 240f / width) % 360f
        pitch = (pitch + dy * 160f / height).coerceIn(-80f, 80f)
        zoom = (zoom * factor).coerceIn(.7f, 4f)
        refresh()
    }

    private fun refresh() {
        framesLeft = 5
        schedule()
    }

    private fun schedule() {
        if (viewer == null || scheduled || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        scheduled = true
        clock.postFrameCallback(this)
    }

    private fun stopFrames() {
        clock.removeFrameCallback(this)
        scheduled = false
        started = 0L
    }

    override fun doFrame(frameTimeNanos: Long) {
        scheduled = false
        val current = viewer ?: return
        if (started == 0L) started = frameTimeNanos
        if (frameTimeNanos - started > 20_000_000_000L && !loaded) {
            onError("模型加载时间过长，请切回照片")
            return
        }
        if (texture?.isAvailable != true || width <= 0 || height <= 0) {
            schedule()
            return
        }
        try {
            val aspect = width.toDouble() / height
            val fov = Math.toDegrees(2 * atan(.4 / (min(1.0, aspect) * zoom)))
            current.camera.setProjection(fov, aspect, .05, 100.0, Camera.Fov.VERTICAL)
            Matrix.setIdentityM(transform, 0)
            Matrix.rotateM(transform, 0, pitch, 1f, 0f, 0f)
            Matrix.rotateM(transform, 0, yaw, 0f, 1f, 0f)
            Matrix.scaleM(transform, 0, scale, scale, scale)
            Matrix.translateM(transform, 0, -center[0], -center[1], -center[2])
            current.engine.transformManager.apply {
                setTransform(getInstance(requireNotNull(current.asset).root), transform)
            }
            current.render(frameTimeNanos)
            if (!loaded && current.progress >= .999f) {
                loaded = true
                framesLeft = 5
                onReady()
            }
            // Flush the last pose, then leave the GPU idle until the next gesture.
            if (!loaded || --framesLeft > 0) schedule()
        } catch (_: Exception) {
            onError("暂时无法显示这个模型，请切回照片")
        }
    }
}
