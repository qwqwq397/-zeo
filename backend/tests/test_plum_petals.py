"""V2 flower motion on transparent test surfaces, using no photos or detector."""
from importlib.util import find_spec
from unittest import TestCase, skipUnless


@skipUnless(find_spec("skia") and find_spec("numpy"), "run with the plum media interpreter")
class PetalTests(TestCase):
    def setUp(self):
        import skia
        from app.modules.moments.plum_engine.petals import Petals

        self.Surface = skia.Surface
        self.Petals = Petals
        self.stroke = [(i*67, .72 - .058*i, .42) for i in range(8)]
        self.pull = dict(start_ms=1500, origin=[.5, .48],
                         progress=[[1500, 0], [1700, .48], [2050, .48], [2250, 1]])

    def frame(self, plan, time, width=360, height=640, event=None):
        surface = self.Surface(width, height)
        c = surface.getCanvas()
        c.clear(0)
        plan.draw(c, time, event)
        self.assertEqual(c.getSaveCount(), 1)
        return surface.makeImageSnapshot().toarray()

    def test_idle_hand_does_not_replant_and_an_isolated_detection_does_not_bloom(self):
        for samples in ([], [(0, .5, .5)], [(0, .5, .5), (66, .501, .502)]):
            p = self.Petals(360, 640, samples, [])
            self.assertFalse(p.sprays)
            self.assertFalse(self.frame(p, 440).any())
        still = [(i*67, .50+.004*(i%3), .61) for i in range(72)]
        p = self.Petals(360, 640, still, [])
        self.assertEqual(len(p.sprays), 1)
        self.assertGreater(self.frame(p, 650)[:, :, 3].sum(), self.frame(p, 2200)[:, :, 3].sum())

    def test_no_jump_between_hands_or_across_gaps(self):
        samples = [(0, .21, .5), (0, .78, .5), (67, .76, .5), (67, .22, .5),
                   (270, .23, .5), (337, .68, .5)]
        p = self.Petals(360, 640, samples, [])
        self.assertEqual([len(s) for s in p.lines], [2, 2, 1, 1])
        self.assertFalse(self.frame(p, 220).any())

    def test_seek_replays_both_stages_and_is_independent_of_resolution(self):
        points = self.stroke + [(1300+i*67, .5+d*(.06+.012*i), .48)
                                for i in range(16) for d in (-1, 1)]
        small = self.Petals(360, 640, points, [self.pull])
        large = self.Petals(720, 1280, points, [self.pull])
        self.assertEqual(small.sprays, large.sprays)
        self.assertEqual(len(small.sprays), 1)
        self.assertIsNotNone(small.pulls[0][-1])
        for t in (240, 735, 1333, 1600, 2050, 2280):
            shot = self.frame(small, t)
            self.assertTrue(shot.any())
            self.assertFalse(self.frame(small, 3200).any())
            self.assertEqual(shot.tobytes(), self.frame(small, t).tobytes())

    def test_bud_is_visually_distinct_from_open_seal_on_both_backgrounds(self):
        p = self.Petals(360, 640, [], [])
        for bg in (0xffefdfc9, 0xff172d30):
            s = self.Surface(120, 120)
            c = s.getCanvas()
            c.clear(bg)
            blank = s.makeImageSnapshot().toarray()
            p.seal(c, 60, 60, 40, 1, True)
            bud = s.makeImageSnapshot().toarray()
            c.clear(bg)
            p.seal(c, 60, 60, 40, 1, False)
            bloom = s.makeImageSnapshot().toarray()
            self.assertGreater((bud != blank).sum(), 1000)
            self.assertGreater((bloom != bud).sum(), 1000)

    def test_late_card_keeps_centre_clear_and_replays_after_seek(self):
        event = dict(x=.55, y=.53, w=.36, h=.25, style="bloom", gesture="reveal",
                     start_ms=23000, end_ms=30000)
        for width, height in [(360, 640), (640, 360), (360, 360)]:
            p = self.Petals(width, height, [], [])
            def image(ms, e=event):
                return self.frame(p, ms, width, height, e)
            self.assertFalse(image(23000).any())
            shot = image(29000)
            self.assertTrue(shot[:, :int(width*.22)].any())
            self.assertFalse(shot[:, int(width*.30):].any())
            self.assertFalse(image(30000).any())
            self.assertFalse(image(1999).any())
            self.assertEqual(shot.tobytes(), image(29000).tobytes())
            self.assertNotEqual(shot.tobytes(), image(29000, dict(event, style="bud")).tobytes())
            reflected = image(29000, dict(event, x=.1))
            self.assertTrue(reflected[:, int(width*.78):].any())
            self.assertFalse(reflected[:, :int(width*.7)].any())

    def test_page_turn_petal_spray_follows_swipe_and_settles(self):
        p = self.Petals(360, 640, [], [])
        event = dict(x=.56, y=.57, w=.35, h=.27, style="bloom", gesture="reveal",
                     start_ms=17000, end_ms=24000)
        def image(ms, gesture):
            return self.frame(p, ms, event=dict(event, gesture=gesture))
        for direction in ("swipe_next", "swipe_prev"):
            early = image(17400, direction)
            diff = (early != image(17400, "reveal")).any(axis=2)
            self.assertGreater(diff.sum(), 20)
            self.assertFalse(diff[:220].any())  # no moving particles near the eyes
            if direction == "swipe_next":
                self.assertFalse(diff[:, 180:].any())
            else:
                self.assertFalse(diff[:, :180].any())
            self.assertEqual(image(18900, direction).tobytes(), image(18900, "reveal").tobytes())
