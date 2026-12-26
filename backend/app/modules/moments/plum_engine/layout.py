"""Bind sorted moments to stable intervals and choose a single placement per interval."""
from __future__ import annotations

from statistics import median

from .gestures import gestures


def snippets(actions, count, duration):
    selected = 0
    entries = []
    for ms, action, anchor in actions:
        if action in ("cancel", "cut", "release"):
            if entries:
                delay = 500 if action == "release" else 0
                entries[-1][1] = min(entries[-1][1], ms + delay)
            continue
        if action == "swipe_next" and selected < count - 1:
            # A recording may begin already in browsing mode. Show the first selection
            # before the first swipe. An immediate swipe opens it instead of skipping it.
            if not entries and ms >= 300:
                entries.append([0, ms, 0, "manual", None])
            if entries:
                selected += 1
        elif action == "swipe_prev" and selected > 0:
            selected -= 1
        elif action != "reveal":
            continue
        if entries:
            entries[-1][1] = min(entries[-1][1], ms)
        end = duration if action == "reveal" else min(duration, ms + 2900)
        entries.append([ms, end, selected, action, anchor])
    return [item for item in entries if item[1] - item[0] >= min(300, duration)]


def proposed(count, duration):
    # One card per reading interval. Unused selections remain available in the editor.
    n = min(count, max(1, round(duration / 3000)))
    gap = min(230, duration // (8 * n)) if duration >= 550 else 0
    return [[round(i * duration / n) + gap, round((i + 1) * duration / n) - gap,
             i, "manual", None] for i in range(n)]


def overlap(a, b):
    x, y, w, h = a
    u, v, p, q = b
    area = max(0, min(x + w, u + p) - max(x, u)) * max(0, min(y + h, v + q) - max(y, v))
    return area / max(.00001, p * q)


def arrangement(clip, aspect, frames, anchor):
    ratio = aspect * clip.height / clip.width
    width = min(.63 if clip.height > clip.width else .45, .45 * ratio)
    # In a pull, settle the paper just below the spread fingertips. A late outlier
    # must not enlarge or move it. Ignore frames where either hand has let go.
    span = []
    if anchor:
        for frame in frames:
            if len(frame.hands) == 2 and max(h.ratio for h in frame.hands) <= .42:
                a, b = (h.anchor for h in frame.hands)
                span.append((abs(a[0] - b[0]), (a[0] + b[0]) / 2, (a[1] + b[1]) / 2))
    if len(span) >= 3:
        span.sort()
        steady = span[len(span) // 2:]
        width = min(width, max(.36, median(p[0] for p in steady) / clip.width))
        anchor = (median(p[1] for p in steady), median(p[2] for p in steady))
    width = max(.09, width)
    height = max(.09, min(.64, width / ratio))
    cx, cy = (.5, .67)
    if anchor:
        cx, cy = anchor[0] / clip.width, anchor[1] / clip.height + .52 * height
    candidates = [(cx, cy), (.5, .7), (.29, .65), (.71, .65), (.28, .36), (.72, .36)]
    faces = [face for frame in frames for face in frame.faces]
    # Penalize prolonged eye/mouth coverage, not a passing cheek or a bird's-eye face box.
    protected = [(x + w * .14, y + h * .22, w * .72, h * .62) for x, y, w, h in faces]
    options = []
    for scale in (1, .84):
        w, h = max(.08, width * scale), max(.08, height * scale)
        for u, v in candidates:
            x = max(.035, min(.965 - w, u - w * .5))
            y = max(.07, min(.90 - h, v - h * .5))
            rect = (x, y, w, h)
            cost = (x + .5 * w - cx)**2 + (y + .5 * h - cy)**2 + .26 * (1 - scale)
            cost += 2 * sum(overlap(rect, box) for box in protected) / max(len(frames), 1)
            options.append((cost, rect))
    return [round(value, 5) for value in min(options)[1]]


def build(clip, frames, items, automatic, notices, get_aspect):
    actions, tips = gestures(frames, clip.width, clip.height) if automatic else ([], [])
    entries = snippets(actions, len(items), clip.duration) if items else []
    if items and not entries:
        if automatic:
            if any(len(f.faces) > 1 for f in frames):
                notices.append("多人入镜，请确认回忆出现的时间")
            elif not any(f.hands for f in frames):
                notices.append("未检测到手势，已按时间建议卡片")
            else:
                notices.append("未检测到稳定拉幕或翻页，已按时间建议卡片")
        entries = proposed(len(items), clip.duration)
    elif automatic and not entries and not tips:
        notices.append("没有检测到清晰的手势，请尝试露出手腕与指尖")
    events = []
    for start, end, selected, action, anchor in entries:
        item = items[selected]
        aspect = get_aspect(item)
        window = [f for f in frames if start <= f.ms < end]
        x, y, w, h = arrangement(clip, aspect, window, anchor)
        events.append(dict(target_moment_id=item["moment_id"], style=item["style"], gesture=action,
                           start_ms=start, end_ms=end, x=x, y=y, w=w, h=h))
    return dict(width=clip.width, height=clip.height, duration_ms=clip.duration,
                clip_start_ms=clip.start, events=events, tips=tips, notice="。".join(notices))
