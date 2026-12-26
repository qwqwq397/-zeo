import secrets
from datetime import timedelta, timezone
from typing import Annotated

from argon2 import PasswordHasher, Type
from argon2.exceptions import VerifyMismatchError
from fastapi import APIRouter, Depends, HTTPException, Response
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from pydantic import BaseModel, Field, SecretStr, StrictBool, field_validator
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.db.database import LoginSession, Relationship, User, begin_change, get_db, utc_now
from app.environment import BETA, DEVELOPMENT
from app.modules.auth.persistent import (
    RefreshRequest, access_hash, digest, issue_persistent, renew, retire, verify_access,
)

router = APIRouter(prefix="/auth")
Database = Annotated[Session, Depends(get_db)]
bearer = HTTPBearer(auto_error=False)
hasher = PasswordHasher(type=Type.ID)
dummy_hash = hasher.hash(secrets.token_urlsafe())


class Credentials(BaseModel):
    persistent: StrictBool = False
    username: str = Field(min_length=1, max_length=32 if BETA else None)
    password: SecretStr = Field(min_length=8 if BETA else 1, max_length=128 if BETA else None)

    @field_validator("username", mode="before")
    @classmethod
    def trim(cls, value):
        return value.strip() if isinstance(value, str) else value

    @field_validator("password")
    @classmethod
    def reject_blank(cls, value: SecretStr):
        if BETA and value.get_secret_value().isspace():
            raise ValueError("blank password")
        return value


def issue_session(db: Session, user: User, *, persistent: bool = False):
    if persistent:
        return issue_persistent(db, user)
    token = secrets.token_urlsafe(32)
    expires = utc_now() + timedelta(days=1)
    db.add(LoginSession(user_id=user.id, token_hash=digest(token), expires_at=expires))
    db.commit()
    return {"user": {"id": user.id, "username": user.username},
            "token": token, "expires_at": expires.replace(tzinfo=timezone.utc)}


@router.post("/register", status_code=201)
def register(data: Credentials, db: Database):
    user = User(username=data.username, password_hash=hasher.hash(data.password.get_secret_value()))
    db.add(user)
    try:
        db.flush()
    except IntegrityError as exc:
        db.rollback()
        if "users.username" not in str(exc.orig):
            raise
        raise HTTPException(409, "用户名已被使用") from None
    if DEVELOPMENT:
        db.add_all([
            Relationship(owner_id=user.id, display_name="小林", kind="other"),
            Relationship(owner_id=user.id, display_name="理想中的自己", kind="ideal_self"),
        ])
    return issue_session(db, user, persistent=data.persistent)


@router.post("/login")
def login(data: Credentials, db: Database):
    user = db.scalar(select(User).where(User.username == data.username))
    try:
        hasher.verify(user.password_hash if user else dummy_hash, data.password.get_secret_value())
    except VerifyMismatchError:
        raise HTTPException(401, "用户名或密码错误") from None
    if user is None:
        raise HTTPException(401, "用户名或密码错误")
    return issue_session(db, user, persistent=data.persistent)


def current_session(db: Database, auth: Annotated[HTTPAuthorizationCredentials | None, Depends(bearer)]):
    if not auth:
        raise HTTPException(401, "请重新登录", headers={"WWW-Authenticate": "Bearer"})
    presented = access_hash(auth.credentials)
    session = verify_access(db, presented)
    # db.rollback() expires ORM attributes while a model call or upload runs.
    db.info["presented_access_hash"] = presented
    return session


CurrentSession = Annotated[LoginSession, Depends(current_session)]


def resume_change(db: Session, session: LoginSession) -> None:
    """Slow requests may finish after logout. Recheck before saving their result."""
    begin_change(db)
    presented = db.info.get("presented_access_hash") or session.token_hash
    if verify_access(db, presented) is not session:
        raise HTTPException(401, "请重新登录")


@router.get("/me")
def me(db: Database, session: CurrentSession):
    user = db.get(User, session.user_id)
    return {"id": user.id, "username": user.username}


@router.post("/logout", status_code=204)
def logout(db: Database, session: CurrentSession):
    resume_change(db, session)
    retire(db, session)
    return Response(status_code=204)


@router.post("/refresh")
def refresh(data: RefreshRequest, db: Database, response: Response):
    response.headers["Cache-Control"] = "private, no-store"
    return renew(db, data)


@router.post("/revoke", status_code=204)
def revoke(data: RefreshRequest, db: Database):
    renew(db, data, revoke=True)
    return Response(status_code=204)
