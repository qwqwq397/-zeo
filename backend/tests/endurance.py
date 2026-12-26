"""Run from backend/, e.g. .venv/bin/python -u tests/endurance.py 270 180.

Arguments set duration in minutes and sampling interval in seconds. Isolated SQLite
database and loopback server. No personal accounts, cloud requests or model needed.
"""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
import json
import os
import subprocess
import sys
import time
import unittest

from test_garden import GardenTest


class Overnight(GardenTest):
    def runTest(self):
        a, b = self.left, self.right
        invite = self.call(f"link/{a}/invite", {}, self.alice)
        self.call(f"link/{b}/join", invite, self.bob)
        pair = self.call(f"link/{a}", token=self.alice)["pair_id"]
        other = self.call("relationships", {"display_name": "未来的我", "kind": "ideal_self"}, self.alice)["id"]
        clip = (os.path.join(os.path.dirname(__file__), "..", "demo.mp4"))
        with open(clip, "rb") as file:
            movie = file.read()
        fid = json.loads(self.binary(self.alice, body=movie, mime="video/mp4"))["id"]
        self.call(f"moments/{a}", {"media_id": fid, "kind": "sweet", "client_id": "video"}, self.alice)
        start = time.monotonic()
        rounds = max(1, int(minutes * 60 / interval) + 1)
        for i in range(rounds):
            time.sleep(max(0., start + i * interval - time.monotonic()))
            then = time.monotonic()
            self.assertIsNone(self.proc.poll())
            self.assertFalse(self.call(f"garden/{other}", token=self.alice)["moments"])
            self.call(f"garden/{a}", token=self.bob, status=404)
            self.binary(self.bob, fid, status=404)
            pos = (i * 59023) % (len(movie) - 4096)
            self.assertEqual(movie[pos:pos + 4096], self.binary(self.alice, fid,
                byte_range=f"bytes={pos}-{pos+4095}", status=206))
            row = {"text": f"第 {i} 天，我觉得没听清。", "kind": "conflict", "client_id": f"test-{i}"}
            with ThreadPoolExecutor(3) as pool:
                ids = list(pool.map(lambda _: self.call(f"moments/{a}", row, self.alice)["id"], range(3)))
            self.assertEqual(len(set(ids)), 1)
            self.assertEqual(self.garden()["tree"]["moss"], 1)
            self.call(f"moments/{ids[0]}/repair", {"repair": "我们约好明天一起散步。"}, self.alice)
            self.call(f"water/{a}", {}, self.alice)
            self.call(f"link/{b}/message", {"text": f"第 {i} 次浇水。", "pair_id": pair}, self.bob)
            self.assertTrue(self.call(f"link/{a}", token=self.alice)["items"][-1]["text"].startswith(f"第 {i} "))
            current = self.garden()
            self.assertEqual(len(current["moments"]), i + 2)
            self.assertEqual(current["tree"]["moss"], 0)
            self.assertEqual(current["tree"]["waters"], 1)
            self.assertEqual(self.call(f"garden/{b}", token=self.bob)["tree"]["waters"], 1)
            self.assertEqual(self.db.execute("PRAGMA quick_check").fetchone()[0], "ok")
            rss = int(subprocess.check_output(["ps", "-o", "rss=", "-p", str(self.proc.pid)]))
            print(f"{datetime.now():%m-%d %H:%M:%S}  {i+1}/{rounds}  {time.monotonic()-then:.3f}s  {rss} KiB", flush=True)
        print(f"PASS  {rounds} cycles / {time.monotonic() - start:.1f}s")


if __name__ == "__main__":
    os.environ["MEIJIAN_LOCAL_AI"] = "0"
    minutes = float(sys.argv[1]) if len(sys.argv) > 1 else 1
    interval = max(1., float(sys.argv[2])) if len(sys.argv) > 2 else 5.
    result = unittest.TextTestRunner().run(Overnight("runTest"))
    sys.exit(0 if result.wasSuccessful() else 1)
