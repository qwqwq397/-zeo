"""Per-login refresh grants. The existing session ID still owns media work."""

from base64 import urlsafe_b64encode
from datetime import datetime, timedelta, timezone
import hashlib
import hmac
import secrets

from fastapi import HTTPException
from pydantic import BaseModel, Field, SecretStr
from sqlalchemy import ForeignKey, select
from sqlalchemy.orm import Mapped, Session, mapped_column

from app.db.database import Base, LoginSession, User, begin_change, utc_now

ACCESS_LIFETIME = timedelta(hours=2)
REFRESH_LIFETIME = timedelta(days=30)


class RefreshGrant(Base):
    __tablename__ = "session_refresh"

    session_id: Mapped[int] = mapped_column(ForeignKey("sessions.id", ondelete="CASCADE"), primary_key=True)
    refresh_hash: Mapped[str] = mapped_column(unique=True)
    access_expires_at: Mapped[datetime]
    # Recover only the last response, with the same input token AND client request ID.
    retry_hash: Mapped[str | None] = mapped_column(unique=True)
    retry_salt: Mapped[bytes | None]
    retry_until: Mapped[datetime | None]


class RefreshRequest(BaseModel):
    refresh_token: SecretStr = Field(min_length=1, max_length=512)
    request_id: str | None = Field(default=None, pattern=r"^[A-Za-z0-9_-]{16,128}$")


def digest(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def access_hash(token: str) -> str:
    # A missing grant or an older server without the new auth code must fail closed.
    # Legacy urlsafe tokens have no dots and retain their original SHA-256 digests.
    return ("v1:" if token.startswith("a1.") else "") + digest(token)


def verify_access(db: Session, presented: str) -> LoginSession:
    now = utc_now()
    query = select(LoginSession).where(
        LoginSession.token_hash == presented, LoginSession.revoked_at.is_(None),
        LoginSession.expires_at > now,
    )
    if presented.startswith("v1:"):
        # Test both deadlines and the exact token in a single database snapshot.
        query = query.join(RefreshGrant).where(RefreshGrant.access_expires_at > now)
    login = db.scalar(query.execution_options(populate_existing=True))
    if login is None:
        raise HTTPException(401, "请重新登录", headers={"WWW-Authenticate": "Bearer"})
    return login


def response(user: User, login: LoginSession, grant: RefreshGrant, access: str, refresh: str):
    return {"user": {"id": user.id, "username": user.username},
            "token": access, "expires_at": grant.access_expires_at.replace(tzinfo=timezone.utc),
            "refresh_token": refresh, "refresh_expires_at": login.expires_at.replace(tzinfo=timezone.utc)}


def issue_persistent(db: Session, user: User):
    now = utc_now()
    access, refresh = "a1." + secrets.token_urlsafe(32), "r1." + secrets.token_urlsafe(32)
    login = LoginSession(user_id=user.id, token_hash=access_hash(access),
                         expires_at=now + REFRESH_LIFETIME)
    db.add(login)
    db.flush()
    grant = RefreshGrant(session_id=login.id, refresh_hash=digest(refresh),
                         access_expires_at=now + ACCESS_LIFETIME)
    db.add(grant)
    result = response(user, login, grant, access, refresh)
    db.commit()
    return result


def _recoverable_tokens(data: RefreshRequest, salt: bytes) -> tuple[str, str]:
    # The server never stores a usable token. A fresh, public salt for each rotation
    # also prevents the caller from predicting its successor before the transaction.
    key = data.refresh_token.get_secret_value().encode()
    context = (data.request_id or "").encode() + b"\0" + salt

    def derive(label: bytes):
        raw = hmac.digest(key, label + context, "sha256")
        return urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")

    return "a1." + derive(b"meijian-access-v1\0"), "r1." + derive(b"meijian-refresh-v1\0")


def renew(db: Session, data: RefreshRequest, *, revoke: bool = False):
    raw = data.refresh_token.get_secret_value()
    retry_hash = digest(raw + "\0" + data.request_id) if data.request_id else None
    # Lookup and publication are serialized with logout. After a race only an
    # exact retry can retrieve the already-issued pair; it cannot extend its TTL.
    begin_change(db)
    now = utc_now()
    grant = db.scalar(select(RefreshGrant).where(RefreshGrant.refresh_hash == digest(raw)))
    retry = grant is None
    if retry and retry_hash is not None:
        grant = db.scalar(select(RefreshGrant).where(
            RefreshGrant.retry_hash == retry_hash, RefreshGrant.retry_until > now
        ))
    login = db.get(LoginSession, grant.session_id) if grant else None
    if not login or login.revoked_at is not None or login.expires_at <= now:
        if revoke:
            return
        raise HTTPException(401, "请重新登录")
    if revoke:
        retire(db, login)
        return
    if retry:
        if not grant.retry_salt or grant.access_expires_at <= now:
            raise HTTPException(401, "请重新登录")
        access, refresh = _recoverable_tokens(data, grant.retry_salt)
        if (not hmac.compare_digest(login.token_hash, access_hash(access))
                or not hmac.compare_digest(grant.refresh_hash, digest(refresh))):
            raise HTTPException(401, "请重新登录")
    else:
        salt = secrets.token_bytes(32)
        access, refresh = _recoverable_tokens(data, salt)
        grant.retry_hash = retry_hash
        grant.retry_salt = salt if retry_hash else None
        grant.access_expires_at = now + ACCESS_LIFETIME
        grant.retry_until = min(login.expires_at, grant.access_expires_at) if retry_hash else None
        grant.refresh_hash = digest(refresh)
        login.token_hash = access_hash(access)
        login.expires_at = now + REFRESH_LIFETIME
    result = response(db.get(User, login.user_id), login, grant, access, refresh)
    db.commit()
    return result


def retire(db: Session, login: LoginSession):
    login.revoked_at = utc_now()
    grant = db.get(RefreshGrant, login.id)
    if grant is not None:
        db.delete(grant)
    db.commit()
