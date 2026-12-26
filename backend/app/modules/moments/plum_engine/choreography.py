"""V2. Only an intentional pull opens the first memory; timing suggestions are opt-in.

Analysis is offline. Confirm a complete gesture first, then rewind to the first
outward movement. Rendering uses those measured distances, not a fixed timer.
"""
from __future__ import annotations

from dataclasses import dataclass
from math import dist
from statistics import median

from .gestures import Tracker
from .layout import proposed
from .placement import place


GAP = 140             # Allow one missed observation at 15 Hz, never bridge a cut.
READ = 1200           # Minimum time at full opening, excluding the closing seal.
TAIL = 760            # Upper bound on the seal animation in motion.pose.


@dataclass(frozen=True)
class Pair:
    ms: int
    left: tuple
    right: tuple
    palm: float

    @property
    def span(self):
        return self.right[0] - self.left[0]


def _point(hand):
    if hand.ratio <= .42:
        return hand.anchor
    if hand.pointing and not hand.opened:
        return hand.tip
    return None


def _track(clip, frames, tips):
    """Split observations by identity, gesture family and ambiguity."""
    tracker, previous = Tracker(), {}
    pairs, palms = [], []
    pair_key = palm_key = None
    # Both renderers reconstruct trails by nearest neighbour within 145 ms.
    # Leave a clean break between shots even if the next hand is nearby.
    cutoff = tips[-1][0] + 145 if tips else -1
    for f in frames:
        hands = tracker.step(f.ms, f.hands)
        points = {}
        for key, hand in sorted(hands.items()):
            p = _point(hand)
            if not p or not (0 <= p[0] <= clip.width and 0 <= p[1] <= clip.height):
                continue
            points[key] = p
            if key in previous and f.ms - previous[key][0] <= GAP:
                old = previous[key][1]
                p = tuple(.8 * new + .2 * last for new, last in zip(p, old))
            previous[key] = f.ms, p
            if f.ms > cutoff:
                tips.append([f.ms, round(p[0] / clip.width, 5), round(p[1] / clip.height, 5)])

        if len(f.faces) > 1:
            pair_key = palm_key = None
            continue
        if len(points) == 2:
            ids = tuple(sorted(points, key=lambda k: points[k][0]))
            a, b = (points[k] for k in ids)
            sizes = [h.width for h in hands.values()]
            palm = sum(sizes) / 2
            pinches = [hands[k].ratio <= .42 for k in ids]
            if (pinches[0] == pinches[1] and abs(a[1] - b[1]) <= palm * 1.15
                    and min(sizes) >= .45 * max(sizes)):
                key = ids, pinches[0]
                if key != pair_key or f.ms - pairs[-1][-1].ms > GAP:
                    pairs.append([])
                pairs[-1].append(Pair(f.ms, a, b, palm))
                pair_key = key
            else:
                pair_key = None
        elif len(hands) == 2:
            pair_key = None

        if len(hands) == 1 and next(iter(hands.values())).opened:
            key, hand = next(iter(hands.items()))
            if key != palm_key or f.ms - palms[-1][-1][0] > GAP:
                palms.append([])
            palms[-1].append((f.ms, hand))
            palm_key = key
        elif hands:
            palm_key = None
    return pairs, palms


def _pull(samples, clip):
    """One activation per uninterrupted close-to-open episode."""
    if len(samples) < 5:
        return None
    # A three-point median rejects a single bad estimate without shifting time.
    spans = [s.span for s in samples]
    spans[1:-1] = [median(spans[i - 1:i + 2]) for i in range(1, len(spans) - 1)]
    anchor, since = None, 0
    for i, p in enumerate(samples):
        if p.span > 2.85 * p.palm and anchor is None:
            continue
        if anchor is None or spans[i] < spans[anchor]:
            anchor = i
            since = i
            while since and (p.ms - samples[since - 1].ms <= 300
                             and samples[since - 1].span <= 2.85 * p.palm):
                since -= 1
        base = samples[anchor]
        if i - since < 3 or p.ms - samples[since].ms < 190:
            continue
        scale = median(s.palm for s in samples[since:i + 1])
        # During arming the hands must still be close. A quick pass from
        # opposite sides of the image is not a pause and pull.
        if samples[since + 3].span - base.span > .75 * scale:
            anchor = None
            continue
        if spans[i] - spans[anchor] < scale:
            continue
        if base.left[0] - p.left[0] < .24 * scale or p.right[0] - base.right[0] < .24 * scale:
            continue
        # Raising the hands together or leaning into the camera should not
        # qualify just because the *pixel* distance happened to increase.
        rise = abs(p.left[1] - base.left[1]) + abs(p.right[1] - base.right[1])
        if rise > 1.35 * (p.span - base.span) or p.span / p.palm - base.span / base.palm < .55:
            continue
        if sum(b - a > .03 * scale for a, b in zip(spans[anchor:i], spans[anchor + 1:i + 1])) < 2:
            continue
        # Once confirmed, follow the outward stroke to its first stable maximum.
        # A pause is retained; reversing or holding for a long time ends the stroke.
        peak = i
        for j in range(i + 1, len(samples)):
            if spans[peak] - spans[j] > scale * .45 or samples[j].ms - samples[peak].ms > 1050:
                break
            if spans[j] > spans[peak] + .035 * scale:
                peak = j
        start = next(k - 1 for k in range(anchor + 1, peak + 1)
                     if spans[k] - spans[anchor] >= .09 * scale)
        return _progress(samples, spans, start, peak, clip)
    return None


def _progress(run, spans, start, peak, clip):
    base = run[start]
    extent = spans[peak] - spans[start]
    points = [[base.ms, 0.]]
    for j in range(start + 1, peak + 1):
        fraction = (spans[j] - spans[start]) / extent
        # Preserve slow deliberate motion. Only freeze tiny fluctuations if
        # the neighbouring sample does not continue moving outwards.
        if j < peak and max(fraction, (spans[j + 1] - spans[start]) / extent) - points[-1][1] < .025:
            fraction = points[-1][1]
        if run[j].ms - run[j - 1].ms > 100:
            points.append([run[j].ms - 66, points[-1][1]])
        points.append([run[j].ms, round(max(points[-1][1], min(1., fraction)), 4)])
    origin = [round((a + b) / (2 * d), 5)
              for a, b, d in zip(base.left, base.right, (clip.width, clip.height))]
    return dict(start_ms=base.ms, origin=origin, progress=points)


def _turn(samples):
    # A palm must travel mostly horizontally for 0.3–0.7 seconds. Do not count
    # holding it still before an accidental bump as part of that travel.
    for i, (ms, end) in enumerate(samples):
        for k in range(i - 4, -1, -1):
            start, hand = samples[k]
            if ms - start > 700:
                break
            if ms - start < 300:
                continue
            dx, dy = (a - b for a, b in zip(end.palm, hand.palm))
            if abs(dx) < max(1.5 * hand.width, 2.2 * abs(dy)):
                continue
            path = [h.palm for _, h in samples[k:i + 1]]
            if min(abs(path[1][0] - path[0][0]), abs(path[-1][0] - path[-2][0])) < .04 * hand.width:
                continue
            travel = sum(dist(a, b) for a, b in zip(path, path[1:]))
            if abs(dx) >= travel * .79:
                return start, ms, 1 if dx < 0 else -1
    return None


def _readable(start, full, end):
    length = end - start
    return (full - start < .6 * length
            and end - full >= READ + min(TAIL, .26 * length))


def _automatic(clip, frames, count, tips, notices):
    entries, pulls = [], []
    selected = 0
    cuts = [0, *(i for i, f in enumerate(frames) if i and f.cut), len(frames)]
    late = False
    for lo, hi in zip(cuts, cuts[1:]):
        limit = frames[hi].ms if hi < len(frames) else clip.duration
        pairs, palms = _track(clip, frames[lo:hi], tips)
        if not count:
            continue
        # Merge independent hand episodes in video time. A second deliberate pull
        # can open a new page only after both hands have actually let go.
        actions = []
        for run in pairs:
            p = _pull(run, clip)
            if p:
                actions.append((p["start_ms"], p["progress"][-1][0], 1, p))
        for run in palms:
            turn = _turn(run)
            if turn:
                actions.append((*turn, None))
        start = full = None
        for began, confirmed, delta, pull in sorted(actions, key=lambda a: a[0]):
            if start is None:
                if not pull:
                    continue
                target = selected
            else:
                target = selected + delta
                if not 0 <= target < count or began < full + READ:
                    continue
                if pull and not _released(frames[lo:hi], full, began):
                    continue
            step = began if pull else max(confirmed, began + TAIL)
            opened = confirmed if pull else step + 470
            if start is not None and not _readable(start, full, step):
                continue
            if not _readable(step, opened, limit):
                late |= pull is not None
                continue
            if start is not None:
                entries[-1][1] = step
            if pull:
                pulls.append(pull)
            name = "reveal" if pull else ("swipe_next" if delta > 0 else "swipe_prev")
            entries.append([step, limit, target, name, pull])
            selected, start, full = target, step, opened
    if late:
        notices.append("拉开后剩余画面较短，可重选片段或手动放置回忆")
    return entries, pulls


def _released(frames, after, before):
    # A missed detection for a frame or two must not re-arm the spread gesture.
    since = None
    for f in frames:
        if not after < f.ms < before:
            continue
        if sum(_point(h) is not None for h in f.hands) < 2:
            if since is None:
                since = f.ms
            if f.ms - since >= 330:
                return True
        else:
            since = None
    return False


def build(clip, frames, items, automatic, notices, get_aspect):
    frames = [f for f in frames if 0 <= f.ms < clip.duration]
    # V1 model errors mention its automatic fallback, which V2 never uses.
    notices = [note.replace("，已改用时间点", "") for note in notices]
    unavailable = any("手部" in note for note in notices)
    tips, pulls, suggestions = [], [], []

    def arrange(entries):
        events = []
        resting = None
        for start, end, index, action, pull in entries:
            item = items[index]
            full = pull["progress"][-1][0] if pull else start
            window = [f for f in frames if full <= f.ms < end]
            origin = pull["origin"] if pull else None
            rect = place(clip, get_aspect(item), window, origin, resting)
            resting = rect
            events.append(dict(target_moment_id=item["moment_id"], style=item["style"],
                               gesture=action, start_ms=start, end_ms=end,
                               x=rect[0], y=rect[1], w=rect[2], h=rect[3]))
        return events

    if automatic:
        entries, pulls = _automatic(clip, frames, len(items), tips, notices)
        if not entries and items:
            suggestions = arrange(proposed(len(items), clip.duration))
            if not unavailable and not any("剩余画面" in note for note in notices):
                if any(len(f.faces) > 1 for f in frames):
                    notices.append("多人入镜时只保留花迹，请手动选择回忆的位置")
                elif tips:
                    notices.append("已识别指尖，未识别到双手拉开")
                else:
                    notices.append("没有检测到清晰的手势，可让双手靠近停稳后再分开")
        elif not tips and not unavailable:
            notices.append("未找到清晰的指尖，请让手腕与指尖完整入镜")
    else:
        entries = proposed(len(items), clip.duration)
    return dict(width=clip.width, height=clip.height, duration_ms=clip.duration,
                clip_start_ms=clip.start, events=arrange(entries), tips=tips, pulls=pulls,
                suggestions=suggestions, effect_version=2, notice="。".join(notices))
