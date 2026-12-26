"""Private film export, using only fictional sample data and temporary databases."""

from datetime import timedelta
import json
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from urllib.request import Request, urlopen

from fastapi import HTTPException
from sqlalchemy import create_engine
from sqlalchemy.orm import Session

from app.db.database import Base, LoginSession, Relationship, User, utc_now
from app.db.garden import Moment
from app.modules.moments import film
from test_api import HttpTestCase


class FilmTest(HttpTestCase):
    def setUp(self):
        super().setUp()
        self.token = self.call("demo", {})["token"]
        items = self.call("relationships", token=self.token)["items"]
        self.rid = items[0]["id"]
        self.other = items[1]["id"]
        self.endpoint = f"film/{self.rid}"
        notes = self.call(f"garden/{self.rid}", token=self.token)["moments"]
        self.ids = [note["id"] for note in notes]

    def test_rejects_unavailable_moments_before_render(self):
        selection = {"ids": self.ids[:1]}
        self.call(self.endpoint, selection, status=401)
        token = self.call("demo", {})["token"]
        self.call(self.endpoint, selection, token, 404)
        self.call(f"film/{self.other}", selection, self.token, 404)
        for bad in [[], self.ids, self.ids[:1] * 2, [0], [None], [2**63], ["1"]]:
            self.call(self.endpoint, {"ids": bad}, self.token, 422)
        self.call(self.endpoint, dict(selection, title="梅" * 25), self.token, 422)
        self.call(f"moments/{self.ids[0]}/delete", {}, self.token)
        self.call(self.endpoint, selection, self.token, 404)
        self.assertFalse(list(self.path.parent.rglob("film-*")))

    @unittest.skipUnless(sys.platform == "darwin", "Mac render engine")
    def test_mp4_with_demo_photo_video_and_text(self):
        # Video first, then a repaired conflict, a photo, and two text entries.
        data = {"ids": [self.ids[i] for i in (2, 4, 0, 3, 1)],
                "title": "吹过街巷的风 🌸", "captions": True}
        request = Request(self.base + "/api/v1/" + self.endpoint, json.dumps(data).encode(),
                          {"Content-Type": "application/json", "Authorization": "Bearer " + self.token})
        with urlopen(request, timeout=100) as response:
            self.assertEqual(response.headers.get_content_type(), "video/mp4")
            self.assertIn("no-store", response.headers["Cache-Control"])
            movie = response.read()
        self.assertEqual(movie[4:8], b"ftyp")
        meta = movie[movie.index(b"moov"):movie.index(b"mdat")]
        self.assertIn(b"avc1", meta)
        self.assertIn(b"vide", meta)
        self.assertNotIn(b"soun", meta)
        self.assertGreater(len(movie), 100_000)
        self.assertFalse(list(self.path.parent.rglob("film-*")))
        self.assertEqual(self.ids, [note["id"] for note in
                                   self.call(f"garden/{self.rid}", token=self.token)["moments"]])


class FilmSnapshotTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name)
        media = patch.object(film, "MEDIA_DIR", self.folder)
        media.start()
        self.addCleanup(media.stop)
        self.engine = create_engine("sqlite://")
        self.addCleanup(self.engine.dispose)
        Base.metadata.create_all(self.engine)
        self.db = Session(self.engine, expire_on_commit=False)
        self.addCleanup(self.db.close)
        self.session = LoginSession(id=1, user_id=1, token_hash="fake",
                                    expires_at=utc_now() + timedelta(hours=1))
        self.db.add_all([
            User(id=1, username="林", password_hash="fake"),
            self.session,
            Relationship(id=1, owner_id=1, display_name="梅", kind="other"),
            Moment(id=1, relationship_id=1, client_id="a", kind="conflict", text="第一条"),
            Moment(id=2, relationship_id=1, client_id="b", kind="daily", text="第二条"),
        ])
        self.db.commit()

    def test_export_rechecks_session_and_selection(self):
        for action, status in [("edit", 409), ("delete", 404), ("logout", 401)]:
            def interrupt(folder, data, sources):
                self.assertEqual([row.id for row, _ in sources], data.ids)
                (folder / "unfinished.mp4").write_bytes(b"temporary")
                with Session(self.engine) as other:
                    if action == "logout":
                        other.get(LoginSession, 1).revoked_at = utc_now()
                    elif action == "delete":
                        other.get(Moment, 2).deleted = True
                    else:
                        other.get(Moment, 1).repair = "约好散个步"
                    other.commit()
                return b"do not send"

            data = film.Film(ids=[2, 1] if action != "logout" else [1])
            with patch.object(film, "render", side_effect=interrupt):
                with self.assertRaises(HTTPException) as result:
                    film.reel(1, data, self.db, self.session)
            self.assertEqual(result.exception.status_code, status)
            self.db.rollback()
            self.assertFalse(list(self.folder.iterdir()))

    def test_captions_off_keeps_private_text_out_of_the_script(self):
        def capture(*args, **kwargs):
            data = json.loads(kwargs["input"])
            self.assertEqual([e["mood"] for e in data["entries"]], ["日常", "和解"])
            self.assertTrue(all(e["text"] == e["repair"] == "" for e in data["entries"]))
            (kwargs["cwd"] / "film.mp4").write_bytes(b"short")
            return type("Result", (), {"returncode": 0})

        self.db.get(Moment, 1).repair = "约好散个步"
        self.db.commit()
        with patch.object(film, "compiler_output", return_value="renderer"), \
                patch.object(film.subprocess, "run", side_effect=capture):
            response = film.reel(1, film.Film(ids=[2, 1], captions=False), self.db, self.session)
        self.assertEqual(response.body, b"short")
        self.assertFalse(list(self.folder.iterdir()))
