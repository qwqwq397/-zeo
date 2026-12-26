"""Bundle the client source and API runtime separately from the signed binary and all secrets."""
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile,ZIP_DEFLATED
import sys

base = Path(__file__).resolve().parents[1]
version = "1.4.0"
dest = Path(sys.argv[1]).resolve()
dest.mkdir(exist_ok=True, parents=True)
sources = [
    "交付/界面预览/梅团练习建议.png", "交付/界面预览/梅团编辑练习.png", "交付/界面预览/梅团保存练习.png",
    "梅团智能体/开发步骤与提示词.md", "README.md", "验证记录.md", "backend/README.md", "内测交付.md", "同框设计与开发.md", "前后端开发步骤与提示词.md",
    "android/app/src/main", "android/app/src/beta", "android/app/src/debug",
    "android/app/src/pai", "android/app/src/test", "android/app/src/androidTest/java",
    "android/app/src/androidTest/assets/pair_portrait.jpg",
    "android/app/build.gradle.kts", "android/build.gradle.kts", "android/gradlew", "android/gradlew.bat",
    "android/gradle", "android/gradle.properties", "android/settings.gradle.kts",
    "backend/app", "backend/deploy", "backend/requirements.txt", "backend/demo.jpg",
    "backend/demo.mp4", "backend/demo-hand.mp4", "backend/tests", "梅间使用说明-1.4.0.md", "梅间使用说明-1.3.2.md",
    "指尖开梅/README.md", "指尖开梅/真人实测复盘与改版方案.md",
    "三维时光档案/README.md", "三维时光档案/开发步骤与提示词.md",
    "三维时光档案/摄影测量备选方案.md", "日常点滴开发步骤与提示词.md",
    "本机启动.py", "启动混元立体回忆.command", "启动梅间.command", "停止梅间.command",
    "扫码安装梅间.command", "用数据线安装梅间.command", "制作工具/usb_install.py",
    "制作工具/扫码安装.py", "制作工具/sign-beta.sh", "制作工具/archive-beta.py", "制作工具/test_share.py",
]
if (base/"指尖开梅/跟手版验收.md").is_file():
    sources.append("指尖开梅/跟手版验收.md")
    for asset in ("跟手实测.mp4", "只看花迹.mp4", "跟手选图.png", "跟手预览.png", "跟手花苞.png", "跟手拉开.png"):
        name = f"交付/指尖开梅-{asset}"
        if (base / name).is_file():
            sources.append(name)
sources += [str(f.relative_to(base)) for f in sorted((base/"交付/界面预览").glob("*.png"))
            if f.name.split("_")[0] in {str(i) for i in range(37, 45)}]
sources += [str(f.relative_to(base)) for f in sorted((base/"交付/界面预览/捏脸").glob("*.png"))]
assert len(sources) == len(set(sources))
archive = dest/"meijian-beta-source.zip"
with ZipFile(archive,"w",compression=ZIP_DEFLATED) as z:
    for source in sources:
        item=base/source
        assert item.exists(), source
        for f in (sorted(item.rglob("*")) if item.is_dir() else [item]):
            if not f.is_file() or f.name.startswith(".") or "__pycache__" in f.parts:
                continue
            if "tests" in f.parts and f.suffix != ".py":
                continue
            if "androidTest" in f.parts and f.suffix != ".kt" and f.name != "pair_portrait.jpg":
                continue
            assert not f.is_symlink() and f.suffix in {".kt",".kts",".java",".properties",".bat",".toml",".png",".webp",".jpg",".ttf",".keep",".jar",".task",".tflite",".txt",".sh",".xml",".md",".py",".pem",".service",".command",".conf",".env",".mp4",""},f
            if f.suffix==".pem":
                assert f.name=="beta_ca.pem" and b"PRIVATE" not in f.read_bytes()
            if f.suffix==".env":
                assert f.name in {"beta.env", "development.env"}
            z.write(f, f.relative_to(base))
with ZipFile(archive) as z:
    assert z.testzip() is None
    print(len(z.namelist()),"entries verified")
apk=base/f"交付/梅间-{version}.apk"
assert sha256(apk.read_bytes()).hexdigest()==Path(str(apk)+".sha256").read_text().split()[0]
binary=dest/f"meijian-{version}.apk"
binary.write_bytes(apk.read_bytes())
(dest/"product.md").write_bytes((base/"梅间使用说明-1.4.0.md").read_bytes())
(dest/"SHA256SUMS").write_text("".join(f"{sha256(f.read_bytes()).hexdigest()}  {f.name}\n"
    for f in [archive, binary, dest/"product.md"]))
