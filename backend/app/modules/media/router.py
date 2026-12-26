"""Private media files. No public mount, URLs, original filenames or client paths."""

import hashlib
import os
import re
import shutil
import subprocess
import sys
from datetime import timedelta, timezone
from pathlib import Path
from uuid import uuid4

import anyio
from fastapi import APIRouter, HTTPException, Request
from fastapi.responses import FileResponse
from sqlalchemy import delete, select
from sqlalchemy.orm import Session
from starlette.requests import ClientDisconnect

from app.db.database import db_path, engine, timestamp, utc_now
from app.db.garden import Media, MediaReceipt, Moment
from app.environment import BETA
from app.modules.auth.router import CurrentSession, Database, resume_change
from app.modules.moments.plum_engine import MAX_IMAGE_BYTES, MAX_VIDEO_BYTES
from app.modules.relationships.router import owned

router = APIRouter()
MEDIA_DIR = db_path.parent / (db_path.name + ".media")
VIDEO_TYPES = frozenset(("video/mp4", "video/quicktime", "video/3gpp", "video/webm"))
PROBE_LIMIT = anyio.CapacityLimiter(2)
PROBE = Path(__file__).with_name("probe.py")


def validate_type(mime: str, prefix: bytes) -> str:
    """Reject unrelated bytes before opening the actual decoder."""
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


def probe(path: Path, mime: str) -> None:
    try:
        result = subprocess.run(
            [sys.executable, "-I", str(PROBE), str(path), mime],
            env={"PATH": "/usr/bin:/bin", "LANG": "C.UTF-8"},
            stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            timeout=15,
        )
    except subprocess.TimeoutExpired:
        raise HTTPException(422, "校验超时，请缩小图片或换一段短片") from None
    except OSError:
        raise HTTPException(503, "暂时无法校验影像，请稍后重试") from None
    if result.returncode == 1:
        raise HTTPException(503, "媒体校验器不可用，请检查服务环境")
    if result.returncode:
        raise HTTPException(415, "影像受损、尺寸过大或格式不匹配，请换用 JPEG 或 H.264 MP4")


def media_file(reserve: int = MAX_IMAGE_BYTES) -> Path:
    # Called by uploads and both copies seeded into a new demo garden.
    if BETA and shutil.disk_usage(MEDIA_DIR).free < reserve + int(
        os.getenv("MEIJIAN_MIN_FREE_BYTES", 512 * 1024**2)
    ):
        raise HTTPException(503, "测试服务器存储空间不足，请稍后重试")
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
        db.flush()
        db.execute(delete(MediaReceipt).where(
            MediaReceipt.media_id.is_(None), MediaReceipt.expires_at < utc_now()
        ))
        db.commit()
        retained = set(db.scalars(select(Media.filename)))
    for name in expired_files:
        remove_file(name)
    cutoff_seconds = cutoff.replace(tzinfo=timezone.utc).timestamp()
    for file in MEDIA_DIR.glob("*.asset"):
        if file.name not in retained and file.stat().st_mtime < cutoff_seconds:
            remove_file(file.name)
    for file in MEDIA_DIR.glob("*.part"):
        if file.stat().st_mtime < cutoff_seconds:
            remove_file(file.name)


@router.post("/media")
async def upload(request: Request, db: Database, session: CurrentSession):
    mime = request.headers.get("content-type", "").split(";")[0].lower().strip()
    limit = MAX_VIDEO_BYTES if mime in VIDEO_TYPES else MAX_IMAGE_BYTES
    too_large = f"请上传 {limit // 1024**2} MiB 以内的文件"
    size = request.headers.get("content-length")
    if size and (not size.isascii() or not size.isdigit() or len(size) > 12 or int(size) > limit):
        raise HTTPException(413, too_large)
    key = request.headers.get("idempotency-key")
    relation = request.headers.get("x-relationship-id")
    rid = None
    if key is not None or relation is not None:
        if (not re.fullmatch(r"[A-Za-z0-9_.:-]{1,128}", key or "")
                or not re.fullmatch(r"[1-9][0-9]{0,18}", relation or "")
                or int(relation) > 2**63 - 1):
            raise HTTPException(422, "请同时提供有效的关系和上传标识")
        rid = int(relation)
        await anyio.to_thread.run_sync(owned, db, session.user_id, rid)
    path = media_file(limit)
    staging = path.with_suffix(".part")
    digest = hashlib.sha256()
    total = 0
    signature = bytearray()
    recorded = False
    # An upload may take seconds. Release the SQLite connection during transfer.
    await anyio.to_thread.run_sync(db.rollback)

    def record(kind: str) -> dict:
        nonlocal recorded
        resume_change(db, session)
        if rid is not None:
            owned(db, session.user_id, rid)
            prior = db.get(MediaReceipt, (session.user_id, rid, key))
            if prior is not None:
                if prior.digest != digest.hexdigest():
                    raise HTTPException(409, "上传内容已更改，请重新选择文件")
                existing = db.get(Media, prior.media_id) if prior.media_id else None
                if (not existing or existing.owner_id != session.user_id or existing.mime != kind
                        or not (MEDIA_DIR / existing.filename).is_file()):
                    raise HTTPException(410, "附件已失效，请重新上传")
                if prior.expires_at <= utc_now() and not db.scalar(
                    select(Moment.id).where(Moment.media_id == existing.id)
                ):
                    raise HTTPException(410, "草稿已过期，请重新上传")
                return {"id": existing.id, "expires_at": timestamp(prior.expires_at)}
        row = Media(owner_id=session.user_id, filename=path.name, mime=kind)
        db.add(row)
        db.flush()
        response = {"id": row.id}
        if rid is not None:
            expires = row.created_at + timedelta(days=1)
            db.add(MediaReceipt(
                owner_id=session.user_id, relationship_id=rid, request_key=key,
                media_id=row.id, digest=digest.hexdigest(), expires_at=expires
            ))
            response["expires_at"] = timestamp(expires)
        os.replace(staging, path)
        db.commit()
        recorded = True
        return response

    try:
        async with await anyio.open_file(staging, "xb") as output:
            async for chunk in request.stream():
                total += len(chunk)
                if total > limit:
                    raise HTTPException(413, too_large)
                signature.extend(chunk[:32 - len(signature)])
                digest.update(chunk)
                await output.write(chunk)
        if size and total != int(size):
            raise HTTPException(400, "文件接收不完整，请重新上传")
        kind = validate_type(mime, bytes(signature))
        await anyio.to_thread.run_sync(probe, staging, kind, limiter=PROBE_LIMIT)
        return await anyio.to_thread.run_sync(record, kind)
    except ClientDisconnect:
        raise HTTPException(400, "上传已取消") from None
    finally:
        remove_file(staging.name)
        if not recorded:
            remove_file(path.name)


@router.get("/media/{mid}")
@router.head("/media/{mid}", include_in_schema=False)
def download(mid: int, db: Database, session: CurrentSession):
    item = db.scalar(select(Media).where(Media.id == mid, Media.owner_id == session.user_id))
    if item is None or not (MEDIA_DIR / item.filename).is_file():
        raise HTTPException(404, "文件不存在")
    if db.scalar(select(MediaReceipt.media_id).where(
        MediaReceipt.media_id == mid, MediaReceipt.expires_at <= utc_now(),
        ~select(Moment).where(Moment.media_id == mid).exists(),
    )):
        raise HTTPException(404, "文件不存在")
    return FileResponse(
        MEDIA_DIR / item.filename,
        media_type=item.mime,
        headers={"Cache-Control": "private, no-store", "X-Content-Type-Options": "nosniff"},
    )
