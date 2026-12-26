import os
from collections.abc import Iterator
from datetime import datetime, timezone
from pathlib import Path

from sqlalchemy import ForeignKey, create_engine, event
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column


def utc_now() -> datetime:
    # SQLite does not retain timezone offsets. Store all timestamps in UTC.
    return datetime.now(timezone.utc).replace(tzinfo=None)


def begin_change(db: Session):
    """Serialize SQLite read/check/write sequences without holding a lock over I/O."""
    db.connection().exec_driver_sql("BEGIN IMMEDIATE")


def timestamp(value: datetime) -> str:
    return value.isoformat(timespec="milliseconds") + "Z"


class Base(DeclarativeBase):
    pass


class User(Base):
    __tablename__ = "users"
    id: Mapped[int] = mapped_column(primary_key=True)
    username: Mapped[str] = mapped_column(unique=True)
    password_hash: Mapped[str]
    created_at: Mapped[datetime] = mapped_column(default=utc_now)


class LoginSession(Base):
    __tablename__ = "sessions"
    id: Mapped[int] = mapped_column(primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True)
    token_hash: Mapped[str] = mapped_column(unique=True)
    expires_at: Mapped[datetime]
    revoked_at: Mapped[datetime | None]


class Relationship(Base):
    __tablename__ = "relationships"
    id: Mapped[int] = mapped_column(primary_key=True)
    owner_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True)
    display_name: Mapped[str]
    kind: Mapped[str]


default_path = Path(__file__).resolve().parents[2] / "var/dev.sqlite3"
db_path = Path(os.getenv("ILOVEYOU_DB", default_path)).resolve()
engine = create_engine(f"sqlite:///{db_path}", hide_parameters=True,
                       connect_args={"check_same_thread": False, "timeout": 10})


@event.listens_for(engine, "connect")
def enable_foreign_keys(connection, _):
    connection.execute("PRAGMA foreign_keys=ON")


def get_db() -> Iterator[Session]:
    with Session(engine, expire_on_commit=False) as db:
        yield db
