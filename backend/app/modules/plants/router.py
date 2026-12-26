from collections import Counter, defaultdict

from fastapi import APIRouter, Response
from sqlalchemy import func, select
from sqlalchemy.dialects.sqlite import insert

from app.db.database import begin_change
from app.db.garden import Member, Moment, Water
from app.modules.auth.router import CurrentSession, Database
from app.modules.me.router import read_profile
from app.modules.moments.router import show
from app.modules.plants.growth import local_day, measure_tree
from app.modules.relationships.router import owned

router = APIRouter()


def read_garden(db: Database, uid: int, rid: int):
    # A single snapshot keeps the visible list, plant, and profile scores in sync.
    db.connection().exec_driver_sql("BEGIN")
    owned(db, uid, rid)
    me = read_profile(db, uid, 0)
    you = read_profile(db, uid, rid)
    notes = db.scalars(select(Moment).where(
        Moment.relationship_id == rid, Moment.deleted.is_(False)
    ).order_by(Moment.created_at, Moment.id)).all()
    watered = db.get(Water, (rid, uid, local_day())) is not None
    linked = db.get(Member, rid) is not None
    return me, you, notes, watered, linked


@router.get("/garden/{rid}")
def garden(rid: int, db: Database, session: CurrentSession):
    me, you, notes, watered, linked = read_garden(db, session.user_id, rid)
    waters = db.scalar(select(func.count()).select_from(Water).where(Water.relationship_id == rid))
    return {
        "me": me, "you": you,
        "tree": measure_tree(me, you, notes, waters, watered, linked),
        "moments": [show(note) for note in reversed(notes)],
    }


def day_caption(notes: list[Moment], received: int, waters: int) -> tuple[str, str]:
    if not notes:
        return "浇水", f"这天浇了 {received} 次水，累计浇水 {waters} 次。"
    last = notes[-1]
    title = {"daily": "日常", "sweet": "甜蜜", "conflict": "心结"}[last.kind]
    if last.repair:
        title = "解开心结"
    if len(notes) > 1:
        title += f" · {len(notes)} 条"
    excerpt = " ".join((last.repair or last.text).split())
    if not excerpt:
        excerpt = "留下一段短片。" if last.media_type == "video" else "留下一张照片。"
    if len(excerpt) > 80:
        excerpt = excerpt[:79] + "…"
    return title, excerpt


@router.get("/garden/{rid}/history")
def history(rid: int, response: Response, db: Database, session: CurrentSession):
    response.headers["Cache-Control"] = "private, no-store"
    me, you, notes, watered, linked = read_garden(db, session.user_id, rid)
    by_day = defaultdict(list)
    for note in notes:
        by_day[local_day(note.created_at)].append(note)
    water_counts = Counter(db.scalars(select(Water.day).where(Water.relationship_id == rid)))
    days = sorted(by_day.keys() | water_counts.keys())
    has_portraits = any(me.values()) or any(you.values())
    # No reliable timestamps exist for portrait edits or pairing. Use today's
    # portraits as the starting point and display pairing only on the final frame.
    items = [{
        "date": "", "title": "初见", "text": "一棵小梅树，等着第一段故事。",
        "tree": measure_tree({}, {}, [], 0, False, linked and not (has_portraits or days)),
    }]
    if has_portraits:
        items.append({
            "date": "", "title": "画像", "text": "画像有了第一笔，枝头也有了新叶。",
            "tree": measure_tree(me, you, [], 0, False, linked and not days),
        })

    # Sample active days, retaining both endpoints. Skipped dates still count.
    if len(days) > 10:
        selected = {days[round(i * (len(days) - 1) / 9)] for i in range(10)}
    else:
        selected = set(days)
    cumulative = []
    waters = 0
    for day in days:
        day_notes = by_day.get(day, [])
        cumulative.extend(day_notes)
        waters += water_counts[day]
        if day not in selected:
            continue
        final = day == days[-1]
        title, text = day_caption(day_notes, water_counts[day], waters)
        items.append({
            "date": day.strftime("%Y.%m.%d"), "title": title, "text": text,
            "tree": measure_tree(me, you, cumulative, waters, watered and final, linked and final),
        })
    return {"items": items}


@router.post("/water/{rid}")
def water(rid: int, db: Database, session: CurrentSession):
    begin_change(db)
    uid = session.user_id
    owned(db, uid, rid)
    today = local_day()
    if db.get(Water, (rid, uid, today)) is not None:
        return {"message": "今天浇过啦，明天再来看看我吧。"}
    db.add(Water(relationship_id=rid, gardener_id=uid, day=today))
    mine = db.get(Member, rid)
    message = "接到这滴水了！枝头又多了一点生机。"
    if mine:
        partner = db.scalar(select(Member.relationship_id).where(
            Member.pair_id == mine.pair_id, Member.relationship_id != rid
        ))
        if partner:
            db.execute(insert(Water).values(
                relationship_id=partner, gardener_id=uid, day=today
            ).on_conflict_do_nothing())
            message = "一起浇了水，你们的两株梅树都收到啦。"
    db.commit()
    return {"message": message}
