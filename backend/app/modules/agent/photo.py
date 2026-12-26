"""Translate a style sentence to a small list of reversible on-device effects."""
import json
from typing import Annotated

from pydantic import BaseModel, StringConstraints

from app.environment import RULE_SOURCE
from app.integrations import deepseek

TONES = {
    "Comic": ("漫画", "动漫", "卡通", "手绘", "二次元"),
    "Mono": ("黑白", "素描", "水墨"),
    "Plum": ("粉", "梅染", "樱花", "浪漫"),
    "Film": ("暖", "黄昏", "复古", "胶片", "夕阳"),
    "Jade": ("绿", "冷", "清新", "青", "森林"),
    "Clean": ("原图", "原色", "不调色"),
    "Auto": ("修复", "修图", "自然", "提亮", "增强"),
}
STICKERS = {
    "None": ("不加", "不要贴纸", "去掉", "无贴纸"),
    "Cat": ("猫", "喵"),
    "Hearts": ("爱心", "桃心", "星星眼", "心形"),
    "Shade": ("墨镜", "太阳镜", "眼镜"),
    "Plum": ("花冠", "戴花", "头饰", "花环"),
}
STYLE = """将中文修图要求转成 JSON 对象。只能组合已有的三种效果。
tone 只选一个：Auto 自动修复，Clean 原色，Jade 青绿色，Mono 水墨黑白，Plum 粉色，
Film 暖胶片，Comic 漫画。sticker 只选一个：None 无贴纸，Cat 猫耳，Shade 墨镜，
Plum 梅花花冠，Hearts 爱心眼。depth 是布尔值，仅当用户要求立体、视差或景深才为 true。
没有指定的用默认值。只输出 JSON，不解释。默认 {"tone":"Auto","sticker":"None","depth":false}。"""


class StyleInput(BaseModel):
    text: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=180)]


def style(text: str) -> dict:
    # Never forward a photo or the prompt to an external provider.
    if deepseek.provider() == "本机 Qwen":
        reply = deepseek.complete(STYLE, [{"role": "user", "content": text}]) or ""
        try:
            choice = json.loads(reply[reply.index("{"):reply.rindex("}") + 1])
            if (choice["tone"] in TONES and choice["sticker"] in STICKERS
                    and isinstance(choice["depth"], bool)):
                return {k: choice[k] for k in ("tone", "sticker", "depth")} | {"source": "本机 Qwen"}
        except (ValueError, TypeError, KeyError):
            pass

    def match(choices, default):
        return next((name for name, hints in choices.items() if any(word in text for word in hints)), default)

    return {"tone": match(TONES, "Auto"), "sticker": match(STICKERS, "None"),
            "depth": any(word in text.lower() for word in ("3d", "景深", "立体", "视差")),
            "source": RULE_SOURCE + "匹配"}
