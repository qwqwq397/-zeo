"""Session-bound editing timelines. No private text or attachment paths in manifests."""

from datetime import datetime, timedelta
from hashlib import sha256
import json
from typing import Annotated, Literal
from uuid import uuid4

from fastapi import APIRouter, HTTPException, Response
from fastapi.responses import FileResponse
from pydantic import BaseModel, ConfigDict, Field, StrictBool, model_validator
from sqlalchemy import JSON, ForeignKey, UniqueConstraint, func, select
from sqlalchemy.orm import Mapped, Session, mapped_column

from app.db.database import Base, LoginSession, db_path, utc_now
from app.db.garden import Media, Moment
from app.modules.auth.router import CurrentSession, Database, resume_change
from app.modules.media.router import MEDIA_DIR
from app.modules.moments.film import sources_for
from app.modules.moments.plum_engine import DEFAULT_CLIP_MS, MAX_CLIP_MS
from app.modules.relationships.router import owned

router = APIRouter()
ROOT = db_path.with_name(db_path.name + ".plum")
PRIVATE = {"Cache-Control": "private, no-store"}
ACTIVE = ("queued", "analyzing", "rendering")
Id = Annotated[int, Field(strict=True, ge=1, le=2**63 - 1)]
Style = Literal["bloom", "bud"]


class Job(Base):
    __tablename__ = "plum_jobs"
    __table_args__ = (UniqueConstraint("session_id", "rid", "client_id"),)
    id: Mapped[str] = mapped_column(primary_key=True, default=lambda: uuid4().hex)
    session_id: Mapped[int] = mapped_column(ForeignKey("sessions.id"), index=True)
    rid: Mapped[int] = mapped_column(ForeignKey("relationships.id"))
    client_id: Mapped[str]
    request_digest: Mapped[str]
    spec: Mapped[dict] = mapped_column(JSON)
    timeline: Mapped[dict | None] = mapped_column(JSON)
    export: Mapped[dict | None] = mapped_column(JSON)
    state: Mapped[str] = mapped_column(default="queued", index=True)
    progress: Mapped[int] = mapped_column(default=0)
    detail: Mapped[str] = mapped_column(default="")
    queued_at: Mapped[datetime] = mapped_column(default=utc_now)
    expires: Mapped[datetime] = mapped_column(index=True)

    @property
    def video(self):
        return ROOT / (self.id + ".mp4")

    def status(self):
        return dict(job_id=self.id, state=self.state, progress=self.progress, detail=self.detail)


class SavedFilm(Base):
    """An intentional edit survives logout, with no MP4 or copy of any source."""
    __tablename__ = "plum_films"
    source_id: Mapped[int] = mapped_column(ForeignKey("moments.id"), primary_key=True)
    rid: Mapped[int] = mapped_column(ForeignKey("relationships.id"), index=True)
    spec: Mapped[dict] = mapped_column(JSON)
    timeline: Mapped[dict] = mapped_column(JSON)


class Input(BaseModel):
    model_config = ConfigDict(extra="forbid")


class Choice(Input):
    moment_id: Id
    style: Style
    include_repair: StrictBool = False


class Selection(Input):
    video_moment_id: Id
    items: list[Choice] = Field(max_length=30)
    client_id: str = Field(pattern=r"^[A-Za-z0-9_-]{1,96}$")
    mode: Literal["manual", "auto", "flowers"] = "auto"
    effect_version: int = Field(default=1, strict=True, ge=1, le=2)
    clip_start_ms: int = Field(default=0, strict=True, ge=0, le=86_400_000)
    duration_ms: int = Field(default=DEFAULT_CLIP_MS, strict=True, ge=300, le=MAX_CLIP_MS)

    @model_validator(mode="after")
    def validate_selection(self):
        if self.mode == "flowers" and self.items:
            raise ValueError("只看花迹时不能带入回忆")
        if self.mode != "flowers" and not self.items:
            raise ValueError("请选择至少一条回忆，或切换到只看花迹")
        if len({self.video_moment_id, *(i.moment_id for i in self.items)}) != 1 + len(self.items):
            raise ValueError("duplicate entry")
        return self


class Card(Input):
    target_moment_id: Id
    style: Style
    gesture: str = Field(default="manual", pattern=r"^[A-Za-z_]{1,32}$")
    start_ms: int = Field(strict=True, ge=0)
    end_ms: int = Field(strict=True, gt=0)
    x: float = Field(ge=0, le=1, allow_inf_nan=False)
    y: float = Field(ge=0, le=1, allow_inf_nan=False)
    w: float = Field(ge=.08, le=1, allow_inf_nan=False)
    h: float = Field(ge=.08, le=1, allow_inf_nan=False)


class Export(Input):
    events: list[Card] | None = Field(default=None, max_length=60)
    include_buds: StrictBool = False
    keep_audio: StrictBool = True


def digest(value):
    return sha256(json.dumps(value, sort_keys=True).encode()).hexdigest()


def version(note, asset, repair=False):
    # A repair never contributes to the film unless explicitly selected.
    return digest([note.kind, note.text, note.media_id, asset.filename if asset else "",
                   note.repair if repair else ""])


def snapshot(db, uid, rid, data):
    ids = [data.video_moment_id, *(item.moment_id for item in data.items)]
    (source, clip), *records = sources_for(db, uid, rid, ids)
    if not clip or source.media_type != "video" or not clip.mime.startswith("video/"):
        raise HTTPException(422, "请从一条视频点滴开始制作")
    spec = data.model_dump(exclude={"client_id"})
    # Reuse hand tracking without reading any other posts. Keep this distinct
    # from a normal film whose last authorized card was subsequently revoked.
    if data.mode == "flowers":
        spec.update(mode="auto", flowers_only=True)
    spec["version"] = version(source, clip)
    for item, (note, asset) in zip(spec["items"], records):
        if asset and (note.media_type != "image" or not asset.mime.startswith("image/")):
            raise HTTPException(422, "请选择照片或文字作为回忆")
        if note.kind == "conflict" and item["style"] != "bud":
            raise HTTPException(422, "请单独选择愿意带入片中的心结")
        if item["include_repair"] and (note.kind != "conflict" or not note.repair):
            raise HTTPException(422, "这条点滴没有可带入的和解记录")
        item["version"] = version(note, asset, item["include_repair"])
    return spec


def discard(db, job):
    job.video.unlink(missing_ok=True)
    db.delete(job)


def refresh(db: Session, job: Job):
    """Under a short write transaction, drop revoked cards and invalidate burned-in copies."""
    login = db.get(LoginSession, job.session_id)
    if not login or login.revoked_at or min(login.expires_at, job.expires) <= utc_now():
        discard(db, job)
        return None
    current = validate_sources(db, job, login.user_id)
    if not current:
        discard(db, job)
    return current


def prune_pulls(timeline):
    if "pulls" in timeline:
        starts = {e["start_ms"] for e in timeline["original_events"] if e["gesture"] == "reveal"}
        timeline["pulls"] = [p for p in timeline["pulls"] if p["start_ms"] in starts]


def validate_sources(db, job: Job | SavedFilm, uid: int):
    spec = job.spec
    ids = [spec["video_moment_id"], *(item["moment_id"] for item in spec["items"])]
    try:
        owned(db, uid, job.rid)
    except HTTPException:
        return None
    rows = db.execute(select(Moment, Media).outerjoin(Media, Moment.media_id == Media.id).where(
        Moment.relationship_id == job.rid, Moment.id.in_(ids), Moment.deleted.is_(False)))
    current = {m.id: (m, a) for m, a in rows if not m.media_id or
               (a and a.owner_id == uid and (MEDIA_DIR / a.filename).is_file())}
    src = current.get(ids[0])
    if not src or version(*src) != spec["version"]:
        return None
    valid = [i for i in spec["items"] if i["moment_id"] in current and
             version(*current[i["moment_id"]], i["include_repair"]) == i["version"]]
    if not valid and not (isinstance(job, Job) and spec.get("flowers_only") and not spec["items"]):
        return None
    if len(valid) != len(spec["items"]):
        job.spec = dict(spec, items=valid)
        if job.timeline:
            allowed = {i["moment_id"] for i in valid}
            timeline = dict(job.timeline, notice="部分回忆已变化，已移除，请检查排列后重新导出")
            for key in ("events", "original_events", "suggestions"):
                if key not in timeline:
                    continue
                timeline[key] = [e for e in timeline[key] if e["target_moment_id"] in allowed]
            prune_pulls(timeline)
            job.timeline = timeline
        if isinstance(job, Job):
            job.video.unlink(missing_ok=True)
            job.export = None
            job.state, job.progress = ("ready", 100) if job.timeline else ("queued", 0)
            job.detail = ""
    return current


def get_job(db, login, job_id):
    resume_change(db, login)
    job = db.get(Job, job_id)
    if job and job.session_id == login.id and refresh(db, job):
        return job
    db.commit()
    raise HTTPException(404, "这段回忆已过期或不可用，请重新选择")


def check_capacity(db, login):
    count = db.scalar(select(func.count()).select_from(Job).join(LoginSession).where(
        LoginSession.user_id == login.user_id, Job.state.in_(ACTIVE)))
    if count >= 3:
        raise HTTPException(429, "已有三段视频在处理中，请稍后再试")


@router.post("/relationships/{rid}/gesture-films", status_code=202)
def create(rid: Annotated[int, Field(ge=1, le=2**63 - 1)], data: Selection, db: Database, session: CurrentSession):
    resume_change(db, session)
    # Preserve idempotency of in-flight 1.2.1 requests across the upgrade.
    fingerprint = digest(data.model_dump(exclude={"effect_version"} if data.effect_version == 1 else set()))
    job = db.scalar(select(Job).where(Job.rid == rid, Job.session_id == session.id,
                                      Job.client_id == data.client_id))
    if job and refresh(db, job):
        if job.request_digest != fingerprint:
            raise HTTPException(409, "素材或片段已变化，请重新制作")
    else:
        check_capacity(db, session)
        job = Job(session_id=session.id, rid=rid, client_id=data.client_id,
                  request_digest=fingerprint, spec=snapshot(db, session.user_id, rid, data),
                  expires=min(utc_now() + timedelta(days=1), session.expires_at))
        db.add(job)
    db.commit()
    return job.status()


@router.get("/gesture-films/{job_id}")
def status(job_id: str, response: Response, db: Database, session: CurrentSession):
    job = get_job(db, session, job_id)
    db.commit()
    response.headers.update(PRIVATE)
    return job.status()


@router.get("/gesture-films/{job_id}/manifest")
def manifest(job_id: str, response: Response, db: Database, session: CurrentSession):
    job = get_job(db, session, job_id)
    db.commit()
    if not job.timeline:
        raise HTTPException(409, "还没有可用的画面")
    response.headers.update(PRIVATE)
    return public_timeline(job)


def public_timeline(job):
    return dict(job.timeline, available_ids=[i["moment_id"] for i in job.spec["items"]])


def checked_cards(cards, spec, duration):
    styles = {i["moment_id"]: i["style"] for i in spec["items"]}
    last = 0
    for e in cards:
        if (styles.get(e.target_moment_id) != e.style or not last <= e.start_ms < e.end_ms <= duration
                or e.end_ms - e.start_ms < min(300, duration)
                or e.x + e.w > 1.0001 or e.y + e.h > 1.0001):
            raise HTTPException(422, "请检查回忆来源、位置和时间，卡片不能重叠")
        last = e.end_ms
    return [e.model_dump() for e in cards]


@router.post("/gesture-films/{job_id}/exports", status_code=202)
def export(job_id: str, data: Export, db: Database, session: CurrentSession):
    job = get_job(db, session, job_id)
    if not job.timeline or job.state in ACTIVE:
        raise HTTPException(409, "请等待当前处理结束后再导出")
    check_capacity(db, session)
    if data.events is not None:
        events = checked_cards(data.events, job.spec, job.timeline["duration_ms"])
        job.timeline = dict(job.timeline, events=events)
    job.export = data.model_dump(exclude={"events"})
    job.state, job.progress, job.detail, job.queued_at = "queued", 0, "", utc_now()
    job.video.unlink(missing_ok=True)
    db.commit()
    return job.status()


@router.get("/gesture-films/{job_id}/video")
def video(job_id: str, db: Database, session: CurrentSession):
    job = get_job(db, session, job_id)
    db.commit()
    if job.state != "done" or not job.video.is_file():
        raise HTTPException(409, "请先导出当前版本")
    return FileResponse(job.video, media_type="video/mp4", headers=PRIVATE, filename="plum.mp4")


@router.delete("/gesture-films/{job_id}")
def cancel(job_id: str, db: Database, session: CurrentSession):
    resume_change(db, session)
    job = db.get(Job, job_id)
    if job and job.session_id == session.id:
        discard(db, job)
        db.commit()
    return {"job_id": job_id, "state": "cancelled"}


class SaveEdit(Input):
    events: list[Card] = Field(min_length=1, max_length=60)


def invalidate_moment(db: Session, moment: Moment, uid: int):
    """Called during a source transaction, after mutation and before commit."""
    for saved in db.scalars(select(SavedFilm).where(SavedFilm.rid == moment.relationship_id)):
        if not validate_sources(db, saved, uid):
            db.delete(saved)
    for job in db.scalars(select(Job).where(Job.rid == moment.relationship_id)):
        refresh(db, job)


@router.post("/gesture-films/{job_id}/save")
def save_edit(job_id: str, data: SaveEdit, db: Database, session: CurrentSession):
    job = get_job(db, session, job_id)
    if not job.timeline or job.state in ACTIVE:
        raise HTTPException(409, "请等待处理完成后再保存")
    events = checked_cards(data.events, job.spec, job.timeline["duration_ms"])
    shown = {e["target_moment_id"] for e in events}
    spec = dict(job.spec, items=[i for i in job.spec["items"] if i["moment_id"] in shown])
    timeline = dict(job.timeline, original_events=events, events=events)
    # An interactive copy must never include references to unused suggestions.
    timeline.pop("suggestions", None)
    prune_pulls(timeline)
    if timeline.get("effect_version") == 2:
        timeline["notice"] = ""
    source = spec["video_moment_id"]
    row = db.get(SavedFilm, source)
    if not row:
        row = SavedFilm(source_id=source, rid=job.rid)
        db.add(row)
    row.spec, row.timeline = spec, timeline
    db.commit()
    return {"saved": True, "count": len(events)}


SAVED = "/relationships/{rid}/moments/{mid}/plum"
PathId = Annotated[int, Field(gt=0, le=2**63 - 1)]


def saved_edit(db, login, rid, mid):
    resume_change(db, login)
    owned(db, login.user_id, rid)
    row = db.scalar(select(SavedFilm).where(SavedFilm.rid == rid, SavedFilm.source_id == mid))
    if row:
        current = validate_sources(db, row, login.user_id)
        if current:
            return row, current
        db.delete(row)
        db.flush()
    return None, None


@router.get(SAVED)
def saved_status(rid: PathId, mid: PathId, response: Response, db: Database, session: CurrentSession):
    row, _ = saved_edit(db, session, rid, mid)
    db.commit()
    response.headers.update(PRIVATE)
    return {"saved": bool(row), "count": len(row.timeline["events"]) if row else 0}


@router.post(SAVED + "/open")
def open_edit(rid: PathId, mid: PathId, response: Response, db: Database, session: CurrentSession):
    from app.modules.moments.router import show

    row, sources = saved_edit(db, session, rid, mid)
    if not row:
        db.commit()
        raise HTTPException(404, "这段互动回忆已不可用")
    items = []
    for i in row.spec["items"]:
        note = show(sources[i["moment_id"]][0])
        if not i["include_repair"]:
            note["repair"] = ""
        items.append(dict(moment_id=i["moment_id"], style=i["style"],
                          include_repair=i["include_repair"], moment=note))
    job = Job(session_id=session.id, rid=rid, client_id=uuid4().hex,
              spec=row.spec, timeline=row.timeline, request_digest=digest(row.spec),
              state="ready", progress=100,
              expires=min(utc_now() + timedelta(days=1), session.expires_at))
    db.add(job)
    db.commit()
    response.headers.update(PRIVATE)
    return dict(job.status(), mode=row.spec["mode"], items=items, manifest=public_timeline(job))


@router.delete(SAVED)
def remove_edit(rid: PathId, mid: PathId, db: Database, session: CurrentSession):
    row, _ = saved_edit(db, session, rid, mid)
    if row:
        db.delete(row)
    db.commit()
    return {"saved": False}

