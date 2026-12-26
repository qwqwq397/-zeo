package com.example.iloveyou.ui.moments

import com.example.iloveyou.data.repository.rows
import java.util.Locale
import org.json.JSONObject

// Never serialize a post, its attachment, or a read URL into the movie.
internal data class PlumPick(
    val id: Long,
    val kind: String,
    val text: String,
    val date: String,
    val photo: Long?,
    val repair: String?,
    val bud: Boolean = false,
    val includeRepair: Boolean = false
) {
    val title: String get() = text.ifBlank { "照片" }
    fun request(): JSONObject = JSONObject().put("moment_id", id)
        .put("style", if (bud) "bud" else "bloom").put("include_repair", includeRepair)
}

internal fun JSONObject.plumPick(): PlumPick = PlumPick(
    getLong("id"), getString("kind"), optString("text"), momentTime(getString("created_at")).take(10),
    optLong("media_id").takeIf { it > 0 && optString("media_type") == "image" },
    optString("repair").takeUnless { isNull("repair") || it.isBlank() }
)

internal fun plumTime(ms: Int): String = String.format(Locale.ROOT, "%d:%02d.%d",
    ms / 60000, ms / 1000 % 60, ms / 100 % 10)

internal data class PlumEvent(
    val target: Long, val bud: Boolean, val gesture: String,
    val start: Int, val end: Int,
    val x: Float, val y: Float, val w: Float, val h: Float
) {
    val middle: Int get() = (start + end) / 2
    fun active(ms: Int) = ms in start until end

    // The reveal crops the paper horizontally. Do not let the covered part receive taps.
    fun left(ms: Int) = x + w * (1f - reveal(ms)) / 2
    fun reveal(ms: Int) = ((ms - start) / 220f).coerceIn(0f, 1f)
    fun opacity(ms: Int) = ((end - ms) / 250f).coerceIn(0f, 1f)

    fun hit(ms: Int, u: Float, v: Float): Boolean = active(ms) && opacity(ms) > .04f &&
        reveal(ms) > 0f && u >= left(ms) && u <= left(ms) + reveal(ms) * w && v in y..(y + h)

    fun transform(dx: Float = 0f, dy: Float = 0f, scale: Float = 1f): PlumEvent {
        val maxScale = 1f / maxOf(w, h)
        val s = scale.coerceIn(minOf(.08f / minOf(w, h), maxScale), maxScale)
        val width = (w * s).coerceIn(.08f, 1f)
        val height = (h * s).coerceIn(.08f, 1f)
        return copy(
            x = (x + dx + (w - width) / 2).coerceIn(0f, 1f - width),
            y = (y + dy + (h - height) / 2).coerceIn(0f, 1f - height),
            w = width, h = height
        )
    }

    fun request(): JSONObject = JSONObject()
        .put("target_moment_id", target).put("style", if (bud) "bud" else "bloom")
        .put("gesture", gesture).put("start_ms", start).put("end_ms", end)
        .put("x", x.toDouble()).put("y", y.toDouble()).put("w", w.toDouble().coerceAtLeast(.08)).put("h", h.toDouble().coerceAtLeast(.08))
}

internal data class PlumTip(val ms: Int, val x: Float, val y: Float)

internal data class PlumManifest(
    val width: Int, val height: Int, val duration: Int, val offset: Int,
    val original: List<PlumEvent>, val tips: List<PlumTip>, val notice: String,
    val version: Int = 1, val pulls: List<PlumPull> = emptyList(),
    val suggestions: List<PlumEvent> = emptyList()
) {
    val aspect: Float get() = width.toFloat() / height

    companion object {
        fun read(json: JSONObject, picks: List<PlumPick>): PlumManifest {
            val duration = json.getInt("duration_ms")
            val width = json.getInt("width")
            val height = json.getInt("height")
            require(duration > 0 && width > 0 && height > 0)
            val key = if (json.has("original_events")) "original_events" else "events"
            val ids = picks.associateBy { it.id }
            fun cards(field: String) = json.rows(field).map { row ->
                val event = with(row) {
                    PlumEvent(getLong("target_moment_id"), getString("style") == "bud",
                        getString("gesture"), getInt("start_ms"), getInt("end_ms"),
                        getDouble("x").toFloat(), getDouble("y").toFloat(),
                        getDouble("w").toFloat(), getDouble("h").toFloat())
                }
                require(ids[event.target]?.bud == event.bud && event.start >= 0 &&
                    event.end <= duration && event.end - event.start >= minOf(duration, 300) &&
                    event.w >= .08f && event.h >= .08f && event.x >= 0f && event.y >= 0f &&
                    event.x + event.w <= 1.0001f && event.y + event.h <= 1.0001f)
                event
            }.sortedBy { it.start }
            val events = cards(key)
            val suggestions = if (json.has("suggestions")) cards("suggestions") else emptyList()
            for (list in listOf(events, suggestions)) {
                require(list.zipWithNext().all { (a, b) -> a.end <= b.start })
            }
            val pulls = if (json.has("pulls")) json.rows("pulls").map { row ->
                val origin = row.getJSONArray("origin")
                val raw = row.getJSONArray("progress")
                val start = row.getInt("start_ms")
                val path = List(raw.length()) { i ->
                    val point = raw.getJSONArray(i)
                    point.getInt(0) to point.getDouble(1).toFloat()
                }
                require(path.size in 2..512 && path.first().first == start)
                require(path.all { it.first in 0..duration && it.second in 0f..1f })
                require(path.zipWithNext().all { (a, b) -> a.first < b.first })
                PlumPull(start, origin.getDouble(0).toFloat().coerceIn(0f, 1f),
                    origin.getDouble(1).toFloat().coerceIn(0f, 1f), path)
            } else emptyList()
            val tips = json.optJSONArray("tips")?.let { list ->
                List(list.length()) { i ->
                    val p = list.getJSONArray(i)
                    PlumTip(p.getInt(0), p.getDouble(1).toFloat(), p.getDouble(2).toFloat())
                }
            }.orEmpty()
            return PlumManifest(width, height, duration, json.optInt("clip_start_ms"),
                events, tips, json.optString("notice"), json.optInt("effect_version", 1), pulls, suggestions)
        }
    }
}

// A replacement should retain its visual weight, even after repeated portrait/landscape swaps.
// The server uses physical pixels for aspect ratios, while the timeline uses relative units.
internal fun PlumManifest.fitPaper(e: PlumEvent, photoAspect: Float?): PlumEvent {
    if (version < 2) return e
    val ratio = ((photoAspect ?: 1.35f).coerceIn(.4f, 2.5f) / aspect).coerceIn(.08f, 12.5f)
    val min = maxOf(.08f, .08f * ratio)
    val max = minOf(1f, ratio, maxOf(.68f, e.w), maxOf(.62f, e.h) * ratio)
    val w = kotlin.math.sqrt(e.w * e.h * ratio).coerceIn(min, maxOf(min, max)).coerceAtMost(1f)
    val h = (w / ratio).coerceIn(.08f, 1f)
    return e.copy(
        x = (e.x + (e.w - w) / 2).coerceIn(0f, 1f - w),
        y = (e.y + (e.h - h) / 2).coerceIn(0f, 1f - h),
        w = w, h = h
    )
}

// Insert only in available time. Prefer a gap touching the playhead. Never move or
// retarget a neighbour in response to an insertion.
internal fun PlumManifest.insertAt(events: List<PlumEvent>, target: PlumPick, ms: Int): PlumEvent? {
    if (events.size >= 60) return null
    val min = minOf(300, duration)
    val gap = (0..events.size).map { index ->
        (events.getOrNull(index - 1)?.end ?: 0) to (events.getOrNull(index)?.start ?: duration)
    }.filter { (a, b) -> b - a >= min }
        .minByOrNull { (a, b) -> kotlin.math.abs(ms - ms.coerceIn(a, b)) } ?: return null
    val start = ms.coerceIn(gap.first, gap.second - min)
    val end = minOf(start + 2000, gap.second)
    val w = (.60f / aspect).coerceIn(.08f, .58f)
    val h = (w * aspect * .76f).coerceIn(.08f, .56f)
    return PlumEvent(target.id, target.bud, "manual", start, end, .5f - w / 2, .90f - h, w, h)
}

// The phone and the offline renderer use the same distance threshold to emit
// flowers. Only the luminous fingertip interpolates between observed samples.
internal class PlumTrail(film: PlumManifest) {
    private val width = film.width.toFloat()
    private val height = film.height.toFloat()
    private val unit = minOf(width, height)
    private val groups = film.tips.groupBy { it.ms }.values.sortedBy { it.first().ms }
    private fun PlumTip.distance(other: PlumTip) =
        kotlin.math.hypot((x - other.x) * width, (y - other.y) * height)

    val flowers = buildList {
        val step = unit * .052f
        var previous = mutableListOf<Pair<PlumTip, PlumTip>>()
        for (points in groups) {
            val current = mutableListOf<Pair<PlumTip, PlumTip>>()
            for (point in points) {
                val nearest = previous.minByOrNull { point.distance(it.first) }
                if (nearest != null && point.ms - nearest.first.ms <= 150 &&
                    point.distance(nearest.first) < step * 6) {
                    previous.remove(nearest)
                    if (point.distance(nearest.second) < step) {
                        current.add(point to nearest.second)
                        continue
                    }
                }
                add(point)
                current.add(point to point)
            }
            previous = current
        }
    }

    fun tipsAt(ms: Int): List<PlumTip> {
        val index = groups.indexOfLast { it.first().ms <= ms }
        if (index < 0) return emptyList()
        val points = groups[index]
        val time = points.first().ms
        if (ms - time > 110) return emptyList()
        val next = groups.getOrNull(index + 1) ?: return points
        val delta = next.first().ms - time
        if (delta > 150) return points
        return points.map { tip ->
            val destination = next.minBy { tip.distance(it) }
            val u = if (tip.distance(destination) < unit * .23f) (ms - time).toFloat() / delta else 0f
            PlumTip(ms, tip.x + (destination.x - tip.x) * u, tip.y + (destination.y - tip.y) * u)
        }
    }
}
