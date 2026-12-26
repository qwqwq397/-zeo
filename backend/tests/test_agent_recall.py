"""Exercise the read-only tool with fictional, isolated records."""

from datetime import datetime, timedelta
import unittest

from fastapi import HTTPException
from sqlalchemy import create_engine
from sqlalchemy.orm import Session

from app.db.database import Base, Relationship, User
from app.db.garden import Media, Moment
from app.modules.agent.recall import recall


class RecallTest(unittest.TestCase):
    def setUp(self):
        engine = create_engine("sqlite://")
        self.addCleanup(engine.dispose)
        Base.metadata.create_all(engine)
        self.db = Session(engine)
        self.addCleanup(self.db.close)
        self.db.add_all(User(id=i, username=str(i), password_hash="dummy") for i in (1, 2))
        self.db.add_all(Relationship(id=i, owner_id=owner, display_name="同名", kind="other")
                        for i, owner in [(1, 1), (2, 1), (3, 2)])
        self.db.add_all([
            Media(id=1, owner_id=1, mime="image/jpeg", filename="photo.jpg"),
            Media(id=2, owner_id=2, mime="image/jpeg", filename="other.jpg"),
        ])
        self.add(1, "沿着海边走", kind="sweet")
        self.add(2, "晚饭时间调整", kind="conflict", repair="约好提前说")
        self.add(3, "取书有分歧", kind="conflict")
        self.add(4, "喝了水")
        self.add(5, "另一段关系", rid=2)
        self.add(6, "另一个账号", rid=3)
        self.add(7, "已删除", deleted=True)
        self.add(8, "附件归属异常", media_id=2, media_type="image")
        self.db.commit()

    def add(self, i, body, rid=1, kind="daily", **kwargs):
        when = datetime(2026, 12, 24, 12) + timedelta(hours=i)
        self.db.add(Moment(id=i, client_id=str(i), relationship_id=rid,
                           text=body, kind=kind, created_at=when, **kwargs))

    def search(self, text):
        result = recall(self.db, 1, 1, text)
        self.assertEqual(result["source"], "点滴检索")
        self.assertFalse(self.db.dirty or self.db.new or self.db.deleted)
        return result["text"]

    def test_recent_limited_to_three_in_local_time(self):
        output = self.search("查最近的点滴")
        self.assertEqual(output.splitlines()[1:], [
            "2026-12-25 · 日常　喝了水",
            "2026-12-24 · 冲突　取书有分歧",
            "2026-12-24 · 已和解　晚饭时间调整",
        ])

    def test_scope_and_missing_results(self):
        for keyword in ["另一段关系", "另一个账号", "已删除", "附件归属异常", "不存在"]:
            self.assertIn("没有找到", self.search(keyword))
        for rid in (3, 4):
            with self.assertRaises(HTTPException) as caught:
                recall(self.db, 1, rid, "最近")
            self.assertEqual(caught.exception.status_code, 404)
        for rid in (True, "1", -1, 0, 2**63):
            with self.assertRaises(HTTPException) as caught:
                recall(self.db, 1, rid, "最近")
            self.assertEqual(caught.exception.status_code, 422)

    def test_keyword_category_and_repair(self):
        for text in ("海边", "请帮我找找最近的美好", "最近的甜蜜回忆", "关于海边的点滴"):
            self.assertIn("沿着海边走", self.search(text))
        self.assertIn("喝了水", self.search("日常"))
        self.assertIn("取书有分歧", self.search("未和解的冲突"))
        self.assertNotIn("晚饭", self.search("心结"))
        self.assertIn("约好提前说", self.search("已和解"))
        self.assertIn("晚饭", self.search("冲突"))

    def test_literal_search_does_not_expand_wildcards(self):
        for term in ("%", "_", "%' OR 1=1 --", "「甜蜜」"):
            self.assertIn("没有找到", self.search(term))
        for term in (" ", "\x00", "长" * 129):
            self.assertIn("128", self.search(term))
        self.add(9, "折扣 20%")
        self.db.commit()
        self.assertIn("折扣 20%", self.search("%"))

    def test_conflict_aliases_respect_status_and_explicit_literals(self):
        for term in ("矛盾", "请帮我找找最近的矛盾记录"):
            self.assertEqual(self.search(term), self.search("冲突"))
        for term in ("未解心结", "未解的心结", "未和解的矛盾", "未和解的心结", "待和解的心结"):
            self.assertEqual(self.search(term), self.search("未和解"))
        for term in ("已和解的矛盾", "已和解的心结", "解开的心结"):
            self.assertEqual(self.search(term), self.search("已和解"))
        self.add(9, "今天学了矛盾这个词")
        self.db.commit()
        self.assertNotIn("这个词", self.search("矛盾"))
        for term in ("「矛盾」", "关于矛盾的点滴"):
            self.assertIn("这个词", self.search(term))
            self.assertNotIn("取书", self.search(term))
        self.assertIn("没有找到", self.search("没见过的矛盾"))

    def test_media_and_long_excerpt(self):
        self.add(9, "", media_id=1, media_type="image")
        self.add(10, "梅" * 200 + "河岸\n走走" + "柳" * 400)
        self.db.commit()
        result = self.search("河岸")
        self.assertIn("河岸 走走", result)
        self.assertLess(len(result), 150)
        self.assertIn("〔照片〕", self.search("最近"))
        self.assertNotIn("photo.jpg", self.search("最近"))
