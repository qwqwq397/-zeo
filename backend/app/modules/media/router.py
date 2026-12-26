"""Private media files. No public mount, URLs, original filenames or client paths."""

from datetime import timedelta, timezone
from pathlib import Path
from uuid import uuid4

import anyio
from fastapi import APIRouter, HTTPException, Request
from fastapi.responses import FileResponse
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db.database import db_path, engine, utc_now
from app.db.garden import Media, Moment
from app.modules.auth.router import CurrentSession, Database, resume_change

router = APIRouter()
MEDIA_DIR = db_path.parent / (db_path.name + ".media")
MAX_BYTES = 48 * 1024 * 1024


def validate_type(mime: str, prefix: bytes) -> str:
    """Check container signatures. The client decodes video and handles codec support."""
    is_bmff = prefix[4:8] == b"ftyp"
    known = {
        "image/jpeg": prefix.startswith(b"\xff\xd8\xff"),
        "image/png": prefix.startswith(b"\x89PNG\r\n\x1a\n"),
        "image/webp": prefix.startswith(b"RIFF") and prefix[8:12] == b"WEBP",
        "image/heic": is_bmff,
        "image/heif": is_bmff,
        "video/mp4": is_bmff,
        "video/quicktime": is_bmff,
        "video/3gpp": is_bmff,
        "video/webm": prefix.startswith(b"\x1a\x45\xdf\xa3"),
    }
    if not known.get(mime) or len(prefix) < 12:
        raise HTTPException(415, "请选择 JPEG、PNG、WebP、HEIC 照片或 MP4、WebM 短片")
    return mime


def media_file() -> Path:
    return MEDIA_DIR / (uuid4().hex + ".asset")


def remove_file(name: str):
    try:
        (MEDIA_DIR / name).unlink(missing_ok=True)
    except OSError:
        # The database no longer grants access. Retry cleanup at next startup.
        pass


def prepare_storage():
    MEDIA_DIR.mkdir(mode=0o700, parents=True, exist_ok=True)
    # A failed post can be retried using the upload ID for at least one day.
    cutoff = utc_now() - timedelta(days=1)
    with Session(engine) as db:
        expired = db.scalars(select(Media).where(
            Media.created_at < cutoff,
            ~select(Moment).where(Moment.media_id == Media.id).exists()
        )).all()
        expired_files = [item.filename for item in expired]
        for item in expired:
            db.delete(item)
        db.commit()
        retained = set(db.scalars(select(Media.filename)))
    for name in expired_files:
        remove_file(name)
    cutoff_seconds = cutoff.replace(tzinfo=timezone.utc).timestamp()
    for file in MEDIA_DIR.glob("*.asset"):
        if file.name not in retained and file.stat().st_mtime < cutoff_seconds:
            remove_file(file.name)


@router.post("/media")
async def upload(request: Request, db: Database, session: CurrentSession):
    size = request.headers.get("content-length")
    if size and int(size) > MAX_BYTES:
        raise HTTPException(413, "请上传 48 MB 以内的文件")
    mime = request.headers.get("content-type", "").split(";")[0].lower().strip()
    path = media_file()
    total = 0
    signature = bytearray()
    recorded = False
    # An upload may take seconds. Release the SQLite connection during transfer.
    await anyio.to_thread.run_sync(db.rollback)

    def record(kind: str) -> int:
        nonlocal recorded
        resume_change(db, session)
        row = Media(owner_id=session.user_id, filename=path.name, mime=kind)
        db.add(row)
        db.commit()
        recorded = True
        return row.id

    try:
        async with await anyio.open_file(path, "xb") as output:
            async for chunk in request.stream():
                total += len(chunk)
                if total > MAX_BYTES:
                    raise HTTPException(413, "请上传 48 MB 以内的文件")
                signature.extend(chunk[:32 - len(signature)])
                await output.write(chunk)
        kind = validate_type(mime, bytes(signature))
        mid = await anyio.to_thread.run_sync(record, kind)
        return {"id": mid}
    finally:
        if not recorded:
            remove_file(path.name)


@router.get("/media/{mid}")
@router.head("/media/{mid}", include_in_schema=False)
def download(mid: int, db: Database, session: CurrentSession):
    item = db.scalar(select(Media).where(Media.id == mid, Media.owner_id == session.user_id))
    if item is None or not (MEDIA_DIR / item.filename).is_file():
        raise HTTPException(404, "文件不存在")
    return FileResponse(
        MEDIA_DIR / item.filename,
        media_type=item.mime,
        headers={"Cache-Control": "private, no-store", "X-Content-Type-Options": "nosniff"},
    )
