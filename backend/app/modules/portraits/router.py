"""Authenticated, relationship-scoped archive. Only a separate worker can send photos."""

from datetime import date
from typing import Annotated, Literal
from uuid import UUID

from fastapi import APIRouter, HTTPException, Path as RoutePath, Response
from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator
from sqlalchemy import select

from app.db.database import Relationship, timestamp
from app.db.garden import Media, Moment
from app.modules.auth.router import CurrentSession, Database, resume_change
from app.modules.media.router import MEDIA_DIR
from app.modules.portraits.archive import (
    CONSENT, MAX_ACTIVE, MAX_GLB, PAID_CONSENT, PENDING, READABLE, CloudJob, Take,
    can_sample, expired, forget, paid_continuation, path_for, remaining, revoke_moment,
    source, unlink_files,
)
from app.modules.relationships.router import owned

router = APIRouter(prefix="/relationships/{rid}/portraits")
Relation = Annotated[int, RoutePath(gt=0, le=2**63-1)]
Key = Annotated[str, RoutePath(pattern=r"^[0-9a-f]{32}$")]
Coordinate = Annotated[float, Field(ge=0, le=1, allow_inf_nan=False)]
NO_CACHE = {"Cache-Control": "private, no-store", "X-Content-Type-Options": "nosniff"}


class Frame(BaseModel):
    model_config = ConfigDict(extra="forbid")
    rotation: Literal[0, 90, 180, 270] = 0
    left: Coordinate = 0
    top: Coordinate = 0
    right: Coordinate = 1
    bottom: Coordinate = 1

    @model_validator(mode="after")
    def rectangle(self):
        if self.right - self.left < .01 or self.bottom - self.top < .01:
            raise ValueError("empty crop")
        return self


class Selection(BaseModel):
    model_config = ConfigDict(extra="forbid")
    moment_id: int = Field(gt=0, le=2**63-1)
    media_id: int = Field(gt=0, le=2**63-1)
    client_id: UUID
    captured_on: str = Field(pattern=r"^(?:[0-9]{4}(?:-[0-9]{2}-[0-9]{2})?)?$")
    frame: Frame
    consent: Literal[CONSENT, PAID_CONSENT] | None = None

    @field_validator("captured_on")
    @classmethod
    def valid_day(cls, value: str) -> str:
        if value:
            date.fromisoformat(value + "-01-01" if len(value) == 4 else value)
        return value


def describe(take: Take) -> dict:
    return {
        "id": take.id, "moment_id": take.moment_id, "media_id": take.media_id,
        "state": "expired" if expired(take) else take.state,
        "captured_on": take.captured_on, "frame": take.frame, "sample": take.sample,
        "created_at": timestamp(take.created_at),
        "generated_at": timestamp(take.generated_at) if take.generated_at else None,
        "error": take.error,
        "phase": take.cloud.phase if take.cloud else "",
    }


def unavailable():
    return HTTPException(404, "这份立体回忆已不可用，请回到点滴刷新")


def require_take(db, uid: int, rid: int, key: str) -> Take:
    take = db.get(Take, key)
    if (not take or take.relationship_id != rid or take.state == "discarded"
            or (take.sample and not can_sample(db, uid))
            or not source(db, rid, take.moment_id, take.media_id, uid)):
        raise unavailable()
    return take


@router.get("")
def timeline(rid: Relation, response: Response, db: Database, session: CurrentSession):
    uid = session.user_id
    person = owned(db, uid, rid)
    sandbox = can_sample(db, uid)
    capacity = None if sandbox else remaining(db, uid)
    response.headers.update(NO_CACHE)
    rows = db.execute(
        select(Take, Media.filename)
        .join(Moment, Take.moment_id == Moment.id)
        .join(Media, Moment.media_id == Media.id)
        .where(Take.relationship_id == rid, Take.sample == sandbox,
               Take.state.in_((*PENDING, "saved")), Moment.relationship_id == rid,
               Moment.deleted.is_(False), Moment.media_type == "image",
               Media.owner_id == uid, Media.id == Take.media_id)
        .order_by(Take.captured_on.desc(), Take.created_at.desc(), Take.id.desc())
    )
    return {
        "name": person.display_name,
        "mode": "sample" if sandbox else "hunyuan" if capacity is not None else "disabled",
        "remaining": capacity or 0,
        "paid_continuation": capacity is not None and paid_continuation(db),
        "items": [describe(take) for take, filename in rows if (MEDIA_DIR / filename).is_file()],
    }


@router.post("", status_code=202)
def start(rid: Relation, data: Selection, db: Database, session: CurrentSession):
    resume_change(db, session)
    uid = session.user_id
    owned(db, uid, rid)
    sandbox = can_sample(db, uid)
    if not source(db, rid, data.moment_id, data.media_id, uid):
        raise unavailable()
    prior = db.scalar(select(Take).where(Take.relationship_id == rid,
                                         Take.client_id == str(data.client_id)))
    if prior:
        if (prior.state == "discarded" or prior.sample != sandbox
                or data.consent != (prior.cloud.consent if prior.cloud else None)
                or prior.moment_id != data.moment_id
                or prior.media_id != data.media_id or prior.captured_on != data.captured_on
                or prior.frame != data.frame.model_dump()):
            raise HTTPException(409, "这次操作已变更，请刷新档案")
        return describe(prior)
    if sandbox:
        if data.consent is not None:
            raise HTTPException(409, "示例花园只能体验陶俑，请刷新档案")
    else:
        # Resolve retries before checking capacity: a lost 202 may be the last slot.
        capacity = remaining(db, uid)
        if capacity is None:
            raise HTTPException(503, "立体形象服务暂时不可用，照片未发出")
        paid = paid_continuation(db)
        if not data.consent:
            raise HTTPException(422, "请先确认使用照片和生成额度")
        if data.consent != (PAID_CONSENT if paid else CONSENT):
            # The free count is only an estimate. The provider may bill sooner,
            # so require the new notice even while local free slots remain.
            if paid:
                raise HTTPException(409, "请更新梅间并确认计费提示后再生成，照片未发出")
            raise HTTPException(409, "生成方式已变更，请刷新并重新确认，照片未发出")
        owners = db.scalars(select(Relationship.owner_id).select_from(Take)
                            .join(Relationship, Relationship.id == Take.relationship_id)
                            .where(Take.sample.is_(False), Take.state.in_(("queued", "processing")))
                            .limit(MAX_ACTIVE)).all()
        if uid in owners:
            raise HTTPException(409, "你还有一个立体形象正在制作，请稍后再试")
        if capacity < 1 and not paid:
            raise HTTPException(429, "当前没有可用的生成额度，照片未发出")
        if len(owners) >= MAX_ACTIVE:
            raise HTTPException(409, "当前制作人数较多，请稍后再试。本次未消耗额度")
    pending = select(Take.id).where(Take.moment_id == data.moment_id, Take.state.in_(PENDING))
    if db.scalar(pending):
        raise HTTPException(409, "这张照片还有未结束的任务，请刷新后继续")
    if db.scalar(select(Take.id).where(Take.relationship_id == rid,
                                        Take.state.in_(("queued", "processing")))):
        raise HTTPException(409, "当前人物还有一个任务正在准备，请稍后再试")
    take = Take(relationship_id=rid, moment_id=data.moment_id, media_id=data.media_id,
                captured_on=data.captured_on, client_id=str(data.client_id),
                frame=data.frame.model_dump(), sample=sandbox)
    if not sandbox:
        take.cloud = CloudJob(consent=data.consent)
    db.add(take)
    db.commit()
    return describe(take)


@router.get("/{key}")
def status(rid: Relation, key: Key, response: Response, db: Database, session: CurrentSession):
    response.headers.update(NO_CACHE)
    return describe(require_take(db, session.user_id, rid, key))


@router.post("/{key}/save")
def save(rid: Relation, key: Key, db: Database, session: CurrentSession):
    resume_change(db, session)
    take = require_take(db, session.user_id, rid, key)
    if take.state == "saved":
        return describe(take)
    if expired(take):
        raise HTTPException(410, "预览已过期，请放弃后重新制作")
    if take.state != "preview" or not all(path_for(take, s).is_file() for s in (".glb", ".jpg")):
        raise HTTPException(409, "请等模型准备好再保存")
    previous = db.scalar(select(Take).where(Take.moment_id == take.moment_id, Take.state == "saved"))
    stale = forget(previous) if previous else []
    db.flush()  # Release the unique saved slot before promoting its replacement.
    take.state = "saved"
    db.commit()
    unlink_files(stale)
    return describe(take)


@router.post("/{key}/discard")
def discard(rid: Relation, key: Key, db: Database, session: CurrentSession):
    resume_change(db, session)
    take = require_take(db, session.user_id, rid, key)
    if take.state == "saved":
        raise HTTPException(409, "这份回忆已保存，请回到时间轴查看")
    stale = forget(take)
    db.commit()
    unlink_files(stale)
    return {}


@router.post("/{key}/delete")
def remove(rid: Relation, key: Key, db: Database, session: CurrentSession):
    resume_change(db, session)
    take = require_take(db, session.user_id, rid, key)
    if take.state != "saved":
        raise HTTPException(409, "档案已更新，请刷新")
    stale = revoke_moment(db, take.moment_id)
    db.commit()
    unlink_files(stale)
    return {}


@router.get("/{key}/{asset}")
def read_file(rid: Relation, key: Key, asset: Literal["cover", "model"],
              db: Database, session: CurrentSession):
    take = require_take(db, session.user_id, rid, key)
    if take.state not in READABLE or expired(take):
        raise unavailable()
    suffix, mime, limit = ((".glb", "model/gltf-binary", MAX_GLB) if asset == "model"
                           else (".jpg", "image/jpeg", 512 * 1024))
    try:
        with path_for(take, suffix).open("rb") as stream:
            payload = stream.read(limit + 1)
    except OSError:
        raise unavailable()
    if not payload or len(payload) > limit:
        raise unavailable()
    return Response(payload, media_type=mime, headers=NO_CACHE)
