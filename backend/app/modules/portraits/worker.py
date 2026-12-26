"""Local example producer. No external client or inference credentials here."""

import fcntl
import json
import logging
import struct
from contextlib import contextmanager
from datetime import timedelta
from io import BytesIO
from pathlib import Path
from tempfile import NamedTemporaryFile
from threading import Event, Thread
from time import monotonic

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db.database import LoginSession, Relationship, begin_change, engine, utc_now
from app.environment import DEMO_ENABLED
from app.modules.portraits.archive import (
    MAX_GLB, PREVIEW_TTL, READABLE, ROOT, Take, can_sample, expired, forget,
    path_for, source, unlink_files,
)

LOG = logging.getLogger(__name__)


def cover(file: Path, frame: dict) -> bytes:
    """Only the cover uses the selected crop. Strip metadata, including GPS."""
    from PIL import Image, ImageOps

    with Image.open(file) as photo:
        if photo.width * photo.height > 24_000_000:
            raise ValueError("photo too large")
        pic = ImageOps.exif_transpose(photo).convert("RGB")
    if frame["rotation"]:
        pic = pic.rotate(-frame["rotation"], expand=True)
    width, height = pic.size
    left = min(width - 1, round(width * frame["left"]))
    top = min(height - 1, round(height * frame["top"]))
    box = (left, top, max(left + 1, round(width * frame["right"])),
           max(top + 1, round(height * frame["bottom"])))
    pic = pic.crop(box)
    pic.thumbnail((384, 384), Image.Resampling.LANCZOS)
    pic.info.clear()
    with BytesIO() as out:
        pic.save(out, "JPEG", quality=88)
        return out.getvalue()


def check_model(payload: bytes):
    """Only accept self-contained GLB 2.0 with embedded geometry and images."""
    if not 28 <= len(payload) <= MAX_GLB:
        raise ValueError("model size")
    magic, version, size, count, kind = struct.unpack_from("<4sIII4s", payload)
    if (magic != b"glTF" or version != 2 or size != len(payload) or kind != b"JSON"
            or count > 2 * 1024 * 1024 or count % 4 or 28 + count > size):
        raise ValueError("model header")
    meta = json.loads(payload[20:20+count])
    length, tag = struct.unpack_from("<I4s", payload, 20 + count)
    buffers = meta.get("buffers", [])
    if (tag != b"BIN\0" or size != 28 + count + length or len(buffers) != 1
            or "uri" in buffers[0] or not 0 < buffers[0]["byteLength"] <= length
            or not meta.get("meshes") or not meta.get("scenes")
            or any("uri" in image or "bufferView" not in image for image in meta.get("images", []))):
        raise ValueError("model resources")


def stage(folder: Path, data: bytes) -> Path:
    with NamedTemporaryFile(mode="wb", dir=folder, suffix=".part", delete=False) as output:
        output.write(data)
        return Path(output.name)


def input_file(db: Session, take: Take) -> Path | None:
    relation = db.get(Relationship, take.relationship_id)
    if not relation or not take.sample or not can_sample(db, relation.owner_id):
        return None
    return source(db, take.relationship_id, take.moment_id, take.media_id, relation.owner_id)


def claim():
    with Session(engine) as db:
        query = (select(Take).where(Take.state == "queued", Take.sample.is_(True))
                 .order_by(Take.created_at).limit(1))
        if db.scalar(query) is None:
            return None
        db.rollback()
        begin_change(db)
        take = db.scalar(query)
        if not take:
            return None
        photo = input_file(db, take)
        if not photo:
            forget(take)
            db.commit()
            return None
        take.state = "processing"
        job = take.id, photo, take.frame
        db.commit()
        return job


def complete(key: str, files: list[Path], error: str = ""):
    with Session(engine) as db:
        begin_change(db)
        take = db.get(Take, key)
        if not take or take.state != "processing" or not take.sample:
            return
        if not input_file(db, take):
            forget(take)
        elif error:
            take.state, take.error = "failed", error
        else:
            # Publication and the source check share the same lock as post deletion.
            files[0].replace(path_for(take, ".jpg"))
            files[1].replace(path_for(take, ".glb"))
            take.state = "preview"
            take.generated_at = utc_now()
        db.commit()


def process(stop: Event, key: str, photo: Path, frame: dict):
    files: list[Path] = []
    try:
        from app.modules.portraits.sample import sample_glb

        # This short pause makes cancellation possible even with a cached example.
        if stop.wait(1.25):
            return
        thumbnail = cover(photo, frame)
        model = sample_glb()  # A fixed original figurine. No photo enters a generator.
        check_model(model)
        for data in (thumbnail, model):
            files.append(stage(ROOT / "samples", data))
        complete(key, files)
    except Exception as exc:
        LOG.warning("Portrait preview failed (%s)", type(exc).__name__)
        complete(key, [], "暂时无法准备示例，请换张照片或稍后再试")
    finally:
        unlink_files(files)


def collect(recover: bool = False):
    # A demo session cannot be logged back into. Clean its private copies on exit.
    now = utc_now()
    with Session(engine) as db:
        begin_change(db)
        active = select(LoginSession.user_id).where(
            LoginSession.revoked_at.is_(None), LoginSession.expires_at > now
        )
        inactive = Relationship.owner_id.not_in(active)
        rows = db.execute(select(Take, inactive).join(
            Relationship, Relationship.id == Take.relationship_id
        ).where(Take.sample.is_(True), Take.state != "discarded",
                inactive | (Take.state != "saved")))
        for take, signed_out in rows:
            if signed_out:
                forget(take)
            elif take.state in ("failed", "expired") and take.created_at + 2 * PREVIEW_TTL < now:
                forget(take)
            elif expired(take):
                take.state = "expired"
            elif recover and take.state == "processing":
                # Only local examples may be re-queued after an interrupted process.
                take.state = "queued"
        db.commit()
        kept = set(db.scalars(select(Take.id).where(Take.sample.is_(True), Take.state.in_(READABLE))))
    unlink_files([file for file in (ROOT / "samples").iterdir()
                  if file.suffix == ".part" or (file.suffix in (".glb", ".jpg") and file.stem not in kept)])


def run(stop: Event):
    with (ROOT / "example.lock").open("a") as lock:
        while not stop.is_set():
            try:
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
                break
            except BlockingIOError:
                stop.wait(3)
        first, sweep = True, 0.0
        while not stop.is_set():
            try:
                if monotonic() >= sweep:
                    collect(recover=first)
                    first, sweep = False, monotonic() + 60
                job = claim()
                if job:
                    process(stop, *job)
                else:
                    stop.wait(.8)
            except Exception as exc:
                LOG.warning("Portrait queue paused (%s)", type(exc).__name__)
                first, sweep = True, 0.0
                stop.wait(3)


@contextmanager
def worker():
    if not DEMO_ENABLED:
        yield
        return
    ROOT.mkdir(mode=0o700, exist_ok=True)
    (ROOT / "samples").mkdir(mode=0o700, exist_ok=True)
    stop = Event()
    thread = Thread(target=run, args=(stop,), name="portrait-examples", daemon=True)
    thread.start()
    try:
        yield
    finally:
        stop.set()
        thread.join(timeout=5)
