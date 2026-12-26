"""Validate the long-take demo with only the project's illustrated assets.

Run with the API interpreter. --beta uses a new sample garden and the Android CA.
--full checks the 30-second boundary using the 25s take and a five-second still.
"""
import argparse
from pathlib import Path
from tempfile import TemporaryDirectory
from time import monotonic, sleep
import ssl
import subprocess
from urllib.request import HTTPSHandler, ProxyHandler, build_opener
import av
import verify_plum as demo

ASSETS = demo.ROOT.parent / "交付" / "一镜春来"


def wait(url, state):
    start = monotonic()
    while monotonic() - start < 540:
        result = demo.request(url)
        assert result["state"] != "failed", result["detail"]
        if result["state"] == state:
            print(state, round(monotonic()-start, 2), "s", flush=True)
            return
        sleep(1)
    raise TimeoutError(state)


def put(path, label, caption, kind="sweet"):
    data = {"client_id":"long-" + label, "kind":kind, "text":caption}
    if path:
        mime = "video/mp4" if path.suffix==".mp4" else "image/jpeg"
        media = demo.request("media", path.read_bytes(), **{
            "Content-Type":mime, "Idempotency-Key":data["client_id"], "X-Relationship-Id":str(demo.rid)})
        data["media_id"] = media["id"]
    post = demo.request(f"moments/{demo.rid}", data)
    demo.notes.append(post["id"])
    return post["id"]


def verify(path, output, seconds):
    # All test attachments are public project illustrations or fictional notes.
    vid = put(path, "hands", "一镜春来，四次翻开回忆。")
    items = [put(ASSETS/"01-梅花糕.jpg", "tea", "你留给我的最后一块梅花糕。"),
             put(None, "rain", "那天雨太大，没能和你去看花。", "daily"),
             put(ASSETS/"03-湖边.jpg", "lake", "后来，我们又去了湖边。"),
             put(ASSETS/"04-花灯.jpg", "night", "这次我们没再错过花期。")]
    print("illustrated sample uploaded", flush=True)
    spec = dict(video_moment_id=vid, effect_version=2, duration_ms=seconds*1000,
                mode="auto", client_id="long-take", items=[
                    dict(moment_id=i,style="bud" if i==items[1] else "bloom") for i in items])
    job = demo.request(f"relationships/{demo.rid}/gesture-films", spec)
    demo.url = "gesture-films/" + job["job_id"]
    wait(demo.url, "ready")
    m = demo.request(demo.url + "/manifest")
    events = m["events"]
    print("tips",len(m["tips"]), "events",[(e["gesture"], e["start_ms"], e["end_ms"], e["x"],e["y"]) for e in events],flush=True)
    assert m["duration_ms"]==seconds*1000 and not m["suggestions"]
    assert [e["gesture"] for e in events]==["reveal","swipe_next","reveal","swipe_next"]
    assert [e["target_moment_id"] for e in events]==items
    assert len(m["pulls"])==2 and events[-1]["end_ms"]==seconds*1000
    assert all(any(.2<p<.8 for _,p in pull["progress"]) for pull in m["pulls"])
    saved = f"relationships/{demo.rid}/moments/{vid}/plum"
    assert demo.request(demo.url+"/save",dict(events=events))["count"]==4
    demo.request(demo.url, method="DELETE")
    demo.url=None
    opened=demo.request(saved+"/open", {})
    demo.url="gesture-films/" + opened["job_id"]
    assert opened["manifest"]["pulls"]==m["pulls"]
    assert opened["manifest"]["events"]==events
    print("four links, two pulls restored",flush=True)
    demo.request(demo.url+"/exports",dict(events=events, include_buds=True,keep_audio=True))
    wait(demo.url,"done")
    movie=demo.request(demo.url+"/video")
    assert demo.request(demo.url+"/video",Range="bytes=0-15")==movie[:16]
    with output.open("xb") as f:
        f.write(movie)
    with av.open(str(output)) as a:
        v=a.streams.video[0]
        assert (v.width,v.height,v.average_rate)==(720,1280,30)
        frames=sum(1 for _ in a.decode(video=0))
        assert frames==seconds*30
        print(frames, "frames", len(movie),"bytes",flush=True)
    demo.request(saved,method="DELETE")


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output",type=Path)
    parser.add_argument("--beta",action="store_true")
    parser.add_argument("--full",action="store_true")
    args=parser.parse_args()
    if args.output.exists():parser.error("请给出新的输出路径")
    if args.beta:
        demo.HOST="https://47.110.65.253:18443/api/v1/"
        ca=demo.ROOT.parent / "android/app/src/beta/res/raw/beta_ca.pem"
        demo.opener=build_opener(ProxyHandler({}),HTTPSHandler(context=ssl.create_default_context(cafile=str(ca))))
    demo.notes=[]
    demo.url=demo.token=None
    with TemporaryDirectory() as tmp:
        src=ASSETS/"25秒原片.mp4"
        if args.full:
            import os
            src30=Path(tmp)/"30.mp4"
            subprocess.run([os.getenv("IMAGEIO_FFMPEG_EXE","ffmpeg"),"-v","error","-i",str(src),
                "-vf","tpad=stop_mode=clone:stop_duration=5","-c:v","libx264","-crf","16",
                "-preset","veryfast","-threads","3","-an",str(src30)],check=True)
            src=src30
        try:
            demo.token=demo.request("demo",{})["token"]
            demo.rid=demo.request("relationships")["items"][0]["id"]
            verify(src,args.output,30 if args.full else 25)
        finally:
            try:
                if demo.url:demo.request(demo.url,method="DELETE")
                for mid in demo.notes:demo.request(f"moments/{mid}/delete",{})
            finally:
                if demo.token:demo.request("auth/logout",{})

