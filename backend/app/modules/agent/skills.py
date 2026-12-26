"""Small, allowlisted draft tools. No model-provided identifiers, no writes."""

import json
import re
from uuid import uuid4

from app.integrations import deepseek
from app.modules.agent.knowledge import retrieve

TOOLS = ["recall", "practice", "repair"]
PLAN = re.compile(r"(?:帮我|给我|为我|替我|我想|我要|请).{0,15}(?:练习|三步计划)|(?:设计|制定|安排|生成|做|创建).{0,8}练习")
DECLINE = re.compile(r"不要|不用|别帮|不想|不需要|先不|只想聊|只聊|算了|不记录|不保存|取消")
NOT_YET = re.compile(r"(?:没|未|不|尚未|不算|还不能算).{0,6}(?:和好|和解|说开|讲开|谈妥|解决|谈好)|如果|假如|能不能和好")
# The CPU only generates the function name. Steps are reviewed, editable text.
PRACTICES = {
    "倾听": ("让对方说完", ["听到想插话时，先停两秒", "用自己的话复述一句", "问一句「我理解得对吗？」"]),
    "表达": ("把话说清楚", ["写下一件可以确认的事", "说出自己的感受和需要", "把期待改成一个对方可以拒绝的具体请求"]),
    "冷静": ("生气时先停一停", ["留意自己开始着急的信号", "放下手机，先缓一会儿", "平静后再用「我感到…」开头说一句话"]),
    "感谢": ("把感谢说具体", ["回想对方做的一件小事", "写下它带给我的帮助", "选一个合适的时机表达感谢"]),
    "边界": ("温和地说不", ["确认自己不愿意做的事", "练习用一句话说明界限", "想一想自己愿意接受的替代方式"]),
    "道歉": ("为自己的行为负责", ["只说自己做过的一件事", "想一想它可能造成的影响", "道歉并提出能做到的补救，不催促回应"]),
    "行动": ("让小目标落地", ["选定今天能抽出的十分钟", "把目标拆成能立即开始的一步", "做完记下感受，自己决定下一步"]),
}
PRACTICE_STYLE = "根据用户想练习的事选择最合适的工具。拒绝练习选跳过。"
REPAIR_STYLE = "用户明确表示已和好或双方有了新约定时选摘录，否则选追问。"


def _choose(style: str, text: str, allowed: list[str]) -> str | None:
    schema = {"type": "object", "properties": {"tool": {"type": "string", "enum": allowed}},
              "required": ["tool"], "additionalProperties": False}
    data = deepseek.agent(style + "可选：" + "、".join(allowed) + "。", [
        {"role": "user", "content": text}
    ], schema=schema)
    try:
        payload = json.loads(data or "{}")
    except (ValueError, RecursionError):
        return None
    if isinstance(payload, dict) and set(payload) == {"tool"} and payload["tool"] in allowed:
        return payload["tool"]
    return None


def _draft(kind: str, rid: int, **fields) -> dict:
    return {"id": uuid4().hex, "type": kind, "relationship_id": rid, **fields}


def practice(text: str, rid: int | None) -> dict:
    choice = _choose(PRACTICE_STYLE, text, [*PRACTICES, "跳过"])
    if choice == "跳过":
        return {"text": "先聊聊也可以。你最想改变的一个动作是什么？", "source": "练习助手"}
    if choice is not None:
        source = deepseek.chat_provider() + " · 练习助手"
    else:
        source = "内置练习"
        choice = next((name for pattern, name in [
            ("倾听|打断|插话", "倾听"), ("生气|冷静|发火|脾气", "冷静"),
            ("谢谢|感激|感谢", "感谢"), ("拒绝|说不|界限", "边界"), ("道歉", "道歉"),
        ] if re.search(pattern, text)), "表达")
    title, steps = PRACTICES[choice]
    result = {"text": title + "\n" + "\n".join(f"{i}. {s}" for i, s in enumerate(steps, 1)),
              "source": source}
    if rid is not None:
        result["text"] = "先从第一步试起吧。你可以调整这三个动作，确认后再加入练习。"
        result["action"] = _draft("practice", rid, title=title, steps=steps)
    return result


def repair(text: str, rid: int, mid: int) -> dict:
    # Never invent an event, turn a plan into a completed act or expose the original conflict.
    if NOT_YET.search(text) or len(text) > 2000:
        return {"text": "先留在对话里就好。等事情有了进展，再用两三句话写下实际发生的事。",
                "source": "和解助手"}
    choice = _choose(REPAIR_STYLE, text, ["摘录", "追问"])
    if choice == "追问":
        return {"text": "先不生成草稿。等你愿意时，可以说说后来发生了什么。", "source": "和解助手"}
    source = deepseek.chat_provider() + " · 原话草稿" if choice else "原话草稿"
    # Extract only the user's words. Keep future agreements in the future.
    quote = re.sub(r"[，。！？ ]*(?:请)?(?:帮我|给我|替我)(?:写|记|存|整理).{0,10}(?:和解|后续|记录)[。！ ]*$", "", text)
    if not quote.strip() or (not choice and not re.search("已.{0,5}(和好|和解|说开|讲开)|约好|说好|谈妥|说开了|讲开了|和好了", quote)):
        return {"text": "可以先说说实际发生的变化或双方约好的事情。", "source": "和解助手"}
    return {"text": "保留了你的原话。请检查经过和约定，确认后才会写到这条心结里。",
            "source": source, "action": _draft("repair", rid, text=quote, moment_id=mid)}


def respond(style: str, context: list[dict], tool: str, rid: int | None, mid: int | None) -> dict:
    text = context[-1]["content"]
    if DECLINE.search(text) and tool in {"practice", "repair"}:
        return {"text": "这次不生成草稿。想继续说说的话，可以直接和我聊。", "source": "梅团"}
    if tool == "repair":
        return repair(text, rid, mid)
    cards = retrieve(text)
    if tool == "practice" or (not cards and PLAN.search(text) and not DECLINE.search(text)):
        return practice(text, rid)
    refs = {"sources": [card["title"] for card in cards]} if cards else {}
    facts = "\n".join(card["text"] for card in cards)
    if deepseek.chat_provider() == deepseek.SERVER:
        style = "你是梅团，倾听并帮人沟通。只回一句25字以内的中文，不猜对方心思，不能代办。"
    if cards:
        # Keep precise product instructions and privacy rules verbatim.
        if cards[0]["id"] not in {"expression", "listening"}:
            return {"text": facts, "source": "梅间知识库", **refs}
        style += "\n参考并给一句贴合情境的示范：" + cards[0]["text"].split("。")[0]
    answer = deepseek.agent(style, context)
    if answer:
        return {"text": answer, "source": deepseek.chat_provider(), **refs}
    if facts:
        return {"text": facts, "source": "梅间知识库", **refs}
    return {}
