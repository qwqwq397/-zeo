package com.example.iloveyou.ui.moments

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.data.repository.MomentLimits
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.util.UUID
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal data class Import(val file: File, val type: String) {
    val isVideo get() = type.startsWith("video/")
}

internal data class Frame(val bitmap: Bitmap, val duration: Long = 0L)

internal fun clipTime(ms: Long) = "%d:%02d".format(ms / 60_000, (ms / 1000) % 60)

private const val FEED_CACHE_BYTES = 96L * 1024 * 1024

internal suspend fun pickFile(context: Context, uri: Uri, draftScope: String): Import = withContext(Dispatchers.IO) {
    val base = File(context.cacheDir, "moment-drafts")
    val cache = File(base, draftScope).apply { mkdirs() }
    base.listFiles()?.filter { it != cache && System.currentTimeMillis() - it.lastModified() > 86400000 }
        ?.forEach { it.deleteRecursively() }
    val resolver = context.contentResolver
    val type = resolver.getType(uri).orEmpty()
    val video = type.startsWith("video/")
    if (video && type !in setOf("video/mp4", "video/webm", "video/quicktime", "video/3gpp")) {
        throw IOException("请选择 MP4、WebM、MOV 或 3GP 短片")
    }
    val destination = File(cache, UUID.randomUUID().toString())
    try {
        val asset = resolver.openAssetFileDescriptor(uri, "r") ?: throw IOException("无法读取，请重新选择")
        val expected = asset.declaredLength
        asset.use {
            MomentLimits.checkOriginal(expected, video)
            it.createInputStream().use { input ->
                destination.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val bytes = input.read(buffer)
                        if (bytes < 0) break
                        total += bytes
                        MomentLimits.checkOriginal(total, video)
                        out.write(buffer, 0, bytes)
                    }
                }
            }
        }
        if (expected >= 0 && expected != destination.length()) {
            throw IOException("素材读取不完整，请下载原文件后重新选择")
        }
        if (video) videoFrame(destination, 0, 240).bitmap.recycle()
        else decodeCompletePhoto(destination, 240).recycle()
        Import(destination, if (video) type else "image/jpeg")
    } catch (error: Exception) {
        destination.delete()
        throw error
    }
}

internal fun videoFrame(file: File, ms: Long, maxSide: Int): Frame =
    readFrame(ms, maxSide) { it.setDataSource(file.path) }

private fun readFrame(ms: Long, maxSide: Int, open: (MediaMetadataRetriever) -> Unit): Frame {
    val reader = MediaMetadataRetriever()
    try {
        open(reader)
        fun meta(key: Int) = reader.extractMetadata(key)?.toLongOrNull() ?: 0L
        val duration = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)
        if (duration <= 0) throw IOException("读不到视频时长，请换一段短片")
        val time = ms.coerceIn(0, duration - 1) * 1000
        val frame = if (Build.VERSION.SDK_INT >= 27) {
            reader.getScaledFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST, maxSide, maxSide)
        } else {
            reader.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)
        } ?: reader.frameAtTime ?: throw IOException("无法解码视频，建议使用 H.264 MP4")
        val scale = maxSide.toFloat() / maxOf(frame.width, frame.height)
        if (scale >= 1f) return Frame(frame, duration)
        val small = Bitmap.createScaledBitmap(frame,
            (frame.width * scale).toInt().coerceAtLeast(1),
            (frame.height * scale).toInt().coerceAtLeast(1), true)
        if (small !== frame) frame.recycle()
        return Frame(small, duration)
    } finally {
        reader.release()
    }
}

// LazyColumn can compose rows before they appear. Wait until the actual media
// area crosses the clipped viewport and cancel once it disappears again.
internal fun Modifier.watchMedia(onVisible: (Boolean) -> Unit) = onGloballyPositioned {
    onVisible(it.isAttached && it.boundsInWindow().height > 0f)
}

private val coverSlots = Semaphore(2)

internal suspend fun videoCover(api: GardenApi, id: Long, file: File, ms: Long): Frame =
    coverSlots.withPermit {
        withContext(Dispatchers.IO) {
            if (file.length() > 0L) return@withContext videoFrame(file, ms, 900)
            suspendCancellableCoroutine { continuation ->
                val source = CoverSource(api, id)
                continuation.invokeOnCancellation { source.close() }
                continuation.resumeWith(runCatching {
                    source.use { readFrame(ms, 900) { reader -> reader.setDataSource(source) } }
                })
            }
        }
    }

// A decoder may seek to the end of an MP4 for its sample table. Cache only
// the pages it actually reads, up to 3 MiB for this single thumbnail.
private class CoverSource(private val api: GardenApi, private val id: Long) : MediaDataSource() {
    private val pages = mutableMapOf<Long, ByteArray>()
    private val pageSize = 96 * 1024
    private var length = 0L
    @Volatile private var closed = false
    @Volatile private var active: HttpURLConnection? = null

    private fun page(start: Long): ByteArray {
        if (closed) throw IOException("已停止预览")
        pages[start]?.let { return it }
        if (pages.size >= 32) throw IOException("请点开短片观看")
        try {
            val (total, data) = api.mediaRange(id, start, pageSize) {
                active = it
                if (closed) throw IOException("已停止预览")
            }
            if (length != 0L && length != total) throw IOException("短片已更新")
            length = total
            pages[start] = data
            return data
        } catch (e: IOException) {
            // Avoid repeated network attempts from a decoder probing more formats.
            closed = true
            throw e
        } finally {
            active = null
        }
    }

    @Synchronized
    override fun getSize(): Long {
        if (length == 0L) page(0L)
        return length
    }

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (closed || position < 0 || position >= getSize()) return -1
        val count = minOf(size.toLong(), length - position).toInt()
        var copied = 0
        while (copied < count) {
            val pos = position + copied
            val start = pos / pageSize * pageSize
            val bytes = page(start)
            val from = (pos - start).toInt()
            val n = minOf(count - copied, bytes.size - from)
            bytes.copyInto(buffer, offset + copied, from, from + n)
            copied += n
        }
        return copied
    }

    override fun close() {
        closed = true
        // Cancellation runs on the UI thread. Do not wait for an active read,
        // or for readAt's monitor, there.
        active?.let { request ->
            Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable { request.disconnect() })
        }
    }
}

internal suspend fun uploadMedia(
    api: GardenApi, media: Import, edit: PhotoEdit, rid: Long, key: String, progress: (Int) -> Unit
): Long =
    withContext(Dispatchers.IO) {
        if (media.isVideo) return@withContext api.upload(media.file, media.type, rid, key, progress)
        // Re-render at full export resolution. Only the final JPEG leaves the app.
        val photo = decodeCompletePhoto(media.file, 2048)
        val result = try {
            stamp(develop(photo, edit.tone), edit, inPlace = true)
        } finally {
            photo.recycle()
        }
        val encoded = File.createTempFile("export-", ".jpg", media.file.parentFile)
        try {
            encoded.outputStream().use { target ->
                if (!result.compress(Bitmap.CompressFormat.JPEG, 94, target)) {
                    throw IOException("保存照片失败，请重试")
                }
            }
            currentCoroutineContext().ensureActive()
            api.upload(encoded, "image/jpeg", rid, key, progress)
        } finally {
            result.recycle()
            encoded.delete()
        }
    }

// One private directory per displayed feed. A new login (including a reused
// SQLite ID on a reset dev database) can never reuse a previous feed's files.
@Composable
internal fun rememberMediaDirectory(api: GardenApi, personId: Long): File {
    val context = LocalContext.current
    val directory = remember(api, personId) {
        File(context.cacheDir, "moments/${api.userId}-${UUID.randomUUID()}")
    }
    LaunchedEffect(directory) {
        try {
            withContext(Dispatchers.IO) {
                directory.parentFile?.listFiles()?.filter {
                    it != directory && System.currentTimeMillis() - it.lastModified() > 86400000
                }?.forEach { it.deleteRecursively() }
            }
            awaitCancellation()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { directory.deleteRecursively() }
        }
    }
    return directory
}

internal suspend fun loadMedia(
    api: GardenApi, id: Long, destination: File, progress: ((Int) -> Unit)? = null
) = withContext(Dispatchers.IO) {
    if (destination.length() > 0L) {
        destination.setLastModified(System.currentTimeMillis())
        return@withContext
    }
    val parent = destination.parentFile!!
    parent.mkdirs()
    val temp = File.createTempFile("download-", ".part", parent)
    try {
        api.download(id, temp, progress)
        currentCoroutineContext().ensureActive()
        if (temp.length() == 0L || !temp.renameTo(destination)) throw IOException("下载失败，请重试")
        // A video larger than the feed budget can stay as the sole entry.
        var size = destination.length()
        parent.listFiles()?.filter { it != destination && it.name.toLongOrNull() != null }
            ?.sortedByDescending { it.lastModified() }?.forEachIndexed { index, cached ->
                if (index >= 39 || size + cached.length() > FEED_CACHE_BYTES) cached.delete()
                else size += cached.length()
            }
    } finally {
        temp.delete()
    }
}

