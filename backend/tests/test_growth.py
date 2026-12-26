"""Deterministic growth checks independent of authenticated HTTP routes."""
from datetime import datetime, timedelta
from types import SimpleNamespace
from unittest import TestCase

from app.modules.plants.growth import measure_tree, expresses_connection, profile_points

T0 = datetime(2026, 12, 25, 15, 59)


def entry(text, kind="sweet", day=0, repair="", media=None):
    return SimpleNamespace(text=text, kind=kind, created_at=T0 + timedelta(days=day),
                           repair=repair, media_id=media)


def tree(notes, **options):
    return measure_tree(options.get("me", {}), options.get("you", {}), notes,
                        options.get("waters", 0), False, options.get("linked", False))


class Growth(TestCase):
    def test_profiles_are_symmetric_and_bounded(self):
        rich = dict(bio="细节" * 50, ideal="理想" * 50, emoji="🌙", outfit="青",
                    strengths=list("耐心真诚"), growth=list("积极主动"))
        self.assertEqual(profile_points(rich), 16)
        self.assertEqual(tree([], me=rich), tree([], you=rich))
        self.assertEqual(tree([], me=rich, you=rich)["care"], 32)
        notes = [entry("谢谢你陪我，我感到很开心。" * 3, day=i, media=i+1) for i in range(12)]
        full = tree(notes, me=rich, you=rich, waters=100, linked=True)
        self.assertEqual((full["care"], full["intimacy"], full["level"]), (100, 100, 5))
        self.assertEqual((full["flowers"], full["leaves"]), (40, 72))

    def test_reflection_and_kind_have_different_meanings(self):
        short = tree([entry("下雨了")])
        thoughtful = tree([entry("下雨了，我感到很开心，因为你和我一起撑了一把伞。", media=1)])
        self.assertGreater(thoughtful["care"], short["care"])
        self.assertGreater(thoughtful["leaves"], short["leaves"])
        self.assertFalse(expresses_connection("他不愿意，也不理解我"))
        self.assertTrue(expresses_connection("他不理解我，但愿意听我讲"))
        knot = tree([entry("我觉得很难过", "conflict")])
        repaired = tree([entry("我觉得很难过", "conflict", repair="我们约好明天再聊。")])
        self.assertLess(knot["intimacy"], short["intimacy"])
        self.assertGreater(repaired["flowers"], knot["flowers"])
        self.assertEqual((knot["moss"], repaired["moss"]), (1, 0))

    def test_no_single_day_farming(self):
        a, b = entry("一起散步"), entry("一 起 散 步")
        self.assertEqual(tree([a]), tree([a, b]))
        many = [entry(f"第{i}朵花") for i in range(100)]
        self.assertEqual((tree(many)["care"], tree(many)["intimacy"]), (16, 56))
        self.assertLess(tree(many)["care"], tree([entry("一起玩", day=i) for i in range(10)])["care"])
        b.created_at += timedelta(minutes=1)
        self.assertGreater(tree([a, b])["care"], tree([a])["care"])

    def test_all_open_knots_remain_visible(self):
        notes = [entry(f"矛盾{i}", "conflict") for i in range(120)]
        current = tree(notes)
        self.assertEqual(current["moss"], 120)
        self.assertGreaterEqual(current["intimacy"], 0)
