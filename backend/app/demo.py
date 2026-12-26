"""An isolated, fictional garden for demonstration sessions."""

from datetime import timedelta
import os
from pathlib import Path
import secrets
from shutil import copyfile

from fastapi import APIRouter, HTTPException

from app.db.database import Relationship, User, utc_now
from app.db.frames import ProfileExtras
from app.db.garden import Exchange, Media, Moment, Profile, Water
from app.environment import DEMO_ENABLED, RULE_SOURCE
from app.modules.auth.router import Database, hasher, issue_session
from app.modules.me.extras import Extras, FrameTag, Look
from app.modules.media.router import media_file
from app.modules.plants.growth import local_day
from app.modules.portraits.archive import SampleGarden

router = APIRouter()
BASE = Path(__file__).resolve().parents[1]
SAMPLES = {
    0: (BASE / "demo.jpg", "image/jpeg", "clean.3d"),
    2: (BASE / "demo.mp4", "video/mp4", "cover=500"),
}

if os.getenv("ILOVEYOU_GESTURE_DEMO") == "1":
    SAMPLES[2] = (BASE / "demo-hand.mp4", "video/mp4", "cover=2600")


def portraits(db: Database, uid: int, friend: int, ideal: int):
    db.add_all([
        Profile(user_id=uid, subject=0, details={
            "emoji": "🐰", "outfit": "朱砂",
            "bio": "喜欢用胶片记下光落在桌上的样子，也在练习把心事说出来。",
            "ideal": "可以坦然地说我想你，也能好好享受一个人的下午。",
            "strengths": ["细腻", "会倾听", "有想象力"],
            "growth": ["主动开口", "放慢节奏", "少些猜测"],
        }),
        Profile(user_id=uid, subject=friend, details={
            "emoji": "🦊", "outfit": "松青",
            "bio": "你会记得我喝茶不加糖，路过花店时总爱蹲下看看门口的猫。",
            "ideal": "想和你一起把这座城走慢一点，学着多留一点耐心给彼此。",
            "strengths": ["温柔", "有耐心", "记性好"],
            "growth": ["忙时留句话", "准时赴约", "说出烦恼"],
        }),
        Profile(user_id=uid, subject=ideal, details={
            "emoji": "🐱", "outfit": "藤紫",
            "bio": "带着好奇心走远，也愿意停下来。每周留一个下午给自己。",
            "ideal": "想拥有偶像那样的松弛感，遇到变化时也能先深呼吸。",
            "strengths": ["好奇", "独立", "真诚"],
            "growth": ["规律作息", "接纳自己"],
        }),
    ])


def frame_portraits(db: Database, uid: int, friend: int, ideal: int):
    me = Extras(
        avatar=Look(style="chibi", hair=3, hat=1, eyes=1, face=1, top=3, bottom=3,
                    prop="book", propTagId="street"),
        tags=[
            FrameTag(id="street", label="扫街", category="interest", source="library",
                     topic="photography", pinned=True, note="收集路口的光影，把走过的小巷写进本子里。"),
            FrameTag(id="walk", label="说走就走", category="trait", source="library",
                     axis="plan", side="b", pinned=True, note="我最期待路口那条没走过的小巷。"),
        ],
    )
    you = Extras(
        avatar=Look(style="chibi", glasses=1, top=3, color=1, pantsColor=1,
                    prop="camera", propTagId="light", emoji="🦊"),
        tags=[
            FrameTag(id="light", label="出片担当", category="skill", source="library",
                     topic="photography", perspective="observed", pinned=True,
                     note="那天下午，你绕到树的另一边，等阳光照透了花瓣。"),
            FrameTag(id="route", label="攻略党", category="trait", source="library",
                     axis="plan", side="a", perspective="observed", pinned=True,
                     note="你总能提前找好观景台，连下雨的备选路线都想好了。"),
        ],
    )
    future = Extras(
        avatar=Look(style="illustration", hair=4, top=1, jacket=1, bottom=1,
                    color=5, pantsColor=7, emoji="🐱"),
        tags=[
            FrameTag(id="detail", label="观察入微", category="trait", perspective="ideal",
                     pinned=True, note="走慢一点，看看平常容易错过的美好。"),
            FrameTag(id="story", label="出片担当", category="skill", source="library",
                     topic="photography", perspective="ideal", pinned=True,
                     note="想用三张照片讲好一次旅行的故事。"),
        ],
    )
    for subject, extras in [(0, me), (friend, you), (ideal, future)]:
        db.add(ProfileExtras(user_id=uid, subject=subject, revision=1, details=extras.model_dump()))


def seed_notes(db: Database, user: User, friend: Relationship, ideal: Relationship,
               files: list[Path]):
    now = utc_now()
    stories = [
        (0, "sweet", "在旧书店分了最后一块梅花糕。你说，慢一点吃，今天还有很长。", ""),
        (1, "conflict", "我以为说好了一起吃饭，你却临时改了时间。我有点失落，想听你说说今天发生了什么。", ""),
        (2, "sweet", "那天一起拍下的几秒钟，我又看了好几遍。喜欢这些平常的片刻。", ""),
        (3, "daily", "把窗边的小桌搬到阳光里。两把椅子刚好并排，我觉得这样就很好。", ""),
        (4, "conflict", "我把没等到回复的委屈，写成了一句「你总是这样」。",
         "晚上我们认真听完了彼此的话，约好忙的时候先留一句。谢谢你愿意听我说。"),
        (6, "sweet", "小巷里第一枝梅花开了。你陪我等了十分钟，只为拍到一只停在枝头的小鸟。", ""),
    ]
    for days, kind, text, repair in stories:
        story = Moment(
            relationship_id=friend.id, client_id=f"garden-{days}", kind=kind,
            text=text, repair=repair, created_at=now - timedelta(days=days),
        )
        if days == 2 and SAMPLES[2][0].name == "demo-hand.mp4":
            story.text = "试试指尖开梅。选两条回忆，看双手拉开相纸，再挥手翻页。"
        if days in SAMPLES and SAMPLES[days][0].is_file():
            source, mime, effect = SAMPLES[days]
            file = media_file()
            files.append(file)
            copyfile(source, file)
            media = Media(owner_id=user.id, filename=file.name, mime=mime)
            db.add(media)
            db.flush()
            story.media_id = media.id
            story.media_type = mime.split("/")[0]
            story.effect = effect
        db.add(story)
    db.add(Moment(
        relationship_id=ideal.id, kind="daily", client_id="ideal-1",
        text="今天用十分钟写下自己的优点。原来承认自己做得好，也需要一点勇气。",
        created_at=now - timedelta(days=1),
    ))
    for days in (1, 2, 3, 4, 5):
        db.add(Water(
            relationship_id=friend.id, day=local_day(now) - timedelta(days=days),
            gardener_id=user.id,
        ))


@router.post("/demo")
def demo(db: Database):
    if not DEMO_ENABLED:
        raise HTTPException(404, "体验花园未开放")
    user = User(username=f"阿梨·{secrets.token_hex(3)}",
                password_hash=hasher.hash(secrets.token_urlsafe()))
    db.add(user)
    db.flush()
    db.add(SampleGarden(user_id=user.id))
    friend = Relationship(owner_id=user.id, display_name="小林", kind="other")
    ideal = Relationship(owner_id=user.id, display_name="理想中的自己", kind="ideal_self")
    db.add_all([friend, ideal])
    db.flush()
    portraits(db, user.id, friend.id, ideal.id)
    frame_portraits(db, user.id, friend.id, ideal.id)
    db.add_all([
        Exchange(user_id=user.id, question="有时候，我就是想有人听我说完。",
                 answer="那我们先不急着找答案。想从今天的哪一刻讲起？", source=RULE_SOURCE + "陪伴"),
        Exchange(user_id=user.id, question="晚饭又改了时间。明明只是晚了一点，我却很失落。",
                 answer="你为这顿饭留出了时间，也期待着见面。试试把期待说出来：「我今天很想和你一起吃饭，下次变动时可以早点告诉我吗？」",
                 source=RULE_SOURCE + "陪伴"),
    ])
    files = []
    committed = False
    try:
        seed_notes(db, user, friend, ideal, files)
        result = issue_session(db, user)
        committed = True
        return result
    finally:
        if not committed:
            for file in files:
                file.unlink(missing_ok=True)
