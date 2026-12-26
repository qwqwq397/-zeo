"""Text only. Select one provider, never forward a local request to a cloud fallback."""

from http.client import HTTPException
import json
import os
import re
from urllib.request import HTTPRedirectHandler, ProxyHandler, Request, build_opener

from app.environment import BETA


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def provider() -> str:
    if BETA:
        # A key inherited from the server environment must not enable external text processing.
        return ""
    if os.environ.get("MEIJIAN_LOCAL_AI") == "1":
        return "本机 Qwen"
    return "DeepSeek" if os.getenv("DEEPSEEK_API_KEY", "").strip() else ""


def configured() -> bool:
    return bool(provider())


def _window(messages: list[dict[str, str]]) -> list[dict[str, str]]:
    # Leave room for the template and generated answer. Keep only complete older pairs.
    i = len(messages) - 1
    remaining = 4600 - len(messages[i]["content"])
    while i >= 2:
        remaining -= len(messages[i - 2]["content"]) + len(messages[i - 1]["content"])
        if remaining < 0:
            break
        i -= 2
    return messages[i:]


def complete(instruction: str, messages: list[dict[str, str]], *, limit: int = 320) -> str | None:
    selected = provider()
    if not selected or not messages:
        return None
    local = selected == "本机 Qwen"
    body = {
        "model": "meijian-qwen" if local else (os.getenv("DEEPSEEK_MODEL") or "deepseek-flash"),
        "messages": [{"role": "system", "content": instruction},
                     *(_window(messages) if local else messages)],
        "max_tokens": limit if local else 1024,
        "stream": False,
    }
    headers = {"Content-Type": "application/json"}
    if local:
        url = "http://127.0.0.1:8766/v1/chat/completions"
        body.update(temperature=0.65,
                    top_p=0.8, top_k=20, min_p=0.0)
        opener = build_opener(ProxyHandler({}), NoRedirect())
    else:
        url = "https://api.deepseek.com/chat/completions"
        headers["Authorization"] = "Bearer " + os.environ["DEEPSEEK_API_KEY"].strip()
        body["thinking"] = {"type": "disabled"}
        opener = build_opener(NoRedirect())
    request = Request(url, data=json.dumps(body, ensure_ascii=False).encode(), headers=headers)
    try:
        with opener.open(request, timeout=32 if local else 10) as response:
            choice = json.loads(response.read(128 * 1024))["choices"][0]
            if choice.get("finish_reason") != "stop":
                return None
            text = choice["message"].get("content")
            if isinstance(text, str):
                text = re.sub(r"<think>.*?</think>", "", text, flags=re.DOTALL).strip()
                if text and "<think>" not in text and "</think>" not in text:
                    return text
    except (OSError, HTTPException, ValueError, TypeError, AttributeError, KeyError, IndexError):
        # Keep private upstream responses and request bodies out of the logs.
        return None
    return None
