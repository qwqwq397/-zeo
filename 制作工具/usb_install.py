"""Install the signed Meijian beta on one USB-connected Android phone from a Mac."""

import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys

APK = Path(__file__).resolve().parents[1] / "交付" / "梅间-1.1.0-beta.1.apk"
COMPONENT = "com.example.iloveyou.meijian.beta/com.example.iloveyou.MainActivity"


def verify_package():
    checksum = APK.with_name(APK.name + ".sha256")
    if not APK.is_file() or not checksum.is_file():
        raise RuntimeError(f"请将 {APK.name} 和 {checksum.name} 一起放在「交付」目录。")
    record = checksum.read_text(encoding="utf-8").rstrip("\r\n")
    if not re.fullmatch(r"[0-9a-fA-F]{64}  " + re.escape(APK.name), record):
        raise RuntimeError("校验文件格式或文件名有误，请重新获取本版安装包和校验文件。")
    digest = hashlib.sha256()
    with APK.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(block)
    if digest.hexdigest() != record[:64].lower():
        raise RuntimeError("安装包校验失败，请重新获取本版安装包。")
    print("安装包 SHA-256 校验通过。")


def find_adb():
    roots = (os.getenv("ANDROID_HOME"), os.getenv("ANDROID_SDK_ROOT"), Path.home() / "Library/Android/sdk")
    for sdk in filter(None, roots):
        tool = Path(sdk) / "platform-tools/adb"
        if tool.is_file() and os.access(tool, os.X_OK):
            return str(tool)
    if shutil.which("adb"):
        return shutil.which("adb")
    raise RuntimeError("未找到 adb，请先在 Android Studio 的 SDK Manager 安装 Android SDK Platform-Tools。")


def run(*args, timeout=15):
    result = subprocess.run(args, text=True, capture_output=True, timeout=timeout, errors="replace")
    if result.returncode:
        raise RuntimeError((result.stderr + result.stdout).strip() or "adb 操作失败，请检查连接。")
    return result.stdout.strip()


def choose_phone(adb):
    while True:
        phones = []
        for line in run(adb, "devices", "-l").splitlines():
            parts = line.split()
            if len(parts) < 2 or line.startswith(("List of devices", "* ")):
                continue
            serial, status = parts[:2]
            # Exclude emulator, TCP/IP and wireless debugging transports.
            if serial.startswith("emulator-") or ":" in serial or "_adb-tls-" in serial:
                continue
            if status == "device" and run(adb, "-s", serial, "shell", "getprop", "ro.kernel.qemu") == "1":
                continue
            model = next((s[6:] for s in parts if s.startswith("model:")), "安卓手机")
            phones.append((serial, model, status))
        for index, (serial, model, status) in enumerate(phones, 1):
            state = {"device": "已连接", "unauthorized": "未授权", "offline": "离线"}.get(status, status)
            print(f"{index}. {model}  {serial}  {state}")
        if not phones:
            print("未检测到 USB 手机。请用可传输数据的线连接，解锁手机并打开开发者选项里的 USB 调试。")
        elif any(status == "device" for _, _, status in phones):
            if len(phones) == 1:
                return phones[0][0]
            choice = input("请输入要安装的手机编号，按回车取消：").strip()
            if not choice:
                raise SystemExit("已取消。")
            if choice in {str(i) for i in range(1, len(phones) + 1)}:
                serial, _, status = phones[int(choice) - 1]
                if status == "device":
                    return serial
            print("请选择已连接的手机，未授权时请先在手机上允许 USB 调试。")
            continue
        else:
            print("手机未授权或已离线。请解锁并允许这台 Mac 进行 USB 调试，必要时重新插拔数据线。")
        if not sys.stdin.isatty():
            raise RuntimeError("没有可安装的手机。")
        if input("准备好后按回车重新检测，输入 q 退出：").strip().lower() == "q":
            raise SystemExit("已取消。")


def main():
    print("梅间 · 安卓内测版 1.1.0-beta.1")
    verify_package()
    adb = find_adb()
    device = (adb, "-s", choose_phone(adb))
    sdk = run(*device, "shell", "getprop", "ro.build.version.sdk")
    if not sdk.isdigit() or int(sdk) < 24:
        raise RuntimeError("需要 Android 7.0 或更高版本。")
    abis = run(*device, "shell", "getprop", "ro.product.cpu.abilist")
    if "arm64-v8a" not in abis.split(","):
        raise RuntimeError("此版本需要支持 arm64-v8a 的 64 位安卓系统。")
    print("正在安装，若手机弹出确认，请选择允许安装。")
    result = run(*device, "install", "-r", str(APK), timeout=240)
    if "Success" not in result.splitlines():
        raise RuntimeError(result or "未收到安装成功的回执。")
    print("安装成功，正在打开梅间。")
    result = run(*device, "shell", "am", "start", "-W", "-n", COMPONENT, timeout=40)
    if "Status: ok" not in result or "Error:" in result:
        raise RuntimeError("未确认应用启动，请在手机桌面打开梅间。")
    print("梅间已打开。可以拔下数据线，用手机联网测试。")


if __name__ == "__main__":
    try:
        main()
    except (EOFError, KeyboardInterrupt):
        raise SystemExit("已取消。")
    except subprocess.TimeoutExpired:
        raise SystemExit("操作超时，请在手机上检查是否有待确认的提示，再重试。")
    except (OSError, RuntimeError, UnicodeError) as error:
        raise SystemExit(f"操作未完成。{error}")
