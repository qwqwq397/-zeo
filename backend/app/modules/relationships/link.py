"""Opt-in pairing shares watering and direct messages, never personal records."""

from datetime import timedelta
import secrets
from typing import Annotated

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, StringConstraints
from sqlalchemy import delete, select

from app.db.database import Relationship, User, begin_change, timestamp, utc_now
from app.db.garden import Invitation, Letter, Member, Pair
from app.modules.auth.router import CurrentSession, Database, digest
from app.modules.relationships.router import owned

router = APIRouter(prefix="/link")


class Join(BaseModel):
    code: Annotated[str, StringConstraints(strip_whitespace=True, pattern=r"^[0-9]{8}$")]


class PairAction(BaseModel):
    pair_id: int | None = None


class Note(PairAction):
    text: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=3000)]


@router.get("/{rid}")
def read_link(rid: int, db: Database, session: CurrentSession):
    db.connection().exec_driver_sql("BEGIN")
    owned(db, session.user_id, rid)
    member = db.get(Member, rid)
    if not member:
        return {"partner": "", "pair_id": 0, "items": []}
    partner = db.scalar(select(User.username)
                        .join(Relationship, Relationship.owner_id == User.id)
                        .join(Member, Member.relationship_id == Relationship.id)
                        .where(Member.pair_id == member.pair_id, Member.relationship_id != rid))
    letters = db.scalars(select(Letter).where(
        Letter.pair_id == member.pair_id
    ).order_by(Letter.id))
    return {
        "partner": partner,
        "pair_id": member.pair_id,
        "items": [
            {"mine": row.sender_id == session.user_id, "text": row.text,
             "created_at": timestamp(row.created_at)}
            for row in letters
        ],
    }


@router.post("/{rid}/invite")
def invite(rid: int, db: Database, session: CurrentSession):
    begin_change(db)
    owned(db, session.user_id, rid)
    if db.get(Member, rid):
        raise HTTPException(409, "这段关系已有共养伙伴")
    while True:
        code = str(secrets.randbelow(90_000_000) + 10_000_000)
        key = digest(code)
        if not db.scalar(select(Invitation).where(Invitation.code_hash == key)):
            break
    expires = utc_now() + timedelta(minutes=15)
    db.merge(Invitation(relationship_id=rid, code_hash=key, expires_at=expires))
    db.commit()
    return {"code": code, "expires_at": timestamp(expires)}


@router.post("/{rid}/join")
def join(rid: int, data: Join, db: Database, session: CurrentSession):
    begin_change(db)
    owned(db, session.user_id, rid)
    invitation = db.scalar(select(Invitation).where(
        Invitation.code_hash == digest(data.code), Invitation.expires_at > utc_now()
    ))
    if invitation is None:
        raise HTTPException(404, "邀请码无效或已过期")
    peer = db.get(Relationship, invitation.relationship_id)
    if peer.owner_id == session.user_id:
        raise HTTPException(409, "请让另一个账号输入邀请码")
    both = (rid, peer.id)
    if db.scalar(select(Member).where(Member.relationship_id.in_(both))):
        raise HTTPException(409, "这段关系已有共养伙伴")
    pair = Pair()
    db.add(pair)
    db.flush()
    db.add_all(Member(relationship_id=subject, pair_id=pair.id) for subject in both)
    db.execute(delete(Invitation).where(Invitation.relationship_id.in_(both)))
    db.commit()
    return {"pair_id": pair.id}


@router.post("/{rid}/message")
def send(rid: int, data: Note, db: Database, session: CurrentSession):
    begin_change(db)
    owned(db, session.user_id, rid)
    member = db.get(Member, rid)
    if not member or (data.pair_id is not None and data.pair_id != member.pair_id):
        raise HTTPException(409, "共养关系已改变，请重新打开对话")
    db.add(Letter(pair_id=member.pair_id, sender_id=session.user_id, text=data.text))
    db.commit()
    return {}


@router.post("/{rid}/leave")
def leave(rid: int, db: Database, session: CurrentSession, data: PairAction | None = None):
    begin_change(db)
    owned(db, session.user_id, rid)
    member = db.get(Member, rid)
    current_id = member.pair_id if member else 0
    if data and data.pair_id is not None and data.pair_id != current_id:
        raise HTTPException(409, "共养关系已改变，请刷新后重试")
    db.execute(delete(Invitation).where(Invitation.relationship_id == rid))
    if member:
        # Foreign keys cascade to both memberships and their conversation.
        db.execute(delete(Pair).where(Pair.id == member.pair_id))
    db.commit()
    return {}
