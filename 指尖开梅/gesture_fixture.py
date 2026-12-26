"""复现 8 秒无特效联调片，640×800、30 fps、无声。只画原片，不产生检测结果。

在装有 requirements-demo.txt 的环境中运行
    python gesture_fixture.py /tmp/gesture-sample.mp4
目标必须是新文件。复用项目绘图素材，全程离线，不访问相册或摄像头。
"""
import argparse
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

import imageio_ffmpeg

from art import draw, ease, export, flat, grad, nail, open_hand, shape, sleeve, stage


def pinch(c, x, mirror, opening, cuff=sleeve):
    """拇、食指相向弯曲，其他手指伸展。坐标是插画设计值，不传入模型。"""
    c.save()
    c.translate(x, 606)
    c.scale(-1 if mirror else 1, 1)
    c.rotate(-32)
    c.translate(99, 213)
    tx, ty = -99 - opening * 43, -222 + opening * 15
    ix, iy = -97 + opening * 37, -252 - opening * 75
    outline = shape(
        (-53, 70), (-55, 22, -52, -6, -68, -43),
        (-80, -78, -109, -89, -126, -132),
        (-139 - opening * 14, -150, tx - 34, ty + 14, tx - 13, ty - 9),
        (tx - 4, ty - 22, tx + 15, ty - 9, tx + 13, ty + 4),
        (tx + 9, ty + 28, -73, -121, -62, -147),
        (-37, -177, -31, iy - 42, ix + 14, iy + 6),
        (ix + 4, iy + 22, ix - 20, iy + 14, ix - 14, iy - 6),
        (ix + 2, iy - 55, -17 - opening * 7, iy - 53, -20, -192),
        (-14, -191, -13, -239, -13, -276), (-12, -313, -16, -358, 5, -358),
        (26, -358, 21, -321, 21, -286), (21, -243, 20, -200, 26, -196),
        (32, -190, 40, -237, 45, -266), (50, -291, 54, -333, 73, -327),
        (92, -323, 78, -274, 75, -256), (68, -218, 58, -172, 65, -169),
        (73, -164, 95, -227, 105, -247), (111, -265, 124, -281, 137, -272),
        (150, -265, 135, -233, 130, -221), (120, -193, 102, -159, 95, -125),
        (90, -74, 78, -47, 62, -14), (50, 12, 58, 38, 61, 70), (-53, 70))
    paint = grad(-124, -260, 108, -132, ["ffc0a2", "ffe0c6", "ffdec5", "eda788"])
    draw(c, outline, paint, "9a5849", 1.75)
    for xy in [(ix, iy, -136, .81), (5, -340, 2, 1), (69, -310, 9, .93),
               (129, -256, 21, .76), (tx, ty, 18, .75)]:
        nail(c, *xy)
    for xx, yy, angle in [(4, -271, 0), (58, -254, 11), (109, -213, 23)]:
        c.save()
        c.translate(xx, yy)
        c.rotate(angle)
        for j in (0, 4):
            draw(c, shape((-9, j), (0, j - 3, 9, j)), flat("b6775d", .44, 1.5))
        c.restore()
    for i in range(4):
        crease = shape((-48 + 41*i, -151 + i*5), (-35 + 36*i, -95, -16 + 14*i, -27))
        draw(c, crease, flat("bf7a6e", .18, 3))
    cuff(c)
    c.restore()


def reveal(c, t):
    stage(c, 0)
    dx = 90 + 130 * ease(1.42, 2.55, t)
    gap = .85 * min(1, 1 - ease(.26, .72, t) + ease(3.36, 3.90, t))
    pinch(c, 480 - dx, True, gap)
    pinch(c, 480 + dx, False, gap)


def swipe(c, t):
    stage(c, t)
    open_hand(c, 675 - 340 * ease(.74, 1.40, t), 867, 2, 1.05)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    dest = parser.parse_args().output.absolute()
    if dest.suffix.lower() != ".mp4" or dest.exists() or dest.is_symlink():
        parser.error("请给出一个尚不存在的 .mp4 路径")
    with TemporaryDirectory() as tmp:
        folder = Path(tmp)
        # 分镜独立编码后无损拼接，保留与最初联调样片相同的关键帧分布。
        for name, scene in [("pull", reveal), ("swipe", swipe)]:
            export(folder / (name + ".mp4"), scene, 4, 30, 640, 800)
        (folder / "shots.txt").write_text("file pull.mp4\nfile swipe.mp4\n")
        subprocess.run([imageio_ffmpeg.get_ffmpeg_exe(), "-nostdin", "-v", "error", "-n",
                        "-f", "concat", "-safe", "1", "-i", "shots.txt", "-c", "copy", str(dest)],
                       cwd=folder, check=True)
    print(dest)


if __name__ == "__main__":
    main()
