"""Bundle the client source and API runtime separately from the signed binary and all secrets."""
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile,ZIP_DEFLATED
import sys

base = Path(__file__).resolve().parents[1]
version = "1.3.0"
dest = Path(sys.argv[1]).resolve()
dest.mkdir(exist_ok=True, parents=True)
sources = [
    "README.md", "验证记录.md", "backend/README.md", "内测交付.md", "同框设计与开发.md", "前后端开发步骤与提示词.md",
    "android/app/src/main", "android/app/src/beta", "android/app/src/debug",
    "android/app/src/pai", "android/app/src/test", "android/app/src/androidTest/java",
    "android/app/build.gradle.kts", "android/build.gradle.kts", "android/gradlew", "android/gradlew.bat",
    "android/gradle", "android/gradle.properties", "android/settings.gradle.kts",
    "backend/app", "backend/deploy", "backend/requirements.txt", "backend/demo.jpg",
    "backend/demo-hand.mp4", "backend/tests", "梅间使用说明-1.3.0.md",
    "三维时光档案/README.md", "三维时光档案/开发步骤与提示词.md",
    "三维时光档案/摄影测量备选方案.md", "日常点滴开发步骤与提示词.md",
    "本机启动.py", "启动混元立体回忆.command", "启动梅间.command", "停止梅间.command",
    "扫码安装梅间.command", "用数据线安装梅间.command", "制作工具/usb_install.py",
    "制作工具/扫码安装.py", "制作工具/sign-beta.sh", "制作工具/archive-beta.py", "制作工具/test_share.py",
]
sources += [str(f.relative_to(base)) for f in sorted((base/"交付/界面预览").glob("*.png"))
            if f.name.split("_")[0] in {str(i) for i in range(37, 45)}]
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
            if "androidTest" in f.parts and f.suffix != ".kt":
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
(dest/"product.md").write_bytes((base/"梅间使用说明-1.3.0.md").read_bytes())
(dest/"SHA256SUMS").write_text("".join(f"{sha256(f.read_bytes()).hexdigest()}  {f.name}\n"
    for f in [archive, binary, dest/"product.md"]))
