"""Geometry and debounced events in display pixels. No model or renderer imports."""
from __future__ import annotations

from dataclasses import dataclass
from itertools import permutations
from math import dist, isfinite


@dataclass(frozen=True)
class Hand:
    wrist: tuple
    palm: tuple
    width: float
    anchor: tuple
    tip: tuple
    ratio: float
    pointing: bool
    opened: bool
    label: str = ""


@dataclass
class Frame:
    ms: int
    hands: list
    faces: list
    cut: bool = False
    luma: list | None = None  # CPU-only layout hints. Never serialize frames.


def measure(points, label=""):
    if len(points) != 21 or not all(isfinite(x) and isfinite(y) for x, y in points):
        return None
    width = dist(points[5], points[17])
    if width < 8:
        return None
    palm = tuple(sum(points[i][axis] for i in (0, 5, 9, 13, 17)) / 5 for axis in (0, 1))
    anchor = tuple((a + b) * .5 for a, b in zip(points[4], points[8]))
    fingers = [dist(points[i], points[0]) > dist(points[i - 2], points[0]) + width * .22
               for i in (8, 12, 16, 20)]
    ratio = dist(points[4], points[8]) / width
    return Hand(points[0], palm, width, anchor, points[8], ratio,
                fingers[0], sum(fingers) >= 3 and ratio > .65, label)


class Tracker:
    """Assign new IDs on ambiguity. A handedness label alone never binds two observations."""

    def __init__(self):
        self.active = {}
        self.serial = 0

    @staticmethod
    def cost(t, current, previous):
        last, old, velocity = previous
        delta = t - last
        scale = max(current.width, old.width)
        predicted = tuple(x + v * delta for x, v in zip(old.wrist, velocity))
        score = (.65 * dist(predicted, current.wrist) + .35 * dist(old.palm, current.palm)) / scale
        score += abs(current.width - old.width) / scale
        if current.label and old.label and current.label != old.label:
            score += .6
        return score

    def step(self, t, hands):
        self.active = {k: v for k, v in self.active.items() if 0 < t - v[0] <= 150}
        # At most two current and two previous observations. Prefer a fresh ID to a bad match.
        choices = []
        for keys in permutations(list(self.active) + [None] * len(hands), len(hands)):
            score = sum(self.cost(t, h, self.active[k]) if k is not None else 1.65
                        for h, k in zip(hands, keys))
            choices.append((score, keys))
        best = min(choices, key=lambda item: item[0])
        matched = best[1]
        if len(hands) == 2 and None not in matched:
            reverse = matched[::-1]
            if any(k == reverse and score - best[0] < .25 for score, k in choices):
                self.active.clear()
                matched = (None, None)
        result = {}
        for h, key in zip(hands, matched):
            velocity = (0, 0)
            if key is None:
                self.serial += 1
                key = self.serial
            else:
                last, old, _ = self.active[key]
                velocity = tuple((a - b) / (t - last) for a, b in zip(h.wrist, old.wrist))
            self.active[key] = (t, h, velocity)
            result[key] = h
        if len(self.active) > 2:
            kept = sorted(self.active, key=lambda k: self.active[k][0], reverse=True)[:2]
            self.active = {k: self.active[k] for k in kept}
        return result


class Curtain:
    """Debounce on actual observations only. Gaps never count as release evidence."""

    def __init__(self):
        self.pair = None
        self.since = None
        self.visible = False
        self.armed = False
        self.valid = None
        self.cooldown = None
        self.width = self.scale = 0

    def cancel(self, time):
        active = self.armed
        self.pair = self.since = self.valid = None
        self.visible = self.armed = False
        if active:
            self.cooldown = time + 600
            return "cancel"

    def step(self, time, tracked):
        if self.valid is not None and time - self.valid > 150:
            event = self.cancel(time)
            if event:
                return event
        if len(tracked) != 2:
            self.since = None
            return
        if self.pair and set(self.pair) != tracked.keys():
            return self.cancel(time)
        if not self.pair:
            self.pair = sorted(tracked, key=lambda k: tracked[k].anchor[0])
        left, right = (tracked[k] for k in self.pair)
        self.valid = time
        dx = right.anchor[0] - left.anchor[0]
        dy = abs(right.anchor[1] - left.anchor[1])
        scale = (left.width + right.width) / 2
        if dx <= 0 or dy > max(dx, scale):
            return self.cancel(time)
        if self.cooldown is not None:
            if time >= self.cooldown and min(left.ratio, right.ratio) > .42:
                self.cooldown = None
            return
        ratio = max(left.ratio, right.ratio)
        if not self.armed:
            if ratio >= .28 or dx > 3 * scale:
                self.since = None
            elif self.since is None:
                self.since = time
            elif time - self.since >= 120:
                self.scale, self.width = scale, dx
                self.armed = True
                self.since = None
                return "arm"
        elif ratio > .42:
            if self.since is None:
                self.since = time
            elif time - self.since >= 100:
                event = "release" if self.visible else "cancel"
                self.cancel(time)
                return event
        else:
            self.since = None
            if not self.visible and dx - self.width >= .8 * self.scale:
                self.visible = True
                return "reveal"


class Swipe:
    """A single open palm, a sustained horizontal motion and a return to neutral."""

    def __init__(self):
        self.track = None
        self.samples = []
        self.until = -1
        self.ready = True

    def step(self, ms, tracked):
        palms = [(i, hand) for i, hand in tracked.items() if hand.opened]
        if len(palms) != 1:
            self.samples.clear()
            if not palms and ms >= self.until:
                self.ready = True
            return
        key, hand = palms[0]
        if self.track != key or self.samples and ms - self.samples[-1][0] > 150:
            self.samples.clear()
        self.track = key
        self.samples = [(t, h) for t, h in self.samples if ms - t <= 700]
        self.samples.append((ms, hand))
        if not self.ready or ms < self.until:
            return
        if len(self.samples) < 4:
            return
        for i, (t, start) in enumerate(self.samples):
            if ms - t < 200:
                break
            dx = hand.palm[0] - start.palm[0]
            dy = hand.palm[1] - start.palm[1]
            if abs(dx) < max(1.2 * start.width, 2 * abs(dy)):
                continue
            distance = sum(dist(a[1].palm, b[1].palm)
                           for a, b in zip(self.samples[i:], self.samples[i + 1:]))
            if abs(dx) >= distance * .76:
                self.ready = False
                self.until = ms + 600
                self.samples.clear()
                return "swipe_next" if dx < 0 else "swipe_prev"


def gestures(frames, width, height):
    tracker, curtain, swipe = Tracker(), Curtain(), Swipe()
    actions, tips = [], []
    previous = {}
    for frame in frames:
        ms = frame.ms
        if frame.cut:
            actions.append((ms, "cut", None))
            tracker, curtain, swipe = Tracker(), Curtain(), Swipe()
            previous.clear()
        tracked = tracker.step(ms, frame.hands)
        for key, hand in tracked.items():
            if not hand.pointing and hand.ratio > .42:
                continue
            tip = hand.anchor if hand.ratio <= .42 else hand.tip
            if key in previous and ms - previous[key][0] <= 150:
                last = previous[key][1]
                tip = tuple(.76 * a + .24 * b for a, b in zip(tip, last))
            previous[key] = (ms, tip)
            x, y = tip[0] / width, tip[1] / height
            if 0 <= x <= 1 and 0 <= y <= 1:
                tips.append([ms, round(x, 5), round(y, 5)])
        # Do not pair arms from different people when the performer is ambiguous.
        if len(frame.faces) > 1:
            if curtain.cancel(ms):
                actions.append((ms, "cancel", None))
            swipe = Swipe()
            continue
        event = curtain.step(ms, tracked)
        if event or curtain.armed:
            swipe = Swipe()
            if event == "release":
                swipe.until = ms + 200
        else:
            event = swipe.step(ms, tracked)
        if event:
            center = None
            if event == "reveal":
                center = tuple(sum(h.anchor[d] for h in tracked.values()) / 2 for d in (0, 1))
            actions.append((ms, event, center))
    return actions, tips
