"""Plum motion rules and optional end-to-end checks using generated, non-personal footage."""
import importlib.util
import json
import os
from pathlib import Path
from types import SimpleNamespace
import subprocess
import sys
from tempfile import TemporaryDirectory
from unittest import TestCase, skipUnless

from app.modules.moments.plum_engine.gestures import Frame, Hand, gestures, measure
from app.modules.moments.plum_engine.layout import arrangement, build, overlap, proposed, snippets


def hand(x, y=400, pinch=.16, opened=False, label=""):
    return Hand((x, y + 130), (x, y + 60), 100, (x, y),
                (x, y - 5), pinch, True, opened, label)


def pair(ms, width=100, ratio=.16, swapped=False, faces=None):
    hands = [hand(350 - width / 2, pinch=ratio, label="Left"),
             hand(350 + width / 2, pinch=ratio, label="Right")]
    return Frame(ms, hands[::-1] if swapped else hands, faces or [])


def actions(frames):
    return gestures(frames, 720, 1280)[0]


class Gestures(TestCase):
    def test_measure_rejects_invalid_and_uses_display_pixels(self):
        p = [(0, 0)] * 21
        self.assertIsNone(measure(p))
        p[5], p[17], p[4], p[8] = (50, 70), (150, 70), (80, 50), (100, 50)
        self.assertEqual(measure(p).anchor, (90, 50))
        self.assertAlmostEqual(measure(p).ratio, .2)
        p[0] = (float("nan"), 1)
        self.assertIsNone(measure(p))

    def test_debounce_hold_release_and_swapping_detector_order(self):
        frames = [pair(0), pair(67, swapped=True), pair(133), pair(200, 194, .32),
                  pair(267, 218, .30), pair(333, 234, .5), pair(400, 240, .41),
                  pair(467, 245, .55), pair(533, 250, .5), pair(600, 250, .6),
                  pair(667), pair(734), pair(800), pair(867, 203)]
        found = actions(frames)
        self.assertEqual([(t, g) for t, g, _ in found], [(133, "arm"), (200, "reveal"), (600, "release")])
        self.assertEqual(snippets(found, 2, 2000), [[200, 1100, 0, "reveal", (350, 400)]])

    def test_missing_frames_do_not_trigger_a_new_event(self):
        # Losing lock or a camera cut while armed cannot produce a release or reveal.
        ready = [pair(0), pair(67), pair(133)]
        for tail in [[Frame(200, [], []), Frame(300, [], []), pair(333, 250)],
                     [pair(400, 250)], [pair(200, -80)],
                     [Frame(200, [], [], cut=True), pair(267, 230)]]:
            with self.subTest(tail=tail):
                names = [g for _, g, _ in actions(ready + tail)]
                self.assertFalse(set(names) & {"reveal", "release"})
        self.assertFalse(actions([pair(0), Frame(67, [], []), pair(133), pair(200, 210)]))

    def test_multiface_never_pairs_unknown_arms(self):
        double = [(0, 0, .3, .4), (.5, .2, .2, .2)]
        self.assertEqual(actions([pair(t, 100 if t <= 133 else 260, faces=double)
                                  for t in [0, 67, 133, 200, 267]]), [])

    def test_swipe_once_until_neutral_and_no_wrap(self):
        frames = [Frame(round(i * 1000 / 15), [hand(x, pinch=1, opened=True)], [])
                  for i, x in enumerate([580, 520, 460, 390, 290, 220, 180, 150, 100, 130, 150,
                                         240, 300, 410, 490, 580, 660])]
        result = actions(frames)
        self.assertEqual(result, [(200, "swipe_next", None)])
        self.assertEqual(snippets(result, 1, 3000), [])
        self.assertEqual(snippets(result, 2, 3000)[0][2], 0)
        late = snippets([(1067, "swipe_next", None)], 2, 4000)
        self.assertEqual([e[2] for e in late], [0, 1])
        self.assertEqual(late[0][1], late[1][0])
        up = [Frame(i * 67, [hand(100, 700 - i * 70, pinch=1, opened=True)], []) for i in range(8)]
        self.assertFalse(actions(up))

    def test_unobserved_hands_never_become_synthetic_tips(self):
        clip = SimpleNamespace(width=360, height=640, start=150, duration=10000)
        items = [{"moment_id": k, "style": "bloom"} for k in range(1, 31)]
        manifest = build(clip, [Frame(0, [], [])], items, True, [], lambda _: 1.5)
        self.assertEqual(manifest["tips"], [])
        self.assertIn("未检测", manifest["notice"])
        self.assertEqual([e["target_moment_id"] for e in manifest["events"]], [1, 2, 3])
        self.assertTrue(all(e["gesture"] == "manual" for e in manifest["events"]))
        for duration in (150, 305, 560, 6310, 9999, 25000, 30000):
            cards = proposed(30, duration)
            last = 0
            for start, end, *_ in cards:
                self.assertTrue(last <= start < end <= duration)
                self.assertGreaterEqual(end - start, min(duration, 300))
                last = end

    def test_placement_is_stable_over_the_whole_event(self):
        clip = SimpleNamespace(width=720, height=1280)
        face = (.31, .46, .39, .32)
        window = [Frame(i * 67, [], [face]) for i in range(12)]
        pos = arrangement(clip, 1.5, window, (360, 670))
        base = arrangement(clip, 1.5, [], (360, 670))
        self.assertLess(overlap(pos, face), overlap(base, face))
        self.assertEqual(pos, arrangement(clip, 1.5, list(reversed(window)), (360, 670)))
        for width, height in ((720, 1280), (1280, 720), (1200, 160)):
            for aspect in (.4, 1.35, 2.5):
                x, y, w, h = arrangement(SimpleNamespace(width=width, height=height), aspect, [], None)
                self.assertTrue(min(w, h) >= .08 and min(x, y) >= 0)
                self.assertTrue(x + w <= 1 and y + h <= 1)

    def test_paper_settles_at_the_typical_open_span(self):
        frames = [pair(ms, w) for ms, w in enumerate([195, 240, 300, 302, 304, 612])]
        clip = SimpleNamespace(width=720, height=1280)
        x, y, w, h = arrangement(clip, 1.33, frames, (350, 400))
        self.assertAlmostEqual(w * clip.width, 304, delta=1)
        self.assertAlmostEqual((x + w * .5) * clip.width, 350, delta=1)
        self.assertTrue(400 <= y * clip.height < 425)


MEDIA = all(importlib.util.find_spec(p) for p in ("av", "imageio_ffmpeg", "skia", "cv2", "PIL", "numpy"))
RUN = Path(__file__).resolve().parents[1] / "app/modules/moments/plum_engine/run.py"


@skipUnless(MEDIA, "run this class in the isolated media environment")
class VideoEngine(TestCase):
    def setUp(self):
        import imageio_ffmpeg

        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.ffmpeg = imageio_ffmpeg.get_ffmpeg_exe()
        self.env = dict(os.environ, PLUM_MODEL_DIR=temp.name, PYTHONDONTWRITEBYTECODE="1")
        for key in ("MEIJIAN_HAND_MODEL", "MEIJIAN_FACE_MODEL"):
            self.env.pop(key, None)
        self.spec = dict(source="clip.mp4", clip_start_ms=0, duration_ms=1600, mode="auto",
                         keep_audio=True, items=[dict(moment_id=42, text="私人摘录", style="bloom",
                                                    image="still.png")])

    def command(self, *args):
        subprocess.run([self.ffmpeg, "-v", "error", "-nostdin", "-y", *args], cwd=self.root,
                       check=True, timeout=30)

    def worker(self, action, success=True):
        (self.root / "input.json").write_text(json.dumps(self.spec))
        result = subprocess.run([sys.executable, str(RUN), action], cwd=self.root, env=self.env,
                                capture_output=True, timeout=45)
        self.assertEqual(result.returncode == 0, success, result.stderr)
        if success:
            self.assertEqual((self.root / "progress.txt").read_text(), "100")

    def test_half_minute_60fps_input_30fps_export_and_late_audio(self):
        import av

        # Crop off the first 750 ms of a 60 fps source. A brief test signal near
        # the far end makes silent truncation or loss of trim offset detectable.
        self.command("-f", "lavfi", "-i", "testsrc2=size=192x108:rate=60:duration=31",
                     "-f", "lavfi", "-i", "sine=f=410:duration=0.25",
                     "-af", "adelay=29950,apad=whole_dur=31", "-c:a", "aac", "-c:v", "libx264",
                     "-preset", "ultrafast", "-threads", "1", "clip.mp4")
        file = self.root / "clip.mp4"
        # A sparse free-space box exercises raw input above the old 48 MiB ceiling.
        with file.open("r+b") as f:
            size = 49 * 1024**2
            left = size - f.seek(0, 2)
            f.write(left.to_bytes(4, "big") + b"free")
            f.truncate(size)
        self.spec.update(duration_ms=30001, clip_start_ms=750, mode="manual", effect_version=2,
                         items=[dict(moment_id=42, text="第二十五秒", style="bloom")])
        self.worker("analyze", success=False)
        self.assertIn("30 秒", (self.root / "error.txt").read_text())
        self.spec["duration_ms"] = 30000
        self.worker("analyze")
        path = self.root / "manifest.json"
        manifest = json.loads(path.read_text())
        self.assertEqual((manifest["clip_start_ms"], manifest["duration_ms"]), (750, 30000))
        manifest["events"][0].update(start_ms=25000, end_ms=30000)
        path.write_text(json.dumps(manifest))
        self.worker("render")
        movie = self.root / "output.mp4"
        self.assertLessEqual(movie.stat().st_size, 48 * 1024**2)
        with av.open(str(movie)) as stream:
            video = stream.streams.video[0]
            self.assertEqual(video.average_rate, 30)
            self.assertEqual(sum(1 for _ in stream.decode(video=0)), 900)
        with av.open(str(movie)) as stream:
            loud = [f.time for f in stream.decode(audio=0) if abs(f.to_ndarray()).max() > .01]
            self.assertTrue(loud)
            self.assertAlmostEqual(loud[0], 29.2, delta=.06)
            self.assertAlmostEqual(loud[-1], 29.45, delta=.06)

    def test_rotation_vfr_clip_audio_and_no_baked_identifiers(self):
        import av
        from PIL import Image

        Image.new("RGB", (100, 64), (250, 35, 45)).save(self.root / "still.png")
        self.command("-f", "lavfi", "-i", "testsrc2=size=384x216:rate=30:duration=2.5",
                     "-itsoffset", "0.34", "-f", "lavfi", "-i", "sine=f=440:duration=2",
                     "-vf", "select='not(eq(mod(n,5),2))'", "-fps_mode", "vfr",
                     "-metadata", "title=private-note", "-c:a", "aac", "-c:v", "libx264",
                     "-threads", "1", "base.mp4")
        self.command("-display_rotation", "90", "-i", "base.mp4", "-map", "0", "-c", "copy", "clip.mp4")
        self.spec["clip_start_ms"] = 120
        self.worker("analyze")
        path = self.root / "manifest.json"
        manifest = json.loads(path.read_text())
        self.assertNotIn("still.png", path.read_text())
        self.assertNotIn("私人摘录", path.read_text())
        self.assertEqual((manifest["width"], manifest["height"]), (216, 384))
        self.assertFalse(manifest["tips"])
        self.assertEqual(manifest["events"][0]["target_moment_id"], 42)
        manifest["events"][0].update(x=.1, y=.10, w=.50, h=.25)
        path.write_text(json.dumps(manifest))
        self.worker("render")
        with av.open(str(self.root / "output.mp4")) as movie:
            self.assertNotIn("title", movie.metadata)
            audio = movie.streams.audio[0]
            self.assertAlmostEqual(float(audio.start_time * audio.time_base), .34 - .12, delta=.055)
            frames = list(movie.decode(video=0))
            self.assertEqual(len(frames), 48)
            self.assertEqual(frames[0].rotation, 0)
            center = frames[30].to_ndarray(format="rgb24")[86, 76]
            self.assertGreater(int(center[0]) - int(center[1]), 130)
        self.spec["keep_audio"] = False
        self.spec["items"] = []
        manifest["events"] = []
        path.write_text(json.dumps(manifest))
        self.worker("render")
        with av.open(str(self.root / "output.mp4")) as movie:
            self.assertFalse(movie.streams.audio)
            self.assertEqual(movie.streams.video[0].frames, 48)

    def test_rejects_paths_and_corrupt_video_without_disclosing_filenames(self):
        for name in ("../secret.mov", "https://invalid.invalid/private", "broken.mp4"):
            self.spec["source"] = name
            (self.root / "broken.mp4").write_bytes(b"not a movie")
            self.worker("analyze", success=False)
            self.assertNotIn(name, (self.root / "error.txt").read_text())
            self.assertFalse((self.root / "output.mp4").exists())
