# 重新制作演示素材

[路演演示](../交付/路演演示.mp4) 使用约 99 秒的真实模拟器画面。手机实录和应用内小影均为静音，应用运行不需要这些制作工具。以下命令在本目录执行，需要 Apple Silicon Mac、Xcode Command Line Tools 和单独的 FFmpeg。

## 横屏讲解

[Pages.swift](Pages.swift) 定义讲解文字与转场时间。[draw.zsh](draw.zsh) 默认读取交付目录中重新编码的 [梅间实录](../交付/梅间实录.mp4)，用 Swift 绘制背景并等比叠加画面。首版用相同内容的可变帧率原始录屏，重做时可能存在少量转码差异。

```sh
./draw.zsh 8.3 39.9 97.3
./draw.zsh
```

第一行生成预览帧，第二行写入 `output/roadshow.mp4`。如果 FFmpeg 不在 PATH 中，可设置环境变量 `FFMPEG` 指向其可执行文件。更换实录素材时，设置 `SOURCE` 并同步调整时间、画幅及总帧数。

## 灯船动画

[lake.cpp](lake.cpp) 用 Core Graphics 逐帧画出 7 秒循环动画。要自制一份新的样片，运行以下命令。

```sh
mkdir -p output
clang++ -std=c++17 -O3 -framework CoreGraphics lake.cpp -o output/lake
./output/lake | ffmpeg -f rawvideo -pixel_format bgra -video_size 720x900 -framerate 24 -i - -c:v libx264 -pix_fmt yuv420p -an -movflags +faststart output/lake.mp4
```
