"""Choose one resting pose for the whole shot, after the fingers separate."""
from __future__ import annotations

from .layout import overlap


def _scene(clip, frames):
    faces, fingers, palms, backgrounds = [], [], [], []
    if not frames:
        return faces, fingers, palms, backgrounds
    for i, f in enumerate(frames):
        for x, y, w, h in f.faces:
            faces.append((x + .12 * w, y + .2 * h, .76 * w, .62 * h))
        if f.ms - frames[0].ms > 1200:
            continue
        if i % 4 == 0 and f.luma:
            backgrounds.append(f.luma)
        for hand in f.hands:
            def bounds(point, radius):
                x, y = point
                r = hand.width * radius
                return ((x - r) / clip.width, (y - r) / clip.height,
                        2 * r / clip.width, 2 * r / clip.height)
            fingers.append(bounds(hand.anchor if hand.ratio <= .42 else hand.tip, .32))
            palms.append(bounds(hand.palm, .63))
    return faces, fingers, palms, backgrounds


def _clutter(rect, grids):
    # Prefer quiet textures over busy regions and moving shadows. No pixels or
    # detector outputs are placed in the timeline.
    if not grids:
        return 0.
    x, y, w, h = rect
    width, height = len(grids[0][0]), len(grids[0])
    values = [value for grid in grids for row in grid[int(y * height):int((y + h) * height) + 1]
              for value in row[int(x * width):int((x + w) * width) + 1]]
    mean = sum(values) / len(values)
    return sum(abs(v - mean) for v in values) / (255 * len(values))


def place(clip, aspect, frames, origin, previous=None):
    """Coordinate spaces: source pixels for hands, unit square for all rectangles."""
    faces, fingers, palms, grids = _scene(clip, frames)
    portrait = clip.width < clip.height
    ratio = aspect * clip.height / clip.width
    target = min(.40 if portrait else .37, (.40 if portrait else .53) * ratio)
    ax, ay = origin or (.5, .47)
    shoulder = .69 if ax >= .49 else .31
    shelf = min(.74, max(.58, ay + .21)) if portrait else .60
    best = None
    for scale in (1., .86, .68, .45):
        w = max(.08, min(.86, target * scale))
        h = max(.08, min(.74, w / ratio))
        for cx in (shoulder, 1 - shoulder, .22, .78, .4, .6, .5):
            for cy in (shelf, .74, .59, .46, .32, .22):
                x = min(.956 - w, max(.044, cx - w / 2))
                y = min(.916 - h, max(.06, cy - h / 2))
                rect = x, y, w, h
                u, v = x + w / 2, y + h / 2
                cost = .42 * (1 - scale) + .42 * (v - shelf) ** 2
                cost += .12 * (u - ax) ** 2 + .35 * (abs(u - .5) - .19) ** 2
                cost += .02 * abs(u - shoulder) + .15 * _clutter(rect, grids)
                # Give the previous image a little breathing room. This is only
                # a tie-breaker: fingers and facial features outweigh variation.
                if previous is not None:
                    cost += .044 * overlap(rect, previous)
                for boxes, peak, sustained in ((faces, 1.2, 3.), (fingers, .23, 1.), (palms, .08, .28)):
                    if boxes:
                        covers = [overlap(rect, box) for box in boxes]
                        cost += peak * max(covers) + sustained * sum(covers) / len(covers)
                if best is None or cost < best[0]:
                    best = cost, rect
    return [round(v, 5) for v in best[1]]
