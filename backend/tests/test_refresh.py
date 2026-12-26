"""Rotation and revocation against disposable accounts on the loopback API."""

from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from uuid import uuid4

from fastapi import HTTPException
from fastapi.security import HTTPAuthorizationCredentials
from sqlalchemy import create_engine
from sqlalchemy.orm import Session

from app.modules.auth.router import current_session, resume_change
from test_api import HttpTestCase


class RefreshTest(HttpTestCase):
    credentials = {"username": "青梅", "password": "sample-only-1234"}

    def start(self, mode="beta"):
        super().start(mode)

    def register(self):
        return self.call("auth/register", dict(self.credentials, persistent=True), status=201)

    def login(self):
        return self.call("auth/login", dict(self.credentials, persistent=True))

    def refresh(self, grant, **kwargs):
        return self.call("auth/refresh", {"refresh_token": grant["refresh_token"]}, **kwargs)

    def lifetime(self, result, key, seconds):
        actual = datetime.fromisoformat(result[key]) - datetime.now(timezone.utc)
        self.assertAlmostEqual(actual.total_seconds(), seconds, delta=10)

    def test_compatibility_and_digest_storage(self):
        for grant in (self.call("auth/register", self.credentials, status=201),
                      self.call("demo", {"persistent": True}),
                      self.call("auth/login", dict(self.credentials, persistent=False))):
            self.assertEqual(set(grant), {"user", "token", "expires_at"})
            self.lifetime(grant, "expires_at", 86400)
            self.call("auth/refresh", {"refresh_token": grant["token"]}, status=401)
            self.call("auth/me", token=grant["token"])
        self.assertEqual(self.db.execute("SELECT count(*) FROM session_refresh").fetchone()[0], 0)
        grant = self.login()
        self.lifetime(grant, "expires_at", 7200)
        self.lifetime(grant, "refresh_expires_at", 30 * 86400)
        self.call("auth/me", token=grant["refresh_token"], status=401)
        self.call("auth/refresh", {"refresh_token": grant["token"]}, status=401)
        data = {"request_id": str(uuid4()), "refresh_token": grant["refresh_token"]}
        rotated = self.call("auth/refresh", data)
        storage = self.path.read_bytes()
        for secret in (grant["token"], grant["refresh_token"], rotated["token"],
                       rotated["refresh_token"], data["request_id"], self.credentials["password"]):
            self.assertFalse(secret.encode() in storage)

    def test_upgrade_from_database_without_grants(self):
        original = self.call("auth/register", self.credentials, status=201)
        self.proc.terminate()
        self.proc.wait(timeout=10)
        self.db.execute("DROP TABLE session_refresh")
        self.db.commit()
        self.start()
        self.assertEqual(self.call("auth/me", token=original["token"]), original["user"])
        self.refresh(self.login())

    def test_expired_access_can_rotate_and_preserves_session(self):
        old = self.register()
        sid = self.db.execute("SELECT id FROM sessions").fetchone()[0]
        self.db.execute("UPDATE session_refresh SET access_expires_at='2000-01-01'")
        self.db.execute("UPDATE sessions SET expires_at=datetime('now', '+1 day')")
        self.db.commit()
        self.call("auth/me", token=old["token"], status=401)
        new = self.refresh(old)
        self.assertEqual(new["user"], old["user"])
        self.assertEqual(self.db.execute("SELECT id FROM sessions").fetchall(), [(sid,)])
        self.lifetime(new, "expires_at", 7200)
        self.lifetime(new, "refresh_expires_at", 30 * 86400)
        self.refresh(old, status=401)
        self.call("auth/me", token=old["token"], status=401)
        self.call("auth/me", token=new["token"])
        self.db.execute("UPDATE sessions SET expires_at='2000-01-01'")
        self.db.commit()
        self.call("auth/me", token=new["token"], status=401)
        self.refresh(new, status=401)

    def test_exact_retry_handles_concurrency_and_restart(self):
        old = self.register()
        data = {"request_id": str(uuid4()), "refresh_token": old["refresh_token"]}
        with ThreadPoolExecutor(4) as pool:
            replies = list(pool.map(lambda _: self.call("auth/refresh", data), range(4)))
        self.assertTrue(all(reply == replies[0] for reply in replies))
        self.proc.terminate()
        self.proc.wait(timeout=10)
        self.start()
        self.assertTrue(self.call("auth/refresh", data) == replies[0])
        self.refresh(old, status=401)
        self.call("auth/refresh", dict(data, request_id=str(uuid4())), status=401)
        self.call("auth/revoke", dict(data, request_id=str(uuid4())), status=204)
        self.call("auth/me", token=replies[0]["token"])
        newest = self.refresh(replies[0])
        self.call("auth/refresh", data, status=401)
        self.call("auth/me", token=newest["token"])

    def test_competing_ids_only_one_wins(self):
        old = self.register()
        requests = [{"request_id": str(uuid4()), "refresh_token": old["refresh_token"]} for _ in range(4)]
        with ThreadPoolExecutor(4) as pool:
            codes = list(pool.map(lambda data: self.call("auth/refresh", data, status=None), requests))
        self.assertEqual(sorted(codes), [200, 401, 401, 401])
        winner = self.call("auth/refresh", requests[codes.index(200)])
        self.db.execute("UPDATE session_refresh SET retry_until='2000-01-01'")
        self.db.commit()
        self.call("auth/refresh", requests[codes.index(200)], status=401)
        self.call("auth/me", token=winner["token"])

    def test_revoke_current_and_interrupted_rotation_and_logout(self):
        first = self.register()
        second = self.login()
        third = self.login()
        data = {"request_id": str(uuid4()), "refresh_token": first["refresh_token"]}
        successor = self.call("auth/refresh", data)
        for _ in range(2):
            self.call("auth/revoke", data, status=204)
        self.call("auth/refresh", data, status=401)
        self.refresh(successor, status=401)
        self.call("auth/me", token=successor["token"], status=401)
        self.call("auth/logout", {}, second["token"], 204)
        self.refresh(second, status=401)
        self.call("auth/me", token=third["token"])
        self.db.execute("UPDATE session_refresh SET access_expires_at='2000-01-01'")
        self.db.commit()
        for _ in range(2):
            self.call("auth/revoke", {"refresh_token": third["refresh_token"]}, status=204)
        self.refresh(third, status=401)
        self.assertEqual(self.db.execute("SELECT count(*) FROM session_refresh").fetchone()[0], 0)

    def test_rollover_and_revoke_serialize(self):
        old = self.register()
        data = {"refresh_token": old["refresh_token"], "request_id": str(uuid4())}
        with ThreadPoolExecutor(2) as pool:
            rotate = pool.submit(self.call, "auth/refresh", data, status=None)
            revoke = pool.submit(self.call, "auth/revoke", data, status=None)
        self.assertIn(rotate.result(), (200, 401))
        self.assertEqual(revoke.result(), 204)
        self.call("auth/refresh", data, status=401)
        self.assertEqual(self.db.execute("SELECT count(*) FROM sessions WHERE revoked_at IS NULL").fetchone()[0], 0)

    def test_slow_work_rechecks_expiry_and_rotation(self):
        original = self.register()
        engine = create_engine("sqlite:///" + str(self.path), hide_parameters=True)
        self.addCleanup(engine.dispose)
        for action in ("rotate", "expire", "revoke"):
            with Session(engine) as db:
                auth = HTTPAuthorizationCredentials(scheme="Bearer", credentials=original["token"])
                session = current_session(db, auth)
                db.rollback()
                if action == "rotate":
                    original = self.refresh(original)
                elif action == "expire":
                    self.db.execute("UPDATE session_refresh SET access_expires_at='2000-01-01'")
                    self.db.commit()
                else:
                    self.call("auth/revoke", {"refresh_token": original["refresh_token"]}, status=204)
                with self.assertRaises(HTTPException) as caught:
                    resume_change(db, session)
                self.assertEqual(caught.exception.status_code, 401)
                db.rollback()
            if action == "expire":
                original = self.refresh(original)

    def test_bad_input_and_missing_grant_fail_closed(self):
        grant = self.register()
        data = {"refresh_token": grant["refresh_token"], "request_id": "malformed"}
        self.call("auth/refresh", {}, status=422)
        self.call("auth/revoke", data, status=422)
        error = self.call("auth/refresh", data, status=422)
        self.assertNotIn(grant["refresh_token"], str(error))
        self.call("auth/me", token=grant["token"])
        self.db.execute("DELETE FROM session_refresh")
        self.db.commit()
        self.call("auth/me", token=grant["token"], status=401)
        self.refresh(grant, status=401)
