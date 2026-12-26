"""V2 brushwork. Keep timing, artwork and 1000-unit short side in sync with PlumPetals.kt.

Plan the strokes once from measured points. Nothing advances a particle clock: seeking
backwards, pausing and rendering a second time must reproduce exactly the same image.
"""
from __future__ import annotations

from math import atan2, cos, degrees, hypot, pi, sin
from typing import NamedTuple

import skia as sk


def ease(v):
    v = max(0., min(1., v))
    return v * v * (3 - 2 * v)


class Point(NamedTuple):
    ms: int
    x: float
    y: float

    def gap(self, other):
        return hypot(self.x - other.x, self.y - other.y)


class Spray(NamedTuple):
    wood: list[Point]
    root: Point
    angle: float
    length: float
    bloom: Point


def tracks(samples):
    """Nearest neighbour within a single time step, never joining two hands."""
    lines = []
    active = []
    for ms in sorted(samples):
        current = []
        for tip in sorted(samples[ms], key=lambda p: p.x):
            line = min(active, key=lambda a: a[-1].gap(tip), default=None)
            if line and ms - line[-1].ms <= 145 and line[-1].gap(tip) < 255:
                active.remove(line)
            else:
                line = []
                lines.append(line)
            line.append(tip)
            current.append(line)
        active = current
    return lines


def sprouts(lines, pulls, w, h):
    for line in lines:
        i = 0
        while i < len(line):
            first = line[i]
            i += 1
            if any(p["start_ms"] - 470 <= first.ms <= p["progress"][-1][0] + 1350 for p in pulls):
                continue
            wood = [first]
            distance, last = 0., first
            while i < len(line) and line[i].ms - first.ms <= 600 and distance < 470:
                last = line[i]
                i += 1
                gap = last.gap(wood[-1])
                if gap >= 25:
                    distance += gap
                    wood.append(last)
            if last.ms - first.ms < 125 and distance < 70:
                continue
            # Give fast strokes an interior node even when there are only two samples.
            if len(wood) == 2:
                a, b = wood
                wood.insert(1, Point((a.ms + b.ms) // 2, (a.x + b.x) / 2, (a.y + b.y) / 2))
            root = wood[0]
            if len(wood) > 2:
                # Prefer a change of direction over a point on a straight segment.
                def bend(j):
                    a, b, c = wood[j-1:j+2]
                    return (a.gap(b) + b.gap(c) - a.gap(c)) - 6 * abs(j - (len(wood)-1)/2)
                root = wood[max(range(1, len(wood)-1), key=lambda j: round(bend(j), 2))]
            side = 1 if root.x < w / 2 else -1
            up = 1 if root.y < 115 else -1
            dx, dy = side * (68 if distance < 80 else 27), up * (34 if distance < 80 else 41)
            bx = min(w-66, max(66, root.x + dx))
            by = min(h-66, max(66, root.y + dy))
            bloom = Point(max(first.ms + 125, root.ms), bx, by)
            yield Spray(wood, root, degrees(atan2(by - root.y, bx - root.x)), root.gap(bloom), bloom)
            # A held pose leaves one sprig, even when the detector drifts a few pixels.
            while i < len(line) and (line[i].ms - first.ms < 920 or line[i].gap(last) < 115):
                i += 1


def tint(rgb, alpha, stroke=0):
    p = sk.Paint(AntiAlias=True, Color=(round(255 * min(1, max(0, alpha))) << 24) | rgb)
    if stroke:
        p.setStyle(sk.Paint.kStroke_Style)
        p.setStrokeWidth(stroke)
        p.setStrokeCap(sk.Paint.kRound_Cap)
    return p


def wash(shader, alpha):
    p = sk.Paint(AntiAlias=True, Shader=shader)
    p.setAlphaf(alpha)
    return p


# A plum petal has a full rounded edge. The pale crescent is a fold in the petal.
PETAL = (sk.Path().moveTo(0, 5).cubicTo(-12, -6, -31, -17, -24, -37)
         .cubicTo(-17, -58, 16, -54, 23, -36).cubicTo(30, -19, 9, -3, 0, 5).close())
RIM = sk.Path().moveTo(-24, -34).cubicTo(-18, -55, 11, -55, 21, -36)
VEIN = sk.Path().moveTo(-12, -37).quadTo(-15, -23, 0, -3)
FOLD = (sk.Path().moveTo(1, -4).quadTo(5, -25, 19, -38)
        .quadTo(20, -24, 1, -4).close())
HUES = [sk.GradientShader.MakeLinear([(-7, -51), (4, -3)], colors) for colors in (
    [0xffffdacf, 0xffff8a8e, 0xffe93558, 0xff981137],
    [0xffffeecc, 0xffffb9a6, 0xfffb6380, 0xffb21848])]
HALO = sk.GradientShader.MakeRadial((0, 0), 1, [0xffffe9aa, 0x6affb357, 0x00ff9f71])
EDGE = [sk.GradientShader.MakeRadial((0, 0), 1, colors) for colors in (
    [0xaffa8c75, 0x6effbc82, 0x00ffad91],
    [0xa67ec8bb, 0x6badc8cd, 0x00aec8d1])]
LEAF = sk.Path().moveTo(-10, 0).quadTo(1, -12, 23, -8).quadTo(10, 4, -10, 0)
CALYX = (sk.Path().moveTo(-33, 5).quadTo(-27, 40, -3, 39).lineTo(0, 50)
         .lineTo(3, 39).quadTo(29, 38, 33, 2).lineTo(11, 21).lineTo(0, 5)
         .lineTo(-8, 21).close())
SPARK = (sk.Path().moveTo(0, -16).quadTo(2, -2, 12, 0).quadTo(2, 2, 0, 16)
         .quadTo(-2, 2, -12, 0).quadTo(-2, -2, 0, -16))


def glow(c, x, y, radius, alpha):
    c.save()
    c.translate(x, y)
    c.scale(radius, radius)
    c.drawCircle(0, 0, 1, wash(HALO, alpha))
    c.restore()


def flower(c, x, y, r, alpha, angle, opened=1., bud=False):
    if alpha < .01 or r < .2 or opened <= 0:
        return
    c.save()
    c.translate(x, y)
    c.rotate(angle)
    c.scale(r / 50, r / 50)
    if bud:
        c.drawOval(sk.Rect.MakeLTRB(-32, -46, 32, 37), tint(0x823342, alpha))
        c.drawOval(sk.Rect.MakeLTRB(-29, -43, 26, 26), wash(HUES[0], alpha))
        c.drawOval(sk.Rect.MakeLTRB(-25, -40, 7, 10), wash(HUES[1], alpha))
        c.drawOval(sk.Rect.MakeLTRB(-18, -34, -7, -23), tint(0xffeac1, alpha))
        c.drawPath(CALYX, tint(0x4f6543, alpha))
        c.drawLine(0, 17, 0, 43, tint(0xd0b761, .8 * alpha, 2))
    else:
        # Five petals unfold 45 ms apart. Each has its own tilt and length.
        for i, a in enumerate((0, 143, 291, 73, 216)):
            u = ease((opened - i * .10) / .60)
            if u <= 0:
                continue
            c.save()
            c.rotate(a + 15 * (1 - u))
            c.scale((.30 + .70 * u) * (1 + (i % 3) * .032), (.23 + .77 * u) * (1 - .042 * (i % 2)))
            c.drawPath(PETAL, wash(HUES[i % 2], alpha))
            c.drawPath(FOLD, tint(0x8d1035, .31 * alpha))
            c.drawPath(PETAL, tint(0x981635, .73 * alpha, 1.75))
            c.drawPath(RIM, tint(0xfff4d5, .85 * alpha, 1.85))
            c.drawPath(VEIN, tint(0xffdcc6, .46 * alpha, 1.25))
            c.restore()
        center = ease((opened - .41) / .48)
        if center > 0:
            c.drawCircle(0, 0, 14 * center, tint(0x930d36, alpha))
            c.drawCircle(0, 0, 7 * center, tint(0xff8340, alpha))
            stem, pollen = tint(0xffce6a, alpha, 1.45), tint(0xfff5b0, alpha)
            for j in range(11):
                c.rotate(360 / 11)
                length = (23 - j % 3 * 4) * center
                c.drawLine(0, 0, 2, -length, stem)
                c.drawCircle(2, -length, 2.45 * center, pollen)
            c.drawCircle(0, 0, 4 * center, pollen)
    c.restore()


def drift(c, x, y, angle, alpha, size=14., roll=0., pale=False):
    """The near face foreshortens as the petal rolls. Keep its midrib at the pivot."""
    if alpha < .014:
        return
    depth = cos(roll)
    c.save()
    c.translate(x, y)
    c.rotate(angle)
    c.scale(size * (.16 + .62 * abs(depth)) / 50, size / 50)
    c.translate(0, 24)
    c.drawPath(PETAL, wash(HUES[int(pale or depth < 0)], alpha))
    c.drawPath(FOLD, tint(0xa6214b, .5 * alpha))
    c.drawPath(RIM, tint(0xffedd0, .82 * alpha, 3.1))
    c.restore()


def spill(c, x, y, age, direction, opacity, count, reach, bud=False):
    """A small wind-driven arc. Front petals fall faster, back petals linger."""
    for j in range(count):
        near = j % 3 == 0
        u = (age - j * 58) / (1070 if near else 1430)
        if not 0 < u < 1:
            continue
        alpha = opacity * (.91 if near else .66) * ease(u * 5) * ease((1 - u) * 3)
        gust = (1 - (1 - u) ** 3) * (.44 + .17 * (j % 4))
        dx = direction * reach * gust + 26 * sin(u * 7 + j) * u
        dy = (245 if near else 194) * u * u - (45 + 32 * (j % 4)) * sin(pi * u)
        drift(c, x + dx, y + dy, j * 63 + direction * u * 189,
              alpha, 37 if near else 17 + (j % 2) * 5, u * 8 + j * 2, bud)
        if near:
            glow(c, x + dx*.78, y + dy*.67 - 16, 12, alpha*.8)


class Petals:
    def __init__(self, width, height, tips, pulls):
        self.unit = min(width, height) / 1000
        self.w = w = width / self.unit
        self.h = h = height / self.unit
        samples = {}
        for t, x, y in tips:
            samples.setdefault(t, []).append(Point(t, x * w, y * h))
        self.lines = tracks(samples)
        self.sprays = list(sprouts(self.lines, pulls, w, h))
        self.pulls = []
        for p in pulls:
            origin = Point(p["start_ms"], p["origin"][0] * w, p["origin"][1] * h)
            before = [s.bloom for s in self.sprays if 340 <= origin.ms - s.bloom.ms <= 1650]
            self.pulls.append((origin, p["progress"], max(before, default=None)))

    def seal(self, canvas, x, y, radius, opacity, bud):
        glow(canvas, x, y, radius * 1.55, opacity * .8)
        flower(canvas, x, y, radius, opacity, -17, bud=bud)

    def _atmosphere(self, c, ms, event):
        # Draw before the paper. Even the longer 30s clips remain quiet around the face.
        age, left = ms - event["start_ms"], event["end_ms"] - ms
        if age <= 0 or left <= 0:
            return
        alpha = ease(age / 420) * ease(left / 520)
        mid = event["x"] + .5 * event["w"]
        side = 1 if mid < .5 else -1
        bud = event["style"] == "bud"
        edge_x = self.w if side > 0 else 0
        edge_y = self.h * .77 + 36 * sin(ms / 1200)
        c.save()
        c.translate(edge_x, edge_y)
        c.scale(275, 407)
        c.drawCircle(0, 0, 1, wash(EDGE[int(bud)], alpha * (.29 + .06 * sin(ms / 850))))
        c.restore()
        # Independent periods avoid synchronised confetti. Only the outer 18% is lit.
        for j in range(3):
            period = 2910 + j * 514
            u = ((ms + j * 1253) % period) / period
            x = edge_x - side * (50 + j*38 + 31*sin(5*u+j))
            y = self.h * (.45 + .25*u + .35*u*u) + 38 * sin(6*u + j)
            a = alpha * sin(pi*u)
            if j == 1:
                glow(c, x, y, 19, a * .64)
            else:
                drift(c, x, y, 23 + u * 160 + j * 74, a * .52, 19 + 5*j, 7*u + j, bud)
        direction = {"swipe_next": -1, "swipe_prev": 1}.get(event.get("gesture"))
        if direction and age < 1800:
            # The palm pushes the spray out towards its destination, below the eyes.
            y = max(.58, min(.81, event["y"] + .67 * event["h"]))
            spill(c, self.w * (.5 + .14 * direction), y * self.h, age, direction,
                  ease(left / 350), 6, min(.34 * self.w, 408), bud)

    @staticmethod
    def _sprig(c, ms, s, alpha):
        t, x, y = s.bloom
        # A gently tapered dark brush line appears only where the finger actually passed.
        for a, b in zip(s.wood, s.wood[1:]):
            if a.ms >= ms:
                break
            q = min(1, (ms - a.ms) / (b.ms - a.ms))
            w = 5.6 - 3.8 * (a.ms - s.wood[0].ms) / 600
            xx, yy = a.x + (b.x-a.x)*q, a.y + (b.y-a.y)*q
            c.drawLine(a.x, a.y, xx, yy, tint(0x572331, .92 * alpha, w+1.5))
            c.drawLine(a.x, a.y-1, xx, yy-1, tint(0xffc680, .57 * alpha, w*.4))
        age = ms - t
        if age <= 0:
            return
        grow = ease(age / 290)
        x, y = s.root.x + (x-s.root.x)*grow, s.root.y + (y-s.root.y)*grow
        c.save()
        c.translate(s.root.x, s.root.y)
        c.rotate(s.angle)
        c.scale(grow, grow)
        c.drawLine(0, 0, s.length, 0, tint(0x572a38, alpha, 5))
        # The first lateral shoot carries a smaller bud. The second catches up later.
        for dx, dy in ((-17, -97), (36, 72)):
            q = ease((age - (120 if dy < 0 else 218)) / 300)
            if q <= 0:
                continue
            u = s.length + dx
            c.save()
            c.translate(14, 0)
            c.scale(q, q)
            c.translate(-14, 0)
            twig = sk.Path().moveTo(14, 0).quadTo(u-24, dy*.36, u, dy)
            c.drawPath(twig, tint(0x572a38, alpha, 4))
            c.drawPath(twig, tint(0xf9bc80, alpha*.65, 1.4))
            c.translate(u, dy)
            c.rotate(72 if dy > 0 else -28)
            c.drawLine(-3, 0, -20, 17, tint(0x572a38, alpha, 2))
            c.drawPath(LEAF, tint(0x546947, alpha))
            c.drawLine(0, 0, 16, -6, tint(0xe5d282, alpha*.86, 1.6))
            flower(c, 0, -10, 22 if dy < 0 else 17, alpha, 10, bud=True)
            if dy < 0:
                flower(c, -20, 17, 12, alpha*.88, -46, bud=True)
            c.restore()
        c.restore()
        glow(c, x, y, 96, .54 * grow * alpha)
        swell = 1 + .075 * sin(pi * ease((age - 290) / 455))
        flower(c, x, y, 62 * swell, alpha, s.angle * .15 + 6 * sin(age / 370), min(1, age / 475))
        side = 1 if s.wood[-1].x > s.wood[0].x else -1
        spill(c, x, y, age - 405, side, alpha, 4, 113)

    @staticmethod
    def _opening(c, ms, origin, progress, seed, fingers):
        t, x, y = origin
        g = ease((ms - t + 460) / 460)
        tail = 1 - ease((ms - progress[-1][0]) / 450)
        open_by = 0.
        for (a, u), (b, v) in zip(progress, progress[1:]):
            if ms < a:
                break
            open_by = u + (v-u) * min(1, (ms-a)/(b-a))
        if g < 1:
            # Carry the last flower's petals into the opening, never across a whole frame.
            for k in range(6):
                theta = k * pi / 3
                ax, ay = 154*cos(theta), 119*sin(theta)
                if seed and seed.gap(origin) < 590:
                    ax, ay = seed.x-x+ax*.35, seed.y-y+ay*.35
                drift(c, x+ax*(1-g)+sin(pi*g)*45*sin(theta),
                      y+ay*(1-g)-sin(pi*g)*66, 60*k+228*g, .94*sin(pi*g),
                      19 + 7 * (k % 2), k + 4*g)
        if len(fingers) == 2:
            a, b = sorted(fingers, key=lambda p: p.x)
            string = sk.Path().moveTo(a.x, a.y).quadTo((a.x+b.x)/2, (a.y+b.y)/2+39, b.x, b.y)
            c.drawPath(string, tint(0x853733, .55*g*tail, 4))
            c.drawPath(string, tint(0xffda88, .94*g*tail, 2.2))
            for p, side in ((a, -1), (b, 1)):
                flower(c, p.x + side*27, p.y - 41, 39, tail, side*33, ease(open_by*2))
                # Little pearls travel along the lifting filament at the measured speed.
                for j in (0, 1):
                    t = min(1., open_by * 1.24 - j*.2)
                    if 0 < t < 1:
                        k = .5 + side*.5*t
                        px = a.x + (b.x-a.x)*k
                        py = a.y + (b.y-a.y)*k + 78*k*(1-k)
                        glow(c, px, py, 16, sin(pi*t)*tail)
                        c.drawCircle(px, py, 3, tint(0xfff7d2, sin(pi*t)*tail))
        glow(c, x, y, 98, g*(1-open_by))
        flower(c, x, y, 55, (1-open_by)*tail, -28+g*26, g)

    def draw(self, canvas, ms, event=None):
        c = canvas
        c.save()
        c.scale(self.unit, self.unit)
        if event is not None:
            self._atmosphere(c, ms, event)
        fingers = []
        for line in self.lines:
            if line[0].ms <= ms <= line[-1].ms + 108:
                index = next(j for j in range(len(line)-1, -1, -1) if line[j].ms <= ms)
                a = line[index]
                if index < len(line) - 1:
                    b = line[index+1]
                    u = (ms-a.ms)/(b.ms-a.ms)
                    a = Point(ms, a.x+(b.x-a.x)*u, a.y+(b.y-a.y)*u)
                fingers.append(a)
        opening = next((p for p in self.pulls if p[0].ms-460 <= ms <= p[1][-1][0]+450), None)
        for s in self.sprays:
            if s.wood[0].ms <= ms < s.bloom.ms+1480:
                alpha = 1 - ease((ms - s.bloom.ms - 850) / 630)
                for origin, _, _ in self.pulls:
                    if origin.ms > s.wood[0].ms:
                        alpha *= 1 - ease((ms - origin.ms + 460) / 380)
                if alpha > .01:
                    self._sprig(c, ms, s, alpha)
        if opening:
            self._opening(c, ms, *opening, fingers)
        for p in fingers:
            a = 1 - ease((ms - p.ms) / 108)
            glow(c, p.x, p.y, 37, a)
            c.save()
            c.translate(p.x, p.y)
            c.rotate(12 * sin(ms / 150))
            c.drawPath(SPARK, tint(0xc23847, a * .78, 3.5))
            c.drawPath(SPARK, tint(0xfff3be, a))
            c.restore()
        c.restore()
