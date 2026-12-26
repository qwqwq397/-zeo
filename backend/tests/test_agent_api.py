"""Exercise the beta agent and the Android confirmation protocol without a model."""

import os
from unittest.mock import patch

from test_api import HttpTestCase


class AgentApiTest(HttpTestCase):
    def start(self, mode="beta"):
        with patch.dict(os.environ, MEIJIAN_AGENT_QWEN="0", MEIJIAN_LOCAL_AI="0"):
            super().start(mode)

    def setUp(self):
        super().setUp()
        self.me, self.other = [
            self.call("auth/register", {"username": name, "password": "fictional-test"}, status=201)["token"]
            for name in ("春雨", "秋风")
        ]
        self.left, self.right, self.theirs = [
            self.call("relationships", {"display_name": "小林"}, token)["id"]
            for token in (self.me, self.me, self.other)
        ]

    def api(self, path, body=None, status=200):
        return self.call(path, body, self.me, status)

    def post(self, rid, text, kind="conflict"):
        return self.api(f"moments/{rid}", {"kind": kind, "text": text, "client_id": text})["id"]

    def test_history_sources_and_clear(self):
        history = self.api("chat")
        self.assertFalse(history["configured"])
        self.assertEqual(history["provider"], "")
        self.assertCountEqual(history["tools"], ["practice", "repair", "recall"])
        self.assertEqual(history["items"], [])
        legacy = self.api("chat", {"text": "你好"})
        self.assertEqual(legacy["source"], "规则陪伴")
        question = "两人共养会共享什么？"
        answer = self.api("chat", {"text": question, "relationship_id": self.left})
        self.assertEqual(answer["source"], "梅间知识库")
        self.assertIn("两人共养与隐私", answer["sources"])
        self.assertIn("浇水贡献", answer["text"])
        items = self.api("chat")["items"]
        self.assertEqual(len(items), 4)
        self.assertEqual(items[1], dict(legacy, role="assistant"))
        self.assertEqual(items[2], dict(role="user", text=question, source="", relationship_id=self.left))
        self.assertEqual(items[3], dict(answer, role="assistant"))
        self.assertEqual(self.call("chat", token=self.other)["items"], [])
        self.call("chat", {"text": "你好"}, self.other)
        self.api("chat/clear", {})
        self.assertEqual(self.api("chat")["items"], [])
        self.assertEqual(self.db.execute("SELECT count(*) FROM chat_details").fetchone()[0], 0)
        self.assertEqual(len(self.call("chat", token=self.other)["items"]), 2)

    def test_authentication_and_invalid_tool_targets(self):
        for path, body in [("chat", None), ("chat", {"text": "你好"}), ("chat/clear", {})]:
            self.call(path, body, status=401)
        for tool in ("auto", "practice", "repair", "recall"):
            self.api("chat", dict(tool=tool, text="查找", relationship_id=self.theirs), 404)
        for params in [
            dict(tool="recall"), dict(tool="practice"), dict(tool="repair", moment_id=1),
            dict(tool="repair", relationship_id=self.left), dict(tool="delete", relationship_id=self.left),
            dict(tool="recall", relationship_id=self.left, moment_id=1),
            dict(tool="auto", moment_id=1), dict(relationship_id=0), dict(relationship_id=True),
            dict(relationship_id=2**63), dict(tool="repair", relationship_id=self.left, moment_id="1"),
        ]:
            with self.subTest(params=params):
                self.api("chat", dict(text="想练习", **params), 422)
        self.assertEqual(self.api("chat")["items"], [])

    def test_practice_confirm_and_retry(self):
        path = f"practices/{self.left}"
        request = dict(text="我想学会倾听", tool="practice", relationship_id=self.left)
        reply = self.api("chat", request)
        self.assertEqual(reply["source"], "内置练习")
        draft = reply["action"]
        self.assertEqual(draft["type"], "practice")
        self.assertEqual(draft["relationship_id"], self.left)
        self.assertEqual(len(draft["steps"]), 3)
        self.assertEqual(self.api("chat")["items"][-1], dict(reply, role="assistant"))
        self.assertEqual(self.api(path)["items"], [])
        # Simulate an edited, explicitly confirmed draft. Match AgentDraft.write().
        plan = dict(title="让对方说完再回应", steps=draft["steps"], start=0, target=3,
                    client_id="agent-" + draft["id"])
        self.call(path, plan, self.other, 404)
        saved = self.api(path, plan)
        self.assertEqual(saved["current"], 0)
        self.assertEqual(saved["title"], plan["title"])
        self.assertEqual(self.api(path, plan), saved)
        self.api(path, dict(plan, title="另一个标题"), 409)
        self.api("chat/clear", {})
        self.assertEqual(self.api(path)["items"], [saved])
        self.assertEqual(self.api(f"practices/{self.right}")["items"], [])

    def test_repair_context_and_confirmation(self):
        mid = self.post(self.left, "晚饭时间临时有变")
        detail = f"relationships/{self.left}/moments/{mid}"
        path = f"moments/{mid}/repair"
        text = "我们和好了，约好下次提前发消息。"
        request = dict(text=text, tool="repair", relationship_id=self.left, moment_id=mid)
        self.api("chat", dict(request, relationship_id=self.right), 404)
        daily = self.post(self.left, "去公园", kind="daily")
        self.api("chat", dict(request, moment_id=daily), 404)
        for words in ["我们还没说开。", "我们和好了，但先不记录。"]:
            self.assertNotIn("action", self.api("chat", dict(request, text=words)))
        reply = self.api("chat", request)
        draft = reply["action"]
        self.assertEqual(draft["type"], "repair")
        self.assertEqual(draft["text"], text)
        self.assertEqual(draft["moment_id"], mid)
        self.assertEqual(draft["relationship_id"], self.left)
        self.assertEqual(self.api("chat")["items"][-1], dict(reply, role="assistant"))
        self.assertEqual(self.api(detail)["repair"], "")
        body = dict(repair=text, relationship_id=self.left, only_if_unrepaired=True)
        self.call(path, body, self.other, 404)
        self.api(path, dict(body, relationship_id=self.right), 404)
        self.assertEqual(self.api(path, body)["repair"], text)
        self.api(path, dict(body, repair="迟到的写入"), 409)
        self.api("chat", request, 409)
        self.assertEqual(self.api(detail)["repair"], text)
        self.api(f"moments/{mid}/delete", {})
        self.api("chat", request, 404)

    def test_two_devices_review_before_replacing_a_repair(self):
        mid = self.post(self.left, "忘了说几点出发")
        path = f"moments/{mid}/repair"
        first = dict(repair="下次提前约好时间", relationship_id=self.left, expected_repair="")
        second = dict(first, repair="约好八点见")
        self.assertEqual(self.api(path, first)["repair"], first["repair"])
        self.api(path, second, 409)
        self.assertEqual(self.api(f"relationships/{self.left}/moments/{mid}")["repair"], first["repair"])
        self.api(path, dict(second, relationship_id=self.right), 404)
        self.call(path, second, self.other, 404)
        reviewed = dict(second, expected_repair=first["repair"])
        for _ in range(2):  # A retry after a lost response must not report a false conflict.
            self.assertEqual(self.api(path, reviewed)["repair"], second["repair"])
        self.api(path, first, 409)
        self.api(path, dict(first, expected_repair="甲" * 2001), 422)
        self.assertEqual(self.api(path, {"repair": "旧版编辑"})["repair"], "旧版编辑")

    def test_recall_only_on_explicit_request(self):
        mid = self.post(self.left, "海边捡贝壳", kind="sweet")
        self.post(self.right, "海边放风筝", kind="daily")
        request = dict(text="海边", relationship_id=self.left)
        self.assertNotIn("贝壳", self.api("chat", request)["text"])
        reply = self.api("chat", dict(request, tool="recall"))
        self.assertEqual(reply["source"], "点滴检索")
        self.assertIn("捡贝壳", reply["text"])
        self.assertNotIn("放风筝", reply["text"])
        self.assertNotIn("action", reply)
        self.assertEqual(self.api("chat")["items"][-1], dict(reply, role="assistant"))
        self.assertEqual(self.db.execute(
            "SELECT in_context FROM chat_details ORDER BY exchange_id DESC LIMIT 1"
        ).fetchone()[0], 0)
        self.api(f"moments/{mid}/delete", {})
        self.assertNotIn("贝壳", self.api("chat", dict(request, tool="recall"))["text"])

    def test_auto_practice_and_isolated_followup(self):
        plan = dict(text="帮我制定一个练习", relationship_id=self.left)
        self.assertEqual(self.api("chat", plan)["action"]["type"], "practice")
        self.assertNotIn("action", self.api("chat", dict(plan, text="不用帮我制定练习")))
        self.api("chat", dict(text="我希望一起去灯塔", relationship_id=self.left))
        followup = dict(text="怎么说", relationship_id=self.right)
        self.assertNotIn("灯塔", self.api("chat", followup)["text"])
        self.assertIn("灯塔", self.api("chat", dict(followup, relationship_id=self.left))["text"])
