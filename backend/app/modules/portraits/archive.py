"""One immutable attempt per request. At most one accepted result per photo."""

from datetime import datetime, timedelta
from pathlib import Path
from uuid import uuid4

from sqlalchemy import JSON, ForeignKey, Index, UniqueConstraint, func, select, text
from sqlalchemy.orm import Mapped, Session, mapped_column, relationship

from app.db.database import Base, Relationship, db_path, utc_now
from app.db.garden import Media, Moment
from app.environment import BETA, DEMO_ENABLED
from app.modules.media.router import MEDIA_DIR

ROOT = db_path.parent / (db_path.name + ".portraits")
PREVIEW_TTL = timedelta(hours=24)
MAX_GLB = 24 * 1024 * 1024
PENDING = ("queued", "processing", "preview", "failed", "expired")
READABLE = ("preview", "saved")
CONSENT = "hy-3d-3.6-flash-v1"
PAID_CONSENT = "hy-3d-3.6-flash-paid-v2"
LEASE_TTL = timedelta(seconds=90)
QUEUE_TTL = timedelta(minutes=5)
MAX_ACTIVE = 3  # Bound accepted work while a remote job is taking a long time.
REMOTE_TTL = timedelta(hours=23)  # Tencent job IDs and result links expire after 24 h.


class SampleGarden(Base):
    """Set only by /demo. Never infer a sandbox account from a name or client flag."""

    __tablename__ = "portrait_sample_gardens"
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), primary_key=True)


class Generator(Base):
    """Single-account lease for local development."""

    __tablename__ = "portrait_generator"
    id: Mapped[int] = mapped_column(primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"))
    max_attempts: Mapped[int]
    heartbeat: Mapped[datetime]


class SharedGenerator(Base):
    """Beta's free allowance. Never use an account ID as a wildcard."""

    __tablename__ = "portrait_shared_generator"
    id: Mapped[int] = mapped_column(primary_key=True)
    max_attempts: Mapped[int]
    expires_at: Mapped[datetime]
    exhausted: Mapped[bool] = mapped_column(default=False)
    heartbeat: Mapped[datetime | None]

    def available(self, now: datetime) -> bool:
        return not self.exhausted and now < self.expires_at


class PaidContinuation(Base):
    """A worker opt-in for one specific heartbeat. Older leases stay free-only."""

    __tablename__ = "portrait_paid_continuation"
    id: Mapped[int] = mapped_column(primary_key=True)
    heartbeat: Mapped[datetime]


def paid_continuation(db: Session) -> bool:
    # The API has no provider credentials or access to the worker's environment.
    # The equality check prevents a stale flag surviving a worker downgrade.
    if not BETA:
        return False
    return db.scalar(select(PaidContinuation.id)
                     .join(SharedGenerator, SharedGenerator.id == PaidContinuation.id)
                     .where(PaidContinuation.id == 1,
                            PaidContinuation.heartbeat == SharedGenerator.heartbeat,
                            PaidContinuation.heartbeat > utc_now() - LEASE_TTL)) is not None


class CloudJob(Base):
    """One-way submission ledger. An attempt is charged locally before network I/O."""

    __tablename__ = "portrait_cloud_jobs"
    take_id: Mapped[str] = mapped_column(ForeignKey("portrait_takes.id"), primary_key=True)
    consent: Mapped[str]
    phase: Mapped[str] = mapped_column(default="queued")
    submitted_at: Mapped[datetime | None]
    remote_id: Mapped[str | None]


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
    cloud: Mapped[CloudJob | None] = relationship(lazy="joined")


def used_attempts(db: Session) -> int:
    # Discarding a submission, failure, or losing its reply must not restore budget.
    return db.scalar(select(func.count()).select_from(CloudJob)
                     .where(CloudJob.submitted_at.is_not(None))) or 0


def remaining(db: Session, uid: int) -> int | None:
    # start() checks and reserves under BEGIN IMMEDIATE. Each active job counts
    # exactly once, either as a reservation or as a submission.
    if db.get(SampleGarden, uid) is not None:
        return None
    now = utc_now()
    worker = db.get(SharedGenerator if BETA else Generator, 1)
    if not worker or not worker.heartbeat or worker.heartbeat + LEASE_TTL <= now:
        return None
    if isinstance(worker, SharedGenerator):
        if not worker.available(now):
            return 0
    elif worker.user_id != uid:
        return None
    reserved = db.scalar(select(func.count()).select_from(CloudJob)
                         .join(Take, Take.id == CloudJob.take_id)
                         .where(CloudJob.submitted_at.is_(None),
                                Take.state.in_(("queued", "processing"))))
    return max(0, worker.max_attempts - used_attempts(db) - (reserved or 0))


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
    if take.cloud:
        take.cloud.remote_id = None
        take.cloud.phase = "discarded"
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
