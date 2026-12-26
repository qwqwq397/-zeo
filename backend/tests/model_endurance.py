"""Exercise local model reloads against an isolated database. No cloud traffic.

Start the local llama-server on 8766 first. Run from backend/:
    .venv/bin/python -u tests/model_endurance.py --rounds 8 --interval 1800
"""
import argparse
import json
import os
import time
from datetime import datetime
from urllib.request import build_opener, ProxyHandler, Request

from test_api import HttpTestCase


def check(condition, label):
    if not condition:
        raise AssertionError(label)


def run(rounds: int, interval: float):
    os.environ["MEIJIAN_LOCAL_AI"] = "1"
    suite = HttpTestCase()
    client = build_opener(ProxyHandler({}))

    def request(path, body=None):
        headers = {"Authorization": "Bearer " + token, "Content-Type": "application/json"}
        data = None if body is None else json.dumps(body).encode()
        req = Request(suite.base + "/api/v1/" + path, data, headers)
        with client.open(req, timeout=65) as response:
            return response.read() if path.startswith("film/") else json.load(response)

    try:
        suite.setUp()
        token = suite.call("demo", {})["token"]
        rid = request("relationships")["items"][0]["id"]
        garden = request(f"garden/{rid}")
        start = time.monotonic()
        for i in range(rounds):
            time.sleep(max(0, start + i * interval - time.monotonic()))
            initial = request("chat")["items"]
            check(len(initial) == (4 if i == 0 else 0), "unexpected initial history")
            then = time.monotonic()
            reply = request("chat", {"text": "今天一起种了树，我很开心，想说一句感谢的话。"})
            elapsed = time.monotonic() - then
            check(reply["source"] == "本机 Qwen" and reply["text"], "chat fallback")
            edit = request("polish", {"kind": "sweet", "text": "我很喜欢这棵树 陪你种树感觉真好"})
            check(edit["source"] == "本机 Qwen", "polish fallback")
            style = request("photo-style", {"text": "漫画猫耳立体景深"})
            check(style["source"] == "本机 Qwen", "style fallback")
            check(request(f"garden/{rid}") == garden, "garden changed")
            check(request(f"garden/{rid}/history")["items"][-1]["tree"] == garden["tree"], "last snapshot")
            history = request("chat")["items"]
            check(len(history) == len(initial) + 2 and history[-1]["text"] == reply["text"], "new chat turn")
            if i in (0, rounds // 2, rounds - 1):
                film = request(f"film/{rid}", {"ids": [m["id"] for m in garden["moments"][:3]],
                                             "title": "小影", "captions": True})
                check(len(film) > 100000 and film[4:8] == b"ftyp", "video format")
            request("chat/clear", {})
            check(not request("chat")["items"], "clear chat")
            print(f"{datetime.now():%H:%M:%S} {i+1}/{rounds} OK  {elapsed:.2f}s", flush=True)
    finally:
        suite.doCleanups()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--rounds", type=int, default=2)
    parser.add_argument("--interval", type=float, default=5)
    args = parser.parse_args()
    if args.rounds < 1 or args.interval < 0:
        parser.error("rounds >= 1, interval >= 0")
    run(args.rounds, args.interval)
