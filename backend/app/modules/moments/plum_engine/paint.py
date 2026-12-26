"""Compose paper memories and petals on the decoded source, in final video coordinates."""
from __future__ import annotations

import math
import os
from functools import lru_cache

import cv2
import numpy as np
from PIL import Image, ImageOps
import skia as sk

from .media import MediaError, local_file


def photo(item):
    try:
        with Image.open(local_file(item["image"]), formats=("JPEG", "WEBP", "PNG")) as image:
            if image.width * image.height > 24_000_000:
                raise MediaError("照片像素过大，请先缩小图片")
            image.draft("RGB", (1440, 1440))
            return ImageOps.exif_transpose(image).convert("RGB")
    except OSError:
        raise MediaError("照片无法读取，请先使用常规 JPEG 或 PNG 发布") from None


def aspect(item):
    if not item.get("image"):
        return 1.35
    image = photo(item)
    return max(.4, min(2.5, image.width / image.height))


def solid(rgb, opacity=1):
    return sk.Paint(AntiAlias=True, Color=(round(255 * max(0, min(1, opacity))) << 24) | rgb)


def smooth(value):
    u = max(0, min(1, value))
    return u * u * (3 - 2 * u)


def petal(canvas, fill, core, opacity):
    leaf = sk.Path().moveTo(0, 0).cubicTo(-.75, -.45, -.54, -1.08, 0, -.98)
    leaf.cubicTo(.54, -1.08, .75, -.45, 0, 0)
    ink = sk.Paint(AntiAlias=True)
    ink.setShader(sk.GradientShader.MakeLinear([(0, -.98), (0, -.01)],
                                              [0xff000000 | fill, 0xff000000 | core]))
    ink.setAlphaf(opacity)
    canvas.drawPath(leaf, ink)


def blossom(canvas, x, y, radius, angle, opacity=1, bud=False, pink=False):
    if radius <= .2 or opacity <= .005:
        return
    canvas.save()
    canvas.translate(x, y)
    canvas.scale(radius, radius)
    canvas.rotate(angle)
    if bud:
        canvas.drawOval(sk.Rect.MakeXYWH(-.61, -.96, 1.22, 1.82), solid(0x875b41, opacity))
        canvas.drawOval(sk.Rect.MakeXYWH(-.51, -.86, .78, 1.26), solid(0xd99779, opacity))
        canvas.drawOval(sk.Rect.MakeXYWH(-.11, -.66, .58, 1.11), solid(0xfbc3a6, opacity))
        canvas.drawCircle(0, .55, .27, solid(0x697a54, opacity))
    else:
        for _ in range(5):
            canvas.rotate(72)
            petal(canvas, 0xffd5bf if pink else 0xff6b77, 0xc82846 if pink else 0x9c0329, opacity)
        canvas.drawCircle(0, 0, .27, solid(0xbc1734, opacity))
        ink = solid(0xffdf93, opacity)
        ink.setStrokeWidth(.033)
        for _ in range(9):
            canvas.rotate(40)
            canvas.drawLine(0, 0, .05, -.36, ink)
            canvas.drawCircle(.05, -.36, .057, ink)
        canvas.drawCircle(0, 0, .076, solid(0xffeda0, opacity))
    canvas.restore()


@lru_cache(maxsize=12)
def font(size):
    for name in [os.getenv("PLUM_SANS"), "PingFang SC", "Noto Sans CJK SC", "Noto Serif CJK SC",
                 "Source Han Sans CN", "Songti SC", "WenQuanYi Zen Hei"]:
        if not name:
            continue
        face = sk.Typeface.MakeFromName(name, sk.FontStyle.Normal())
        if face and face.unicharToGlyph(ord("梅")):
            return sk.Font(face, size)
    raise MediaError("请在媒体处理环境中安装中文字体")


def excerpt(text, face, width, wrap=True):
    lines, current = [], ""
    for char in text.replace("\n", " ")[:300]:
        if current and face.measureText(current + char) > width:
            # Avoid starting a new line with terminal punctuation.
            if wrap and char in "，。！？、,.:;!?：；）》」』】…" and len(current) > 1:
                lines.append(current[:-1])
                current = current[-1]
            else:
                lines.append(current)
                current = ""
            if len(lines) == 5:
                return lines
        current += char
    if current:
        lines.append(current)
    return lines


def make_card(item, width, height):
    """Build only the visible card. This cache is private to a single job."""
    surf = sk.Surface(width, height)
    c = surf.getCanvas()
    short = min(width, height)
    edge = short * .04
    c.clear(0)
    paper = 0xf7ede2 if item["style"] == "bud" else 0xfffaf0
    c.drawRoundRect(sk.Rect.MakeWH(width, height), edge, edge, solid(paper))
    if item.get("image"):
        p = photo(item)
        inset = round(edge)
        w, h = width - 2 * inset, height - 2 * inset
        crop = ImageOps.fit(p, (w, h), method=Image.Resampling.LANCZOS)
        rgba = np.array(crop.convert("RGBA"))
        img = sk.Image.fromarray(rgba, colorType=sk.ColorType.kRGBA_8888_ColorType)
        c.save()
        dst = sk.Rect.MakeXYWH(inset, inset, w, h)
        c.clipRRect(sk.RRect.MakeRectXY(dst, edge, edge), doAntiAlias=True)
        c.drawImage(img, inset, inset)
        c.restore()
    else:
        size = max(1, round(short * .12))
        face = font(size)
        text = item.get("text") or ""
        lines = excerpt(text, face, width - 4 * edge)
        if not lines:
            raise MediaError("文字回忆为空，请重新选择")
        y = edge + 1.35 * size
        for line in (lines[:3] if item.get("repair") else lines):
            if y >= height - edge - .09 * short:
                break
            c.drawString(line, 2 * edge, y, face, solid(0x552d37))
            y += size * 1.32
    if item.get("repair"):
        band = sk.Rect.MakeXYWH(edge, height - edge - .245 * short, width - 2 * edge, short * .245)
        c.drawRect(band, solid(0x56273c, .82))
        small = font(max(1, round(short * .092)))
        words = "和解 · " + item["repair"].replace("\n", " ")
        line = excerpt(words, small, width - .33 * short, wrap=False)[0]
        if len(words) > len(line):
            while line and small.measureText(line + "…") > width - .33 * short:
                line = line[:-1]
            line += "…"
        c.drawString(line, 2 * edge, height - .137 * short, small, solid(0xfff5e2))
    bx, by = width - .11 * short, height - .11 * short
    blossom(c, bx, by, short * .09, -18, bud=item["style"] == "bud")
    return surf.makeImageSnapshot()


def groups(samples, width, height):
    result = []
    for ms, x, y in samples:
        if not result or result[-1][0] != ms:
            result.append((ms, []))
        result[-1][1].append((x * width, y * height))
    return result


def emit(samples, spacing):
    """Spawn by distance along each fingertip path, never by output frame count."""
    flowers = []
    previous = []
    for ms, positions in samples:
        current = []
        for p in positions:
            prev = min(previous, key=lambda a: math.dist(a[1], p), default=None)
            if prev and ms - prev[0] <= 150 and math.dist(prev[1], p) < 6 * spacing:
                previous.remove(prev)
                anchor = prev[2]
                if math.dist(p, anchor) < spacing:
                    current.append((ms, p, anchor))
                    continue
            flowers.append((ms, *p))
            current.append((ms, p, p))
        previous = current
    return flowers


class Renderer:
    def __init__(self, clip, manifest, items):
        self.w, self.h = clip.width, clip.height
        self.short = min(self.w, self.h)
        self.groups = groups(manifest["tips"], self.w, self.h)
        self.flowers = emit(self.groups, self.short * .052)
        self.items = {i["moment_id"]: i for i in items}
        self.events = manifest["events"]
        self.card = self.active = None
        for e in self.events:
            if (e["target_moment_id"] not in self.items
                    or not 0 <= e["x"] <= 1 - e["w"] + .0001
                    or not 0 <= e["y"] <= 1 - e["h"] + .0001
                    or min(e["w"], e["h"]) < .08):
                raise MediaError("回忆或构图已变更，请重新预览")

    def trail(self, c, ms, alpha):
        for i, (start, x, y) in enumerate(self.flowers):
            age = (ms - start) / 900
            if not 0 < age < 1:
                continue
            dx = math.sin(i + age) * age * self.short * .04
            dy = age ** 2 * self.short * .12
            radius = (.018 + .006 * (i % 3)) * self.short * smooth(age * 7)
            blossom(c, x + dx, y + dy, radius, 39 * i + age * 60,
                    (1 - smooth((age - .24) / .76)) * alpha, pink=i % 2 == 0)
        for i, (t, tips) in enumerate(self.groups):
            if not 0 <= ms - t <= 110:
                continue
            end, next_tips = self.groups[i + 1] if i + 1 < len(self.groups) else (t + 160, [])
            if ms >= end:
                continue
            for p in tips:
                q = min(next_tips, key=lambda pt: math.dist(p, pt), default=p)
                u = (ms - t) / (end - t) if end - t <= 150 and math.dist(p, q) < self.short * .23 else 0
                x, y = (a + (b - a) * u for a, b in zip(p, q))
                radius = self.short * .033
                glow = sk.Paint(AntiAlias=True)
                glow.setShader(sk.GradientShader.MakeRadial((x, y), radius * 2, [0xffffd991, 0x00ffda96]))
                glow.setAlphaf(alpha * .8)
                c.drawCircle(x, y, radius * 2, glow)
                blossom(c, x, y, radius, ms * .037, alpha)

    def memory(self, c, ms, e):
        x, y, w, h = (round(size * e[name]) for name, size in zip(
            ("x", "y", "w", "h"), (self.w, self.h, self.w, self.h)))
        if self.active is not e:
            self.card = make_card(self.items[e["target_moment_id"]], w, h)
            self.active = e
        elapsed, remaining = ms - e["start_ms"], e["end_ms"] - ms
        opened = min(1, elapsed / 220)
        fade = min(1, remaining / 250)
        if opened == 0:
            return
        c.save()
        c.translate(x, y)
        if opened < 1:
            c.clipRect(sk.Rect.MakeXYWH(w * .5 * (1 - opened), 0, opened * w, h))
        c.drawRoundRect(sk.Rect.MakeXYWH(0, h * .016, w, h), .05 * w, .05 * w,
                        solid(0x34162b, .30 * fade))
        paint = sk.Paint(AntiAlias=True)
        paint.setAlphaf(fade)
        c.drawImage(self.card, 0, 0, sk.SamplingOptions(), paint)
        c.restore()
        if fade < 1:
            for j in range(10):
                c.save()
                c.translate(x + w * (.5 + .44 * math.sin(9 * j + fade * .4)),
                            y + h * (.06 + (j * .371) % .8 + .16 * (1 - fade)))
                c.rotate(54 * j + 130 * (1 - fade))
                c.scale(self.short * .014, self.short * .018)
                petal(c, 0xffc3a9, 0xc33155, math.sin(math.pi * fade) * .78)
                c.restore()

    def __call__(self, ms, rgb):
        rgba = cv2.cvtColor(rgb, cv2.COLOR_RGB2RGBA)
        c = sk.Canvas(rgba, colorType=sk.ColorType.kRGBA_8888_ColorType)
        active = next((e for e in self.events if e["start_ms"] <= ms < e["end_ms"]), None)
        self.trail(c, ms, .58 if active else 1)
        if active:
            self.memory(c, ms, active)
        c.flush()
        return rgba
