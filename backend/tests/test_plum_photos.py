"""Regression checks for partially blank photo cards, using only generated markers."""
import importlib.util
import json
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from unittest import TestCase, skipUnless
from unittest.mock import patch

from PIL import Image, ImageDraw

from app.modules.media.probe import inspect


ENGINE = Path(__file__).resolve().parents[1] / "app/modules/moments/plum_engine"
MEDIA = all(importlib.util.find_spec(pkg) for pkg in ("av", "imageio_ffmpeg", "skia", "cv2", "numpy"))
PALETTE = ((213, 38, 66), (36, 176, 88), (25, 84, 205), (236, 172, 25), (133, 47, 192))
SAMPLES = ((.23, .23), (.77, .23), (.23, .77), (.77, .77), (.5, .5))


def marked_jpeg(path, index):
    """Portrait, rotated portrait and landscape. Each has a distinct center stripe."""
    size = (1920, 1080) if index == 2 else (1536, 2048)
    photo = Image.new("RGB", size, (31, 61, 68))
    draw = ImageDraw.Draw(photo)
    for n, (u, v) in enumerate(SAMPLES):
        dx = .5 if n == 4 else .14
        dy = .07 if n == 4 else .14
        draw.rectangle(((u - dx) * size[0], (v - dy) * size[1],
                        (u + dx) * size[0], (v + dy) * size[1]), PALETTE[(index + n) % 5])
    exif = Image.Exif()
    if index == 1:
        photo = photo.transpose(Image.Transpose.ROTATE_90)
        exif[274] = 6  # Rotate the stored pixels clockwise for display.
    photo.save(path, format="JPEG", quality=94, exif=exif)


class PhotoIntake(TestCase):
    def test_incomplete_jpeg_cannot_be_published(self):
        with TemporaryDirectory() as folder:
            path = Path(folder) / "camera.part"
            marked_jpeg(path, 1)
            inspect(path, "image/jpeg")
            data = path.read_bytes()
            path.write_bytes(data[:len(data) // 2])
            with self.assertRaises((OSError, ValueError)):
                inspect(path, "image/jpeg")


@skipUnless(MEDIA, "run in the isolated plum media interpreter")
class PhotoComposition(TestCase):
    def check_markers(self, pixels, index, stage):
        h, w = pixels.shape[:2]
        for n, (u, v) in enumerate(SAMPLES):
            x, y = round(u * w), round(v * h)
            actual = pixels[y - 3:y + 4, x - 3:x + 4, :3].mean(axis=(0, 1))
            expected = PALETTE[(index + n) % 5]
            self.assertLess(max(abs(actual - expected)), 24, (index, stage, (u, v), actual, expected))

    def test_replaced_wide_photo_keeps_both_edges_in_portrait_slot(self):
        import skia
        from app.modules.moments.plum_engine.paint import make_card

        with TemporaryDirectory() as folder:
            root = Path(folder)
            marked_jpeg(root / "wide.jpg", 2)
            with patch.object(Path, "cwd", return_value=root):
                card = make_card(dict(style="bloom", image="wide.jpg"), 363, 484, modern=True)
            pixels = card.toarray(colorType=skia.ColorType.kRGBA_8888_ColorType)
            # The 16:9 image is centered inside a portrait mount. Inspect only its
            # visible area, since the deliberate top and bottom borders are valid.
            height = round((363 - 2 * round(363 * .025)) * 9 / 16)
            top = (484 - height) // 2
            self.check_markers(pixels[top:top + height], 2, "replacement")

    def test_portrait_rotation_and_landscape_survive_card_switch_and_encoding(self):
        import av
        import imageio_ffmpeg
        import numpy as np
        import skia

        from app.modules.moments.plum_engine.paint import Renderer, make_card, photo
        from app.modules.moments.plum_engine.media import Clip

        # Match the two portrait bounds and timings in the original report, then
        # switch to a wide third picture. All three use distinct corner codes.
        slots = [(230, 2304, 1000, 144, 570, 432, 576),
                 (2764, 4837, 3700, 179, 616, 363, 484),
                 (5000, 7300, 6200, 112, 654, 432, 243)]
        with TemporaryDirectory() as folder:
            root = Path(folder)
            subprocess.run([imageio_ffmpeg.get_ffmpeg_exe(), "-v", "error", "-nostdin",
                            "-f", "lavfi", "-i", "color=c=gray:s=720x1280:r=30:d=7.4",
                            "-c:v", "libx264", "-threads", "1", "-preset", "ultrafast", "clip.mp4"],
                           cwd=root, check=True, timeout=30)
            items, events = [], []
            for i, (start, end, _, x, y, w, h) in enumerate(slots):
                name = f"shot{i + 1}.jpg"
                marked_jpeg(root / name, i)
                inspect(root / name, "image/jpeg")
                items.append(dict(moment_id=i + 1, style="bloom", image=name))
                events.append(dict(target_moment_id=i + 1, style="bloom", gesture="manual",
                                   start_ms=start, end_ms=end, x=x / 720, y=y / 1280, w=w / 720, h=h / 1280))
            spec = dict(source="clip.mp4", duration_ms=7400, clip_start_ms=0,
                        mode="manual", keep_audio=False, items=items)
            (root / "input.json").write_text(json.dumps(spec))
            for version in (1, 2):
                with self.subTest(version=version):
                    plan = dict(width=720, height=1280, clip_start_ms=0, duration_ms=7400,
                                tips=[], events=events)
                    if version == 2:
                        # Use the live reveal path on the exact second-card slot.
                        pull = dict(start_ms=2764, origin=[.5, .44],
                                    progress=[[2764, 0], [2890, .4], [3040, 1]])
                        plan.update(effect_version=2, pulls=[pull], events=[
                            events[0], dict(events[1], gesture="reveal"), dict(events[2], gesture="swipe_next")])
                    (root / "manifest.json").write_text(json.dumps(plan))
                    with patch.object(Path, "cwd", return_value=root):
                        render = Renderer(Clip(spec), plan, items)
                        for i, (_, _, ms, x, y, w, h) in enumerate(slots):
                            self.check_markers(np.asarray(photo(items[i])), i, "EXIF")
                            card = make_card(items[i], w, h, modern=version == 2)
                            pixels = card.toarray(colorType=skia.ColorType.kRGBA_8888_ColorType)
                            self.check_markers(pixels, i, "paper")
                            frame = render(ms, np.zeros((1280, 720, 3), dtype=np.uint8))
                            self.check_markers(frame[y:y + h, x:x + w], i, "composite")

                    subprocess.run([sys.executable, "-B", str(ENGINE / "run.py"), "render"],
                                   cwd=root, check=True, timeout=60,
                                   env=dict(os.environ, MPLCONFIGDIR=folder))
                    checked = set()
                    with av.open(str(root / "output.mp4")) as movie:
                        for frame in movie.decode(video=0):
                            for i, (_, _, ms, x, y, w, h) in enumerate(slots):
                                if abs(frame.time * 1000 - ms) <= 150:
                                    rgb = frame.to_ndarray(format="rgb24")
                                    self.check_markers(rgb[y:y + h, x:x + w], i, "decoded MP4")
                                    checked.add(i)
                    self.assertEqual(checked, {0, 1, 2})
