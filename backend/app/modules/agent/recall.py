"""Account-scoped text search for the explicitly selected 查点滴 tool."""

import re

from fastapi import HTTPException
from sqlalchemy.orm import Session

from app.db.garden import Moment
from app.modules.moments.router import readable
from app.modules.plants.growth import local_day
from app.modules.relationships.router import owned


_LABELS = {"sweet": "甜蜜", "daily": "日常", "conflict": "冲突"}
_CATEGORIES = {
    "美好": "sweet", "甜蜜": "sweet", "日常": "daily", "冲突": "conflict", "矛盾": "conflict",
    "未和解": "open", "苔点": "open", "心结": "open", "未和解的冲突": "open",
    "未和解的矛盾": "open", "未和解的心结": "open", "待和解的心结": "open",
    "未解心结": "open", "未解的心结": "open",
    "和解": "resolved", "已和解": "resolved", "已和解的冲突": "resolved",
    "已和解的矛盾": "resolved", "已和解的心结": "resolved", "解开的心结": "resolved",
}
_RECENT = {"最近", "最新", "近期", "点滴", "日常点滴", "回忆", "记录", "近况"}


def _query(text: str) -> tuple[str | None, str]:
    # Unknown phrases remain literal queries. Never broaden a miss to all records.
    term = re.sub(r"^(?:请)?(?:帮我)?(?:找找|找一下|查一下|看看|查看|搜索|查找|找|查)?\s*", "", text)
    term = term.rstrip("？?。！! ").strip()
    if term in _RECENT:
        return None, ""
    term = re.sub(r"^(?:最近|最新|近期)的?\s*", "", term)
    if term in _RECENT:
        return None, ""
    term = re.sub(r"的?(?:点滴|回忆|记录)$", "", term).strip()
    if term in _CATEGORIES:
        return _CATEGORIES[term], ""
    term = re.sub(r"^(?:关于|包含|提到)\s*", "", term).strip(" 「」“”\"")
    return None, term or text


def _excerpt(body: str, keyword: str) -> str:
    # Place the hit near the start even for a long entry. Keep each excerpt on one line.
    start = max(0, body.lower().find(keyword.lower()) - 18) if keyword else 0
    end = start + 88
    return ("…" if start else "") + " ".join(body[start:end].split()) + ("…" if end < len(body) else "")


def recall(db: Session, uid: int, rid: int, text: str) -> dict:
    if any(type(value) is not int or not 0 < value < 2**63 for value in (uid, rid)):
        raise HTTPException(422, "请选择要查找的关系")
    owned(db, uid, rid)

    def reply(message: str) -> dict:
        return {"text": message, "source": "点滴检索"}

    if not text.strip() or len(text) > 128 or "\x00" in text:
        return reply("请用 1 到 128 字查找，比如「最近」「甜蜜」或「海边」。")
    category, keyword = _query(text.strip())
    query = readable(uid, rid).with_only_columns(
        Moment.created_at, Moment.kind, Moment.text, Moment.media_type, Moment.repair
    )
    if category in ("open", "resolved"):
        query = query.where(Moment.kind == "conflict",
                            Moment.repair == "" if category == "open" else Moment.repair != "")
    elif category:
        query = query.where(Moment.kind == category)
    if keyword:
        query = query.where(Moment.text.contains(keyword, autoescape=True))
    rows = db.execute(query.order_by(Moment.created_at.desc(), Moment.id.desc()).limit(3))
    lines = []
    for date, kind, body, media, repair in rows:
        label = "已和解" if repair else _LABELS[kind]
        if category == "resolved":
            excerpt = _excerpt(repair, "")
        elif body:
            excerpt = _excerpt(body, keyword)
        else:
            excerpt = "〔视频〕" if media == "video" else "〔照片〕"
        lines.append(f"{local_day(date)} · {label}　{excerpt}")
    if not lines:
        return reply("在当前这段关系里没有找到匹配的点滴。可以换个关键词，或查「最近」。")
    return reply("当前这段关系的点滴摘录，按时间从新到旧\n" + "\n".join(lines))
