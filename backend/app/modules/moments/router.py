from datetime import date as CalendarDate, datetime, timedelta
from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, Query
from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator
from sqlalchemy import or_, select
from sqlalchemy.orm import Session

from app.db.database import Relationship, begin_change, timestamp, utc_now
from app.db.frames import forget_practice_moment
from app.db.garden import Media, MediaReceipt, Moment
from app.modules.auth.router import CurrentSession, Database
from app.modules.moments.plum_jobs import invalidate_moment
from app.modules.media.router import MEDIA_DIR, remove_file
from app.modules.portraits.archive import revoke_moment, unlink_files
from app.modules.relationships.router import owned

router = APIRouter()
Kind = Literal["sweet", "daily", "conflict"]


class NewMoment(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True)
    client_id: str = Field(min_length=1, max_length=128)
    kind: Kind
    text: str = Field(default="", max_length=6000)
    media_id: int | None = Field(default=None, gt=0, le=2**63 - 1)
    effect: str = Field(default="", max_length=96)

    @model_validator(mode="after")
    def require_content(self):
        if not self.text and self.media_id is None:
            raise ValueError("empty moment")
        return self


class Resolution(BaseModel):
    relationship_id: int | None = Field(None, strict=True, gt=0, lt=2**63)
    only_if_unrepaired: bool = Field(False, strict=True)
    # Empty means the editor opened an unresolved conflict. Older clients omit this field.
    expected_repair: str | None = Field(None, strict=True, max_length=2000)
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


def readable(uid: int, rid: int):
    return (select(Moment, Media).join(Relationship, Relationship.id == Moment.relationship_id)
            .outerjoin(Media, Media.id == Moment.media_id)
            .where(Relationship.owner_id == uid, Moment.relationship_id == rid,
                   Moment.deleted.is_(False), or_(Moment.media_id.is_(None), Media.owner_id == uid)))


@router.get("/relationships/{rid}/moments/{mid}")
def detail(rid: int, mid: int, db: Database, session: CurrentSession):
    result = db.execute(readable(session.user_id, rid).where(Moment.id == mid)).first()
    if result is None or (result[1] and not (MEDIA_DIR / result[1].filename).is_file()):
        raise HTTPException(404, "这条点滴已不可用")
    return show(result[0])


@router.get("/relationships/{rid}/moments")
def page(rid: int, db: Database, session: CurrentSession,
         cursor: Annotated[str | None, Query(max_length=72)] = None,
         limit: Annotated[int, Query(ge=1, le=100)] = 20,
         kind: Kind | None = None, q: Annotated[str, Query(max_length=128)] = "",
         date: CalendarDate | None = None, photos_only: bool = False):
    owned(db, session.user_id, rid)
    query = readable(session.user_id, rid)
    if photos_only:
        query = query.where(Moment.media_type == "image", Media.id.is_not(None))
    if kind:
        query = query.where(Moment.kind == kind)
    if q.strip():
        query = query.where(Moment.text.contains(q.strip(), autoescape=True))
    if date is not None:
        if not 1970 <= date.year <= 9998:
            raise HTTPException(422, "日期超出范围")
        start = datetime.combine(date, datetime.min.time()) - timedelta(hours=8)
        query = query.where(Moment.created_at >= start, Moment.created_at < start + timedelta(days=1))
    if cursor:
        try:
            scope, instant, index = cursor.split(".")
            then = datetime.strptime(instant, "%Y%m%d%H%M%S%f")
            before_id = int(index)
            if int(scope) != rid or not 0 < before_id < 2**63:
                raise ValueError
        except (ValueError, OverflowError):
            raise HTTPException(422, "列表位置已失效，请刷新") from None
        query = query.where(or_(Moment.created_at < then,
                                (Moment.created_at == then) & (Moment.id < before_id)))
    records = db.scalars(query.order_by(Moment.created_at.desc(), Moment.id.desc()).limit(limit + 1)).all()
    more = None
    if len(records) > limit:
        last = records[limit - 1]
        more = f"{rid}.{last.created_at:%Y%m%d%H%M%S%f}.{last.id}"
    return {"items": [show(row) for row in records[:limit]], "next_cursor": more}


@router.post("/moments/{rid}")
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
        ticket = db.scalar(select(MediaReceipt).where(MediaReceipt.media_id == data.media_id))
        if (attachment is None or not (MEDIA_DIR / attachment.filename).is_file() or
                (ticket and (ticket.relationship_id != rid or ticket.owner_id != session.user_id))):
            raise HTTPException(404, "请重新上传照片或视频")
        if db.scalar(select(Moment.id).where(Moment.media_id == data.media_id)):
            raise HTTPException(409, "这个附件已经发布过了")
        if ticket and ticket.expires_at <= utc_now():
            raise HTTPException(410, "草稿已过期，请重新上传")
        row.media_type = attachment.mime.split("/")[0]
    db.add(row)
    db.commit()
    return show(row)


@router.post("/moments/{mid}/repair")
def resolve(mid: int, data: Resolution, db: Database, session: CurrentSession):
    begin_change(db)
    row = find(db, session.user_id, mid)
    if row.deleted:
        raise HTTPException(404, "这条点滴不存在")
    if row.kind != "conflict":
        raise HTTPException(422, "仅矛盾记录支持写下和解")
    if data.relationship_id is not None and row.relationship_id != data.relationship_id:
        raise HTTPException(404, "这条点滴不在当前关系中")
    if data.only_if_unrepaired and row.repair:
        raise HTTPException(409, "已写过和解，请回到点滴查看")
    if row.repair == data.repair:
        return show(row)
    if data.expected_repair is not None and row.repair != data.expected_repair:
        raise HTTPException(409, "和解已在别处更新，请核对最新内容再保存")
    row.repair = data.repair
    invalidate_moment(db, row, session.user_id)
    db.commit()
    return show(row)


@router.post("/moments/{mid}/delete")
def discard(mid: int, db: Database, session: CurrentSession):
    begin_change(db)
    row = find(db, session.user_id, mid)
    if row.deleted:
        return {}
    media = db.get(Media, row.media_id) if row.media_id else None
    portraits = revoke_moment(db, row.id)
    forget_practice_moment(db, row.id)
    row.deleted = True
    row.media_id = None
    row.kind = row.text = row.effect = row.repair = row.media_type = ""
    invalidate_moment(db, row, session.user_id)
    if media:
        db.flush()
        db.delete(media)
    db.commit()
    unlink_files(portraits)
    if media:
        remove_file(media.filename)
    return {}
