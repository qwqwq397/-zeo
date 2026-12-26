"""Private character and practice data, independent from legacy garden scores."""

from datetime import datetime

from sqlalchemy import JSON, ForeignKey, UniqueConstraint, select, update
from sqlalchemy.orm import Mapped, Session, mapped_column, relationship

from app.db.database import Base, utc_now


class ProfileExtras(Base):
    __tablename__ = "profile_extras"
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), primary_key=True)
    # Like Profile, zero means me; other values refer to my relationships.
    subject: Mapped[int] = mapped_column(primary_key=True)
    revision: Mapped[int]
    details: Mapped[dict] = mapped_column(JSON)


class Practice(Base):
    __tablename__ = "practices"
    __table_args__ = (
        UniqueConstraint("relationship_id", "client_id"),
        {"sqlite_autoincrement": True},
    )
    id: Mapped[int] = mapped_column(primary_key=True)
    relationship_id: Mapped[int] = mapped_column(ForeignKey("relationships.id"), index=True)
    client_id: Mapped[str]
    # Keep the original, user-authored plan apart from progress and target changes.
    plan: Mapped[dict] = mapped_column(JSON)
    revision: Mapped[int] = mapped_column(default=1)
    deleted_by: Mapped[str | None]  # tombstone for retries, no plan or event contents
    events: Mapped[list["PracticeEvent"]] = relationship(
        order_by="PracticeEvent.revision", lazy="selectin", cascade="all, delete-orphan",
    )


class PracticeEvent(Base):
    __tablename__ = "practice_events"
    __table_args__ = (UniqueConstraint("practice_id", "client_id"),)
    practice_id: Mapped[int] = mapped_column(
        ForeignKey("practices.id", ondelete="CASCADE"), primary_key=True
    )
    revision: Mapped[int] = mapped_column(primary_key=True)
    client_id: Mapped[str]
    action: Mapped[str]
    moment_id: Mapped[int | None] = mapped_column(
        ForeignKey("moments.id", ondelete="SET NULL"), index=True
    )
    current: Mapped[int]
    target: Mapped[int]
    paused: Mapped[bool]
    created_at: Mapped[datetime] = mapped_column(default=utc_now)


def forget_practice_moment(db: Session, mid: int):
    """Redact references even in past events, in the same transaction as deletion."""
    affected = select(PracticeEvent.practice_id).where(PracticeEvent.moment_id == mid)
    db.execute(update(Practice).where(Practice.id.in_(affected))
               .values(revision=Practice.revision + 1))
    db.execute(update(PracticeEvent).where(PracticeEvent.moment_id == mid).values(moment_id=None))
