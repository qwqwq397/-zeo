"""Real, local CPU inference. Never export face boxes or 21-point hand data from the worker."""
from __future__ import annotations

from contextlib import ExitStack
from hashlib import sha256
from math import dist
import os
from pathlib import Path

import cv2

from .gestures import Frame, measure
from .media import MediaError


HAND_DIGEST = "fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1"
FACE_DIGEST = "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4"


def model(env, name, digest):
    folder = Path(os.getenv("PLUM_MODEL_DIR", "/opt/meijian-media/models"))
    path = Path(os.getenv(env) or folder / name)
    if not path.is_file():
        return None
    if path.stat().st_size > 12 * 1024**2 or sha256(path.read_bytes()).hexdigest() != digest:
        raise MediaError("模型校验失败，请检查媒体环境")
    return str(path)


def resized(rgb, limit):
    h, w = rgb.shape[:2]
    scale = min(1, limit / max(w, h))
    if scale == 1:
        return rgb
    return cv2.resize(rgb, (round(w * scale), round(h * scale)), interpolation=cv2.INTER_AREA)


def faces(detector, rgb):
    small = resized(rgb, 480)
    h, w = small.shape[:2]
    detector.setInputSize((w, h))
    _, found = detector.detect(cv2.cvtColor(small, cv2.COLOR_RGB2BGR))
    if found is None:
        return []
    boxes = []
    for row in found[:12]:
        x, y, width, height = map(float, row[:4])
        if width >= 10 and height >= 10:
            boxes.append((x / w, y / h, width / w, height / h))
    return boxes


def hands(result, width, height, top=0):
    found = []
    for coords, labels in zip(result.hand_landmarks, result.handedness):
        pts = [(p.x * width, top + p.y * (height - top)) for p in coords]
        hand = measure(pts, labels[0].category_name if labels else "")
        if hand and 0 <= hand.palm[0] <= width and top <= hand.palm[1] <= height:
            found.append(hand)
    return found


def analyze(clip, automatic, progress):
    cv2.setNumThreads(1)
    face_path = model("MEIJIAN_FACE_MODEL", "face_detection_yunet_2023mar.onnx", FACE_DIGEST)
    face = cv2.FaceDetectorYN.create(face_path, "", (320, 320), .75, .3, 256) if face_path else None
    hand_path = model("MEIJIAN_HAND_MODEL", "hand_landmarker.task", HAND_DIGEST) if automatic else None
    frames, notices = [], []
    if not face:
        notices.append("未配置人脸定位，请检查卡片位置")
    if automatic and not hand_path:
        notices.append("未配置手部模型，已改用时间点")
    with ExitStack() as stack:
        detector = recovery = None
        if hand_path:
            try:
                import mediapipe as mp
                vision = mp.tasks.vision
                base = mp.tasks.BaseOptions(model_asset_path=hand_path,
                                             delegate=mp.tasks.BaseOptions.Delegate.CPU)

                def create(roi=False):
                    options = vision.HandLandmarkerOptions(
                        base_options=base, num_hands=2,
                        running_mode=vision.RunningMode.IMAGE if roi else vision.RunningMode.VIDEO,
                        min_hand_detection_confidence=.40 if roi else .5,
                        min_hand_presence_confidence=.45 if roi else .5)
                    return stack.enter_context(vision.HandLandmarker.create_from_options(options))

                detector = create()
            except (ImportError, RuntimeError, OSError, ValueError):
                notices.append("手部识别暂时不可用，已改用时间点")
        last_thumb = None
        misses = 0
        for ms, rgb in clip.frames(15, analysis=True):
            thumb = cv2.resize(rgb, (32, 20), interpolation=cv2.INTER_AREA)
            cut = last_thumb is not None and cv2.absdiff(thumb, last_thumb).mean() > 62
            last_thumb = thumb
            boxes = faces(face, rgb) if face else []
            found = []
            if detector:
                image = mp.Image(image_format=mp.ImageFormat.SRGB, data=resized(rgb, 800))
                result = detector.detect_for_video(image, ms)
                found = hands(result, clip.width, clip.height)
                misses = 0 if len(found) == 2 else misses + 1
                # Recheck full-width lower area on a second, stateless detector.
                # Do not concatenate results across cameras, stale frames or duplicate wrists.
                if misses >= 2 and found and found[0].palm[1] > clip.height * .4:
                    if recovery is None:
                        recovery = create(roi=True)
                    top = round(clip.height * .24)
                    roi = mp.Image(image_format=mp.ImageFormat.SRGB, data=resized(rgb[top:], 960))
                    extra = hands(recovery.detect(roi), clip.width, clip.height, top)
                    if len(extra) == 2:
                        candidate = max(extra, key=lambda h: dist(found[0].wrist, h.wrist))
                        if dist(candidate.wrist, found[0].wrist) > max(found[0].width, candidate.width):
                            found.append(candidate)
            frames.append(Frame(ms, found, boxes, cut))
            # A small grid is sufficient to compare visual clutter in candidate positions.
            gray = cv2.cvtColor(thumb, cv2.COLOR_RGB2GRAY)
            frames[-1].luma = cv2.resize(gray, (12, 16), interpolation=cv2.INTER_AREA).tolist()
            progress(5 + min(87, round(ms * 87 / clip.duration)))
    return frames, notices
