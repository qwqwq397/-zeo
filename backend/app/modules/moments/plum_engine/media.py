"""PTS-aware, bounded, two-pass video I/O. No shell, network inputs or client paths."""
from __future__ import annotations

import os
from pathlib import Path
from stat import S_ISREG
import struct
import subprocess

import av
import imageio_ffmpeg
import numpy as np

from . import DEFAULT_CLIP_MS, MAX_CLIP_MS, MAX_IMAGE_BYTES, MAX_VIDEO_BYTES


class MediaError(ValueError):
    """Only a fixed, safe message of this type may be shown to the user."""


def local_file(name, *, limit=MAX_IMAGE_BYTES):
    if not isinstance(name, str) or not name or Path(name).name != name or name in (".", ".."):
        raise MediaError("素材名称无效")
    path = Path.cwd() / name
    if not path.exists() or not S_ISREG(path.lstat().st_mode):
        raise MediaError("这份素材已不可用")
    if not 0 < path.stat().st_size <= limit:
        raise MediaError(f"请使用 {limit // 1024**2} MiB 以内的有效附件")
    return path


# Disable playlist and network demuxers for private, untrusted attachments.
FORMATS = "mov,matroska,webm,mp4,3gp,3g2,mj2,m4a"
OPTIONS = {"protocol_whitelist": "file", "format_whitelist": FORMATS, "enable_drefs": "0"}


def orientation(frame):
    """Return quarter turns CCW and a horizontal flip applied before rotation."""
    mirror = False
    degrees = frame.rotation
    for data in frame.side_data:
        if data.type.name == "DISPLAYMATRIX" and data.buffer_size == 36:
            a, b, _, c, d, *_ = struct.unpack("=9i", bytes(data))
            mirror = a * d < b * c
            if mirror:
                degrees = (degrees + 180) % 360
            break
    if degrees % 90:
        raise MediaError("请先将视频转正后再制作")
    return (degrees // 90) % 4, mirror


def open_video(path):
    source = av.open(str(path), options=dict(OPTIONS))
    if not source.streams.video:
        source.close()
        raise MediaError("找不到画面，请换一段视频")
    stream = source.streams.video[0]
    if (not 0 < stream.width * stream.height <= 4096 * 2304
            or max(stream.width, stream.height) > 8192):
        source.close()
        raise MediaError("请使用 4K 以内的原视频")
    stream.codec_context.options = {"max_pixels": str(4096 * 2304)}
    stream.thread_count = 2
    return source


class Clip:
    def __init__(self, data):
        self.path = local_file(data["source"], limit=MAX_VIDEO_BYTES)
        self.start = int(data.get("clip_start_ms", 0))
        requested = int(data.get("duration_ms", DEFAULT_CLIP_MS))
        if not 0 <= self.start <= 86_400_000 or not 1 <= requested <= MAX_CLIP_MS:
            raise MediaError(f"请选取不超过 {MAX_CLIP_MS // 1000} 秒的片段")
        with open_video(self.path) as source:
            stream = source.streams.video[0]
            frame = next(source.decode(video=0), None)
            if frame is None or frame.pts is None:
                raise MediaError("视频缺少可读的时间信息")
            self.origin = float(frame.pts * frame.time_base)
            self.offset = self.origin + self.start / 1000
            self.has_audio = bool(source.streams.audio)
            self.rotation, self.flip = orientation(frame)
            aspect = float(stream.sample_aspect_ratio or 1)
            width, height = frame.width * aspect, frame.height
            if not .12 < width / height < 8:
                raise MediaError("视频宽高比不适合制作回忆")
            scale = min(1, 720 / min(width, height), 1280 / max(width, height))
            self.decode_w = 2 * round(width * scale / 2)
            self.decode_h = 2 * round(height * scale / 2)
            if min(self.decode_w, self.decode_h) < 48:
                raise MediaError("视频分辨率过低")
            self.width, self.height = self.decode_w, self.decode_h
            if self.rotation % 2:
                self.width, self.height = self.height, self.width
            if stream.duration is not None:
                available = round(stream.duration * stream.time_base * 1000)
            elif source.duration is not None:
                available = round(source.duration / 1000)
            else:
                available = self.start + requested
            self.duration = min(requested, available - self.start)
            if self.duration < 100:
                raise MediaError("片段过短，请重新选取起点")

    def _decode(self):
        # Buffer only the two frames around each target sampling instant.
        with open_video(self.path) as source:
            stream = source.streams.video[0]
            if self.start:
                source.seek(int(self.offset / stream.time_base), stream=stream, backward=True)
            previous = None
            last_span = 1 / float(stream.average_rate or 30)
            for i, frame in enumerate(source.decode(video=0)):
                if i >= 3600 or frame.width * frame.height > 4096 * 2304:
                    raise MediaError("片段帧数或尺寸超限，请换一段短片")
                if frame.pts is None:
                    continue
                t = (float(frame.pts * frame.time_base) - self.offset) * 1000
                if previous is not None and t <= previous:
                    continue
                if frame.duration:
                    last_span = float(frame.duration * frame.time_base)
                elif previous is not None:
                    last_span = (t - previous) / 1000
                previous = t
                if t >= self.duration - .001:
                    return
                yield t, frame
            if previous is not None:
                self.duration = min(self.duration, round(previous + last_span * 1000))

    def frames(self, rate, analysis):
        i, last_ms = 0, -1
        current = None
        for item in self._decode():
            if current:
                t, frame = current
                stop = (t + item[0]) * .5
                while i * 1000 / rate < min(stop, self.duration):
                    target = round(i * 1000 / rate)
                    i += 1
                    if analysis:
                        target = round(t)
                        if target <= last_ms or target >= self.duration:
                            continue
                    last_ms = target
                    yield target, self.pixels(frame)
            current = item
        if current is None or self.duration < 100:
            raise MediaError("片段无法解码，请重新选取起点")
        t, frame = current
        while i < round(self.duration * rate / 1000):
            target = round(t) if analysis else round(i * 1000 / rate)
            i += 1
            if target <= last_ms or target >= self.duration:
                continue
            last_ms = target
            yield target, self.pixels(frame)
        if last_ms < 0:
            raise MediaError("片段没有可分析的画面")

    def pixels(self, frame):
        rgb = frame.to_ndarray(format="rgb24", width=self.decode_w, height=self.decode_h)
        if self.flip:
            rgb = rgb[:, ::-1]
        return np.ascontiguousarray(np.rot90(rgb, self.rotation))

    def write(self, draw, audio, progress, rate=30):
        ffmpeg = os.getenv("MEIJIAN_FFMPEG") or imageio_ffmpeg.get_ffmpeg_exe()
        args = [ffmpeg, "-nostdin", "-loglevel", "error", "-y", "-copyts",
                "-f", "rawvideo", "-pix_fmt", "rgba", "-s", f"{self.width}x{self.height}",
                "-framerate", str(rate), "-i", "pipe:0"]
        if audio and self.has_audio:
            args += ["-protocol_whitelist", "file", "-format_whitelist", FORMATS,
                     "-threads", "1", "-i", str(self.path), "-map", "0:v:0", "-map", "1:a:0",
                     "-af", (f"atrim=start={self.offset:.8f}:end={self.offset + self.duration / 1000:.8f},"
                             f"asetpts=PTS-({self.offset:.8f})/TB"),
                     "-c:a", "aac", "-b:a", "128k", "-ac", "2"]
        else:
            args += ["-map", "0:v:0", "-an"]
        part = Path("rendering.mp4")
        # Cap difficult scenes (moving foliage, petals, noise). At 30 s the VBV
        # budget plus stereo AAC leaves headroom below the original 48 MiB limit.
        args += ["-map_metadata", "-1", "-map_chapters", "-1", "-c:v", "libx264",
                 "-pix_fmt", "yuv420p", "-crf", "19", "-threads", "2", "-preset", "veryfast",
                 "-maxrate:v", "10M", "-bufsize:v", "10M",
                 "-movflags", "+faststart", "-t", f"{self.duration / 1000:.6f}", str(part)]
        try:
            with subprocess.Popen(args, stdin=subprocess.PIPE, stdout=subprocess.DEVNULL,
                                  stderr=subprocess.DEVNULL) as child:
                try:
                    for ms, rgb in self.frames(rate, analysis=False):
                        child.stdin.write(memoryview(draw(ms, rgb)).cast("B"))
                        progress(5 + round(90 * ms / self.duration))
                    child.stdin.close()
                    if child.wait(timeout=45) or not part.is_file():
                        raise MediaError("合成失败，请检查原声或尝试无声导出")
                except BaseException:
                    child.kill()
                    raise
            with open_video(part) as output:
                video = output.streams.video[0]
                length = float((video.duration or 0) * video.time_base)
                if abs(length * 1000 - self.duration) > 1000 / rate + 1:
                    raise MediaError("原片与成片时长不一致，请重新选片")
            part.replace("output.mp4")
        finally:
            part.unlink(missing_ok=True)
