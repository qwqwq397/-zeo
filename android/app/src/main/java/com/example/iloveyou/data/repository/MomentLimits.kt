package com.example.iloveyou.data.repository

import java.io.IOException

/** Original videos, photos and rendered movies have different server quotas. */
internal object MomentLimits {
    const val VIDEO_MIB = 128
    const val PHOTO_MIB = 48
    const val EXPORT_MIB = 48
    private const val MIB = 1024L * 1024
    const val VIDEO_BYTES = VIDEO_MIB * MIB
    const val CLIP_SECONDS = 30
    const val CLIP_MS = CLIP_SECONDS * 1000

    fun checkOriginal(bytes: Long, video: Boolean) {
        if (video && bytes > VIDEO_BYTES) {
            throw IOException("原视频超过 $VIDEO_MIB MB，请先剪短或降低分辨率后再选")
        }
        if (!video && bytes > PHOTO_MIB * MIB) {
            throw IOException("照片超过 $PHOTO_MIB MB，请选择较小的照片")
        }
    }

    fun checkDownload(bytes: Long, video: Boolean, export: Boolean) {
        if (export) {
            if (bytes > EXPORT_MIB * MIB) throw IOException("成片过大，请选较短的片段再导出")
        } else checkOriginal(bytes, video)
    }
}
