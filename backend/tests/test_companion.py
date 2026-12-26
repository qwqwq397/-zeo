"""Exercise optional model calls without network access or real API keys."""

from datetime import timedelta
from io import BytesIO
import json
import os
import unittest
from unittest.mock import patch

from fastapi import HTTPException
from sqlalchemy import create_engine
from sqlalchemy.orm import Session

from app.db.database import Base, LoginSession, User, utc_now
from app.integrations import deepseek
from app.modules.agent.router import ChatMessage, chat, clear, history


class CompanionTest(unittest.TestCase):
    def setUp(self):
        engine = create_engine("sqlite://")
        self.addCleanup(engine.dispose)
        Base.metadata.create_all(engine)
        self.db = Session(engine, expire_on_commit=False)
        self.addCleanup(self.db.close)
        self.db.add(User(id=1, username="小秋", password_hash="test"))
        self.account = LoginSession(user_id=1, token_hash="test",
                                    expires_at=utc_now() + timedelta(hours=1))
        self.db.add(self.account)
        self.db.commit()

    @patch.dict(os.environ, {"DEEPSEEK_API_KEY": "test-only", "DEEPSEEK_MODEL": "my-model"})
    @patch("app.integrations.deepseek.build_opener")
    def test_provider_and_fallback(self, build):
        response = {"choices": [{"message": {"content": "我在听。"}, "finish_reason": "stop"}]}
        transport = build.return_value.open
        transport.return_value = BytesIO(json.dumps(response).encode())
        first = chat(ChatMessage(text="能听我说说吗？"), self.db, self.account)
        self.assertEqual(first, {"text": "我在听。", "source": "DeepSeek"})
        transport.side_effect = TimeoutError
        followup = chat(ChatMessage(text="等了一天都没回复"), self.db, self.account)
        self.assertEqual(followup["source"], "本地陪伴")
        request = transport.call_args.args[0]
        self.assertEqual(request.full_url, "https://api.deepseek.com/chat/completions")
        body = json.loads(request.data)
        self.assertEqual(body["model"], "my-model")
        self.assertEqual([m["role"] for m in body["messages"]], ["system", "user", "assistant", "user"])
        self.assertEqual(body["messages"][2]["content"], first["text"])
        self.assertEqual(len(history(self.db, self.account)["items"]), 4)

    def test_clear_during_pending_reply(self):
        def respond(*_args):
            with Session(self.db.bind) as other:
                clear(other, other.get(LoginSession, 1))
            return "晚到的回复"

        with patch.object(deepseek, "complete", side_effect=respond):
            with self.assertRaises(HTTPException) as error:
                chat(ChatMessage(text="聊一聊"), self.db, self.account)
        self.assertEqual(error.exception.status_code, 409)
        self.db.rollback()
        self.assertEqual(history(self.db, self.account)["items"], [])

    def test_logout_during_pending_reply(self):
        def respond(*_args):
            with Session(self.db.bind) as other:
                other.get(LoginSession, 1).revoked_at = utc_now()
                other.commit()
            return "迟到的消息"

        with patch.object(deepseek, "complete", side_effect=respond):
            with self.assertRaises(HTTPException) as error:
                chat(ChatMessage(text="今天真好"), self.db, self.account)
        self.assertEqual(error.exception.status_code, 401)
        self.db.rollback()
        self.assertEqual(history(self.db, self.account)["items"], [])
