"""Exercise the phone build's backend in a disposable, loopback-only instance."""

import os
import time
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

from test_api import HttpTestCase


class BetaTest(HttpTestCase):
    def start(self, mode="beta"):
        with patch.dict(os.environ, ILOVEYOU_GESTURE_DEMO="1", MEIJIAN_LOCAL_AI="1"):
            super().start(mode)

    def test_registration_and_private_garden(self):
        for path in ("/docs", "/redoc", "/openapi.json"):
            with self.assertRaises(HTTPError) as exc:
                urlopen(self.base + path, timeout=3)
            with exc.exception as response:
                self.assertEqual(response.code, 404)

        for name, password in (("雨", "7" * 7), ("雨", " " * 8),
                               ("雨", "9" * 129), ("花" * 33, "8" * 8)):
            error = self.call("auth/register", {"username": name, "password": password}, status=422)
            self.assertNotIn(password, error["detail"])
        form = {"username": "  " + "🌺" * 32 + "  ", "password": "花" * 8}
        first = self.call("auth/register", form, status=201)
        self.assertEqual(first["user"]["username"], form["username"].strip())
        token = first["token"]
        self.assertEqual(self.call("relationships", token=token)["items"], [])
        rid = self.call("relationships", {"display_name": "月"}, token)["id"]
        self.call(f"moments/{rid}", {"kind": "daily", "text": "清晨", "client_id": "a"}, token)
        self.call("auth/logout", {}, token, 204)
        self.call(f"garden/{rid}", token=token, status=401)
        token = self.call("auth/login", form)["token"]
        self.assertEqual(self.call(f"garden/{rid}", token=token)["moments"][0]["text"], "清晨")
        self.assertEqual(self.call(f"relationships/{rid}/portraits", token=token)["mode"], "disabled")
        self.call(f"film/{rid}", {}, token, 404)
        self.assertFalse(self.call("chat", token=token)["configured"])
        for path, label in [("chat", "规则陪伴"), ("polish", "规则润色"), ("photo-style", "规则匹配")]:
            reply = self.call(path, {"text": "你好", "kind": "daily"}, token)
            self.assertEqual(reply["source"], label)

    def test_demo_portraits_and_ownership(self):
        token = self.call("demo", {})["token"]
        other = self.call("demo", {})["token"]
        rid = self.call("relationships", token=token)["items"][0]["id"]
        self.assertTrue(self.call(f"profile-extras/{rid}", token=token)["tags"])
        moments = self.call(f"garden/{rid}", token=token)["moments"]
        self.assertTrue(any("指尖开梅" in m["text"] and m["media_type"] == "video" for m in moments))
        photo = next(m for m in moments if m["media_type"] == "image")
        path = f"relationships/{rid}/portraits"
        self.assertEqual(self.call(path, token=token)["mode"], "sample")
        body = dict(client_id=str(uuid4()), moment_id=photo["id"], media_id=photo["media_id"],
                    captured_on="2026", frame={"rotation": 90, "left": .25})
        self.call(path, body, status=401)
        self.call(path, body, other, 404)
        task = self.call(path, body, token, 202)
        self.assertEqual(self.call(path, body, token, 202)["id"], task["id"])
        detail = path + "/" + task["id"]
        deadline = time.monotonic() + 15
        while task["state"] in ("queued", "processing") and time.monotonic() < deadline:
            time.sleep(.2)
            task = self.call(detail, token=token)
        self.assertEqual(task["state"], "preview")
        self.assertEqual(self.call(detail + "/save", {}, token)["state"], "saved")
        for asset, magic in (("/model", b"glTF"), ("/cover", b"\xff\xd8")):
            self.call(detail + asset, token=other, status=404)
            request = Request(self.base + "/api/v1/" + detail + asset,
                              headers={"Authorization": "Bearer " + token})
            with urlopen(request, timeout=5) as reply:
                self.assertIn("no-store", reply.headers["Cache-Control"])
                self.assertTrue(reply.read().startswith(magic))
        self.call(f"moments/{photo['id']}/delete", {}, token)
        self.call(detail + "/model", token=token, status=404)
        self.assertEqual(self.call(path, token=token)["items"], [])


class LowSpaceTest(HttpTestCase):
    def start(self, mode="beta"):
        with patch.dict(os.environ, MEIJIAN_MIN_FREE_BYTES=str(2**62)):
            super().start(mode)

    def test_incomplete_demo_rolls_back(self):
        self.call("demo", {}, status=503)
        self.assertEqual(self.db.execute("SELECT count(*) FROM users").fetchone()[0], 0)
        self.assertFalse(list(self.path.parent.rglob("*.asset")))
