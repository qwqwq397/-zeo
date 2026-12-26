"""No network or real account data. Exercise the API and queue against the same local DB."""

import os
import tempfile
import unittest
from datetime import timedelta
from pathlib import Path
from threading import Event
from unittest.mock import patch
from uuid import uuid4

from fastapi import HTTPException, Response
from PIL import Image
from sqlalchemy import create_engine
from sqlalchemy.orm import Session

from app.db.database import Base, LoginSession, Relationship, User, utc_now
from app.db.garden import Media, Moment
from app.modules.portraits import archive, cloud_worker, router, tencent


class PortraitBillingTest(unittest.TestCase):
    def setUp(self):
        self.engine = create_engine("sqlite://")
        self.addCleanup(self.engine.dispose)
        Base.metadata.create_all(self.engine)
        folder = Path(self.enterContext(tempfile.TemporaryDirectory()))
        Image.new("RGB", (160, 160), "blue").save(folder / "fixture.jpg")
        for module in (archive, router):
            self.enterContext(patch.object(module, "MEDIA_DIR", folder))
        self.enterContext(patch.multiple(archive, BETA=True, DEMO_ENABLED=True))
        self.enterContext(patch.multiple(cloud_worker, BETA=True, engine=self.engine, MODELS=folder))
        self.enterContext(patch.dict(os.environ, MEIJIAN_MIN_FREE_BYTES="0",
                                     MEIJIAN_PORTRAIT_PAID_CONTINUATION="1"))
        self.submit = self.enterContext(patch.object(tencent, "submit", return_value="fixture-id"))
        self.query = self.enterContext(patch.object(tencent, "query", return_value=None))
        now = utc_now()
        with Session(self.engine) as db:
            db.add_all([
                User(id=1, username="fixture", password_hash="unused"),
                LoginSession(id=1, user_id=1, token_hash="fixture", expires_at=now + timedelta(hours=1)),
                Relationship(id=1, owner_id=1, kind="other", display_name="demo"),
                Media(id=1, owner_id=1, filename="fixture.jpg", mime="image/jpeg"),
                Moment(id=1, relationship_id=1, media_id=1, media_type="image",
                       client_id="fixture", text="example", kind="sweet"),
                archive.SharedGenerator(id=1, max_attempts=1, heartbeat=now,
                                        expires_at=now + timedelta(hours=1)),
                archive.PaidContinuation(id=1, heartbeat=now),
            ])
            db.commit()

    def timeline(self):
        with Session(self.engine) as db:
            return router.timeline(1, Response(), db, db.get(LoginSession, 1))

    def post(self, consent, request=None):
        body = router.Selection(moment_id=1, media_id=1, client_id=request or uuid4(),
                                frame={}, captured_on="", consent=consent)
        with Session(self.engine) as db:
            return router.start(1, body, db, db.get(LoginSession, 1))

    def step(self):
        cloud_worker.step(None, 1, "unused", Event(), {})

    def test_worker_only_advertises_paid_while_explicitly_enabled(self):
        states = []

        def check(*args):
            states.append(self.timeline()["paid_continuation"])
            return 0

        with (patch.object(cloud_worker, "ROOT", cloud_worker.MODELS),
              patch.object(cloud_worker.signal, "signal"),
              patch.object(cloud_worker, "step", side_effect=check)):
            for value in ("1", "0"):
                os.environ["MEIJIAN_PORTRAIT_PAID_CONTINUATION"] = value
                active = iter((True, False))
                cloud_worker.run(None, 1, "unused", lambda: next(active),
                                 free_until=utc_now() + timedelta(days=1))
                self.assertFalse(self.timeline()["paid_continuation"])
        self.assertEqual(states, [True, False])

    def test_free_only_default_and_stale_opt_in(self):
        os.environ.pop("MEIJIAN_PORTRAIT_PAID_CONTINUATION")
        with Session(self.engine) as db:
            db.get(archive.SharedGenerator, 1).heartbeat = utc_now() - timedelta(seconds=1)
            db.commit()
        self.assertFalse(self.timeline()["paid_continuation"])
        with self.assertRaises(HTTPException) as error:
            self.post(archive.PAID_CONSENT)
        self.assertEqual(error.exception.status_code, 409)
        self.post(archive.CONSENT)
        self.step()
        self.submit.assert_called_once()
        with Session(self.engine) as db:
            db.query(archive.Take).update({"state": "failed"})
            db.commit()
        with self.assertRaises(HTTPException) as error:
            self.post(archive.CONSENT)
        self.assertEqual(error.exception.status_code, 429)

    def test_paid_notice_required_even_when_free_estimate_positive(self):
        self.assertTrue(self.timeline()["paid_continuation"])
        self.assertEqual(self.timeline()["remaining"], 1)
        with self.assertRaises(HTTPException) as error:
            self.post(archive.CONSENT)
        self.assertEqual(error.exception.status_code, 409)
        self.step()
        self.submit.assert_not_called()

    def test_expiry_and_provider_refusal_allow_new_confirmation_only(self):
        with Session(self.engine) as db:
            db.get(archive.SharedGenerator, 1).expires_at = utc_now() - timedelta(days=1)
            db.commit()
        self.assertEqual(self.timeline()["remaining"], 0)
        self.submit.side_effect = [tencent.QuotaExhausted("quota"), "second"]
        request = uuid4()
        first = self.post(archive.PAID_CONSENT, request)
        self.step()
        failed = self.post(archive.PAID_CONSENT, request)
        self.assertEqual(first["id"], failed["id"])
        self.assertEqual(failed["state"], "failed")
        self.assertIn("计费", failed["error"])
        self.step()
        self.submit.assert_called_once()
        self.assertTrue(self.timeline()["paid_continuation"])
        with Session(self.engine) as db:
            router.discard(1, first["id"], db, db.get(LoginSession, 1))
        self.post(archive.PAID_CONSENT)
        self.step()
        self.step()
        self.assertEqual(self.submit.call_count, 2)
        self.query.assert_called_once_with("unused", "second")

    def test_queued_legacy_consent_cannot_be_upgraded(self):
        with Session(self.engine) as db:
            db.delete(db.get(archive.PaidContinuation, 1))
            db.commit()
        self.post(archive.CONSENT)
        with Session(self.engine) as db:
            db.add(archive.PaidContinuation(id=1, heartbeat=db.get(archive.SharedGenerator, 1).heartbeat))
            db.commit()
        self.step()
        self.submit.assert_not_called()
        self.assertEqual(self.timeline()["remaining"], 1)

    def test_sample_and_stopped_service(self):
        with Session(self.engine) as db:
            db.get(archive.SharedGenerator, 1).heartbeat = None
            db.commit()
        self.assertEqual(self.timeline()["mode"], "disabled")
        self.assertFalse(self.timeline()["paid_continuation"])
        with Session(self.engine) as db:
            db.get(archive.SharedGenerator, 1).heartbeat = db.get(archive.PaidContinuation, 1).heartbeat
            db.add(archive.SampleGarden(user_id=1))
            db.commit()
        self.assertFalse(self.timeline()["paid_continuation"])
        with self.assertRaises(HTTPException):
            self.post(archive.PAID_CONSENT)
        self.assertTrue(self.post(None)["sample"])
        self.step()
        self.submit.assert_not_called()
