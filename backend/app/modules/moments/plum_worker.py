"""One bounded media subprocess at a time, with a recoverable SQLite queue."""

from contextlib import contextmanager
import fcntl
import json
import logging
import os
from pathlib import Path
import shutil
import signal
import subprocess
import sys
from tempfile import TemporaryDirectory
from threading import Event, Thread
from time import monotonic

from fastapi import HTTPException
from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app.db.database import begin_change, engine
from app.modules.moments.film import stage
from app.modules.moments.plum_engine import MAX_EXPORT_BYTES
from app.modules.moments.plum_jobs import ROOT, Card, Job, checked_cards, refresh

LOG = logging.getLogger(__name__)
SCRIPT = Path(__file__).with_name("plum_engine") / "run.py"
CHILD_ENV = ("HOME", "TMPDIR", "LANG", "LC_ALL", "MPLCONFIGDIR", "IMAGEIO_FFMPEG_EXE",
             "MEIJIAN_HAND_MODEL", "MEIJIAN_FACE_MODEL", "PLUM_MODEL_DIR", "PLUM_SANS", "PLUM_SERIF")


def claim():
    with Session(engine) as db:
        if not db.scalar(select(Job.id).where(Job.state == "queued").limit(1)):
            return None
        begin_change(db)
        job = db.scalar(select(Job).where(Job.state == "queued").order_by(Job.queued_at))
        if not job:
            return None
        if not refresh(db, job):
            db.commit()
            return None
        job.state = "rendering" if job.export else "analyzing"
        key = job.id, job.state
        db.commit()
        return key


def prepare(folder, key):
    """Snapshot under the same lock as deletion. Release it before decoding."""
    with Session(engine) as db:
        begin_change(db)
        job = db.get(Job, key[0])
        if not job:
            return False
        records = refresh(db, job)
        if not records or job.state != key[1]:
            db.commit()
            return False
        spec = job.spec
        selected = spec["items"]
        if job.export:
            events = [e for e in job.timeline["events"]
                      if e["style"] != "bud" or job.export["include_buds"]]
            ids = {e["target_moment_id"] for e in events}
            selected = [i for i in selected if i["moment_id"] in ids]
            # Even the renderer has no access to the unselected events or card content.
            timeline = {k: v for k, v in job.timeline.items() if k not in ("original_events", "suggestions")}
            (folder / "manifest.json").write_text(json.dumps(dict(timeline, events=events)))
        data = {k: spec[k] for k in ("duration_ms", "clip_start_ms", "mode")}
        data["effect_version"] = spec.get("effect_version", 1)
        data["source"] = stage(records[spec["video_moment_id"]][1], folder, 0)
        data["keep_audio"] = bool(job.export and job.export["keep_audio"])
        data["items"] = []
        for index, item in enumerate(selected, 1):
            note, image = records[item["moment_id"]]
            data["items"].append(dict(moment_id=note.id, text=note.text, style=item["style"],
                                      repair=note.repair if item["include_repair"] else None,
                                      image=stage(image, folder, index) if image else None))
        (folder / "input.json").write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
        db.commit()
        return data["duration_ms"]


def heartbeat(key, progress):
    with Session(engine) as db:
        begin_change(db)
        job = db.get(Job, key[0])
        if not job or not refresh(db, job) or job.state != key[1]:
            db.commit()
            return False
        job.progress = min(99, max(progress, job.progress))
        db.commit()
        return True


def finish(key, folder=None, error=None):
    with Session(engine) as db:
        begin_change(db)
        job = db.get(Job, key[0])
        if not job or not refresh(db, job) or job.state != key[1]:
            db.commit()
            return
        if error:
            job.state, job.detail = "failed", error
        elif job.export:
            path = folder / "output.mp4"
            if path.is_symlink() or not path.is_file() or not 0 < path.stat().st_size <= MAX_EXPORT_BYTES:
                raise ValueError("invalid video output")
            path.replace(job.video)
            job.state = "done"
        else:
            plan = json.loads((folder / "manifest.json").read_text())
            events = checked_cards([Card.model_validate(e) for e in plan["events"]],
                                   job.spec, plan["duration_ms"])
            if "suggestions" in plan:
                plan["suggestions"] = checked_cards([Card.model_validate(e) for e in plan["suggestions"]],
                                                    job.spec, plan["duration_ms"])
            job.timeline = dict(plan, events=events, original_events=events)
            job.state = "ready"
        job.progress = 100
        db.commit()


def render(key, folder, stop):
    if shutil.disk_usage(ROOT).free < int(os.getenv("MEIJIAN_MIN_FREE_BYTES", 512 * 1024**2)):
        return finish(key, error="存储空间不足，请稍后制作")
    duration_ms = prepare(folder, key)
    if not duration_ms:
        return
    env = {k: os.environ[k] for k in CHILD_ENV if k in os.environ}
    env.update(PATH="/usr/bin:/bin", PYTHONDONTWRITEBYTECODE="1", PYTHONUTF8="1",
               OMP_NUM_THREADS="1", OPENBLAS_NUM_THREADS="1", MKL_NUM_THREADS="1")
    command = [os.getenv("PLUM_PYTHON") or sys.executable, str(SCRIPT),
               "render" if key[1] == "rendering" else "analyze"]
    process = subprocess.Popen(command, cwd=folder, env=env, start_new_session=True,
                               stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                               stderr=subprocess.DEVNULL)
    try:
        # Retain the old allowance on short jobs. Longer clips on a CPU-only
        # server have up to six minutes per pass. Cancellation is still immediate.
        timeout = monotonic() + min(360, max(150, 12 * duration_ms / 1000))
        while process.poll() is None:
            if stop.wait(.35):
                return
            if monotonic() > timeout:
                return finish(key, error="这段视频处理超时，请缩短片段后重试")
            progress = folder / "progress.txt"
            if not heartbeat(key, int(progress.read_text()) if progress.is_file() else 0):
                return
        if process.returncode:
            report = folder / "error.txt"
            detail = report.read_text()[:128] if report.is_file() else "媒体处理失败，请试试其他片段"
            return finish(key, error=detail)
        finish(key, folder)
    finally:
        if process.poll() is None:
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            process.wait(timeout=5)


def collect():
    """Revoked or expired previews are also collected without a client polling."""
    with Session(engine) as db:
        ids = list(db.scalars(select(Job.id)))
    for jid in ids:
        with Session(engine) as db:
            begin_change(db)
            job = db.get(Job, jid)
            if job:
                refresh(db, job)
                db.commit()


def recover():
    with Session(engine) as db:
        begin_change(db)
        db.execute(update(Job).where(Job.state.in_(("rendering", "analyzing")))
                   .values(state="queued", progress=0))
        keep = set(db.scalars(select(Job.id).where(Job.state == "done")))
        for file in ROOT.glob("*.mp4"):
            if file.stem not in keep:
                file.unlink(missing_ok=True)
        for directory in ROOT.glob("work-*"):
            if directory.is_dir():
                shutil.rmtree(directory)
        db.commit()


def run(stop):
    # Only the process holding this database's lock may reclaim interrupted jobs.
    with (ROOT / ".worker").open("a") as lock:
        while not stop.is_set():
            try:
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
                break
            except BlockingIOError:
                stop.wait(2)
        else:
            return
        recover()
        sweep = 0
        while not stop.is_set():
            key = None
            try:
                if monotonic() >= sweep:
                    collect()
                    sweep = monotonic() + 60
                key = claim()
                if not key:
                    stop.wait(.4)
                    continue
                with TemporaryDirectory(prefix="work-", dir=ROOT) as directory:
                    render(key, Path(directory), stop)
            except Exception as exc:
                LOG.warning("Media task interrupted (%s)", type(exc).__name__)
                if key:
                    finish(key, error="无法完成制作，请检查素材或媒体服务后重试")
                stop.wait(1)


@contextmanager
def worker():
    ROOT.mkdir(mode=0o700, parents=True, exist_ok=True)
    stop = Event()
    thread = Thread(target=run, args=(stop,), name="plum-worker", daemon=True)
    thread.start()
    try:
        yield
    finally:
        stop.set()
        thread.join(timeout=8)

