"""Regression coverage for isolated gardens, media access and linked care."""

from concurrent.futures import ThreadPoolExecutor
from base64 import b64decode
import json
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from test_api import HttpTestCase


class GardenTest(HttpTestCase):
    def setUp(self):
        super().setUp()
        self.alice, self.left = self.account("小悸")
        self.bob, self.right = self.account("半糖")

    def account(self, name):
        token = self.call("auth/register", {"username": name, "password": "1"}, status=201)["token"]
        rid = self.call("relationships", token=token)["items"][0]["id"]
        return token, rid

    def garden(self):
        return self.call(f"garden/{self.left}", token=self.alice)

    def binary(self, token, mid=None, *, body=None, mime="image/jpeg", byte_range=None, status=200,
               rid=None, key=None):
        headers = {"Content-Type": mime, "Authorization": "Bearer " + token}
        if key:
            headers["Idempotency-Key"] = key
        if rid:
            headers["X-Relationship-Id"] = str(rid)
        if byte_range:
            headers["Range"] = byte_range
        url = f"{self.base}/api/v1/media"
        if mid:
            url += f"/{mid}"
        req = Request(url, body, headers=headers)
        try:
            result = urlopen(req, timeout=10)
        except HTTPError as error:
            result = error
        with result:
            self.assertEqual(result.status, status)
            # An early upload rejection can close the socket while the client
            # is still sending. Only successful media responses have a payload to test.
            return result.read() if status < 400 else b""

    def test_profiles_and_relationships(self):
        rid = self.left
        other = self.call("relationships", {"display_name": "小满", "kind": "other"}, self.alice)
        self.assertNotEqual(rid, other["id"])
        self.call("relationships", {"display_name": "   "}, self.alice, 422)
        self.call("relationships", {"display_name": "小满", "kind": "unknown"}, self.alice, 422)
        self.call(f"garden/{rid}", token=self.bob, status=404)
        self.call(f"profiles/{rid}", {"emoji": "🐰"}, self.bob, 404)
        self.call("profiles/0", {"emoji": "🐈", "strengths": ["耐心", "耐心", "敏锐"]}, self.alice)
        self.call(f"profiles/{rid}", {"outfit": "朱砂", "ideal": "去赏梅"}, self.alice)
        mine = self.garden()
        self.assertEqual(self.call("profiles/0", token=self.alice), mine["me"])
        self.assertEqual(self.call(f"profiles/{rid}", token=self.alice), mine["you"])
        self.call(f"profiles/{rid}", token=self.bob, status=404)
        self.assertEqual(mine["me"]["strengths"], ["耐心", "敏锐"])
        self.assertEqual(mine["you"]["ideal"], "去赏梅")
        self.assertGreater(mine["tree"]["care"], 0)
        second = self.call(f"garden/{other['id']}", token=self.alice)
        self.assertEqual(second["me"], mine["me"])
        self.assertEqual(second["you"]["ideal"], "")
        self.assertEqual(self.call(f"garden/{self.right}", token=self.bob)["me"]["emoji"], "")

    def test_publish_repair_and_delete(self):
        initial = self.garden()["tree"]
        note = {"kind": "conflict", "text": "没等到回复，我感觉有点难过。", "client_id": "draft-01"}
        endpoint = f"moments/{self.left}"
        self.call(endpoint, {"kind": "daily", "client_id": "empty"}, self.alice, 422)
        self.call(endpoint, note, self.bob, 404)
        with ThreadPoolExecutor(4) as pool:
            posts = list(pool.map(lambda _: self.call(endpoint, note, self.alice), range(4)))
        self.assertEqual(len(set(post["id"] for post in posts)), 1)
        mid = posts[0]["id"]
        self.call(endpoint, dict(note, text="另一件事"), self.alice, 409)
        open_issue = self.garden()
        self.assertEqual(len(open_issue["moments"]), 1)
        self.assertEqual(open_issue["tree"]["moss"], 1)
        self.assertGreater(open_issue["tree"]["care"], initial["care"])
        self.assertLess(open_issue["tree"]["intimacy"], initial["intimacy"])
        fix = {"repair": "我们约好忙完再说。"}
        self.call(f"moments/{mid}/repair", fix, self.bob, 404)
        self.call(f"moments/{mid}/repair", fix, self.alice)
        fixed = self.garden()["tree"]
        self.assertEqual(fixed["moss"], 0)
        self.assertGreater(fixed["intimacy"], initial["intimacy"])
        self.assertIn("和好如初", fixed["rewards"])
        self.call(f"moments/{mid}/repair", fix, self.alice)
        self.assertEqual(self.garden()["tree"], fixed)
        self.call(f"moments/{mid}/delete", {}, self.bob, 404)
        self.call(f"moments/{mid}/delete", {}, self.alice)
        self.call(f"moments/{mid}/delete", {}, self.alice)
        self.call(endpoint, note, self.alice, 409)
        self.assertEqual(self.garden()["tree"], initial)

    def test_media_access_and_video_range(self):
        self.binary(self.alice, body=b"not an image", status=415)
        invalid = b"\x00\x00\x00\x18ftypmp42" + bytes(range(255)) * 600
        self.binary(self.alice, body=invalid, mime="video/mp4", status=415)
        video = (Path(__file__).resolve().parents[1] / "demo.mp4").read_bytes()
        mid = json.loads(self.binary(self.alice, body=video, mime="video/mp4"))["id"]
        self.binary(self.bob, mid, status=404)
        self.binary(self.alice, mid, byte_range=f"bytes={len(video)}-", status=416)
        self.assertEqual(video, self.binary(self.alice, mid))
        self.assertEqual(video[2:12], self.binary(self.alice, mid, byte_range="bytes=2-11", status=206))
        self.assertEqual(video[-256:], self.binary(self.alice, mid, byte_range="bytes=-256", status=206))
        body = {"kind": "daily", "media_id": mid, "client_id": "clip", "effect": "cover=1345"}
        self.call(f"moments/{self.right}", body, self.bob, 404)
        post = self.call(f"moments/{self.left}", body, self.alice)
        self.assertEqual(post["media_type"], "video")
        self.call(f"moments/{self.left}", dict(body, client_id="same-file"), self.alice, 409)
        self.call(f"moments/{post['id']}/delete", {}, self.alice)
        self.binary(self.alice, mid, status=404)
        self.assertFalse(list(self.path.parent.rglob("*.asset")))

    def test_restarted_server_only_reclaims_old_unattached_media(self):
        photo = b64decode("iVBORw0KGgoAAAANSUhEUgAAAAMAAAACCAIAAAASFvFNAAAAFElEQVR4nGP836nFAAZMEIqBgQEAH5UBtmdtrqMAAAAASUVORK5CYII=")
        retained, lost, draft = [
            json.loads(self.binary(self.alice, body=photo, mime="image/png"))["id"]
            for _ in range(3)
        ]
        self.call(f"moments/{self.left}", {
            "kind": "sweet", "client_id": "with-photo", "media_id": retained
        }, self.alice)
        self.proc.terminate()
        self.proc.wait(timeout=10)
        self.db.execute("UPDATE media SET created_at='2000-01-01 00:00:00' WHERE id != ?", (draft,))
        self.db.commit()
        self.start()
        self.assertEqual(self.binary(self.alice, retained), photo)
        self.assertEqual(self.binary(self.alice, draft), photo)
        self.binary(self.alice, lost, status=404)
        self.assertEqual(len(list(self.path.parent.rglob("*.asset"))), 2)

    def test_scoped_upload_replay_expiry_and_deletion(self):
        photo = (Path(__file__).resolve().parents[1] / "demo.jpg").read_bytes()
        other = self.call("relationships", token=self.alice)["items"][1]["id"]
        params = dict(body=photo, rid=self.left, key="retry.1")
        self.binary(self.bob, **params, status=404)
        self.binary(self.alice, body=photo, key="only-key", status=422)
        self.binary(self.alice, body=photo, rid=other, status=422)
        self.binary(self.alice, body=photo[:500], mime="image/jpeg", status=415)
        self.binary(self.alice, body=photo, mime="image/png", status=415)
        self.assertFalse(list(self.path.parent.rglob("*.asset")))
        with ThreadPoolExecutor(3) as pool:
            replies = list(pool.map(lambda _: json.loads(self.binary(self.alice, **params)), range(3)))
        self.assertEqual(replies, [replies[0]] * 3)
        self.assertIn("expires_at", replies[0])
        self.assertEqual(len(list(self.path.parent.rglob("*.asset"))), 1)
        self.assertFalse(list(self.path.parent.rglob("*.part")))
        self.binary(self.alice, **dict(params, body=photo + b"extra"), status=409)
        mid = replies[0]["id"]
        second = json.loads(self.binary(self.alice, **dict(params, rid=other)))["id"]
        self.assertNotEqual(mid, second)
        body = {"kind": "sweet", "client_id": "photo", "media_id": mid}
        self.call(f"moments/{other}", body, self.alice, 404)
        entry = self.call(f"moments/{self.left}", body, self.alice)
        self.assertEqual(entry, self.call(f"moments/{self.left}", body, self.alice))
        self.call(f"moments/{entry['id']}/delete", {}, self.alice)
        self.binary(self.alice, **params, status=410)
        self.db.execute("UPDATE media_receipts SET expires_at='2000-01-01 00:00:00'")
        self.db.commit()
        self.binary(self.alice, second, status=404)
        self.call(f"moments/{other}", dict(body, media_id=second), self.alice, 410)
        self.assertEqual(len(list(self.path.parent.rglob("*.asset"))), 1)

    def test_read_only_detail_and_scoped_cursor(self):
        other = self.call("relationships", token=self.alice)["items"][1]["id"]
        entries = [self.call(f"moments/{self.left}", {
            "client_id": str(n), "kind": "sweet" if n % 2 else "conflict", "text": f"留白 {n}%"
        }, self.alice) for n in range(5)]
        path = f"relationships/{self.left}/moments"
        mid = entries[0]["id"]
        before = self.garden()["tree"]
        self.assertEqual(entries[0], self.call(f"{path}/{mid}", token=self.alice))
        self.assertEqual(before, self.garden()["tree"])
        self.call(f"{path}/{mid}", token=self.bob, status=404)
        self.call(f"relationships/{other}/moments/{mid}", token=self.alice, status=404)
        self.call(path, token=self.bob, status=404)
        self.call(path + "?cursor=malformed", token=self.alice, status=422)
        self.db.execute("UPDATE moments SET created_at='2026-12-25 16:00:00.001001'")
        self.db.commit()
        first = self.call(path + "?date=2026-12-26&limit=2", token=self.alice)
        self.assertEqual([row["id"] for row in first["items"]], [e["id"] for e in entries[-2:][::-1]])
        self.assertEqual(self.call(path + "?date=2026-12-25", token=self.alice)["items"], [])
        cursor = first["next_cursor"]
        self.call(f"relationships/{other}/moments?cursor={cursor}", token=self.alice, status=422)
        second = self.call(path + "?cursor=" + cursor, token=self.alice)
        self.assertEqual([row["id"] for row in second["items"]], [e["id"] for e in entries[-3::-1]])
        self.assertIsNone(second["next_cursor"])
        filtered = self.call(path + "?kind=sweet&q=1%25", token=self.alice)["items"]
        self.assertEqual([row["id"] for row in filtered], [entries[1]["id"]])
        self.call(f"moments/{mid}/delete", {}, self.alice)
        deleted = self.call(f"{path}/{mid}", token=self.alice, status=404)
        self.assertEqual(deleted["detail"], "这条点滴已不可用")
        self.assertEqual(len(self.call(path, token=self.alice)["items"]), 4)

    def test_pairing_shared_water_and_unlink(self):
        a = f"link/{self.left}"
        b = f"link/{self.right}"
        self.call(f"{a}/invite", {}, self.bob, 404)
        old = self.call(f"{a}/invite", {}, self.alice)
        code = self.call(f"{a}/invite", {}, self.alice)
        self.call(f"{a}/join", code, self.alice, 409)
        self.call(f"{b}/join", old, self.bob, 404)
        with ThreadPoolExecutor(2) as pool:
            results = list(pool.map(lambda _: self.call(f"{b}/join", code, self.bob, None), range(2)))
        self.assertEqual(sorted(results), [200, 404])
        pair = self.call(a, token=self.alice)
        self.assertEqual(pair["partner"], "半糖")
        msg = {"text": "想和你分享这朵小花", "pair_id": pair["pair_id"]}
        self.call(f"{a}/message", msg, self.alice)
        self.assertTrue(self.call(a, token=self.alice)["items"][0]["mine"])
        self.assertFalse(self.call(b, token=self.bob)["items"][0]["mine"])
        self.call(a, token=self.bob, status=404)
        self.call(f"water/{self.left}", {}, self.bob, 404)
        with ThreadPoolExecutor(4) as pool:
            list(pool.map(lambda _: self.call(f"water/{self.left}", {}, self.alice), range(4)))
        self.assertEqual(self.garden()["tree"]["waters"], 1)
        theirs = self.call(f"garden/{self.right}", token=self.bob)["tree"]
        self.assertEqual(theirs["waters"], 1)
        self.assertFalse(theirs["watered"])
        self.call(f"water/{self.right}", {}, self.bob)
        self.assertEqual(self.garden()["tree"]["waters"], 2)
        self.call(f"{a}/leave", {}, self.alice)
        self.assertEqual(self.call(b, token=self.bob)["items"], [])
        self.assertEqual(self.call(a, token=self.alice)["partner"], "")
        self.assertEqual(self.db.execute("SELECT count(*) FROM letters").fetchone()[0], 0)
        self.call(f"{b}/join", code, self.bob, 404)
        fresh = self.call(f"{a}/invite", {}, self.alice)
        self.call(f"{b}/join", fresh, self.bob)
        self.call(f"{a}/message", msg, self.alice, 409)
        self.call(f"{a}/leave", {"pair_id": pair["pair_id"]}, self.alice, 409)
        self.call(f"{a}/leave", {"pair_id": 0}, self.alice, 409)
        latest = self.call(a, token=self.alice)
        self.call(f"{a}/leave", {"pair_id": latest["pair_id"]}, self.alice)

    def test_agent_uses_account_not_relationship(self):
        self.assertFalse(self.call("chat", token=self.alice)["configured"])
        note = {"text": "等了一天都没回复", "kind": "conflict"}
        suggested = self.call("polish", note, self.alice)
        self.assertIn(note["text"], suggested["text"])
        self.assertEqual(suggested["source"], "本地润色")
        self.assertFalse(self.garden()["moments"])
        answer = self.call("chat", note, self.alice)
        self.assertEqual(answer["source"], "本地陪伴")
        self.call(f"garden/{self.left}", token=self.alice)
        history = self.call("chat", token=self.alice)["items"]
        self.assertEqual([item["text"] for item in history], [note["text"], answer["text"]])
        self.assertEqual(self.call("chat", token=self.bob)["items"], [])
        self.call("chat/clear", {}, self.alice)
        self.assertEqual(self.call("chat", token=self.alice)["items"], [])

    def test_invite_lifecycle_and_logout(self):
        a = f"link/{self.left}"
        b = f"link/{self.right}"
        revoked = self.call(f"{a}/invite", {}, self.alice)
        self.call(f"{a}/leave", {"pair_id": 0}, self.alice)
        self.call(f"{b}/join", revoked, self.bob, 404)
        expired = self.call(f"{a}/invite", {}, self.alice)
        self.db.execute("UPDATE invitations SET expires_at='2000-01-01 00:00:00'")
        self.db.commit()
        self.call(f"{b}/join", expired, self.bob, 404)
        valid = self.call(f"{a}/invite", {}, self.alice)
        stored = self.db.execute("SELECT code_hash FROM invitations").fetchone()[0]
        self.assertNotEqual(stored, valid["code"])
        self.assertNotIn(valid["code"], json.dumps(self.call(a, token=self.alice)))
        self.call("auth/logout", {}, self.alice, 204)
        self.call(f"{b}/join", valid, self.bob)
        self.call(f"{b}/join", valid, self.bob, 404)
        self.call(f"{b}/message", {"text": "一起看花"}, self.bob)
        for endpoint in [a, "profiles/0", "chat", f"garden/{self.left}"]:
            self.call(endpoint, token=self.alice, status=401)
        self.call(f"{a}/message", {"text": "不应投递"}, self.alice, 401)
        self.call(f"{a}/leave", {}, self.alice, 401)
        self.binary(self.alice, body=b"expired", status=401)
        signed_in = self.call("auth/login", {"username": "小悸", "password": "1"})
        letters = self.call(a, token=signed_in["token"])["items"]
        self.assertEqual([m["text"] for m in letters], ["一起看花"])

    def test_demo_data(self):
        first = self.call("demo", {})
        token = first["token"]
        self.assertNotEqual(token, self.call("demo", {})["token"])
        self.call("auth/login", {"username": first["user"]["username"], "password": "1"}, status=401)
        rid = self.call("relationships", token=token)["items"][0]["id"]
        data = self.call(f"garden/{rid}", token=token)
        self.assertEqual(data["tree"]["level"], 5)
        self.assertEqual(data["tree"]["moss"], 1)
        self.assertEqual(len(data["moments"]), 6)
        photo = Path(__file__).resolve().parents[1] / "demo.jpg"
        if photo.is_file():
            mid = data["moments"][0]["media_id"]
            self.assertEqual(photo.read_bytes(), self.binary(token, mid))
        video = photo.with_suffix(".mp4")
        if video.is_file():
            clip = data["moments"][2]
            self.assertEqual(clip["media_type"], "video")
            self.assertEqual(video.read_bytes(), self.binary(token, clip["media_id"]))
        self.proc.terminate()
        self.proc.wait(timeout=10)
        self.start("production")
        self.call("demo", {}, status=404)
