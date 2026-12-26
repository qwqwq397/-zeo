import json
import os
import socket
import sqlite3
import subprocess
import sys
import tempfile
import time
import unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


class HttpTestCase(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.path = Path(tmp.name) / "accounts.sqlite3"
        self.db = sqlite3.connect(self.path)
        self.addCleanup(self.db.close)
        self.start()

    def start(self, mode="development"):
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        self.base = f"http://127.0.0.1:{port}"
        proc = subprocess.Popen(
            [sys.executable, "-m", "uvicorn", "app.main:app", "--port", str(port),
             "--host", "127.0.0.1", "--log-level", "warning"],
            env=dict(os.environ, ILOVEYOU_DB=str(self.path), ILOVEYOU_ENV=mode,
                     DEEPSEEK_API_KEY=""),
        )
        self.proc = proc
        self.addCleanup(proc.wait, timeout=10)
        self.addCleanup(proc.terminate)
        for _ in range(150):
            if proc.poll() is not None:
                self.fail("API startup failed")
            try:
                with urlopen(self.base + "/health", timeout=2) as res:
                    self.assertEqual(json.load(res), {"status": "ok"})
                    return
            except URLError:
                time.sleep(.1)
        self.fail("API startup timed out")

    def call(self, endpoint, data=None, token=None, status=200):
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        body = json.dumps(data).encode() if data is not None else None
        req = Request(self.base + "/api/v1/" + endpoint, data=body, headers=headers)
        try:
            response = urlopen(req, timeout=10)
        except HTTPError as e:
            response = e
        with response:
            if status is None:
                return response.status
            self.assertEqual(response.status, status)
            return json.loads(response.read() or b"null")


class AccountsTest(HttpTestCase):
    def test_validation_and_concurrent_registration(self):
        for item in [{}, {"username": "  ", "password": "1"}, {"username": "甲", "password": ""}]:
            self.call("auth/register", item, status=422)
        form = {"username": "  小雨 ", "password": " secret-with-spaces "}
        with ThreadPoolExecutor(4) as pool:
            results = list(pool.map(lambda _: self.call("auth/register", form, status=None), range(4)))
        self.assertEqual(sorted(results), [201, 409, 409, 409])
        self.call("auth/register", dict(form, username="小雨"), status=409)
        rows = self.db.execute("SELECT username,password_hash FROM users").fetchall()
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0][0], "小雨")
        self.assertTrue(rows[0][1].startswith("$argon2id$"))
        self.assertNotIn(form["password"].encode(), self.path.read_bytes())
        self.assertEqual(self.db.execute("SELECT count(*) FROM sessions").fetchone()[0], 1)
        self.assertEqual(self.db.execute("SELECT count(*) FROM relationships").fetchone()[0], 2)

    def test_restart_and_revocation(self):
        form = {"username": "小雨", "password": " 1 "}
        original = self.call("auth/register", form, status=201)
        self.assertNotIn(original["token"].encode(), self.path.read_bytes())
        self.proc.terminate()
        self.proc.wait(timeout=10)
        self.start()
        self.call("auth/login", dict(form, password="1"), status=401)
        self.call("auth/login", dict(form, username="不存在"), status=401)
        session = self.call("auth/login", form)
        self.assertEqual(self.call("auth/me", token=session["token"]), original["user"])
        self.call("auth/logout", {}, session["token"], 204)
        for endpoint in ("auth/me", "relationships"):
            self.call(endpoint, token=session["token"], status=401)
            self.call(endpoint, status=401)
            self.call(endpoint, token=original["token"])
        self.db.execute("UPDATE sessions SET expires_at='2000-01-01 00:00:00'")
        self.db.commit()
        self.call("auth/me", token=original["token"], status=401)

    def test_ownership_and_empty_list(self):
        ids = set()
        for name in ("A", "a"):
            account = self.call("auth/register", {"username": name, "password": "1"}, status=201)
            items = self.call("relationships", token=account["token"])["items"]
            self.assertEqual([i["display_name"] for i in items], ["小林", "理想中的自己"])
            for item in items:
                owner, = self.db.execute("SELECT owner_id FROM relationships WHERE id=?",
                                         (item["id"],)).fetchone()
                self.assertEqual(owner, account["user"]["id"])
                ids.add(item["id"])
        self.assertEqual(len(ids), 4)
        self.proc.terminate()
        self.proc.wait(timeout=10)
        self.start(mode="production")
        account = self.call("auth/register", {"username": "空", "password": "1"}, status=201)
        self.assertEqual(self.call("relationships", token=account["token"]), {"items": []})
