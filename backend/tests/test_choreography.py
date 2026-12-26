"""V2 regression checks on synthetic observations, without camera or model access."""
import json
from types import SimpleNamespace
from unittest import TestCase

from app.modules.moments.plum_engine.choreography import build
from app.modules.moments.plum_engine.gestures import Frame, Hand
from app.modules.moments.plum_engine.layout import overlap
from app.modules.moments.plum_engine.motion import amount, pose
from app.modules.moments.plum_engine.placement import place


CLIP = SimpleNamespace(width=720, height=1280, start=200, duration=7000)
ITEMS = [dict(moment_id=i, style="bloom" if i == 1 else "bud", text="Private text")
         for i in (1, 2)]


def hand(x, y=565, width=80, kind="pinch", label="Left"):
    return Hand((x, y + 130), (x, y + 60), width, (x, y), (x, y - 10),
                .23 if kind == "pinch" else 1.15, True, kind == "palm", label)


def pull(spans=(65, 65, 65, 65, 95, 135, 190, 240, 280), kind="pinch", start=0, width=80):
    result = []
    for i, gap in enumerate(spans):
        a = hand(360 - gap / 2, kind=kind, width=width)
        b = hand(360 + gap / 2, kind=kind, width=width, label="Right")
        result.append(Frame(start + round(i * 1000 / 15), [a, b] if i % 2 else [b, a], []))
    return result


def wave(start, direction=-1, steps=12, speed=28):
    return [Frame(start + i * 67, [hand(360 + direction * (i - 5) * speed, kind="palm")], [])
            for i in range(steps)]


def plan(frames, duration=CLIP.duration, items=ITEMS, auto=True, notices=None):
    clip = SimpleNamespace(**dict(vars(CLIP), duration=duration))
    return build(clip, frames, items, auto, notices or [], lambda _: .75)


class Choreography(TestCase):
    def test_long_take_rearms_after_release_and_supports_both_swipe_directions(self):
        items = ITEMS + [dict(moment_id=3, style="bloom", text="later")]
        frames = pull(start=1400) + wave(5700)
        frames += [Frame(i, [], []) for i in range(8000, 10500, 67)]
        frames += pull(start=12400) + wave(18000, direction=1)
        film = plan(frames, duration=30000, items=items)
        self.assertEqual([(e["gesture"], e["target_moment_id"]) for e in film["events"]],
                         [("reveal", 1), ("swipe_next", 2), ("reveal", 3), ("swipe_prev", 2)])
        self.assertEqual(len(film["pulls"]), 2)
        self.assertEqual(film["events"][-1]["end_ms"], 30000)
        self.assertEqual(len(plan(pull() + pull(start=7000), duration=25000)["events"]), 1)
        self.assertEqual(len(plan(frames, duration=25000, items=ITEMS[:1])["events"]), 1)

    def test_two_clear_shoulders_allow_different_resting_positions(self):
        first = place(CLIP, 1.3, [], None)
        second = place(CLIP, 1.3, [], None, first)
        self.assertLess(overlap(first, second), .25)
        self.assertEqual(first[2:], second[2:])

    def test_two_modes_ten_different_scales_and_trajectories(self):
        for kind in ("pinch", "point"):
            for i in range(10):
                w = 52 + 6 * i
                spans = [w * .8, w * .82, w * .79, w * .8, w * .81]
                spans.extend(w * (.8 + j * 2.5 / (4 + i)) for j in range(1, 5 + i))
                frames = pull(spans, kind, start=900, width=w)
                with self.subTest(kind=kind, scale=w):
                    film = plan(frames)
                    self.assertEqual(film["effect_version"], 2)
                    self.assertEqual(film["suggestions"], [])
                    self.assertEqual(len(film["events"]), 1)
                    event = film["events"][0]
                    self.assertEqual((event["gesture"], event["target_moment_id"]), ("reveal", 1))
                    movement, = film["pulls"]
                    self.assertEqual(movement["start_ms"], event["start_ms"])
                    self.assertEqual(movement["origin"][0], .5)
                    self.assertEqual(event["start_ms"], frames[4].ms)
                    self.assertEqual(movement["progress"][0], [frames[4].ms, 0])
                    self.assertEqual(movement["progress"][-1], [frames[-1].ms, 1])
                    self.assertTrue(all(a[0] < b[0] and 0 <= a[1] <= b[1] <= 1
                                        for a, b in zip(movement["progress"], movement["progress"][1:])))

    def test_negative_examples_never_insert_an_event(self):
        for i in range(5):
            examples = {
                "single": [Frame(j * 67, [hand(120 + j * (20 + i), kind="point")], [])
                           for j in range(15)],
                "nod": [Frame(j * 67, [], [(.38, .25 + (j % 5) * .01, .2, .14)]) for j in range(15)],
                "return": wave(267 + 50 * i),
                "jitter": pull([75 + (j % 3 - 1) * (4 + i) for j in range(14)]),
                "close": pull([300 - 20 * j + 2 * i for j in range(12)] + [70] * 5),
            }
            for name, frames in examples.items():
                with self.subTest(case=name, i=i):
                    film = plan(frames)
                    self.assertEqual((film["events"], film["pulls"]), ([], []))
                    self.assertEqual(film["suggestions"], plan(frames, auto=False)["events"])
                    self.assertNotIn("Private text", json.dumps(film))
                    self.assertNotIn("已按时间", film["notice"])

    def test_raising_hands_and_zooming_are_not_pulls(self):
        rise, zoom = [], []
        for i, k in enumerate((0, 0, 0, 0, 1, 2, 3, 4, 5)):
            rise.append(Frame(i * 67, [hand(360 + side * (60 + 15 * k), 625 - k * 45)
                                       for side in (-1, 1)], []))
            zoom.append(Frame(i * 67, [hand(360 + side * (72 + 18 * k), width=72 + 18 * k)
                                       for side in (-1, 1)], []))
        self.assertFalse(plan(rise)["events"])
        self.assertFalse(plan(zoom)["events"])

    def test_pause_is_visible_in_the_measured_motion(self):
        a = pull([70] * 5 + [120, 170] + [171, 169, 171, 171, 170, 170] + [220, 270])
        film = plan(a)
        p, = film["pulls"]
        event, = film["events"]
        for ms in range(a[6].ms, a[12].ms + 1, 10):
            self.assertAlmostEqual(amount(p["progress"], ms), .5, delta=.025)
            self.assertAlmostEqual(pose(event, p, ms).opened, .5, delta=.025)

    def test_gap_does_not_bridge_an_interruption(self):
        frames = pull()
        frames[5].hands = []
        self.assertTrue(plan(frames)["pulls"])  # One missing observation.
        frames[6].hands = []
        self.assertFalse(plan(frames)["events"])
        for mode in ("cut", "faces", "cross", "direction"):
            frames = pull()
            if mode == "cut":
                frames[5].cut = True
            elif mode == "faces":
                frames[5].faces = [(.1, .2, .22, .24), (.6, .2, .22, .24)]
            elif mode == "cross":
                for f in frames[5:]:
                    f.hands = [hand(620), hand(100, label="Right")]
            else:
                for j, f in enumerate(frames):
                    f.hands = [hand(130 + j * 12), hand(220 + j * 30, label="Right")]
            with self.subTest(case=mode):
                self.assertFalse(plan(frames)["events"])

    def test_page_requires_sustained_open_palm_and_viewing_time(self):
        for tail in (wave(900), wave(3300, 1), wave(3300, speed=6),
                     wave(3300, steps=4, speed=55), wave(5100)):
            self.assertEqual(len(plan(pull() + tail)["events"]), 1)
        forward = wave(2400)
        events = plan(pull() + forward)["events"]
        self.assertEqual([c["gesture"] for c in events], ["reveal", "swipe_next"])
        self.assertEqual(events[0]["end_ms"], events[1]["start_ms"])
        self.assertEqual((events[1]["target_moment_id"], events[1]["style"]), (2, "bud"))
        self.assertEqual(len(plan(pull() + forward, items=ITEMS[:1])["events"]), 1)
        reverse = wave(5700, 1)
        events = plan(pull() + forward + reverse, duration=9900)["events"]
        self.assertEqual([c["target_moment_id"] for c in events], [1, 2, 1])
        self.assertEqual(events[-1]["gesture"], "swipe_prev")

    def test_late_pull_and_cut_after_a_pull(self):
        late = plan(pull(), duration=1500)
        self.assertIn("剩余", late["notice"])
        self.assertEqual(late["events"], [])
        cut = Frame(3000, [], [], cut=True)
        sequence = plan(pull() + [cut] + wave(4000))
        self.assertEqual(len(sequence["events"]), 1)
        self.assertEqual(sequence["events"][0]["end_ms"], cut.ms)

    def test_subclip_boundary_ignores_decoder_preroll_and_tail(self):
        # A frame before the requested cut can be returned by a keyframe seek.
        film = plan(pull(start=-67), duration=240)
        self.assertFalse(film["events"])
        self.assertTrue(all(0 <= t < 240 for t, *_ in film["tips"]))
        self.assertEqual(film["suggestions"][0]["end_ms"], 240)
        for duration in (300, 305, 550, 999, 2099, 3100, 9999):
            result = plan(pull(), duration=duration)
            for event in (result["events"] + result["suggestions"]):
                self.assertTrue(0 <= event["start_ms"] < event["end_ms"] <= duration)
                self.assertGreaterEqual(event["end_ms"] - event["start_ms"], 300)

    def test_cut_does_not_join_strokes_and_missed_sample_holds_progress(self):
        tracks = [Frame(k * 67, [hand(240)], [], cut=k == 4) for k in range(10)]
        ms = [t for t, x, y in plan(tracks)["tips"]]
        self.assertGreater(min(t for t in ms if t >= 268) - max(t for t in ms if t < 268), 145)
        frames = pull()
        frames[5].hands = []
        movement, = plan(frames)["pulls"]
        self.assertAlmostEqual(amount(movement["progress"], frames[4].ms),
                               amount(movement["progress"], frames[5].ms), delta=.01)

    def test_realistic_reach_and_return_keep_one_readable_image(self):
        # Layout follows the proposed five-second shot. These observations are
        # made up, not recovery of a hand hidden behind an existing photo.
        opening = [Frame(i * 67, [hand(320 - 34 * i, kind="point")], []) for i in range(10)]
        approach = pull([190, 130, 84, 60, 58, 57, 65, 110, 210, 310, 430, 510],
                        "point", start=1300)
        returning = [Frame(2700 + 67 * k, [hand(65 + k * 20, 632, kind="point")], [])
                     for k in range(15)]
        m = plan(opening + approach + returning, duration=5067)
        card, = m["events"]
        motion, = m["pulls"]
        self.assertGreaterEqual(card["start_ms"], 1600)
        self.assertGreater(card["x"] + .5 * card["w"], .5)
        self.assertGreaterEqual(card["end_ms"] - motion["progress"][-1][0] - 760, 1200)
        self.assertGreater(pose(card, motion, 5000).seal, .95)

    def test_no_selected_memories_and_absent_model(self):
        film = plan(pull(), items=[])
        self.assertEqual((film["events"], film["pulls"], film["suggestions"]), ([], [], []))
        self.assertEqual(len(film["tips"]), 18)
        manual = plan(pull(), auto=False)
        self.assertEqual((manual["tips"], manual["suggestions"], manual["pulls"]), ([], [], []))
        unavailable = plan([], notices=["未配置手部模型，已改用时间点"])
        self.assertEqual(unavailable["notice"], "未配置手部模型")
        self.assertFalse(unavailable["events"])
        self.assertTrue(unavailable["suggestions"])


class RestingPose(TestCase):
    def test_protects_face_and_next_hand_path(self):
        face = (.51, .55, .32, .24)
        baseline = place(CLIP, .75, [], (.5, .47))
        self.assertAlmostEqual(baseline[0] + baseline[2] / 2, .69, delta=.01)
        affected = [Frame(i * 67, [hand(440 + 10 * i, 800)], [face]) for i in range(16)]
        moved = place(CLIP, .75, affected, (.5, .47))
        self.assertLess(overlap(moved, face), .01)
        self.assertLess(moved[0] + moved[2] / 2, .5)
        self.assertEqual(moved, place(CLIP, .75, affected, (.5, .47)))

    def test_avoids_clutter_and_keeps_pixels_local(self):
        grid = [[((x + y) % 2) * 255 if x >= 6 else 120 for x in range(12)] for y in range(16)]
        frames = [Frame(0, [], [], luma=grid)]
        pos = place(CLIP, .75, frames, None)
        self.assertLess(pos[0] + pos[2] / 2, .5)
        self.assertNotIn("luma", json.dumps(plan(frames)))
        for w, h in ((640, 800), (1280, 720), (160, 1200), (1200, 160)):
            for aspect in (.4, .75, 1.35, 2.5):
                x, y, width, height = place(SimpleNamespace(width=w, height=h), aspect, [], None)
                self.assertTrue(.08 <= min(width, height) and 0 < x < x + width < 1)
                self.assertTrue(0 < y < y + height < 1)
