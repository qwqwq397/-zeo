from io import BytesIO
import json
import os
import unittest
from unittest.mock import patch
from urllib.request import ProxyHandler

from app.modules.agent import photo
from app.integrations import deepseek as model


@patch.dict(os.environ, {"MEIJIAN_LOCAL_AI": "1", "DEEPSEEK_API_KEY": "example-only"})
@patch.object(model, "build_opener")
class LocalModelTest(unittest.TestCase):
    def test_model_label_isolation_and_window(self, opener):
        sample = {"choices": [{"message": {"content": "<think>internal</think>听见了。"}, "finish_reason": "stop"}]}
        client = opener.return_value.open
        client.return_value = BytesIO(json.dumps(sample).encode())
        context = [
            {"role": "user", "content": "旧" * 3000},
            {"role": "assistant", "content": "旧" * 1700},
            {"role": "user", "content": "今天"},
        ]
        self.assertEqual(model.provider(), "本机 Qwen")
        self.assertEqual(model.complete("示例", context), "听见了。")
        req = client.call_args.args[0]
        self.assertEqual(req.full_url, "http://127.0.0.1:8766/v1/chat/completions")
        self.assertFalse(req.has_header("Authorization"))
        self.assertIsInstance(opener.call_args.args[0], ProxyHandler)
        self.assertEqual(opener.call_args.args[0].proxies, {})
        body = json.loads(req.data)
        self.assertEqual(body["model"], "meijian-qwen")
        self.assertEqual(body["messages"][1:], context[-1:])

    def test_failure_never_falls_through_to_cloud(self, opener):
        req = opener.return_value.open
        req.side_effect = TimeoutError
        self.assertIsNone(model.complete("示例", [{"role": "user", "content": "今天"}]))
        self.assertEqual(req.call_count, 1)
        self.assertIn("127.0.0.1", req.call_args.args[0].full_url)


class PhotoStyleTest(unittest.TestCase):
    @patch.dict(os.environ, {"MEIJIAN_LOCAL_AI": "0", "DEEPSEEK_API_KEY": "example-only"})
    @patch.object(model, "complete")
    def test_private_text(self, complete):
        self.assertEqual(photo.style("帮我调成暖胶片，戴上小猫耳朵，要立体的"), {
            "tone": "Film", "sticker": "Cat", "depth": True, "source": "本地匹配"})
        complete.assert_not_called()

    @patch.dict(os.environ, {"MEIJIAN_LOCAL_AI": "1"})
    @patch.object(model, "complete")
    def test_reject_unknown_effect(self, complete):
        complete.return_value = '{"tone":"unverified","sticker":"Cat","depth":false}'
        self.assertEqual(photo.style("给我漫画效果")["tone"], "Comic")
        complete.return_value = '{"tone":"Comic","sticker":"Hearts","depth":true}'
        self.assertEqual(photo.style("画册")["sticker"], "Hearts")
