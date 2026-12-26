"""Meijian growth reflects authored observations, not a diagnosis of a relationship."""

from collections import Counter
import re
from datetime import date, datetime, timedelta

from app.db.database import utc_now
from app.db.garden import Moment

BEIJING = timedelta(hours=8)
REFLECTIONS = ("感到", "觉得", "开心", "失落", "担心", "难过", "生气", "委屈",
               "害怕", "喜欢", "希望", "想要", "需要", "在意", "期待", "想念", "因为")
CONNECTIONS = ("谢谢", "感谢", "拥抱", "一起", "我们约好", "听我", "我听", "耐心",
               "陪我", "陪你", "喜欢", "牵手", "理解", "愿意", "对不起", "原谅")


# These lightweight signals only award an extra bonus. A missing match never
# makes a negative judgment about the person. Respect common negated phrases.
CONNECTION = re.compile("|".join(map(re.escape, CONNECTIONS)))
NEGATED = re.compile(r"(?:不|没|没有|从未|不曾|不会|不再|无法|未能|不想|不愿)(?:再|去|过来|好好|和我|跟我|真的)?$")


def expresses_connection(text: str) -> bool:
    return any(not NEGATED.search(text[max(0, m.start()-7):m.start()]) for m in CONNECTION.finditer(text))


def local_day(value: datetime | None = None) -> date:
    return ((value or utc_now()) + BEIJING).date()


def profile_points(profile: dict) -> int:
    """Up to 16 per portrait; more tags beyond the first three add no bonus."""
    appearance = int(bool(profile.get("emoji"))) + int(bool(profile.get("outfit")))
    words = sum(min(4, (len(profile.get(key, "")) + 5) // 6) for key in ("bio", "ideal"))
    tags = sum(min(3, len(set(profile.get(key, [])))) for key in ("strengths", "growth"))
    return appearance + words + tags


def measure_tree(me: dict, you: dict, moments: list[Moment],
                 waters: int, watered: bool, linked: bool) -> dict:
    """Derive score from present records, so repair and deletion work immediately."""
    portraits = profile_points(me) + profile_points(you)
    days = Counter()
    moss = 0
    repaired = 0
    depth = Counter()
    warmth = Counter()
    seen = set()
    for note in moments:
        day = local_day(note.created_at)
        body = "".join(note.text.split())
        # Writing the same sentence again on one day won't earn extra growth.
        fingerprint = (day, body or note.media_id, note.kind)
        if note.kind == "conflict":
            if note.repair:
                repaired += 1
            else:
                moss += 1
        if fingerprint in seen:
            continue
        seen.add(fingerprint)
        days[day] += 1
        meaning = body + note.repair
        detail = min(4, (len(meaning) + 11) // 12)
        reflection = 2 if any(word in meaning for word in REFLECTIONS) else 0
        points = 2 + detail + reflection + (2 if note.media_id else 0) + (2 if note.repair else 0)
        # An account can revisit many moments on the same day. Emphasize continuity.
        depth[day] = min(12, depth[day] + max(1, points // days[day]))
        if note.kind == "conflict" and not note.repair:
            continue
        connection = 2 if expresses_connection(meaning) else 0
        bonus = {"sweet": 6, "daily": 2, "conflict": 8}[note.kind] + connection
        warmth[day] = min(16, warmth[day] + bonus)

    writing = min(40, sum(depth.values()))
    consistency = min(16, len(days) * 4)
    care = portraits + writing + consistency + min(12, waters * 2)
    # Co-tending and signs of attention are small positive signals. Every open
    # issue stays visible even when the tree reaches the highest growth stage.
    closeness = 40 + min(48, sum(warmth.values())) + min(6, portraits // 5) + min(6, waters)
    intimacy = max(0, closeness - min(40, moss * 8))
    level = min(5, 1 + care // 20)
    leaves = 6 + round(66 * care / 100)
    flowers = 5 + round(35 * intimacy / 100 * (0.2 + 0.8 * care / 100))
    milestones = [
        ("初见", True), ("执笔", bool(moments)), ("春信", len(days) >= 3),
        ("和好如初", repaired > 0), ("细水长流", waters >= 5),
        ("双人花园", linked), ("满枝梅", level == 5)
    ]
    reasons = [
        f"画像 {portraits}/32 · 记录深度 {writing}/40",
        f"写下 {len(days)} 天 · 浇水 {waters} 次",
        f"修复 {repaired} 次 · 还有 {moss} 个心结",
        f"亲密度起点 40 · 温暖表达 +{min(48, sum(warmth.values()))}",
        f"画像 +{min(6, portraits // 5)} · 浇水 +{min(6, waters)} · 未解心结 −{min(40, moss * 8)}",
    ]
    return {
        "care": care, "intimacy": intimacy, "moss": moss,
        "flowers": flowers, "leaves": leaves, "level": level,
        "watered": watered, "waters": waters, "reasons": reasons,
        "rewards": [name for name, unlocked in milestones if unlocked],
    }
