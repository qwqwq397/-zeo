"""Run with PLUM_PYTHON set to the separate media interpreter for the full round trip."""

import json
import os
import time
import unittest
from urllib.request import Request, urlopen

from test_api import HttpTestCase


class TimelineTest(HttpTestCase):
    def setUp(self):
        super().setUp()
        self.token = self.call("demo", {})["token"]
        rels = self.call("relationships", token=self.token)["items"]
        self.rid = rels[0]["id"]
        self.path_api = f"relationships/{self.rid}/gesture-films"
        self.other_api = f"relationships/{rels[1]['id']}/gesture-films"
        notes = self.call(f"garden/{self.rid}", token=self.token)["moments"]
        self.photo, self.conflict, self.video, self.text, self.repaired, _ = [n["id"] for n in notes]
        self.data = dict(client_id="sample", mode="manual", video_moment_id=self.video,
                         items=[dict(moment_id=self.photo, style="bloom"),
                                dict(moment_id=self.repaired, style="bud", include_repair=True)],
                         duration_ms=1400)

    def start_job(self):
        job = self.call(self.path_api, self.data, self.token, 202)
        self.prefix = "gesture-films/" + job["job_id"]
        return job

    def wait_for(self, state):
        for _ in range(360):
            info = self.call(self.prefix, token=self.token)
            self.assertNotEqual(info["state"], "failed", info)
            if info["state"] == state:
                self.assertEqual(info["progress"], 100)
                return
            time.sleep(.2)
        self.fail("queue did not settle")

    def delete_job(self):
        request = Request(self.base + "/api/v1/" + self.prefix, method="DELETE",
                          headers={"Authorization": "Bearer " + self.token})
        with urlopen(request) as response:
            self.assertEqual(json.load(response)["state"], "cancelled")

    def test_selection_and_session_boundaries(self):
        other = self.call("demo", {})["token"]
        self.call(self.path_api, self.data, status=401)
        self.call(self.path_api, self.data, other, 404)
        self.call(self.other_api, self.data, self.token, 404)
        for bad in ([], self.data["items"] * 2, [dict(moment_id=self.conflict, style="bloom")],
                    [dict(moment_id=self.text, style="bud", include_repair=True)],
                    [dict(moment_id=self.video, style="bloom")]):
            self.call(self.path_api, dict(self.data, items=bad), self.token, 422)
        for bad in [dict(duration_ms=30001), dict(clip_start_ms=-1), dict(video_moment_id=self.text)]:
            self.call(self.path_api, dict(self.data, **bad), self.token, 422)
        job = self.start_job()
        self.assertEqual(self.start_job()["job_id"], job["job_id"])
        self.call(self.path_api, dict(self.data, duration_ms=1500), self.token, 409)
        for suffix in ["", "/manifest", "/video"]:
            self.call(self.prefix + suffix, token=other, status=404)
        self.call(self.prefix + "/exports", {}, other, 404)
        self.delete_job()
        self.delete_job()
        self.call(self.prefix, token=self.token, status=404)
        self.assertFalse(self.db.execute("select id from plum_jobs").fetchall())

    def test_new_clip_budget_preserves_old_retry_signature(self):
        self.data.pop("duration_ms")
        legacy = self.start_job()
        self.data.update(duration_ms=10000)
        self.assertEqual(self.start_job()["job_id"], legacy["job_id"])
        self.delete_job()
        self.data.update(client_id="long", duration_ms=30000, effect_version=2)
        long_clip = self.start_job()
        self.assertEqual(self.start_job()["job_id"], long_clip["job_id"])
        self.delete_job()

    def test_source_deleted_or_expired(self):
        self.start_job()
        self.db.execute("UPDATE plum_jobs SET expires = '2001-01-01 00:00:00'")
        self.db.commit()
        self.call(self.prefix, token=self.token, status=404)
        self.start_job()
        self.call(f"moments/{self.video}/delete", {}, self.token)
        self.call(self.prefix + "/manifest", token=self.token, status=404)
        self.assertFalse(self.db.execute("select id from plum_jobs").fetchall())

    def test_flowers_requires_its_own_video_and_no_other_content(self):
        self.data.update(effect_version=2, mode="flowers")
        self.call(self.path_api, self.data, self.token, 422)
        self.data["items"] = []
        for bad in [dict(mode="auto"), dict(mode="manual"), dict(effect_version=3),
                    dict(video_moment_id=self.photo)]:
            self.call(self.path_api, dict(self.data, **bad), self.token, 422)
        self.call(self.other_api, self.data, self.token, 404)
        self.start_job()
        another = self.call("demo", {})["token"]
        self.call(self.prefix, token=another, status=404)
        self.call(f"moments/{self.video}/delete", {}, self.token)
        self.call(self.prefix, token=self.token, status=404)

    @unittest.skipUnless(os.getenv("PLUM_PYTHON"), "media environment optional")
    def test_empty_film_exports_and_suggestions_stay_opt_in(self):
        self.data.update(effect_version=2, mode="auto")
        self.start_job()
        self.wait_for("ready")
        plan = self.call(self.prefix + "/manifest", token=self.token)
        self.assertEqual((plan["effect_version"], plan["events"], plan["pulls"]), (2, [], []))
        self.assertTrue(plan["suggestions"])
        self.assertNotIn("luma", plan)
        card = plan["suggestions"][0]
        self.call(self.prefix + "/save", dict(events=[card]), self.token)
        base = f"relationships/{self.rid}/moments/{self.video}/plum"
        opened = self.call(base + "/open", {}, self.token)["manifest"]
        self.assertNotIn("suggestions", opened)
        self.assertEqual(opened["available_ids"], [self.photo])
        self.call(f"moments/{self.photo}/delete", {}, self.token)
        self.assertEqual(self.call(self.prefix + "/manifest", token=self.token)["suggestions"], [])
        self.delete_job()
        self.data.update(items=[], mode="flowers", client_id="only")
        self.start_job()
        self.wait_for("ready")
        plan = self.call(self.prefix + "/manifest", token=self.token)
        for key in ("events", "available_ids", "suggestions"):
            self.assertEqual(plan[key], [])
        self.call(self.prefix + "/exports", dict(events=[card]), self.token, 422)
        self.call(self.prefix + "/exports", dict(events=[]), self.token, 202)
        self.wait_for("done")
        self.call(f"moments/{self.video}/delete", {}, self.token)
        self.call(self.prefix + "/video", token=self.token, status=404)

    @unittest.skipUnless(os.getenv("PLUM_PYTHON"), "media environment optional")
    def test_editor_export_retry_and_retirement(self):
        self.start_job()
        self.wait_for("ready")
        manifest = self.call(self.prefix + "/manifest", token=self.token)
        self.assertEqual(manifest["available_ids"], [self.photo, self.repaired])
        self.assertNotIn(".asset", json.dumps(manifest))
        self.assertNotIn("text", manifest["events"][0])
        initial = manifest["events"][0]
        self.assertEqual(initial["target_moment_id"], self.photo)
        path = self.prefix + "/exports"
        a = dict(initial, start_ms=0, end_ms=650)
        b = dict(a, start_ms=650, end_ms=1300, target_moment_id=self.repaired, style="bud")
        for bad in [[a, a], [dict(a, end_ms=200)], [dict(a, start_ms=-1)],
                    [dict(a, target_moment_id=self.text)], [dict(b, style="bloom")],
                    [dict(a, x=.95)], [dict(a, end_ms=1401)]]:
            self.call(path, dict(events=bad), self.token, 422)
        self.call(path, dict(events=[a, b]), self.token, 202)
        self.wait_for("done")
        current = self.call(self.prefix + "/manifest", token=self.token)
        self.assertEqual(current["original_events"], [initial])
        self.assertEqual(current["events"], [a, b])
        request = Request(self.base + "/api/v1/" + self.prefix + "/video",
                          headers={"Authorization": "Bearer " + self.token, "Range": "bytes=0-31"})
        with urlopen(request) as res:
            self.assertEqual(res.status, 206)
            self.assertIn("no-store", res.headers["Cache-Control"])
            self.assertEqual(res.read()[4:8], b"ftyp")
        self.call(path, dict(keep_audio=False, include_buds=True), self.token, 202)
        self.wait_for("done")
        self.call(f"moments/{self.repaired}/delete", {}, self.token)
        self.call(self.prefix + "/video", token=self.token, status=409)
        current = self.call(self.prefix + "/manifest", token=self.token)
        self.assertEqual(current["available_ids"], [self.photo])
        self.assertEqual(current["events"], [a])
        self.assertFalse(list(self.path.parent.rglob("*.plum/*.mp4")))
        self.call(path, dict(events=[]), self.token, 202)
        self.wait_for("done")
        self.call("auth/logout", {}, self.token, 204)
        self.call(self.prefix + "/video", token=self.token, status=401)

    @unittest.skipUnless(os.getenv("PLUM_PYTHON"), "media environment optional")
    def test_interrupted_analysis_resumes_only_if_authorized(self):
        self.data["mode"] = "auto"
        self.start_job()
        self.proc.terminate()
        self.proc.wait(timeout=10)
        self.db.execute("UPDATE plum_jobs SET state='analyzing'")
        self.db.commit()
        self.start()
        self.wait_for("ready")
        self.delete_job()
        self.call(self.prefix, token=self.token, status=404)


    @unittest.skipUnless(os.getenv("PLUM_PYTHON"), "media environment optional")
    def test_saved_edit_survives_temporary_job_and_only_contains_visible_sources(self):
        self.start_job()
        self.wait_for("ready")
        base = f"relationships/{self.rid}/moments/{self.video}/plum"
        self.assertFalse(self.call(base, token=self.token)["saved"])
        plan = self.call(self.prefix + "/manifest", token=self.token)
        a = dict(plan["events"][0], start_ms=0, end_ms=700)
        b = dict(a, start_ms=700, end_ms=1400, target_moment_id=self.repaired, style="bud")
        self.call(self.prefix + "/save", dict(events=[]), self.token, 422)
        saved = self.call(self.prefix + "/save", dict(events=[a]), self.token)
        self.assertTrue(saved["saved"])
        self.delete_job()
        another = self.call("demo", {})["token"]
        self.call(base, token=another, status=404)
        self.call(base + "/open", {}, another, status=404)
        edit = self.call(base + "/open", {}, self.token)
        self.assertEqual(edit["manifest"]["available_ids"], [self.photo])
        self.assertEqual(len(edit["items"]), 1)
        self.assertEqual(edit["items"][0]["moment"]["id"], self.photo)
        self.call("gesture-films/" + edit["job_id"] + "/save", dict(events=[a, b]), self.token, 422)
        self.start_job()
        self.wait_for("ready")
        self.call(self.prefix + "/save", dict(events=[a, b]), self.token)
        self.delete_job()
        self.assertEqual(self.call(base, token=self.token)["count"], 2)
        self.call(f"moments/{self.repaired}/repair", dict(repair="换了一段新的和解"), self.token)
        self.assertEqual(self.call(base, token=self.token)["count"], 1)
        self.call(f"moments/{self.photo}/delete", {}, self.token)
        self.assertFalse(self.call(base, token=self.token)["saved"])
        self.call(base + "/open", {}, self.token, 404)
        self.assertFalse(self.db.execute("SELECT * FROM plum_films").fetchall())

