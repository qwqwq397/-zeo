"""One immutable attempt per request. At most one accepted result per photo."""

from datetime import datetime, timedelta
from pathlib import Path
from uuid import uuid4

from sqlalchemy import JSON, ForeignKey, Index, UniqueConstraint, select, text
from sqlalchemy.orm import Mapped, Session, mapped_column

from app.db.database import Base, Relationship, db_path, utc_now
from app.db.garden import Media, Moment
from app.environment import DEMO_ENABLED
from app.modules.media.router import MEDIA_DIR

ROOT = db_path.parent / (db_path.name + ".portraits")
PREVIEW_TTL = timedelta(hours=24)
MAX_GLB = 24 * 1024 * 1024
PENDING = ("queued", "processing", "preview", "failed", "expired")
READABLE = ("preview", "saved")


class SampleGarden(Base):
    """Set only by /demo. Never infer a sandbox account from a name or client flag."""

    __tablename__ = "portrait_sample_gardens"
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), primary_key=True)


class Take(Base):
    __tablename__ = "portrait_takes"
    __table_args__ = (
        UniqueConstraint("relationship_id", "client_id"),
        Index("uq_portrait_saved", "moment_id", unique=True,
              sqlite_where=text("state = 'saved'")),
        Index("ix_portrait_queue", "state", "created_at"),
    )

    id: Mapped[str] = mapped_column(primary_key=True, default=lambda: uuid4().hex)
    relationship_id: Mapped[int] = mapped_column(ForeignKey("relationships.id"), index=True)
    moment_id: Mapped[int] = mapped_column(ForeignKey("moments.id"), index=True)
    # Snapshot only. Deleting a moment must still be able to remove its Media row.
    media_id: Mapped[int]
    client_id: Mapped[str]
    sample: Mapped[bool]
    state: Mapped[str] = mapped_column(default="queued")
    captured_on: Mapped[str]  # YYYY-MM-DD, YYYY, or unknown ("")
    frame: Mapped[dict] = mapped_column(JSON)
    created_at: Mapped[datetime] = mapped_column(default=utc_now)
    generated_at: Mapped[datetime | None]
    error: Mapped[str] = mapped_column(default="")


def can_sample(db: Session, uid: int) -> bool:
    return DEMO_ENABLED and db.get(SampleGarden, uid) is not None


def source(db: Session, rid: int, mid: int, media_id: int, uid: int) -> Path | None:
    name = db.scalar(
        select(Media.filename).join(Moment, Moment.media_id == Media.id)
        .join(Relationship, Relationship.id == Moment.relationship_id)
        .where(Relationship.id == rid, Relationship.owner_id == uid,
               Moment.id == mid, Moment.deleted.is_(False), Moment.media_type == "image",
               Media.owner_id == uid, Media.id == media_id, Media.mime.like("image/%"))
    )
    if name and (MEDIA_DIR / name).is_file():
        return MEDIA_DIR / name
    return None


def path_for(take: Take, suffix: str) -> Path:
    return ROOT / ("samples" if take.sample else "models") / (take.id + suffix)


def forget(take: Take) -> list[Path]:
    """Keep a tombstone for delayed retries, without keeping the composition or date."""
    take.state = "discarded"
    take.captured_on = take.error = ""
    take.frame = {}
    take.generated_at = None
    return [path_for(take, ".glb"), path_for(take, ".jpg")]


def revoke_moment(db: Session, mid: int) -> list[Path]:
    files = []
    for take in db.scalars(select(Take).where(Take.moment_id == mid, Take.state != "discarded")):
        files.extend(forget(take))
    return files


def unlink_files(files: list[Path]) -> None:
    for file in files:
        try:
            file.unlink(missing_ok=True)
        except OSError:
            # Access is already revoked in the DB. The next sweep will retry.
            pass


def expired(take: Take) -> bool:
    return take.state == "preview" and (take.generated_at or take.created_at) + PREVIEW_TTL <= utc_now()
