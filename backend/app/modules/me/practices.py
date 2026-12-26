"""A private, user-defined practice. Posting a moment alone never advances it."""

from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, Path, Response
from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator
from sqlalchemy import select

from app.db.database import timestamp
from app.db.frames import Practice, PracticeEvent
from app.db.garden import Moment
from app.modules.auth.router import CurrentSession, Database, resume_change
from app.modules.relationships.router import owned

router = APIRouter(prefix="/practices")
RowId = Annotated[int, Path(gt=0, le=2**63 - 1)]
Step = Annotated[str, StringConstraints(min_length=1, max_length=200)]
Level = Annotated[int, Field(ge=0, le=3)]
Target = Annotated[int, Field(ge=1, le=3)]


class Change(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, strict=True)
    client_id: str = Field(min_length=1, max_length=128)


class NewPractice(Change):
    title: str = Field(min_length=1, max_length=500)
    steps: list[Step] = Field(default_factory=list, max_length=3)
    start: Level = 0
    target: Target = 1
    observed: Level | None = None

    @model_validator(mode="after")
    def validate_plan(self):
        if self.steps:
            if len(self.steps) != 3 or self.start > self.target:
                raise ValueError("three steps required with a reachable target")
        elif self.start != 0 or self.target != 1 or self.observed is not None:
            raise ValueError("a free-text practice has no scale")
        return self


class Event(Change):
    base_revision: int = Field(gt=0, le=2**63 - 1)
    action: Literal["link", "unlink", "complete", "undo", "pause", "resume", "target", "delete"]
    moment_id: int | None = Field(default=None, gt=0, le=2**63 - 1)
    target: Target | None = None

    @model_validator(mode="after")
    def validate_event(self):
        if (self.action in ("link", "unlink")) != (self.moment_id is not None):
            raise ValueError("invalid moment reference")
        if (self.action == "target") != (self.target is not None):
            raise ValueError("invalid target")
        return self


def snapshot(practice: Practice, revision: int | None = None) -> dict:
    """Replay only through the requested revision on a retry, without storing duplicate text."""
    revision = revision or practice.revision
    current = practice.plan["start"]
    target = practice.plan["target"]
    paused = False
    moments = {}
    history = []
    for event in practice.events:
        if event.revision > revision:
            break
        if event.action in ("link", "unlink"):
            # A deleted moment is erased from historical responses too.
            if event.moment_id is None:
                continue
            if event.action == "link":
                moments[event.moment_id] = None
            else:
                moments.pop(event.moment_id, None)
        current, target, paused = event.current, event.target, event.paused
        history.append({
            "action": event.action, "current": current, "target": target,
            "moment_id": event.moment_id, "created_at": timestamp(event.created_at),
        })
    return {
        **practice.plan, "id": practice.id, "revision": revision, "current": current,
        "target": target, "paused": paused, "moment_ids": list(moments), "events": history,
    }


@router.get("/{rid}")
def list_practices(rid: RowId, response: Response, db: Database, session: CurrentSession):
    # Fetch plans and their ordered events against a single database snapshot.
    response.headers["Cache-Control"] = "private, no-store"
    db.connection().exec_driver_sql("BEGIN")
    owned(db, session.user_id, rid)
    rows = db.scalars(select(Practice).where(
        Practice.relationship_id == rid, Practice.deleted_by.is_(None),
    ).order_by(Practice.id.desc()))
    return {"items": [snapshot(row) for row in rows]}


@router.post("/{rid}")
def create_practice(rid: RowId, data: NewPractice, db: Database, session: CurrentSession):
    resume_change(db, session)
    owned(db, session.user_id, rid)
    plan = data.model_dump(exclude={"client_id"})
    existing = db.scalar(select(Practice).where(
        Practice.relationship_id == rid, Practice.client_id == data.client_id,
    ))
    if existing:
        if existing.deleted_by:
            raise HTTPException(409, "这项练习已删除")
        if existing.plan != plan:
            raise HTTPException(409, "这次创建已经提交，请刷新练习")
        return snapshot(existing, 1)
    practice = Practice(relationship_id=rid, client_id=data.client_id, plan=plan, events=[])
    db.add(practice)
    db.commit()
    return snapshot(practice)


def advance(practice: Practice, data: Event) -> PracticeEvent:
    state = snapshot(practice)
    current, target, paused = state["current"], state["target"], state["paused"]
    if data.action == "complete":
        if paused or current >= target:
            raise HTTPException(409, "练习已暂停或达到目标")
        current += 1
    elif data.action == "undo":
        if current <= state["start"]:
            raise HTTPException(409, "已回到起点")
        current -= 1
    elif data.action == "pause":
        if paused:
            raise HTTPException(409, "练习已暂停")
        paused = True
    elif data.action == "resume":
        if not paused:
            raise HTTPException(409, "练习没有暂停")
        paused = False
    elif data.action == "target":
        if not state["steps"] or data.target < current:
            raise HTTPException(422, "请选择不低于当前进度的目标")
        target = data.target
    elif data.action == "link" and data.moment_id in state["moment_ids"]:
        raise HTTPException(409, "这条点滴已关联")
    elif data.action == "unlink" and data.moment_id not in state["moment_ids"]:
        raise HTTPException(409, "这条点滴未关联")
    return PracticeEvent(
        revision=practice.revision + 1, client_id=data.client_id, action=data.action,
        current=current, target=target, paused=paused, moment_id=data.moment_id,
    )


@router.post("/{rid}/{practice_id}/events")
def add_event(rid: RowId, practice_id: RowId, data: Event, db: Database, session: CurrentSession):
    resume_change(db, session)
    owned(db, session.user_id, rid)
    practice = db.scalar(select(Practice).where(
        Practice.id == practice_id, Practice.relationship_id == rid,
    ))
    if not practice:
        raise HTTPException(404, "找不到这项练习")
    if practice.deleted_by:
        if (data.action == "delete" and practice.deleted_by == data.client_id
                and data.base_revision + 1 == practice.revision):
            return {"id": practice_id, "deleted": True}
        raise HTTPException(404, "找不到这项练习")
    if data.moment_id is not None and not db.scalar(select(Moment.id).where(
        Moment.id == data.moment_id, Moment.relationship_id == rid, Moment.deleted.is_(False),
    )):
        raise HTTPException(404, "这条点滴已不可用")

    # Match the original request before checking for a stale revision.
    for event in practice.events:
        if event.client_id == data.client_id:
            if (event.revision != data.base_revision + 1 or data.action != event.action
                    or data.moment_id != event.moment_id
                    or (data.action == "target" and data.target != event.target)):
                raise HTTPException(409, "这次操作已经提交，请刷新练习")
            return snapshot(practice, event.revision)
    if data.base_revision != practice.revision:
        raise HTTPException(409, "练习已更新，请刷新后重试")
    if data.action == "delete":
        practice.events.clear()
        practice.plan = {}
        practice.deleted_by = data.client_id
        practice.revision += 1
        db.commit()
        return {"id": practice_id, "deleted": True}
    event = advance(practice, data)
    practice.revision = event.revision
    practice.events.append(event)
    db.commit()
    return snapshot(practice)
