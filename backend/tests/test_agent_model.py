from io import BytesIO
import json
import os
import unittest
from unittest.mock import patch

from app.integrations import deepseek as model
from app.modules.agent import skills


@patch.dict(os.environ, MEIJIAN_AGENT_QWEN="1", DEEPSEEK_API_KEY="unused")
@patch.object(model, "BETA", True)
class ServerModel(unittest.TestCase):
    @patch.object(model, "build_opener")
    def test_loopback_and_no_cloud_fallback(self, build):
        self.assertEqual(model.provider(), "")
        self.assertEqual(model.chat_provider(), "服务器 Qwen")
        request = build.return_value.open
        request.side_effect = TimeoutError
        self.assertIsNone(model.agent("梅团", [{"role":"user", "content":"闲聊"}]))
        self.assertEqual(request.call_count, 1)
        sent = request.call_args.args[0]
        self.assertEqual(sent.full_url, "http://127.0.0.1:18768/v1/chat/completions")
        self.assertFalse(sent.has_header("Authorization"))
        self.assertFalse(json.loads(sent.data)["cache_prompt"])
        self.assertEqual(build.call_args.args[0].proxies, {})

    @patch.object(model, "build_opener")
    def test_schema_and_authority(self, build):
        def run(reply):
            build.return_value.open.return_value = BytesIO(json.dumps({
                "choices": [{"finish_reason": "stop", "message": {"content": reply}}]
            }).encode())
            return skills.practice("听别人说完", 7)
        plan = run('{"tool":"倾听"}')
        self.assertEqual(plan["action"]["title"], "让对方说完")
        self.assertIn("服务器 Qwen", plan["source"])
        spec = json.loads(build.return_value.open.call_args.args[0].data)["response_format"]
        self.assertEqual(spec["type"], "json_schema")
        self.assertFalse(spec["json_schema"]["schema"]["additionalProperties"])
        for value in ('{"tool":"倾听","relationship_id":3}', '{"tool":"delete"}', "%%"):
            res = run(value)
            self.assertEqual(res["source"], "内置练习")
            self.assertEqual(res["action"]["relationship_id"], 7)

    @patch.object(model, "agent")
    def test_no_edit_or_premature_repair(self, call):
        call.return_value = '{"tool":"摘录"}'
        msg = "我们已经讲开了，说好改时间要提前发信息。"
        self.assertEqual(skills.repair(msg, 2, 3)["action"]["text"], msg)
        self.assertNotIn("action", skills.repair("我们还没讲开。", 2, 3))
        self.assertEqual(call.call_count, 1)

    @patch.object(model, "agent")
    def test_dynamic_grounding_and_fact_lookup(self, call):
        call.return_value = "明天能告诉我预计时间吗？"
        def ask(query):
            return skills.respond("", [{"role":"user", "content":query}], "auto", 1, None)
        self.assertIn("私有", ask("共养会共享我的日记吗？")["text"])
        call.assert_not_called()
        reply = ask("总是临时改时间，怎么表达感受？")
        self.assertIn("说出感受", reply["sources"][0])
        self.assertIn("先说一件能确认的事", call.call_args.args[0])
