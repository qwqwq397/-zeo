"""Text only. Select one provider, never forward a local request to a cloud fallback."""

from http.client import HTTPException
import json
import os
import re
from threading import BoundedSemaphore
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


# Only chat opts in. The beta's journal, media and other modules keep their own rules.
SERVER = "服务器 Qwen"
_slot = BoundedSemaphore(1)


def chat_provider() -> str:
    if BETA and os.environ.get("MEIJIAN_AGENT_QWEN") == "1":
        return SERVER
    return provider()


def configured() -> bool:
    return bool(provider())


def _window(messages: list[dict[str, str]], budget: int = 4600) -> list[dict[str, str]]:
    # Leave room for the template and generated answer. Keep only complete older pairs.
    i = len(messages) - 1
    remaining = budget - len(messages[i]["content"])
    while i >= 2:
        remaining -= len(messages[i - 2]["content"]) + len(messages[i - 1]["content"])
        if remaining < 0:
            break
        i -= 2
    return messages[i:]


def complete(instruction: str, messages: list[dict[str, str]], *, limit: int = 320) -> str | None:
    return _complete(provider(), instruction, messages, limit, None)


def agent(instruction: str, messages: list[dict[str, str]], *, schema: dict | None = None) -> str | None:
    selected = chat_provider()
    if selected != SERVER and schema is None:
        return complete(instruction, messages)
    if selected not in {SERVER, "本机 Qwen"}:
        return None
    # The CPU server runs a single slot. Never accumulate a queue of private prompts.
    if selected == SERVER and len(messages[-1]["content"]) > 400:
        return None
    if not _slot.acquire(timeout=1):
        return None
    try:
        return _complete(selected, instruction, messages, 24 if schema else 40, schema)
    finally:
        _slot.release()


def _complete(selected, instruction, messages, limit, schema) -> str | None:
    if not selected or not messages:
        return None
    local = selected in {SERVER, "本机 Qwen"}
    body = {
        "model": "meijian-qwen" if local else (os.getenv("DEEPSEEK_MODEL") or "deepseek-flash"),
        "messages": [{"role": "system", "content": instruction},
                     *(_window(messages, 100 if selected == SERVER else 4600) if local else messages)],
        "max_tokens": limit if local else 1024,
        "stream": False,
    }
    headers = {"Content-Type": "application/json"}
    if local:
        port = 18768 if selected == SERVER else 8766
        url = f"http://127.0.0.1:{port}/v1/chat/completions"
        if selected == SERVER:
            body["cache_prompt"] = False
            if schema is None:
                body["stop"] = ["\n"]
        if schema is not None:
            body["response_format"] = {"type": "json_schema", "json_schema": {"name": "draft", "schema": schema}}
        body.update(temperature=0.25 if schema else 0.65,
                    top_p=0.8, top_k=20, min_p=0.0)
        opener = build_opener(ProxyHandler({}), NoRedirect())
    else:
        url = "https://api.deepseek.com/chat/completions"
        headers["Authorization"] = "Bearer " + os.environ["DEEPSEEK_API_KEY"].strip()
        body["thinking"] = {"type": "disabled"}
        opener = build_opener(NoRedirect())
    request = Request(url, data=json.dumps(body, ensure_ascii=False).encode(), headers=headers)
    try:
        with opener.open(request, timeout=38 if selected == SERVER else (32 if local else 10)) as response:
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
