from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db.database import Relationship, begin_change, timestamp
from app.db.garden import Media, Moment
from app.modules.auth.router import CurrentSession, Database
from app.modules.media.router import remove_file
from app.modules.relationships.router import owned

router = APIRouter(prefix="/moments")
Kind = Literal["sweet", "daily", "conflict"]


class NewMoment(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True)
    client_id: str = Field(min_length=1, max_length=128)
    kind: Kind
    text: str = Field(default="", max_length=6000)
    media_id: int | None = Field(default=None, gt=0)
    effect: str = Field(default="", max_length=96)

    @model_validator(mode="after")
    def require_content(self):
        if not self.text and self.media_id is None:
            raise ValueError("empty moment")
        return self


class Resolution(BaseModel):
    repair: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=2000)]


def show(row: Moment) -> dict:
    return {
        "id": row.id, "kind": row.kind, "text": row.text,
        "media_id": row.media_id, "media_type": row.media_type,
        "effect": row.effect, "repair": row.repair, "created_at": timestamp(row.created_at),
    }


def find(db: Session, user_id: int, moment_id: int) -> Moment:
    row = db.scalar(select(Moment).join(Relationship).where(
        Moment.id == moment_id, Relationship.owner_id == user_id
    ))
    if row is None:
        raise HTTPException(404, "这条点滴不存在")
    return row


@router.post("/{rid}")
def publish(rid: int, data: NewMoment, db: Database, session: CurrentSession):
    begin_change(db)
    owned(db, session.user_id, rid)
    prior = db.scalar(select(Moment).where(
        Moment.relationship_id == rid, Moment.client_id == data.client_id
    ))
    if prior:
        if prior.deleted:
            raise HTTPException(409, "这条点滴已删除")
        if any(getattr(prior, key) != value for key, value in data.model_dump().items()):
            raise HTTPException(409, "这条点滴已发布，请刷新后查看")
        return show(prior)

    row = Moment(relationship_id=rid, **data.model_dump())
    if data.media_id is not None:
        attachment = db.scalar(select(Media).where(
            Media.id == data.media_id, Media.owner_id == session.user_id
        ))
        if attachment is None:
            raise HTTPException(404, "请重新上传照片或视频")
        if db.scalar(select(Moment.id).where(Moment.media_id == data.media_id)):
            raise HTTPException(409, "这个附件已经发布过了")
        row.media_type = attachment.mime.split("/")[0]
    db.add(row)
    db.commit()
    return show(row)


@router.post("/{mid}/repair")
def resolve(mid: int, data: Resolution, db: Database, session: CurrentSession):
    begin_change(db)
    row = find(db, session.user_id, mid)
    if row.deleted:
        raise HTTPException(404, "这条点滴不存在")
    if row.kind != "conflict":
        raise HTTPException(422, "仅矛盾记录支持写下和解")
    row.repair = data.repair
    db.commit()
    return show(row)


@router.post("/{mid}/delete")
def discard(mid: int, db: Database, session: CurrentSession):
    begin_change(db)
    row = find(db, session.user_id, mid)
    if row.deleted:
        return {}
    media = db.get(Media, row.media_id) if row.media_id else None
    row.deleted = True
    row.media_id = None
    row.kind = row.text = row.effect = row.repair = row.media_type = ""
    if media:
        db.flush()
        db.delete(media)
    db.commit()
    if media:
        remove_file(media.filename)
    return {}
