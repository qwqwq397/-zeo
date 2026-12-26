"""Mac launcher. Use the Python in backend/.venv. No system-wide services."""
import argparse
import fcntl
import hashlib
import json
import os
from pathlib import Path
import shutil
import signal
import socket
import subprocess as sp
import sys
import time
from urllib.request import ProxyHandler, build_opener

ROOT = Path(__file__).resolve().parent
BACKEND = ROOT / "backend"
VAR = BACKEND / "var"
SDK = Path(os.getenv("ANDROID_HOME") or Path.home() / "Library/Android/sdk")
AVD = "Medium_Phone_API_37.0"
APK = ROOT / "交付" / "我爱你-梅间.apk"
PACKAGE = "com.example.iloveyou.meijian"
LOCAL = build_opener(ProxyHandler({}))
PORTS = {"ai": 8766, "api": 8765, "pai": 18765}


def signature(pid, *, legacy=False):
    # Finder and shell launches can use different languages for ps's start date.
    info = sp.run(["/bin/ps", "-ww", "-p", str(pid), "-o", "lstart=,command="],
                  env=None if legacy else {**os.environ, "LC_ALL": "C"},
                  text=True, capture_output=True).stdout.strip()
    return hashlib.sha256(info.encode()).hexdigest() if info else None


def running(name):
    path = VAR / f"{name}.pid"
    if path.exists():
        pid, saved = path.read_text().strip().split()
        # Accept older markers without changing a live worker's session file.
        if int(pid) > 1 and (signature(pid) == saved or signature(pid, legacy=True) == saved):
            return int(pid)
        path.unlink()
    return None


def start_task(name, args, **env):
    with (VAR / f"{name}.log").open("wb") as log:
        settings = {**os.environ, **env}
        # The double-click launcher never forwards text to a hosted model.
        settings.pop("DEEPSEEK_API_KEY", None)
        proc = sp.Popen(args, cwd=BACKEND, env=settings, stdin=sp.DEVNULL,
                        stdout=log, stderr=log, start_new_session=True)
    return proc


def ready(name):
    try:
        url = f"http://127.0.0.1:{PORTS[name]}"
        with LOCAL.open(url + ("/v1/models" if name == "ai" else "/health"), timeout=2) as req:
            result = json.load(req)
        if name == "ai":
            return any(m["id"] == "meijian-qwen" for m in result["data"])
        return result["status"] == "ok"
    except (OSError, ValueError, KeyError):
        return False


def service(name, command, **env):
    proc = None
    if not running(name):
        with socket.socket() as sock:
            if sock.connect_ex(("127.0.0.1", PORTS[name])) == 0:
                raise RuntimeError(f"端口 {PORTS[name]} 已被其他程序占用。请先关闭对应服务。")
        proc = start_task(name, command, **env)
    for _ in range(180):
        if proc and proc.poll() is not None:
            break
        if ready(name):
            if proc:
                (VAR / f"{name}.pid").write_text(f"{proc.pid} {signature(proc.pid)}")
            return
        time.sleep(.3)
    if proc and proc.poll() is None:
        proc.terminate()
    raise RuntimeError(f"{name} 启动失败。请查看 {VAR / (name+'.log')}")


def stop(pai=False):
    for name in (("pai",) if pai else ("api", "ai")):
        pid = running(name)
        if not pid:
            continue
        os.kill(pid, signal.SIGTERM)
        for _ in range(100):
            if not running(name):
                break
            time.sleep(.1)
        else:
            raise RuntimeError(f"{name} 还在处理请求，请稍后再试")
    print("已关闭本机的联调隧道，服务器与原版不受影响。" if pai else
          "梅间的本机服务已停止。模拟器和花园数据已保留。")


def tunnel():
    # Never offer this port to the LAN, forward the SSH agent or contact a different API.
    if not running("pai"):
        command = ["ssh", "-NT", "-o", "BatchMode=yes", "-o", "ConnectTimeout=10",
                   "-o", "ForwardAgent=no", "-o", "StrictHostKeyChecking=yes",
                   "-o", "ExitOnForwardFailure=yes", "-o", "ServerAliveInterval=30",
                   "-o", "ServerAliveCountMax=3", "-L", "127.0.0.1:18765:127.0.0.1:18765", "pai"]
        service("pai", command)
    if not running("pai") or not ready("pai"):
        raise RuntimeError("请检查 pai 的 SSH 连接和 meijian-development 服务。")
    print("已连接 Ubuntu 联调环境，应用中的新内容会保存到服务器。")


def start():
    local = BACKEND / ".local-ai/serve.command"
    active = False
    if local.is_file():
        print("正在准备本机 Qwen，首次载入请稍候…")
        try:
            service("ai", [str(local)])
            active = True
        except (OSError, RuntimeError) as error:
            print("本机模型暂不可用，将使用内置文字辅助。", error)
    media = VAR / "plum"
    if (media / "venv/bin/python").is_file():
        os.environ.setdefault("PLUM_PYTHON", str(media / "venv/bin/python"))
        os.environ.setdefault("PLUM_MODEL_DIR", str(media / "models"))
    service("api", [sys.executable, "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1",
                    "--port", "8765", "--no-access-log"],
            MEIJIAN_LOCAL_AI="1" if active else "0", ILOVEYOU_ENV="development",
            ILOVEYOU_DB=str(VAR / "dev.sqlite3"))
    print("梅间后端已就绪   http://127.0.0.1:8765/docs")


def adb(*args):
    return sp.check_output([SDK / "platform-tools/adb", *args], text=True, timeout=90).strip()


def find_avd():
    for row in adb("devices").splitlines():
        if row.startswith("emulator-") and row.endswith("device"):
            device = row.split()[0]
            if AVD in adb("-s", device, "emu", "avd", "name").splitlines():
                return device


def install(apk, pai, hy3d=False):
    package = PACKAGE + (".pai" if pai else "")
    device = find_avd()
    if not device:
        print("正在启动 Android 模拟器…")
        start_task("emulator", [SDK / "emulator/emulator", "-avd", AVD])
    for _ in range(120):
        device = find_avd()
        if device and adb("-s", device, "shell", "getprop", "sys.boot_completed") == "1":
            break
        time.sleep(1)
    else:
        raise RuntimeError(f"请用 Android Studio 打开 {AVD} 后重试")
    target = ("-s", device)
    with apk.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    installed = VAR / f"{device}{'.pai' if pai else ''}.sha256"
    if (not installed.exists() or installed.read_text() != digest or
            not adb(*target, "shell", "pm", "path", package)):
        print("正在安装梅间调试版…")
        adb(*target, "install", "-r", apk)
        installed.write_text(digest)
    if int(adb(*target, "shell", "getprop", "ro.build.version.sdk")) >= 37:
        adb(*target, "shell", "pm", "grant", package, "android.permission.ACCESS_LOCAL_NETWORK")
    launch = adb(*target, "shell", "am", "start", "-W", "-n",
                 package + "/com.example.iloveyou.MainActivity")
    if "Error:" in launch or "Status: timeout" in launch:
        raise RuntimeError("应用启动超时。请在模拟器中打开对应的梅间版本。")
    if hy3d:
        print("请注册或登录梅间普通账号。确认能进入自己的花园后，再回到此窗口输入用户名。")
    else:
        print("已打开「梅间 · 联调」。" if pai else "已打开「我爱你 · 梅间」。",
              "点「登录」→「参观示例花园」，或注册自己的账号。")


def build(apk, pai):
    variant = "pai" if pai else "debug"
    env = dict(os.environ, JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home")
    sp.run(["./gradlew", "--offline", f":app:assemble{variant.title()}"], check=True, cwd=ROOT/"android", env=env)
    apk.parent.mkdir(exist_ok=True)
    shutil.copyfile(ROOT / f"android/app/build/outputs/apk/{variant}/app-{variant}.apk", apk)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--stop", action="store_true")
    parser.add_argument("--build", action="store_true")
    parser.add_argument("--services", action="store_true")
    parser.add_argument("--pai", action="store_true")
    parser.add_argument("--hy3d", action="store_true", help="使用独立的立体回忆调试包")
    args = parser.parse_args()
    apk = APK.with_name("梅间-服务器联调.apk") if args.pai else APK
    if args.hy3d:
        if args.pai:
            parser.error("立体回忆调试包只连接本机后端")
        apk = APK.with_name("梅间-混元调试版.apk")
    os.umask(0o077)
    VAR.mkdir(exist_ok=True)
    with (VAR / "launcher.lock").open("w") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        if args.stop:
            return stop(args.pai)
        if args.build or (not apk.exists() and not args.services):
            build(apk, args.pai)
        if args.pai:
            tunnel()
        else:
            start()
        if not args.services:
            install(apk, args.pai, args.hy3d)


if __name__ == "__main__":
    try:
        main()
    except (OSError, sp.SubprocessError, RuntimeError) as ex:
        sys.exit("未能启动或关闭梅间，请检查以上信息。 " + str(ex))
