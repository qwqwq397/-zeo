"""Entry point for an isolated worker. All staged files are local to its private cwd."""
from __future__ import annotations

import json
import os
from pathlib import Path
import sys

# The server executes this script by absolute path in a separate media interpreter.
if __name__ == "__main__" and not __package__:
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
    __package__ = "plum_engine"


def publish(name, message):
    temp = Path(name + ".tmp")
    temp.write_text(message, encoding="utf-8")
    temp.replace(name)


def progress(value):
    if getattr(progress, "previous", None) != value:
        publish("progress.txt", str(value))
        progress.previous = value


def main(action):
    os.environ.setdefault("OMP_NUM_THREADS", "1")
    os.environ.setdefault("OPENBLAS_NUM_THREADS", "1")
    os.environ.setdefault("MPLCONFIGDIR", str(Path.cwd() / ".mpl"))
    progress(1)
    from .media import Clip, MediaError
    from .paint import aspect

    data = json.loads(Path("input.json").read_text(encoding="utf-8"))
    items = data["items"]
    if len(items) > 30 or data["mode"] not in ("manual", "auto"):
        raise MediaError("请检查选中的回忆")
    clip = Clip(data)
    if action == "analyze":
        from .detect import analyze
        if data.get("effect_version") == 2:
            from .choreography import build
        else:
            from .layout import build

        automatic = data["mode"] == "auto"
        frames, notices = analyze(clip, automatic, progress)
        manifest = build(clip, frames, items, automatic, notices, aspect)
        publish("manifest.json", json.dumps(manifest, allow_nan=False, ensure_ascii=False))
    elif action == "render":
        from .paint import Renderer

        manifest = json.loads(Path("manifest.json").read_text(encoding="utf-8"))
        # A clip with missing stream duration may have been shortened during analysis.
        if (manifest["width"], manifest["height"], manifest["clip_start_ms"]) != (
                clip.width, clip.height, clip.start) or not 0 < manifest["duration_ms"] <= clip.duration:
            raise MediaError("片段发生变化，请重新分析")
        clip.duration = manifest["duration_ms"]
        draw = Renderer(clip, manifest, items)
        clip.write(draw, data.get("keep_audio") is True, progress)
    else:
        raise MediaError("未知的媒体处理步骤")
    progress(100)


if __name__ == "__main__":
    os.umask(0o077)
    try:
        main(sys.argv[1])
    except Exception as exc:
        # Do not publish tracebacks, original attachment names, text or codec logs.
        module = sys.modules.get("plum_engine.media")
        message = "无法处理素材，请尝试常规 MP4 视频或 JPEG 照片"
        if module and hasattr(module, "MediaError") and isinstance(exc, module.MediaError):
            message = str(exc)
        elif isinstance(exc, ImportError):
            message = "媒体处理依赖未安装完整"
        publish("error.txt", message)
        print(type(exc).__name__, file=sys.stderr)
        sys.exit(1)
