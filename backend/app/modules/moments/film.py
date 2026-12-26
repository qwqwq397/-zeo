"""Build a private, short silent film on the Mac. All pixels are rendered by Swift."""

import json
import os
from pathlib import Path
import platform
import re
from stat import S_ISREG
import subprocess
from tempfile import TemporaryDirectory
from threading import BoundedSemaphore
from typing import Annotated
from uuid import uuid4

from fastapi import APIRouter, HTTPException, Response
from pydantic import BaseModel, Field, field_validator
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db.database import utc_now
from app.db.garden import Media, Moment
from app.modules.auth.router import CurrentSession, Database
from app.modules.media.router import MEDIA_DIR
from app.modules.plants.growth import local_day
from app.modules.relationships.router import owned

router = APIRouter()
BASE = Path(__file__).resolve().parents[3]
RESOURCES = BASE.parent / "android/app/src/main/res"
RENDER_SLOT = BoundedSemaphore(1)
TYPES = {
    "image/jpeg": "jpg", "image/png": "png", "image/webp": "webp",
    "image/heic": "heic", "image/heif": "heif", "video/mp4": "mp4",
    "video/quicktime": "mov", "video/webm": "webm", "video/3gpp": "3gp",
}


class Film(BaseModel):
    ids: list[Annotated[int, Field(strict=True, gt=0, le=2**63 - 1)]] = Field(
        min_length=1, max_length=5
    )
    title: str = Field(default="", max_length=24)
    captions: bool = True

    @field_validator("ids")
    @classmethod
    def distinct(cls, values):
        if len(set(values)) != len(values):
            raise ValueError("duplicate entries")
        return values


def environment() -> dict[str, str]:
    # No service tokens or runtime settings are needed by either child process.
    return {"PATH": "/usr/bin:/bin", "HOME": str(Path.home()), "LANG": "en_US.UTF-8"}


def compiler_output() -> Path:
    if platform.system() != "Darwin":
        raise HTTPException(501, "梅间小影需要在 Mac 上运行")
    sources = sorted((BASE / "film").glob("*.swift"))
    binary = BASE / "var/render/meijian-film"
    if not sources:
        raise HTTPException(503, "缺少小影渲染组件")
    if binary.is_file() and all(p.stat().st_mtime_ns <= binary.stat().st_mtime_ns for p in sources):
        return binary

    binary.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    staging = binary.parent / uuid4().hex
    try:
        subprocess.run(
            ["/usr/bin/swiftc", "-target", platform.machine() + "-apple-macosx12.0",
             "-swift-version", "5", "-O", "-whole-module-optimization", *sources, "-o", staging],
            check=True, env=environment(), timeout=60, capture_output=True,
        )
        staging.replace(binary)
    except (OSError, subprocess.SubprocessError):
        raise HTTPException(503, "请先在 Mac 安装 Xcode Command Line Tools") from None
    finally:
        staging.unlink(missing_ok=True)
    return binary


def sources_for(db: Session, uid: int, rid: int, ids: list[int]) -> list[tuple[Moment, Media | None]]:
    owned(db, uid, rid)
    records = db.execute(
        select(Moment, Media).outerjoin(Media, Moment.media_id == Media.id)
        .where(Moment.relationship_id == rid, Moment.id.in_(ids), Moment.deleted.is_(False))
    )
    by_id = {row.id: (row, asset) for row, asset in records}
    if len(by_id) != len(ids):
        raise HTTPException(404, "部分点滴已不可用，请重新选择")
    for row, asset in by_id.values():
        if row.media_id and (asset is None or asset.owner_id != uid):
            raise HTTPException(404, "找不到附件")
    return [by_id[mid] for mid in ids]


def stage(asset: Media, folder: Path, index: int) -> str:
    ext = TYPES.get(asset.mime)
    if not ext or not re.fullmatch(r"[0-9a-f]{32}\.asset", asset.filename):
        raise HTTPException(422, "附件格式不支持生成小影")
    # Keep the file alive for the private job even if the source post is deleted.
    # Never let a request control a file path, local URL or program argument.
    entry = folder / f"shot{index}.{ext}"
    try:
        os.link(MEDIA_DIR / asset.filename, entry, follow_symlinks=False)
        if not S_ISREG(entry.lstat().st_mode):
            raise HTTPException(404, "找不到附件")
    except OSError:
        raise HTTPException(404, "找不到附件") from None
    return entry.name


def render(folder: Path, film: Film, sources: list[tuple[Moment, Media | None]]) -> bytes:
    entries = []
    for index, (note, asset) in enumerate(sources):
        label = {"daily": "日常", "conflict": "心结", "sweet": "甜蜜"}[note.kind]
        cover = re.fullmatch(r"cover=(\d{1,10})", note.effect)
        entries.append({
            "date": local_day(note.created_at).strftime("%Y.%m.%d"),
            "mood": "和解" if note.repair else label,
            "text": note.text[:320] if film.captions else "",
            "repair": note.repair[:200] if film.captions else "",
            "file": stage(asset, folder, index) if asset else None,
            "isVideo": note.media_type == "video",
            "offset": int(cover[1]) / 1000 if cover else 0,
        })
    title = " ".join(film.title.split()) or "梅间小影"
    script = json.dumps({"title": title, "entries": entries}, ensure_ascii=False).encode()
    try:
        process = subprocess.run(
            [compiler_output(), RESOURCES], input=script, capture_output=True,
            env=environment(), timeout=32, cwd=folder,
        )
        if process.returncode == 2:
            raise HTTPException(422, "无法读取附件，请尝试 JPEG 照片或 H.264 MP4 短片")
        product = folder / "film.mp4"
        if process.returncode or not product.is_file() or not 0 < product.stat().st_size <= 32 * 1024**2:
            raise HTTPException(422, "小影生成失败，请换一组点滴重试")
        return product.read_bytes()
    except subprocess.TimeoutExpired:
        raise HTTPException(504, "渲染超时，请减少视频数量后重试") from None
    except OSError:
        raise HTTPException(503, "暂时无法生成小影，请检查本机存储空间") from None


@router.post("/film/{rid}", response_class=Response,
             responses={200: {"content": {"video/mp4": {}}}})
def reel(rid: int, data: Film, db: Database, session: CurrentSession):
    if not RENDER_SLOT.acquire(blocking=False):
        raise HTTPException(429, "正在冲印另一段小影，请稍后再试")
    try:
        uid = session.user_id
        sources = sources_for(db, uid, rid, data.ids)
        applied = [(note.media_id, note.repair) for note, _ in sources]
        # Detach the snapshot and release SQLite while the renderer runs.
        for note, asset in sources:
            db.expunge(note)
            if asset:
                db.expunge(asset)
        db.rollback()
        with TemporaryDirectory(prefix="film-", dir=MEDIA_DIR) as directory:
            movie = render(Path(directory), data, sources)
        db.connection().exec_driver_sql("BEGIN")
        db.refresh(session)
        if session.revoked_at or session.expires_at <= utc_now():
            raise HTTPException(401, "请重新登录")
        current = sources_for(db, uid, rid, data.ids)
        if [(note.media_id, note.repair) for note, _ in current] != applied:
            raise HTTPException(409, "点滴已更新，请重新生成小影")
        return Response(movie, media_type="video/mp4", headers={
            "Cache-Control": "private, no-store",
            "Content-Disposition": 'attachment; filename="meijian.mp4"',
        })
    finally:
        RENDER_SLOT.release()
