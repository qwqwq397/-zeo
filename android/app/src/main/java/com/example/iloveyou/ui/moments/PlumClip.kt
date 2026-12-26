package com.example.iloveyou.ui.moments

import com.example.iloveyou.data.repository.MomentLimits.CLIP_MS

/** All times in milliseconds. A missing cover leaves the original length unknown. */
internal data class PlumClip(
    val start: Int = 0,
    private val wanted: Int = CLIP_MS,
    val sourceMs: Int = 0
) {
    private val available get() = if (sourceMs == 0) Int.MAX_VALUE else sourceMs
    val latestStart get() = (available - MIN_MS).coerceIn(0, MAX_OFFSET_MS)
    val maxDuration get() = (available - start).coerceIn(MIN_MS, CLIP_MS)
    val duration get() = wanted.coerceIn(MIN_MS, maxDuration)
    val end get() = start + duration

    fun withSource(ms: Long): PlumClip {
        val loaded = copy(sourceMs = ms.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
        return loaded.move(start)
    }

    // Dragging to the last second then back must not permanently shorten the selection.
    fun move(ms: Int) = copy(start = ms.coerceIn(0, latestStart))
    fun resize(ms: Int) = copy(wanted = ms.coerceIn(MIN_MS, maxDuration))

    // Slide the window left only when the requested preset would overrun the end.
    fun preset(ms: Int): PlumClip {
        val length = ms.coerceIn(MIN_MS, minOf(available.coerceAtLeast(MIN_MS), CLIP_MS))
        return copy(start = start.coerceIn(0, (available - length).coerceAtLeast(0)), wanted = length)
    }

    companion object {
        const val MIN_MS = 300
        private const val MAX_OFFSET_MS = 86_400_000
    }
}
