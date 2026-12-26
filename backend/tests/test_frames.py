"""HTTP coverage of private character data and self-directed practices."""

from concurrent.futures import ThreadPoolExecutor
import json

from test_api import HttpTestCase


class FrameTest(HttpTestCase):
    def setUp(self):
        super().setUp()
        self.me = self.register("春日")
        self.peer = self.register("冬夜")
        self.rid, self.ideal = self.relationships(self.me)
        self.other, _ = self.relationships(self.peer)
        self.extras = f"profile-extras/{self.rid}"
        self.goals = f"practices/{self.rid}"

    def register(self, name):
        return self.call("auth/register", {"username": name, "password": "1"}, status=201)["token"]

    def relationships(self, token):
        return [r["id"] for r in self.call("relationships", token=token)["items"]]

    def api(self, path, data=None, status=200):
        return self.call(path, data, self.me, status)

    @staticmethod
    def plan():
        return {
            "client_id": "practice-1", "title": "试着找光",
            "steps": ["拍清一枝花", "试试侧光", "三张照片讲故事"],
            "start": 1, "target": 2, "observed": 3,
        }

    def post(self, rid, token):
        return self.call(f"moments/{rid}", {
            "client_id": "photo", "kind": "daily", "text": "远山与梅花",
        }, token)["id"]

    def test_empty_state_is_read_only_and_old_profiles_are_independent(self):
        empty = {"revision": 0, "avatar": None, "wardrobe": {}, "tags": [], "inspiration": False}
        self.assertEqual(self.api("profile-extras/0"), empty)
        self.assertEqual(self.api(self.extras), empty)
        self.assertEqual(self.db.execute("SELECT count(*) FROM profile_extras").fetchone()[0], 0)
        garden = f"garden/{self.rid}"
        before = self.api(garden)
        replay = self.api(garden + "/history")
        tag = {"id": "first", "label": " # ＃ 细节捕手 ", "source": "quiz", "category": "trait",
               "quizVersion": 1, "topic": "photography", "axis": "photo", "side": "a",
               "note": "等光照透花瓣", "pinned": True}
        look = {"version": 1, "style": "manga", "prop": "camera", "hairColor": 3, "hair": 4}
        body = {"base_revision": 0, "avatar": dict(look, propTagId="first"),
                "tags": [tag], "wardrobe": {"秋日": look}}
        mine = self.api("profile-extras/0", body)
        self.assertEqual(mine["revision"], 1)
        self.assertEqual(mine["tags"][0]["label"], "细节捕手")
        self.assertEqual(mine["wardrobe"]["秋日"]["hairColor"], 3)
        self.assertEqual(mine["avatar"]["propTagId"], "first")
        self.assertEqual(self.api(self.extras), empty)
        self.assertEqual(self.call("profile-extras/0", token=self.peer), empty)
        you = self.api(self.extras, dict(body, inspiration=True))
        self.assertTrue(you["inspiration"])
        self.assertEqual(self.api(f"profile-extras/{self.ideal}"), empty)
        self.assertEqual(self.api(garden), before)
        self.assertEqual(self.api(garden + "/history"), replay)
        old = self.api("profiles/0", {"bio": "今天的我"})
        self.assertEqual(self.api("profile-extras/0"), mine)
        self.assertEqual(self.api(self.extras), you)
        self.api("profile-extras/0", {"base_revision": 1, "tags": []})
        self.assertEqual(self.api("profiles/0"), old)

    def test_limits_references_and_private_ownership(self):
        self.api("profile-extras/-1", status=422)
        self.api(f"profile-extras/{2**63}", status=422)
        self.api("profile-extras/0", {"base_revision": 0, "inspiration": True}, 422)
        self.api(f"profile-extras/{self.ideal}", {"base_revision": 0, "inspiration": True}, 422)
        self.call(self.extras, status=401)
        self.call(self.extras, token=self.peer, status=404)
        self.call(self.extras, {"base_revision": 0}, self.peer, 404)
        tag = {"id": "1", "label": "猫"}
        look = {"style": "illustration"}
        for invalid in [
            {"height": 170}, {"photo": "private"}, {"revision": 2},
            {"avatar": dict(look, landmarks=[1, 2])},
            {"avatar": dict(look, heightStep=6)}, {"avatar": dict(look, widthStep=0)},
            {"avatar": dict(look, hair=-1)}, {"avatar": dict(look, hair=32)},
            {"avatar": dict(look, version=3)}, {"avatar": dict(look, style="random")},
            {"avatar": dict(look, glasses=True)}, {"avatar": dict(look, propTagId="missing")},
            {"tags": [tag, dict(tag, id="2", label="#猫")]},
            {"tags": [tag, dict(tag, label="狗")]},
            {"tags": [dict(tag, label="# ")]}, {"tags": [dict(tag, label="x" * 81)]},
            {"tags": [dict(tag, note="x" * 501)]},
            {"tags": [dict(tag, category="xyz")]}, {"tags": [dict(tag, answers=[1, 2])]},
            {"tags": [{"id": str(i), "label": str(i)} for i in range(33)]},
            {"tags": [{"id": str(i), "label": str(i), "pinned": True} for i in range(3)]},
            {"wardrobe": {"": look}}, {"wardrobe": {str(i): look for i in range(7)}},
            {"wardrobe": {" 春日": look, "春日": dict(look, style="manga")}},
            {"wardrobe": {"春天": dict(look, propTagId="1")}, "tags": [tag]},
        ]:
            with self.subTest(invalid=invalid):
                self.api(self.extras, {"base_revision": 0, **invalid}, 422)
        self.assertEqual(self.api(self.extras)["revision"], 0)

    def test_v2_character_roundtrip_and_old_look_shape(self):
        old = {"version": 1, "style": "chibi"}
        defaults = dict(fine=None, locks=None, skinRgb=None, hairRgb=None, topRgb=None, pose=0, motif="")
        first = self.api(self.extras, {"base_revision": 0, "avatar": dict(old, **defaults)})
        self.assertTrue(defaults.keys().isdisjoint(first["avatar"]))

        face = {"faceWidth": 22, "jaw": -38, "chin": 5, "eyeSize": 2, "eyeOpen": -1, "eyeGap": 30,
                "eyeTilt": -10, "browHeight": 3, "browTilt": 60, "noseWidth": -100, "noseLength": 100,
                "mouthWidth": 70, "lip": -33}
        locks = {"crown": 64, "left": [50, 60, 61, 70, 75, 72, 30, 0], "right": [100] * 8,
                 "fringe": [81, 60, 38, 29, 40, 60, 82]}
        outfit = {"version": 2, "style": "illustration", "topRgb": 0x225588, "motif": "00110100" * 8}
        custom = dict(outfit, fine=face, locks=locks, skinRgb=0xFFFFFF, hairRgb=0, pose=2)
        body = {"base_revision": 1, "avatar": custom, "wardrobe": {"漫步": outfit, "旧衣": old}}
        saved = self.api(self.extras + "?look_version=2", body)
        self.assertEqual({k: saved["avatar"][k] for k in custom}, custom)
        self.assertTrue(defaults.keys().isdisjoint(saved["wardrobe"]["旧衣"]))
        self.assertEqual(saved["wardrobe"]["漫步"]["motif"], outfit["motif"])
        self.assertTrue({"fine", "locks", "skinRgb", "hairRgb", "pose"}.isdisjoint(saved["wardrobe"]["漫步"]))
        self.assertEqual(self.api(self.extras), saved)
        self.call(self.extras, token=self.peer, status=404)
        self.call(self.extras + "?look_version=2", body, self.peer, 404)
        self.api(self.extras + "?look_version=2", body, 409)
        self.assertIsNone(self.api("profile-extras/0")["avatar"])
        self.assertIsNone(self.api(f"profile-extras/{self.ideal}")["avatar"])

    def test_v2_validation_shape_privacy_and_no_unbounded_payloads(self):
        look = dict(version=2, style="illustration")
        locks = dict(crown=100, left=[60] * 8, right=[75] * 8, fringe=[0] * 7)
        for invalid in [
            {"fine": {"chin": -101}}, {"fine": {"eyeOpen": 101}}, {"fine": {"jaw": 0.2}},
            {"fine": {"noseWidth": True}}, {"fine": {"landmarks": [1, 2]}},
            {"locks": dict(locks, left=[0] * 7)}, {"locks": dict(locks, right=[100] * 9)},
            {"locks": dict(locks, fringe=[0] * 8)}, {"locks": dict(locks, left=[-1] * 8)},
            {"locks": dict(locks, right=[101] * 8)}, {"locks": dict(locks, crown=101)},
            {"locks": dict(locks, mask="private")}, {"locks": {"crown": 50}},
            {"skinRgb": -1}, {"hairRgb": 0x1000000}, {"topRgb": False},
            {"motif": "0" * 63}, {"motif": "1" * 65}, {"motif": "ab" * 32},
            {"motif": " " + "1" * 64}, {"pose": 3}, {"pose": -1}, {"pose": True},
            {"uri": "private"}, {"original": "private"}, {"photo": "private"},
        ]:
            with self.subTest(invalid=invalid):
                self.api(self.extras + "?look_version=2",
                         {"base_revision": 0, "avatar": dict(look, **invalid)}, 422)
        for feature in [
            {"fine": {"jaw": 5}}, {"locks": locks}, {"skinRgb": 0}, {"hairRgb": 0}, {"pose": 1},
            {"topRgb": 0}, {"motif": "1" * 64},
        ]:
            with self.subTest(feature=feature):
                self.api(self.extras, {"base_revision": 0, "avatar": dict(look, version=1, **feature)}, 422)
                if not (feature.keys() & {"topRgb", "motif"}):
                    self.api(self.extras, {"base_revision": 0, "wardrobe": {"春日": dict(look, **feature)}}, 422)
        self.api(self.extras + "?look_version=3", {"base_revision": 0}, 422)
        self.assertEqual(self.api(self.extras)["revision"], 0)

    def test_old_client_does_not_erase_custom_layers_but_new_client_can_clear_them(self):
        outfit = {"version": 2, "style": "manga", "topRgb": 0x335599, "motif": "10" * 32}
        custom = dict(outfit, fine={"eyeTilt": 26}, prop="camera", propTagId="photo", hairRgb=0)
        self.api(self.extras, {"base_revision": 0, "avatar": custom, "wardrobe": {"雨天": outfit},
                               "tags": [{"id": "photo", "label": "相机"}]})
        # A v1 reader understands the version number but drops all newer fields.
        old = {"version": 2, "style": "manga", "top": 2, "glasses": 1}
        saved = self.api(self.extras, {"base_revision": 1, "avatar": old, "wardrobe": {"雨天": old}})
        self.assertEqual(saved["avatar"]["fine"]["eyeTilt"], 26)
        self.assertEqual(saved["avatar"]["fine"]["jaw"], 0)
        self.assertEqual(saved["avatar"]["hairRgb"], 0)
        self.assertEqual(saved["avatar"]["glasses"], 1)
        self.assertEqual(saved["wardrobe"]["雨天"]["motif"], outfit["motif"])
        self.assertEqual(saved["wardrobe"]["雨天"]["top"], 2)
        kept = self.api(self.extras, {"base_revision": 2, "tags": []})
        self.assertEqual(kept["avatar"], saved["avatar"])
        self.assertEqual(kept["wardrobe"], saved["wardrobe"])
        reset = self.api(self.extras + "?look_version=2", {"base_revision": 3, "avatar": old})
        self.assertNotIn("fine", reset["avatar"])
        self.assertNotIn("hairRgb", reset["avatar"])
        self.assertEqual(reset["wardrobe"], {})
        self.assertIsNone(self.api(self.extras + "?look_version=2", {"base_revision": 4})["avatar"])

    def test_concurrent_edits_and_restart(self):
        def write(i):
            return self.api(self.extras, {"base_revision": 0, "avatar": {"style": "chibi", "top": i}}, None)
        with ThreadPoolExecutor(4) as pool:
            self.assertEqual(sorted(pool.map(write, range(4))), [200, 409, 409, 409])
        winner = self.api(self.extras)
        self.assertEqual(winner["revision"], 1)
        self.proc.terminate()
        self.proc.wait(timeout=10)
        self.start()
        self.assertEqual(self.api(self.extras), winner)
        self.api(self.extras, {"base_revision": 0}, 409)
        self.assertEqual(self.api(self.extras, {"base_revision": 1})["revision"], 2)

    def test_demo_and_pairing_are_isolated(self):
        token = self.call("demo", {})["token"]
        friend, ideal = self.relationships(token)
        mine, you, future = [self.call(f"profile-extras/{subject}", token=token)
                             for subject in (0, friend, ideal)]
        self.assertEqual([v["label"] for v in mine["tags"]], ["扫街", "说走就走"])
        self.assertEqual([v["label"] for v in you["tags"]], ["出片担当", "攻略党"])
        self.assertEqual(you["avatar"]["propTagId"], you["tags"][0]["id"])
        self.assertEqual(you["avatar"]["prop"], "camera")
        self.assertEqual(future["avatar"]["style"], "illustration")
        self.assertEqual(mine["tags"][0]["topic"], you["tags"][0]["topic"])
        self.assertNotEqual(mine["tags"][1]["side"], you["tags"][1]["side"])
        invitation = self.call(f"link/{friend}/invite", {}, token)
        self.api(f"link/{self.rid}/join", invitation)
        self.call(f"practices/{friend}", self.plan(), token)
        self.api(f"profile-extras/{friend}", status=404)
        self.api(f"practices/{friend}", status=404)
        connection = json.dumps(self.api(f"link/{self.rid}"), ensure_ascii=False)
        for private in ("出片担当", "试着找光", "profile", "practice", "tags"):
            self.assertNotIn(private, connection)

    def test_practice_progress_is_explicit_and_versioned(self):
        initial = self.api(f"garden/{self.rid}")
        plan = self.plan()
        goal = self.api(self.goals, plan)
        self.assertEqual(goal["current"], goal["start"])
        self.assertEqual(goal["events"], [])
        url = f"{self.goals}/{goal['id']}/events"
        self.api(url, {"client_id": "back", "action": "undo", "base_revision": 1}, 409)
        paused = self.api(url, {"client_id": "pause", "action": "pause", "base_revision": 1})
        self.assertTrue(paused["paused"])
        self.api(url, {"client_id": "skip", "action": "complete", "base_revision": 2}, 409)
        resume = self.api(url, {"client_id": "resume", "action": "resume", "base_revision": 2})
        self.assertFalse(resume["paused"])
        complete = {"client_id": "ok", "action": "complete", "base_revision": 3}
        achieved = self.api(url, complete)
        self.assertEqual((achieved["current"], achieved["target"], achieved["observed"]), (2, 2, 3))
        self.api(url, dict(complete, client_id="next", base_revision=4), 409)
        target = {"client_id": "move", "action": "target", "base_revision": 4, "target": 3}
        self.api(url, dict(target, target=1), 422)
        self.assertEqual(self.api(url, target)["target"], 3)
        self.api(url, dict(target, target=2), 409)
        undone = self.api(url, {"client_id": "undo", "action": "undo", "base_revision": 5})
        self.assertEqual(undone["current"], 1)
        self.assertEqual(undone["target"], 3)
        self.assertEqual([x["action"] for x in undone["events"]],
                         ["pause", "resume", "complete", "target", "undo"])
        self.assertEqual(self.api(self.goals, plan), goal)
        self.assertEqual(self.api(url, complete), achieved)
        self.api(self.goals, dict(plan, title="另一个目标"), 409)
        self.api(url, dict(complete, action="pause"), 409)
        self.assertEqual(self.api(self.goals)["items"], [undone])
        self.assertEqual(self.api(f"garden/{self.rid}"), initial)

    def test_concurrent_creation_and_completion(self):
        plan = self.plan()
        with ThreadPoolExecutor(4) as pool:
            goals = list(pool.map(lambda _: self.api(self.goals, plan), range(4)))
            self.assertTrue(all(goal == goals[0] for goal in goals))
            url = f"{self.goals}/{goals[0]['id']}/events"
            complete = {"client_id": "step", "action": "complete", "base_revision": 1}
            results = list(pool.map(lambda _: self.api(url, complete), range(4)))
            self.assertTrue(all(r == results[0] for r in results))
            self.assertEqual(results[0]["revision"], 2)
            self.assertEqual(len(results[0]["events"]), 1)

            def back(i):
                return self.api(url, {"client_id": str(i), "action": "undo", "base_revision": 2}, None)

            self.assertEqual(sorted(pool.map(back, range(4))), [200, 409, 409, 409])
        self.assertEqual(self.api(self.goals)["items"][0]["current"], 1)

    def test_practice_link_ownership_and_redaction(self):
        my_note = self.post(self.rid, self.me)
        other_note = self.post(self.other, self.peer)
        ideal_note = self.post(self.ideal, self.me)
        goal = self.api(self.goals, self.plan())
        url = f"{self.goals}/{goal['id']}/events"
        req = {"client_id": "link", "base_revision": 1, "action": "link", "moment_id": my_note}
        self.call(self.goals, token=self.peer, status=404)
        self.call(self.goals, self.plan(), self.peer, 404)
        self.call(url, req, self.peer, 404)
        self.api(f"practices/{self.ideal}/{goal['id']}/events", req, 404)
        self.api(url, dict(req, moment_id=other_note), 404)
        self.api(url, dict(req, moment_id=ideal_note), 404)
        linked = self.api(url, req)
        self.assertEqual(linked["moment_ids"], [my_note])
        self.assertEqual(linked["current"], 1)
        self.assertNotIn("远山", json.dumps(linked, ensure_ascii=False))
        self.api(url, dict(req, client_id="twice", base_revision=2), 409)
        unlinked = self.api(url, dict(req, client_id="unlink", action="unlink", base_revision=2))
        self.assertFalse(unlinked["moment_ids"])
        self.api(url, dict(req, client_id="again", base_revision=3))
        self.api(url, {"client_id": "step", "action": "complete", "base_revision": 4})
        self.api(f"moments/{my_note}/delete", {})
        state = self.api(self.goals)["items"][0]
        self.assertEqual(state["moment_ids"], [])
        self.assertEqual(state["current"], 2)
        self.assertEqual(state["revision"], 6)
        self.assertEqual([e["action"] for e in state["events"]], ["complete"])
        self.assertEqual(self.db.execute(
            "SELECT count(*) FROM practice_events WHERE moment_id=?", (my_note,)
        ).fetchone()[0], 0)
        self.api(url, req, 404)
        self.api(url, {"client_id": "stale", "base_revision": 5, "action": "undo"}, 409)

    def test_deleting_practice_leaves_moment_and_prevents_revival(self):
        mid = self.post(self.rid, self.me)
        form = {"title": "把一件小事说具体", "client_id": "free"}
        goal = self.api(self.goals, form)
        url = f"{self.goals}/{goal['id']}/events"
        self.assertEqual((goal["steps"], goal["start"], goal["target"]), ([], 0, 1))
        self.api(url, {"action": "link", "client_id": "link", "base_revision": 1, "moment_id": mid})
        self.api(url, {"action": "complete", "client_id": "finished", "base_revision": 2})
        remove = {"action": "delete", "client_id": "remove", "base_revision": 3}
        self.assertTrue(self.api(url, remove)["deleted"])
        self.assertTrue(self.api(url, remove)["deleted"])
        self.assertEqual(self.api(self.goals)["items"], [])
        self.api(self.goals, form, 409)
        self.api(url, {"action": "complete", "client_id": "later", "base_revision": 4}, 404)
        self.assertEqual(self.api(f"relationships/{self.rid}/moments/{mid}")["text"], "远山与梅花")
        self.assertEqual(self.db.execute("SELECT count(*) FROM practice_events").fetchone()[0], 0)
        self.assertEqual(self.db.execute("SELECT plan FROM practices").fetchone()[0], "{}")

    def test_validate_practice_fields(self):
        form = {"title": "练习", "client_id": "goal"}
        for invalid in [
            {"steps": ["a", "b"]}, {"steps": ["a", "b", ""]}, {"start": 1},
            {"target": 2}, {"observed": 2}, {"title": "   "}, {"user_id": 1},
            {"steps": ["a", "b", "c"], "start": 2, "target": 1},
        ]:
            self.api(self.goals, {**form, **invalid}, 422)
        goal = self.api(self.goals, form)
        url = f"{self.goals}/{goal['id']}/events"
        for invalid in [
            {"action": "link"}, {"action": "delete", "target": 2}, {"action": "restart"},
            {"action": "target", "target": 2}, {"action": "pause", "moment_id": 1},
            {"action": "link", "moment_id": 2**63}, {"action": "undo", "base_revision": 0},
        ]:
            self.api(url, {"client_id": "event", "base_revision": 1, **invalid}, 422)
        self.assertEqual(self.api(self.goals)["items"], [goal])
