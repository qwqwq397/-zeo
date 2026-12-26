"""Run against loopback inference with an in-memory database and fictional inputs only."""
from datetime import timedelta
import os
import time

from sqlalchemy import create_engine
from sqlalchemy.orm import Session

os.environ.update(ILOVEYOU_DB=":memory:", ILOVEYOU_ENV="beta", MEIJIAN_AGENT_QWEN="1")

from app.db.database import Base, User, LoginSession, Relationship, utc_now
from app.db.garden import Moment
from app.modules.agent.router import chat, history, ChatMessage, clear


def verify(db):
    db.add(User(id=1, username="山雀", password_hash="test"))
    account = LoginSession(user_id=1, token_hash="test", expires_at=utc_now() + timedelta(hours=1))
    db.add(account)
    db.add(Relationship(id=1, owner_id=1, display_name="春风", kind="other"))
    db.add(Moment(id=1, relationship_id=1, client_id="1", kind="conflict", text="海边的约定变了"))
    db.commit()
    assert history(db, account)["provider"] == "服务器 Qwen"
    for tool, text in [
        ("auto", "谢谢朋友在下雨时为我送伞，帮我写一句话。"),
        ("auto", "共养以后能看到对方的日记吗？"),
        ("auto", "我被临时改约了，怎么表达感受？"),
        ("practice", "我总打断对方，我想练习倾听。"),
        ("repair", "我们已经讲开了，约好以后改时间提前发消息。"),
        ("recall", "海边"),
    ]:
        start = time.monotonic()
        data = ChatMessage(tool=tool, text=text, relationship_id=1, moment_id=1 if tool == "repair" else None)
        ans = chat(data, db, account)
        print(tool, round(time.monotonic()-start, 2), ans["source"], ans["text"], ans.get("sources"),
              ans.get("action", {}).get("type"), flush=True)
    assert db.get(Moment, 1).repair == ""
    assert len(history(db, account)["items"]) == 12
    clear(db, account)
    assert history(db, account)["items"] == []
    print("memory database OK")


if __name__ == "__main__":
    engine = create_engine("sqlite://")
    Base.metadata.create_all(engine)
    with Session(engine, expire_on_commit=False) as db:
        verify(db)
