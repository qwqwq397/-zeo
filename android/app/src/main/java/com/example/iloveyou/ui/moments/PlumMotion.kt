package com.example.iloveyou.ui.moments

import kotlin.math.*

/** Geometry uses normalized video coordinates. No Compose frame time or wall clock. */
internal data class PlumPull(
    val start: Int, val x: Float, val y: Float,
    val progress: List<Pair<Int, Float>>
) {
    fun amount(ms: Int): Float {
        val i = progress.indexOfFirst { it.first >= ms }
        if (i == -1) return progress.last().second
        if (i == 0) return progress[0].second
        val (t, from) = progress[i - 1]
        val (end, to) = progress[i]
        return from + (to - from) * (ms - t) / (end - t)
    }
}

private fun ease(value: Float): Float {
    val u = value.coerceIn(0f, 1f)
    return u * u * (3 - 2 * u)
}

internal data class PlumPose(
    val cx: Float, val cy: Float, val scale: Float, val opened: Float,
    val alpha: Float, val angle: Float, val sealX: Float, val sealY: Float, val seal: Float
) {
    fun hit(event: PlumEvent, aspect: Float, u: Float, v: Float): Boolean {
        // Invert the same rotation and centre used in the player; exclude the still-hidden half.
        if (seal > .12f && hypot((u - sealX) * aspect, v - sealY) <= .065f * minOf(1f, aspect)) return true
        if (alpha <= .04f) return false
        val theta = angle * (PI.toFloat() / 180f)
        val dx = (u - cx) * aspect
        val dy = v - cy
        return abs(dx * cos(theta) + dy * sin(theta)) <= aspect * event.w * scale * opened / 2 &&
            abs(dy * cos(theta) - dx * sin(theta)) <= event.h * scale / 2
    }
}

internal fun PlumManifest.hits(e: PlumEvent, ms: Int, u: Float, v: Float): Boolean =
    if (version < 2) e.hit(ms, u, v)
    else e.active(ms) && pose(e, ms).hit(e, aspect, u, v)

// Keep in sync with plum_engine/motion.py. Moving an endpoint does not change the filmed grip.
internal fun PlumManifest.pose(e: PlumEvent, ms: Int): PlumPose {
    val length = e.end - e.start
    val x = e.x + .5f * e.w
    val y = e.y + .5f * e.h
    val tail = minOf(760f, .26f * length)
    val close = ease((ms - e.end + tail) / (.64f * tail))
    val sx = minOf(.93f, x + e.w * .34f)
    val sy = minOf(.91f, y + e.h * .36f)
    val pull = pulls.find { it.start == e.start && e.gesture == "reveal" }
    val left: Float
    val top: Float
    val angle: Float
    val u: Float
    val size: Float
    if (pull != null && pull.progress.last().first - e.start < length * .6f) {
        val settle = ease((ms - pull.progress.last().first) / minOf(440f, .21f * length))
        u = pull.amount(ms)
        left = pull.x + (x - pull.x) * settle
        val originY = pull.y + .5f * e.h + .028f
        top = originY + (y - originY) * settle - sin(PI.toFloat() * settle) * .024f
        size = .74f + .26f * u
        angle = (1 - settle) * (if (pull.x < x) -2.8f else 2.8f)
    } else {
        val direction = when (e.gesture) { "swipe_next" -> 1f; "swipe_prev" -> -1f; else -> 0f }
        u = ease((ms - e.start) / minOf(470f, length * .27f))
        left = x + direction * (1 - u) * .16f
        top = y + .028f * (1 - u)
        size = .86f + .14f * u
        angle = direction * (1 - u) * 4
    }
    val scale = size * (1 - .87f * close)
    val hw = e.w * scale / 2
    val hh = e.h * scale / 2
    return PlumPose((left + (sx - left) * close).coerceIn(hw, 1 - hw),
        (top + (sy - top) * close).coerceIn(hh, 1 - hh), scale, u,
        ease(u / .2f) * (1 - ease((close - .55f) / .45f)), angle * (1 - close) + close * 5,
        sx, sy, ease((close - .33f) / .67f))
}
