"""Short, transparent offline prompts for a reflective conversation."""

import re


def contains(text: str, *words: str) -> bool:
    return any(word in text for word in words)


def respond(text: str, last_question: str = "") -> str:
    if contains(text, "树", "花开", "浇水", "梅花", "苔点", "亲密度"):
        return ("我是梅团。你在画像里补充的细节会养出枝叶，甜蜜和修复会催花。"
                "一个没解开的结对应一个苔点。想从今天的一张照片开始，还是去看看以前的记录？")
    if contains(text, "不回", "没回", "没等到", "等消息", "已读", "等回复", "等待"):
        return ("等消息的时候，很容易把沉默猜成答案。先从确定的那一刻说起，"
                "比如「发完消息我很期待你的反应，等了好久有点失落。你方便时，愿意听我说说吗？」")
    if contains(text, "道歉", "和好", "修复", "后悔", "说错"):
        return ("你可以先为自己的那一句话负责，再给对方一点选择。"
                "比如「刚才那句话太重了，对不起。我想重新说一次，你愿意现在聊，还是晚一些？」")
    if contains(text, "怎么说", "怎么开口", "怎么告诉", "帮我写", "怎么表达", "怎么回"):
        if last_question and contains(last_question, "想", "希望", "需要"):
            hope = last_question.strip(" 。！？")[:45]
            return f"可以先把「{hope}」留在句子里。试试看：「我想说一件对我很重要的事，你愿意先听我讲完吗？」"
        return "可以从「刚才发生……时，我感到……，因为我很在意……」说起，最后再提一个对方可以选择的小请求。你会在第一个空里填什么？"
    if contains(text, "生气", "吵", "愤怒", "矛盾", "拧巴", "冷战", "烦", "委屈"):
        return ("先让那句最冲的话停在草稿里。你希望对方听到的是委屈、失望，还是某个一直没被看见的需要？"
                "挑一个词就好，我们从它开始。")
    if contains(text, "谢谢", "幸福", "高兴", "开心", "甜", "爱你", "喜欢", "好玩"):
        return ("这个瞬间值得留在枝头。回想一下，哪个动作、声音或眼神让你最想再经历一次？"
                "把那个细节写进「日常点滴」，以后翻到这页就能再遇见它。")
    if contains(text, "难过", "失落", "伤心", "孤独", "哭", "累", "焦虑", "紧张", "痛苦", "压力"):
        return ("我在，今天可以先少做一点。假如能把这一刻的感受交给一个信任的人，"
                "你最希望听见一句什么话？也可以先把这句话送给自己。")
    if contains(text, "自己", "理想", "成为", "榜样", "改变"):
        return ("想一想你欣赏的人平常会做的一件小事。把它缩小到十分钟以内，"
                "写进「你」里作为给理想自己的约定。今天最愿意试哪一步？")
    if contains(text, "陪", "听我", "希望", "需要", "在意", "想要"):
        return "这份需要值得被说出来。假如对方今天只能做一件很小的事，你会希望是聊十分钟、给你一个拥抱，还是安静陪在旁边？"
    if contains(text, "你好", "嗨", "在吗", "你是谁", "hello", "hi "):
        return "我叫梅团，会在这里听你说。我们可以一起留住一件开心的小事，也可以把一句难开口的话慢慢理顺。"
    excerpt = text.strip(" 。！？")[:32]
    if last_question:
        return f"你又提到了「{excerpt}」。先沿着这句话往下写一句「我真正想让对方知道的是……」，你会怎样接下去？"
    return f"我听见了「{excerpt}」。如果把亲眼看到的事和心里的猜想分开，最想先告诉我的是哪一部分？"


def polish(text: str, kind: str) -> str:
    """Keep the original facts intact; add a lightweight diary frame."""
    cleaned = re.sub(r"[ \t]{2,}", " ", text.strip())
    cleaned = re.sub(r"[ \t]+([，。！？、])", r"\1", cleaned)
    cleaned = re.sub(r"([，。！？])\1+", r"\1", cleaned)
    cleaned = re.sub(r"\n{3,}", "\n\n", cleaned)
    if cleaned[-1] not in "。！？…～!?.”」":
        cleaned += "。"
    opening = {
        "conflict": "有件事，我想慢慢说。",
        "sweet": "想把这一刻，夹进今天的书页。",
        "daily": "给未来的自己，留一页今天。",
    }[kind]
    if not cleaned.startswith(opening) and len(cleaned) + len(opening) <= 5998:
        return f"{opening}\n\n{cleaned}"
    return cleaned[:6000]
