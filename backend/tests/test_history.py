"""Regression tests for relationship-scoped replay of the current garden."""

from datetime import date, timedelta
import json

from test_api import HttpTestCase


class HistoryTest(HttpTestCase):
    def setUp(self):
        super().setUp()
        self.token, self.uid, self.rid = self.account("梨")
        self.endpoint = f"garden/{self.rid}"

    def account(self, name):
        user = self.call("auth/register", {"username": name, "password": "1"}, status=201)
        rid = self.call("relationships", token=user["token"])["items"][0]["id"]
        return user["token"], user["user"]["id"], rid

    def history(self):
        garden = self.call(self.endpoint, token=self.token)
        items = self.call(self.endpoint + "/history", token=self.token)["items"]
        self.assertEqual(items[-1]["tree"], garden["tree"])
        self.assertEqual(items[0]["date"], "")
        self.assertEqual(items[0]["title"], "初见")
        self.assertEqual(items[0]["tree"]["care"], 0)
        for item in items:
            self.assertEqual(set(item), {"date", "title", "text", "tree"})
            self.assertEqual(item["tree"].keys(), garden["tree"].keys())
            self.assertTrue(0 < len(item["text"]) <= 80)
        return items

    def note(self, text, client, kind="daily"):
        return self.call(f"moments/{self.rid}", {
            "text": text, "kind": kind, "client_id": client,
        }, self.token)["id"]

    def test_blank_profile_and_private_gardens(self):
        self.assertEqual(len(self.history()), 1)
        self.call("profiles/0", {}, self.token)
        self.assertEqual(len(self.history()), 1)
        self.call("profiles/0", {"emoji": "🌷"}, self.token)
        intro, profile = self.history()
        self.assertEqual(profile["date"], "")
        self.assertEqual(profile["tree"]["care"], 1)
        self.call(f"profiles/{self.rid}", {"bio": "一个人去旅行"}, self.token)
        first, both = self.history()
        self.assertEqual(first, intro)
        self.assertGreater(both["tree"]["care"], profile["tree"]["care"])
        self.note("只属于这里的心事", "1")
        other = self.call("relationships", token=self.token)["items"][1]["id"]
        separate = self.call(f"garden/{other}/history", token=self.token)["items"]
        self.assertEqual(separate, [intro, profile])
        self.call(self.endpoint + "/history", status=401)
        peer, _, _ = self.account("花")
        self.call(self.endpoint + "/history", token=peer, status=404)
        self.call("auth/logout", {}, self.token, status=204)
        self.call(self.endpoint + "/history", token=self.token, status=401)

    def test_beijing_days_repair_and_delete(self):
        first = self.note("不想再看见这条", "first", "conflict")
        second = self.note("春" * 200, "second")
        third = self.note("这是更早的点滴", "third")
        # Same UTC day, immediately before and after midnight in Beijing.
        self.db.executemany("UPDATE moments SET created_at=? WHERE id=?", [
            ("2025-12-31 15:59:59", first), ("2025-12-31 16:00:00", second),
            ("2025-12-31 14:00:00", third),
        ])
        self.db.commit()
        intro, before, after = self.history()
        self.assertEqual(before["date"], "2025.12.31")
        self.assertIn("2 条", before["title"])
        self.assertEqual(after["date"], "2026.01.01")
        self.assertEqual(after["tree"]["moss"], 1)
        self.assertEqual(after["text"], "春" * 79 + "…")
        self.call(f"moments/{first}/repair", {"repair": "把事情说开了。"}, self.token)
        repaired = self.history()
        self.assertEqual(repaired[1]["text"], "把事情说开了。")
        self.assertEqual(repaired[1]["tree"]["moss"], 0)
        self.assertIn("和好如初", repaired[1]["tree"]["rewards"])
        self.call(f"moments/{first}/delete", {}, self.token)
        deleted = self.history()
        self.assertNotIn("把事情说开了", json.dumps(deleted, ensure_ascii=False))
        self.assertEqual(deleted[1]["text"], "这是更早的点滴")
        self.call(f"moments/{third}/delete", {}, self.token)
        self.assertEqual([f["date"] for f in self.history()], ["", "2026.01.01"])

    def test_shared_watering_and_read_only_history(self):
        peer, _, their = self.account("雪")
        code = self.call(f"link/{self.rid}/invite", {}, self.token)
        self.call(f"link/{their}/join", code, peer)
        self.assertIn("双人花园", self.history()[0]["tree"]["rewards"])
        self.call(f"water/{their}", {}, peer)
        self.assertFalse(self.history()[-1]["tree"]["watered"])
        self.call(f"water/{self.rid}", {}, self.token)
        self.call(self.endpoint + "/history", token=peer, status=404)
        original = list(self.db.iterdump())
        intro, water = self.history()
        self.assertEqual(water["tree"]["waters"], 2)
        self.assertTrue(water["tree"]["watered"])
        self.assertIn("累计浇水 2 次", water["text"])
        self.assertEqual(list(self.db.iterdump()), original)

    def test_long_history_samples_first_last_and_counts_skipped_days(self):
        start = date(2024, 5, 1)
        self.call("profiles/0", {"emoji": "🌷"}, self.token)
        for i in range(19):
            day = start + timedelta(days=i)
            if i % 2:
                mid = self.note(f"第 {i} 天", f"daily-{i}", "conflict")
                self.db.execute("UPDATE moments SET created_at=? WHERE id=?", (f"{day} 02:00:00", mid))
            else:
                self.db.execute("INSERT INTO waters VALUES (?, ?, ?)", (self.rid, self.uid, str(day)))
            self.db.commit()
        frames = self.history()
        self.assertEqual(len(frames), 12)
        for i, frame in enumerate(frames[2:]):
            self.assertEqual(frame["date"], (start + timedelta(days=2*i)).strftime("%Y.%m.%d"))
            self.assertEqual(frame["tree"]["waters"], i + 1)
            self.assertEqual(frame["tree"]["moss"], i)
            self.assertFalse(frame["tree"]["watered"])
