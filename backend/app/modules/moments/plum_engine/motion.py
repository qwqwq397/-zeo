"""Pure geometry shared with Android's PlumMotion.kt. Times are relative to the clip."""
from dataclasses import dataclass
from math import sin, pi


def unit(value):
    return min(1., max(0., value))


def ease(value):
    u = unit(value)
    return u * u * (3 - 2 * u)


def between(a, b, t):
    return a + (b - a) * t


@dataclass(frozen=True)
class Pose:
    cx: float
    cy: float
    scale: float
    opened: float
    alpha: float
    angle: float
    seal_x: float
    seal_y: float
    seal: float


def amount(samples, ms):
    last_ms, last = samples[0]
    for t, u in samples[1:]:
        if t >= ms:
            return between(last, u, unit((ms - last_ms) / max(1, t - last_ms)))
        last_ms, last = t, u
    return last


def pose(e, pull, ms):
    start, end = e["start_ms"], e["end_ms"]
    length, t = end - start, ms - start
    w, h = e["w"], e["h"]
    x, y = e["x"] + .5 * w, e["y"] + .5 * h
    tail = min(760., .26 * length)
    close = ease((ms - end + tail) / (.64 * tail))
    sx, sy = min(.93, x + w * .34), min(.91, y + h * .36)
    if pull and e["gesture"] == "reveal" and pull["progress"][-1][0] - start < length * .6:
        finish = pull["progress"][-1][0]
        u = amount(pull["progress"], ms)
        settle = ease((ms - finish) / min(440., .21 * length))
        ax, ay = pull["origin"]
        left = between(ax, x, settle)
        top = between(ay + .5 * h + .028, y, settle) - sin(pi * settle) * .024
        size = .74 + .26 * u
        angle = (1 - settle) * (-2.8 if ax < x else 2.8)
    else:
        # A retimed card no longer claims to follow a hand outside its new interval.
        entry = ease(t / min(470., length * .27))
        direction = {"swipe_next": 1, "swipe_prev": -1}.get(e["gesture"], 0)
        left = x + direction * (1 - entry) * .16
        top = y + .028 * (1 - entry)
        u, size, angle = entry, .86 + .14 * entry, direction * (1 - entry) * 4
    size *= 1 - .87 * close
    cx = min(1 - w * size / 2, max(w * size / 2, between(left, sx, close)))
    cy = min(1 - h * size / 2, max(h * size / 2, between(top, sy, close)))
    return Pose(cx, cy, size, u, ease(u / .2) * (1 - ease((close - .55) / .45)),
                angle * (1 - close) + close * 5, sx, sy, ease((close - .33) / .67))
