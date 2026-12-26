"""One serial TokenHub worker. Resolve the owner per job. Never replay a POST."""

import fcntl
import logging
import os
import shutil
import signal
from collections.abc import Callable
from contextlib import contextmanager
from datetime import datetime
from pathlib import Path
from threading import Event
from time import monotonic

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db.database import Relationship, begin_change, engine, utc_now
from app.environment import BETA
from app.modules.portraits import tencent
from app.modules.portraits.archive import (
    CONSENT, MAX_ACTIVE, MAX_GLB, PAID_CONSENT, QUEUE_TTL, REMOTE_TTL, ROOT, Generator,
    PaidContinuation, SampleGarden, SharedGenerator, Take, forget, paid_continuation,
    path_for, source, unlink_files, used_attempts,
)
from app.modules.portraits.glb import check_model
from app.modules.portraits.worker import crop, jpeg, stage

LOG = logging.getLogger(__name__)
ACTIVE = ("queued", "processing")
UNKNOWN = "暂时无法确认提交结果，已停止重试，请勿重复生成"
TIMEOUT = "未能及时取回立体形象，本次可能已消耗额度"
MODELS = ROOT / "models"


def paid_enabled() -> bool:
    return BETA and os.environ.get("MEIJIAN_PORTRAIT_PAID_CONTINUATION") == "1"


@contextmanager
def writing():
    with Session(engine, expire_on_commit=False) as db:
        begin_change(db)
        yield db
        db.commit()


def _fail(take: Take, message: str, uncertain=False):
    take.state, take.error = "failed", message
    if take.cloud:
        take.cloud.phase = "uncertain" if uncertain else "failed"
        take.cloud.remote_id = None


def _current(db: Session, uid: int, key: str) -> tuple[Take, Path] | None:
    """Revalidate at each boundary, including after every wait or blocking call."""
    take = db.get(Take, key)
    if not take or take.sample or take.state not in ACTIVE:
        return None
    job = take.cloud
    if (not job or job.consent not in (CONSENT, PAID_CONSENT) or db.get(SampleGarden, uid)
            or db.scalar(select(Relationship.owner_id).where(Relationship.id == take.relationship_id)) != uid):
        _fail(take, "生成授权已变更，请重新打开档案")
        return None
    photo = source(db, take.relationship_id, take.moment_id, take.media_id, uid)
    if not photo:
        forget(take)
        return None
    now = utc_now()
    if not job.submitted_at and take.created_at + QUEUE_TTL <= now:
        _fail(take, "等待超时，照片未发出。请重新确认")
        return None
    if job.submitted_at and job.submitted_at + REMOTE_TTL <= now:
        _fail(take, TIMEOUT)
        return None
    return take, photo


def _change(uid: int, key: str, phase: str, remote_id: str | None = None) -> bool:
    with writing() as db:
        current = _current(db, uid, key)
        if not current:
            return False
        job = current[0].cloud
        job.phase = phase
        if remote_id:
            job.remote_id = remote_id
        return True


def _publish(uid: int, key: str, cover: bytes, model: bytes):
    files = []
    try:
        for payload in (cover, model):
            files.append(stage(MODELS, payload))
        with writing() as db:
            current = _current(db, uid, key)
            if not current:
                return
            take, _ = current
            files[0].replace(path_for(take, ".jpg"))
            files[1].replace(path_for(take, ".glb"))
            take.state, take.generated_at = "preview", utc_now()
            take.cloud.phase, take.cloud.remote_id = "ready", None
    finally:
        unlink_files(files)


def _submit(uid: int, key: str, limit: int, secret: str, stop: Event) -> None:
    # Prepare only the confirmed crop. Never write a high-resolution input copy.
    with writing() as db:
        current = _current(db, uid, key)
        if not current:
            return
        take, photo = current
        frame = take.frame
    if shutil.disk_usage(MODELS).free < MAX_GLB + int(os.getenv("MEIJIAN_MIN_FREE_BYTES", 512 * 1024**2)):
        raise tencent.ProviderError("服务器空间不足，照片未发出")
    try:
        picture = crop(photo, frame)
        payload = jpeg(picture, 1536)
        if min(picture.size) < 128 or not 0 < len(payload) <= 6_000_000:
            raise ValueError
    except (ValueError, OSError):
        raise tencent.ProviderError("请用清晰的 JPEG 或 PNG 照片，扩大选区后重试。照片未发出") from None

    # Commit the no-replay barrier BEFORE the only billable call. A crash, a lost
    # response or cancellation may leave an unused slot, never an automatic retry.
    with writing() as db:
        current = _current(db, uid, key)
        if not current or stop.is_set():
            return
        take, _ = current
        if take.state != "queued" or take.cloud.submitted_at:
            return
        paid = paid_enabled()
        if (paid != paid_continuation(db)
                or take.cloud.consent != (PAID_CONSENT if paid else CONSENT)):
            _fail(take, "生成方式已变更，请重新确认计费提示，照片未发出")
            return
        # This job already holds a reservation. Check the actual ledger, not
        # remaining(), which also subtracts reservations (including this one).
        if BETA and not paid:
            pool = db.get(SharedGenerator, 1)
            if not pool or not pool.available(utc_now()):
                _fail(take, "免费生成额度已不可用，照片未发出")
                return
            limit = min(limit, pool.max_attempts)
        if not paid and used_attempts(db) >= limit:
            _fail(take, "生成额度已用完，照片未发出")
            return
        take.state = "processing"
        take.cloud.phase, take.cloud.submitted_at = "submitting", utc_now()
    remote = tencent.submit(secret, payload)
    _change(uid, key, "generating", remote)


def _poll(uid: int, key: str, remote: str, secret: str) -> bool:
    url = tencent.query(secret, remote)
    if not url:
        return False
    if not _change(uid, key, "downloading"):
        return True
    model = tencent.download(url, MAX_GLB)
    try:
        check_model(model)
    except ValueError:
        raise tencent.ProviderError("云端模型未通过格式或贴图检查，已保留原片") from None
    with writing() as db:
        current = _current(db, uid, key)
        if not current:
            return True
        take, photo = current
    _publish(uid, key, jpeg(crop(photo, take.frame), 384), model)
    return True


def step(allowed_uid: int | None, limit: int, secret: str, stop: Event,
         poll_after: dict[str, float]) -> int:
    """Wait per job, not per worker. A restart may re-query, never resubmit."""
    with Session(engine) as db:
        jobs = db.execute(select(Take.id, Relationship.owner_id)
                          .join(Relationship, Relationship.id == Take.relationship_id)
                          .where(Take.sample.is_(False), Take.state.in_(ACTIVE))
                          .order_by(Take.created_at, Take.id).limit(MAX_ACTIVE)).all()
    now = monotonic()
    for old in poll_after.keys() - {row[0] for row in jobs}:
        del poll_after[old]
    job = next((row for row in jobs if poll_after.get(row[0], 0) <= now), None)
    if not job:
        return 1
    key, owner = job
    # _current rechecks relationship, source ownership, consent and sample
    # exclusion on each boundary. A local worker may only use its named account.
    uid = owner if allowed_uid is None else allowed_uid
    with writing() as db:
        current = _current(db, uid, key)
        if not current:
            return 1
        take, _ = current
        remote, sent = take.cloud.remote_id, take.cloud.submitted_at
        if (sent or take.state == "processing") and not remote:
            _fail(take, UNKNOWN, uncertain=True)
            return 1
    try:
        if not remote:
            _submit(uid, key, limit, secret, stop)
            poll_after[key] = monotonic() + 3
            return 1
        if _poll(uid, key, remote, secret):
            return 1
        # Avoid hammering the query endpoint for a long-running job.
        delay = 5 if sent and (utc_now() - sent).total_seconds() < 180 else 30
        poll_after[key] = monotonic() + delay
        return 1
    except tencent.ProviderError as exc:
        if remote and exc.retryable:
            poll_after[key] = monotonic() + 20
            return 1
        with writing() as db:
            if BETA and isinstance(exc, tencent.QuotaExhausted):
                pool = db.get(SharedGenerator, 1)
                if pool:
                    pool.exhausted = True
            current = _current(db, uid, key)
            if current:
                message = exc.message
                if paid_enabled() and isinstance(exc, tencent.QuotaExhausted):
                    message = "云端额度不足或按量计费尚未开通，请联系管理员处理后重新生成"
                _fail(current[0], message, exc.uncertain)
    except Exception as exc:
        LOG.warning("Portrait processing stopped (%s)", type(exc).__name__)
        with writing() as db:
            current = _current(db, uid, key)
            if current:
                take, _ = current
                uncertain = bool(take.cloud.submitted_at and not take.cloud.remote_id)
                _fail(take, UNKNOWN if uncertain else "处理照片或模型失败，请检查存储和格式", uncertain)
    return 1


def run(uid: int | None, limit: int, secret: str, active: Callable[[], bool],
        *, free_until: datetime | None = None):
    """The API advertises availability only while this worker has a live lease."""
    if BETA != (uid is None) or BETA != (free_until is not None):
        raise ValueError("Invalid portrait worker scope")
    stop = Event()
    for sig in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP):
        signal.signal(sig, lambda *_: stop.set())
    MODELS.mkdir(parents=True, exist_ok=True, mode=0o700)
    with (ROOT / "tokenhub.lock").open("a") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise SystemExit("当前数据库已有三维生成进程，请先关闭它") from None
        beat = 0.0
        poll_after: dict[str, float] = {}
        try:
            while not stop.is_set() and active():
                if monotonic() >= beat:
                    with writing() as db:
                        if BETA:
                            pool = db.get(SharedGenerator, 1)
                            if not pool:
                                pool = SharedGenerator(id=1)
                                db.add(pool)
                            if pool.expires_at != free_until:
                                pool.exhausted = False
                            pool.expires_at, pool.max_attempts = free_until, limit
                            pool.heartbeat = utc_now()
                            if paid_enabled():
                                db.merge(PaidContinuation(id=1, heartbeat=pool.heartbeat))
                        else:
                            db.merge(Generator(id=1, user_id=uid, max_attempts=limit, heartbeat=utc_now()))
                    if not beat:
                        print("立体回忆已就绪。请在梅间重新打开「日常点滴 → 立体」。关闭本进程可暂停生成。", flush=True)
                    beat = monotonic() + 15
                stop.wait(step(uid, limit, secret, stop, poll_after))
        finally:
            with writing() as db:
                lease = db.get(SharedGenerator if BETA else Generator, 1)
                if isinstance(lease, SharedGenerator):
                    lease.heartbeat = None  # Keep a provider refusal across restarts.
                elif lease:
                    db.delete(lease)
