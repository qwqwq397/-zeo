"""Persistent records in the local account database; all IDs are private to their owner."""

from datetime import date, datetime
from typing import Any

from sqlalchemy import JSON, ForeignKey, UniqueConstraint
from sqlalchemy.orm import Mapped, mapped_column

from app.db.database import Base, utc_now


class Profile(Base):
    __tablename__ = "profiles"
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), primary_key=True)
    # 0 identifies the account's own portrait. All other keys are owned relationship IDs.
    subject: Mapped[int] = mapped_column(primary_key=True)
    details: Mapped[dict[str, Any]] = mapped_column(JSON)


class Media(Base):
    __tablename__ = "media"
    __table_args__ = {"sqlite_autoincrement": True}
    id: Mapped[int] = mapped_column(primary_key=True)
    owner_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True)
    mime: Mapped[str]
    filename: Mapped[str] = mapped_column(unique=True)
    created_at: Mapped[datetime] = mapped_column(default=utc_now)


class MediaReceipt(Base):
    """Optional scoped upload ticket. New table keeps old Media rows valid."""
    __tablename__ = "media_receipts"
    owner_id: Mapped[int] = mapped_column(ForeignKey("users.id"), primary_key=True)
    relationship_id: Mapped[int] = mapped_column(ForeignKey("relationships.id"), primary_key=True)
    request_key: Mapped[str] = mapped_column(primary_key=True)
    media_id: Mapped[int | None] = mapped_column(
        ForeignKey("media.id", ondelete="SET NULL"), unique=True
    )
    digest: Mapped[str]
    expires_at: Mapped[datetime]


class Moment(Base):
    __tablename__ = "moments"
    __table_args__ = (
        UniqueConstraint("relationship_id", "client_id"),
        {"sqlite_autoincrement": True},
    )
    id: Mapped[int] = mapped_column(primary_key=True)
    relationship_id: Mapped[int] = mapped_column(ForeignKey("relationships.id"), index=True)
    client_id: Mapped[str]
    kind: Mapped[str]
    text: Mapped[str]
    media_id: Mapped[int | None] = mapped_column(ForeignKey("media.id"), unique=True)
    media_type: Mapped[str] = mapped_column(default="")
    effect: Mapped[str] = mapped_column(default="")
    repair: Mapped[str] = mapped_column(default="")
    created_at: Mapped[datetime] = mapped_column(default=utc_now)
    # Retain only an idempotency key after deletion to reject delayed publish retries.
    deleted: Mapped[bool] = mapped_column(default=False)


class Water(Base):
    __tablename__ = "waters"
    # Each person can water one tree once per Beijing day. Shared watering creates
    # an extra credit on the partner's tree without spending their own allowance.
    relationship_id: Mapped[int] = mapped_column(ForeignKey("relationships.id"), primary_key=True)
    gardener_id: Mapped[int] = mapped_column(ForeignKey("users.id"), primary_key=True)
    day: Mapped[date] = mapped_column(primary_key=True)


class Invitation(Base):
    __tablename__ = "invitations"
    relationship_id: Mapped[int] = mapped_column(ForeignKey("relationships.id"), primary_key=True)
    code_hash: Mapped[str] = mapped_column(unique=True)
    expires_at: Mapped[datetime]


class Pair(Base):
    __tablename__ = "pairs"
    __table_args__ = {"sqlite_autoincrement": True}
    id: Mapped[int] = mapped_column(primary_key=True)


class Member(Base):
    __tablename__ = "members"
    relationship_id: Mapped[int] = mapped_column(ForeignKey("relationships.id"), primary_key=True)
    pair_id: Mapped[int] = mapped_column(ForeignKey("pairs.id", ondelete="CASCADE"), index=True)


class Letter(Base):
    __tablename__ = "letters"
    id: Mapped[int] = mapped_column(primary_key=True)
    pair_id: Mapped[int] = mapped_column(ForeignKey("pairs.id", ondelete="CASCADE"), index=True)
    sender_id: Mapped[int] = mapped_column(ForeignKey("users.id"))
    text: Mapped[str]
    created_at: Mapped[datetime] = mapped_column(default=utc_now)


class Exchange(Base):
    """A chat turn is one atomic unit and has no relationship_id."""
    __tablename__ = "exchanges"
    id: Mapped[int] = mapped_column(primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True)
    question: Mapped[str]
    answer: Mapped[str]
    source: Mapped[str]


class ChatDetails(Base):
    """Optional metadata for new turns. Existing exchanges need no migration."""
    __tablename__ = "chat_details"
    exchange_id: Mapped[int] = mapped_column(
        ForeignKey("exchanges.id", ondelete="CASCADE"), primary_key=True
    )
    relationship_id: Mapped[int | None] = mapped_column(index=True)
    in_context: Mapped[bool]
    extra: Mapped[dict[str, Any]] = mapped_column(JSON)


class ChatRevision(Base):
    """Clearing a chat also invalidates replies currently being generated."""
    __tablename__ = "chat_revisions"
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), primary_key=True)
    revision: Mapped[int]
