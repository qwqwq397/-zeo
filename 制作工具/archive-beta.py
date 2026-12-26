"""Bundle the client source and API runtime separately from the signed binary and all secrets."""
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile,ZIP_DEFLATED
import sys

base = Path(__file__).resolve().parents[1]
version = "1.4.4"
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
    "backend/film/Canvas.swift", "backend/film/Postcard.swift", "backend/film/Video.swift", "backend/film/main.swift",
    "指尖开梅/curtain.py", "指尖开梅/demo.py", "指尖开梅/probe.py", "指尖开梅/test_curtain.py",
    "指尖开梅/服务器准备.md", "指尖开梅/样片/指尖开梅.mp4", "指尖开梅/样片/手部识别实测.mp4",
    "backend/app", "backend/deploy", "backend/requirements.txt", "backend/demo.jpg",
    "backend/demo.mp4", "backend/demo-hand.mp4", "backend/tests", "梅间使用说明-1.4.4.md", "梅间使用说明-1.4.3.md", "梅间使用说明-1.4.2.md", "梅间使用说明-1.3.2.md",
    "指尖开梅/art.py", "指尖开梅/gesture_fixture.py", "指尖开梅/blossom_take.py",
    "指尖开梅/rehearsal.py", "指尖开梅/requirements-demo.txt", "梅间使用说明-1.4.1.md",
    # Explicitly list the public material. The single-user cards are kept outside this tree.
    "交付/路演/路演说明.md", "交付/路演/评委体验.txt",
    "交付/路演/梅间-指尖开梅四连播.mp4",
    "交付/路演/放映备份/01-许棠-落日有约.mp4",
    "交付/路演/放映备份/02-沈舟-两声车铃.mp4",
    "交付/路演/放映备份/03-林栗-小店打烊.mp4",
    "交付/路演/放映备份/05-青禾-山林来信.mp4",
    "交付/路演/素材/山与猫.md",
    "交付/路演/素材/海边与咖啡.md",
    "交付/一镜春来/跟拍说明.md", "交付/一镜春来/选片段.png", "交付/一镜春来/25秒原片.mp4",
    "交付/一镜春来/一镜春来-25秒跟拍.mp4", "交付/一镜春来/一镜春来-25秒展示.mp4",
    "交付/一镜春来/01-梅花糕.jpg", "交付/一镜春来/02-遗憾.txt",
    "交付/一镜春来/03-湖边.jpg", "交付/一镜春来/04-花灯.jpg",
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
            assert not f.is_symlink() and f.suffix in {".swift",".kt",".kts",".java",".properties",".bat",".toml",".png",".webp",".jpg",".ttf",".keep",".jar",".task",".tflite",".txt",".sh",".xml",".md",".py",".pem",".service",".command",".conf",".env",".mp4",""},f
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
(dest/"product.md").write_bytes((base/f"梅间使用说明-{version}.md").read_bytes())
# Only these six public files may be shared. Give each judge their card separately.
judges = dest/"judges.zip"
public = base/"交付/路演"
with ZipFile(judges, "w", compression=ZIP_DEFLATED) as z:
    z.write(public/"评委体验.txt", "先读我.txt")
    z.write(apk, apk.name)
    z.write(Path(str(apk)+".sha256"), apk.name+".sha256")
    for name in ("梅间-指尖开梅四连播.mp4", "素材/山与猫.md", "素材/海边与咖啡.md"):
        z.write(public/name, name)
with ZipFile(judges) as z:
    assert len(z.namelist()) == 6 and z.testzip() is None
    assert z.read(apk.name) == binary.read_bytes()
(dest/"SHA256SUMS").write_text("".join(f"{sha256(f.read_bytes()).hexdigest()}  {f.name}\n"
    for f in [archive, binary, dest/"product.md", judges]))
