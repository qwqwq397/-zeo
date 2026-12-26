"""Exercise a private development endpoint, using only the two fictional project samples."""

import argparse
import json
import ssl
import subprocess
from tempfile import TemporaryDirectory
from pathlib import Path
from time import monotonic, sleep
from urllib.request import Request, ProxyHandler, HTTPSHandler, build_opener

import av

HOST = "http://127.0.0.1:18765/api/v1/"
ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT.parent / "交付/指尖开梅-服务器实测.mp4"
opener = build_opener(ProxyHandler({}))


def request(path, body=None, method=None, **headers):
    if isinstance(body, dict):
        body = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = "Bearer " + token
    with opener.open(Request(HOST + path, body, headers, method=method), timeout=35) as response:
        if response.headers.get_content_type() == "video/mp4":
            assert "no-store" in response.headers["Cache-Control"]
            return response.read()
        return json.loads(response.read() or b"null")


def publish(key, mime, file, text):
    headers = {"Content-Type": mime, "Idempotency-Key": key, "X-Relationship-Id": str(rid)}
    media = request("media", file.read_bytes(), **headers)
    assert media == request("media", file.read_bytes(), **headers)
    body = dict(client_id=key, kind="sweet", media_id=media["id"], text=text)
    note = request(f"moments/{rid}", body)
    assert request(f"moments/{rid}", body) == note
    assert request(f"relationships/{rid}/moments/{note['id']}") == note
    notes.append(note["id"])
    return note["id"]


def wait(state):
    started = monotonic()
    while monotonic() - started < 150:
        job = request(url)
        assert job["state"] != "failed", job["detail"]
        if job["state"] == state:
            print(state, round(monotonic() - started, 2), "s", flush=True)
            return
        sleep(.5)
    raise TimeoutError(state)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--check-audio", action="store_true", help="mux a synthetic audio timing signal")
    parser.add_argument("--beta", action="store_true", help="exercise the HTTPS beta using its Android CA")
    parser.add_argument("--v2", action="store_true", help="check the distance-driven reveal and seal")
    args = parser.parse_args()
    if args.beta:
        HOST = "https://47.110.65.253:18443/api/v1/"
        OUTPUT = ROOT.parent / "交付/指尖开梅-内测实测.mp4"
        ca = ROOT.parent / "android/app/src/beta/res/raw/beta_ca.pem"
        opener = build_opener(ProxyHandler({}), HTTPSHandler(context=ssl.create_default_context(cafile=str(ca))))
    if args.v2:
        OUTPUT = OUTPUT.with_name("指尖开梅-跟手实测.mp4" if args.beta else "指尖开梅-跟手联调.mp4")
    token = url = None
    notes = []
    try:
        token = request("demo", {})["token"]
        rid = request("relationships")["items"][0]["id"]
        tea = publish("probe-photo", "image/jpeg", ROOT / "demo.jpg", "留了最后一块梅花糕。")
        with TemporaryDirectory() as directory:
            file = ROOT / "demo-hand.mp4"
            if args.check_audio:
                ffmpeg = next((ROOT / "var/plum/venv/lib").glob(
                    "python*/site-packages/imageio_ffmpeg/binaries/ffmpeg-macos-*"))
                tagged = Path(directory) / "test.mp4"
                subprocess.run([ffmpeg, "-loglevel", "error", "-i", str(file),
                                "-f", "lavfi", "-i", "sine=frequency=418:duration=0.3",
                                "-filter:a", "adelay=2000,volume=0.08,apad=whole_dur=8",
                                "-c:v", "copy", "-c:a", "aac", "-map_metadata", "-1", str(tagged)],
                               check=True, timeout=15)
                file = tagged
            hand = publish("probe-hands", "video/mp4", file, "双手捏合，拉开，再轻挥。")
        words = request(f"moments/{rid}", dict(client_id="probe-words", kind="daily",
                        text="那年错过了花期。好在这次，我们一起等到了春天。"))["id"]
        notes.append(words)
        print("upload retries and originals OK", flush=True)
        body = dict(video_moment_id=hand, mode="auto", client_id="probe",
                    items=[dict(moment_id=tea, style="bloom"), dict(moment_id=words, style="bud")])
        if args.v2:
            body["effect_version"] = 2
        job = request(f"relationships/{rid}/gesture-films", body)
        url = "gesture-films/" + job["job_id"]
        wait("ready")
        manifest = request(url + "/manifest")
        events = manifest["events"]
        print([(e["gesture"], e["start_ms"], e["end_ms"]) for e in events],
              "tips", len(manifest["tips"]), manifest["notice"], flush=True)
        assert [e["gesture"] for e in events] == ["reveal", "swipe_next"]
        assert [e["target_moment_id"] for e in events] == [tea, words]
        assert len(manifest["tips"]) > 10
        if args.v2:
            assert manifest["effect_version"] == 2 and not manifest["suggestions"]
            track = manifest["pulls"][0]
            path = track["progress"]
            assert path[0] == [events[0]["start_ms"], 0] and path[-1][1] == 1
            assert any(.25 <= p <= .75 for _, p in path)
            print("opening", path[0], path[len(path)//2], path[-1], "position",
                  [events[0][k] for k in ("x", "y", "w", "h")], flush=True)
        saved = f"relationships/{rid}/moments/{hand}/plum"
        assert request(url + "/save", dict(events=events))["count"] == 2
        assert request(saved)["saved"]
        request(url, method="DELETE")
        opened = request(saved + "/open", {})
        url = "gesture-films/" + opened["job_id"]
        assert opened["manifest"]["events"] == events
        if args.v2:
            assert opened["manifest"]["pulls"] == manifest["pulls"]
        print("saved and reopened", flush=True)
        request(url + "/exports", dict(events=events, include_buds=True, keep_audio=True))
        wait("done")
        movie = request(url + "/video")
        assert request(url + "/video", Range="bytes=0-15") == movie[:16]
        target = ROOT / "var/plum/av-test.mp4" if args.check_audio else OUTPUT
        target.parent.mkdir(exist_ok=True, parents=True)
        target.write_bytes(movie)
        with av.open(str(target)) as stream:
            assert bool(stream.streams.audio) == args.check_audio
            video = stream.streams.video[0]
            print(video.width, video.height, video.average_rate, video.frames, "frames", flush=True)
            assert video.average_rate == 30 and video.frames == 240
            assert sum(1 for _ in stream.decode(video=0)) == 240
        if args.check_audio:
            with av.open(str(target)) as stream:
                loud = [float(f.pts * f.time_base) for f in stream.decode(audio=0)
                        if max(abs(v) for v in memoryview(f.planes[0]).cast("f")[:f.samples]) > .002]
                assert 1.92 < loud[0] < 2.06 and 2.22 < loud[-1] < 2.35
                print("audio markers", round(loud[0], 3), round(loud[-1], 3))
        request(f"moments/{tea}/delete", {})
        after = request(url + "/manifest")
        assert after["available_ids"] == [words] and len(after["events"]) == 1
        if args.v2:
            assert after["pulls"] == []
        assert request(saved)["count"] == 1
        request(saved, method="DELETE")
        assert not request(saved)["saved"]
        print("source removal verified")
    finally:
        if url:
            request(url, method="DELETE")
        for mid in notes:
            request(f"moments/{mid}/delete", {})
        if token:
            request("auth/logout", {})
