"""Exercise upload boundaries without a network or the user's media store."""

from datetime import timedelta
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from fastapi import HTTPException, Request
from sqlalchemy import create_engine, select
from sqlalchemy.orm import Session

from app.db.database import Base, LoginSession, User, utc_now
from app.db.garden import Media
from app.modules.media import router
from app.modules.media.probe import check_size


def jpeg_at_limit():
    # Valid JPEG comment segments before the image payload, streamed in small chunks.
    original = (Path(__file__).resolve().parents[1] / "demo.jpg").read_bytes()
    yield original[:2]
    room = router.MAX_IMAGE_BYTES - len(original)
    while room:
        n = min(room, 65536)
        if 0 < room - n < 4:
            n -= 4
        yield b"\xff\xfe" + (n - 2).to_bytes(2, "big") + bytes(n - 4)
        room -= n
    yield original[2:]


def mp4_at_limit():
    # One legitimate MP4 free-space box. Keep memory bounded like a real upload.
    original = (Path(__file__).resolve().parents[1] / "demo-hand.mp4").read_bytes()
    yield original
    room = router.MAX_VIDEO_BYTES - len(original)
    yield room.to_bytes(4, "big") + b"free"
    block = bytes(1024**2)
    whole, tail = divmod(room - 8, len(block))
    for _ in range(whole):
        yield block
    yield block[:tail]


class UploadBoundary(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name)
        self.enterContext(patch.object(router, "MEDIA_DIR", self.folder))
        engine = create_engine("sqlite:///" + str(self.folder / "temp.db"))
        self.addCleanup(engine.dispose)
        Base.metadata.create_all(engine)
        self.db = self.enterContext(Session(engine, expire_on_commit=False))
        self.login = LoginSession(user_id=1, token_hash="test", expires_at=utc_now()+timedelta(hours=1))
        self.db.add_all([User(id=1, username="fixture", password_hash="none"), self.login])
        self.db.commit()

    def request(self, chunks, *, cancel=False, mime=b"image/jpeg", size=None):
        parts = iter(chunks)

        async def receive():
            data = next(parts, None)
            if data is None and cancel:
                return {"type": "http.disconnect"}
            return {"type": "http.request", "body": data or b"", "more_body": data is not None}

        headers = [(b"content-type", mime)]
        if size is not None:
            headers.append((b"content-length", str(size).encode("ascii")))
        scope = {"type": "http", "headers": headers}
        return router.upload(Request(scope, receive), self.db, self.login)

    async def test_exact_limit_is_valid(self):
        reply = await self.request(jpeg_at_limit())
        saved = self.db.get(Media, reply["id"])
        self.assertEqual((self.folder / saved.filename).stat().st_size, 48 * 1024**2)
        self.assertFalse(list(self.folder.glob("*.part")))

    async def test_video_limit_validates_both_announced_and_streamed_sizes(self):
        cap = 128 * 1024**2
        block = bytes(1024**2)
        for request in (
            self.request([], mime=b"video/mp4", size=cap + 1),
            self.request([block] * 128 + [b"0"], mime=b"video/mp4"),
            self.request([], mime=b"image/png", size=48 * 1024**2 + 1),
        ):
            with self.assertRaises(HTTPException) as error:
                await request
            self.assertEqual(error.exception.status_code, 413)
            self.assertFalse(list(self.folder.glob("*.part")))
            self.assertFalse(list(self.folder.glob("*.asset")))
        reply = await self.request(mp4_at_limit(), mime=b"video/mp4", size=cap)
        saved = self.db.get(Media, reply["id"])
        self.assertEqual((self.folder / saved.filename).stat().st_size, cap)
        self.assertEqual(saved.mime, "video/mp4")

    async def test_one_byte_over_and_disconnect_discard_staging(self):
        block = bytes(1024**2)
        for code, request in (
            (413, self.request([block] * 48 + [b"0"])),
            (400, self.request([block], cancel=True)),
        ):
            with self.assertRaises(HTTPException) as error:
                await request
            self.assertEqual(error.exception.status_code, code)
            self.assertFalse(list(self.folder.glob("*.part")))
            self.assertFalse(list(self.folder.glob("*.asset")))
            self.assertIsNone(self.db.scalar(select(Media)))

    def test_pixel_bounds(self):
        check_size(2304, 4096, False)
        check_size(6000, 4000, True)
        for dims in [(4097, 2304, False), (6000, 4001, True), (0, 10, True), (9000, 1, False)]:
            with self.assertRaises(ValueError):
                check_size(*dims)
