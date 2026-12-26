"""Run account flows by default, --all for the full suite, or name individual tests."""
import os
from pathlib import Path
import socket
import sqlite3
import subprocess
import sys
from tempfile import TemporaryDirectory
import time
from urllib.request import urlopen

ISOLATED = os.getenv("MEIJIAN_TEST_ISOLATED") == "1"
PACKAGE = "com.example.iloveyou.meijian" + (".isolated" if ISOLATED else "")
PORT = 18766 if ISOLATED else 8765
ADB = ["adb", "-s", os.environ.get("ANDROID_SERIAL", "emulator-5554")]
TESTS = ["registerAndRotate", "relaunchAndRetry", "drawerAndAccounts", "secondAccountOfflineExit",
         "changeAccountWithoutRestart", "portraitAndChatSurviveSwitch",
         "writePolishResolveAndWater", "coTendWithAnotherUser", "inviteAndRevoke",
         "prepareColdStart", "resumeColdStart"]


# The first eleven flows have ordering dependencies and share a disposable API.
ALL_TESTS = TESTS + [
    "FrameFlowTest#customTagAndConcurrentEditSurviveRetry",
    "FrameFlowTest#photoDetailsSurviveTwoPersonSave",
    "FrameFlowTest#quizOutfitAndPair",
    "PortraitFlowTest#viewAndSwitch",
    "PackageTest#useAppContext",
    "GardenSettingsTest#switchesAndStartTabSurviveRecreationWithoutSavingCredentials",
    "GardenSettingsTest#searchHelpAndReturnToPrivacy",
    "GardenSettingsTest#helpExpandsAndReopensGuide",
    "data.repository.SecureStoreTest#encryptedAndBoundToEachKey",
    "data.repository.SecureStoreTest#concurrentStoresShareOneKey",
    "data.repository.SecureStoreTest#restoreAndClearNeverContactNetwork",
    "ui.me.CompactFrameTest#compactNightAndMissingPerson",
    "ui.me.PhotoEditorTest#samePartsRespondToEveryFaceControl",
    "ui.me.PhotoEditorTest#generateChooseAndDress",
    "ui.me.PhotoLookTest#singlePhotoBuildsEditableLook",
    "ui.me.PhotoLookTest#missingFaceReturnsNoDraft",
    "ui.me.PhotoLookTest#pairedPhotoRequiresSelection",
]


def run(path):
    process = None
    log = path.parent / "requests.log"

    def stop():
        nonlocal process
        if process:
            process.terminate()
            process.wait(timeout=10)
            process = None

    def start():
        nonlocal process
        with log.open("a") as output:
            process = subprocess.Popen(
                [sys.executable, "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1",
                 # Keep adb reverse connections from delaying intentional offline tests.
                 "--port", str(PORT), "--timeout-keep-alive", "1",
                 "--timeout-graceful-shutdown", "1"], stdout=output,
                env=dict(os.environ, ILOVEYOU_DB=str(path), ILOVEYOU_ENV="development",
                         DEEPSEEK_API_KEY="", MEIJIAN_LOCAL_AI="0"),
            )
        for _ in range(100):
            if process.poll() is not None:
                raise RuntimeError("Service failed to start")
            try:
                with urlopen(f"http://127.0.0.1:{PORT}/health", timeout=1):
                    return
            except OSError:
                time.sleep(.1)
        raise TimeoutError("Service not ready")

    try:
        start()
        cases = ALL_TESTS if sys.argv[1:] == ["--all"] else (sys.argv[1:] or TESTS)
        for test in cases:
            subprocess.run(ADB + ["shell", "am", "force-stop", PACKAGE], check=True)
            case = test if "#" in test else f"AccountFlowTest#{test}"
            if case == "AccountFlowTest#resumeColdStart":
                # Preserve app data, but remove its old process and make the first /me fail offline.
                # Expire just the short access credential, leaving the refresh grant valid.
                stop()
                with sqlite3.connect(path) as db:
                    expired = db.execute("""
                        UPDATE session_refresh SET access_expires_at='2000-01-01 00:00:00'
                        WHERE session_id IN (SELECT s.id FROM sessions s JOIN users u ON u.id=s.user_id
                                             WHERE u.username='小杏' AND s.revoked_at IS NULL)
                    """)
                    assert expired.rowcount == 1, "run prepareColdStart before resumeColdStart"
                refresh_before = log.read_text().count("POST /api/v1/auth/refresh ")
            cmd = ADB + ["shell", "am", "instrument", "-w", "-r", "-e", "live", "true",
                         "-e", "capture", "true", "-e", "class", f"com.example.iloveyou.{case}",
                         f"{PACKAGE}.test/androidx.test.runner.AndroidJUnitRunner"]
            registrations_before = log.read_text().count("POST /api/v1/auth/register ")
            success = False
            print(test, flush=True)
            with subprocess.Popen(cmd, text=True, stdout=subprocess.PIPE) as runner:
                for line in runner.stdout:
                    if line.startswith("INSTRUMENTATION_STATUS: step="):
                        step = line.strip().split("=", 1)[1]
                        print(step, flush=True)
                        if step in ("welcome", "drawer", "plant", "secondAccount", "quiz-candidate", "duo",
                                    "outfit-preview", "ideal-duo", "tag-story", "practice", "practice-done",
                                    "photo-looks", "me", "empty-pair", "interest", "duo-mixed",
                                    "ab-compare", "ab-curve", "ab-motif", "ab-fit", "ab-pose", "ab-pair"):
                            if "#" in test:
                                time.sleep(.32)  # Wait for the Android window transition.
                            folder = Path("../android/app/build/reports/account")
                            folder.mkdir(parents=True, exist_ok=True)
                            with (folder / (step + ".png")).open("wb") as image:
                                subprocess.run(ADB + ["exec-out", "screencap", "-p"], stdout=image, check=True)
                        if step == "expire":
                            with sqlite3.connect(path) as db:
                                db.execute("UPDATE sessions SET expires_at='2000-01-01 00:00:00'")
                        if step == "restored-and-published-once":
                            assert log.read_text().count("POST /api/v1/auth/refresh ") - refresh_before == 1
                            with sqlite3.connect(path) as db:
                                notes = db.execute("""
                                    SELECT m.kind, m.text FROM moments m
                                    JOIN relationships r ON m.relationship_id=r.id
                                    JOIN users u ON u.id=r.owner_id WHERE u.username='小杏'
                                """).fetchall()
                                assert notes == [("conflict", "刚才没有说完\n\n我希望明天再聊一会儿")]
                                assert db.execute("""
                                    SELECT count(*) FROM exchanges e JOIN users u ON e.user_id=u.id
                                    WHERE u.username='小杏'
                                """).fetchone() == (0,)
                        if step == "exited":
                            state = subprocess.check_output(ADB + ["shell", "dumpsys", "activity",
                                                                   "activities"], text=True)
                            assert not any("topResumedActivity" in s and PACKAGE in s for s in state.splitlines())
                        if step == "offline":
                            stop()
                        elif step == "online":
                            start()
                        elif step in ("mismatch", "registered"):
                            count = log.read_text().count("POST /api/v1/auth/register ") - registrations_before
                            print("registration requests", count)
                            assert count == int(step == "registered")
                    elif "OK (1 test)" in line:
                        success = True
                    elif "INSTRUMENTATION_" not in line:
                        print(line.rstrip())
            if not success:
                raise RuntimeError(test + " failed")
            print("PASS", test)
        with sqlite3.connect(path) as db:
            print("Accounts", db.execute("SELECT count(*) FROM users").fetchone()[0])
    finally:
        stop()
        for line in log.read_text().splitlines():
            if "/api/v1/" in line:
                print(line.split('"')[1], line.split('"')[-1].strip())


if __name__ == "__main__":
    with socket.socket() as sock:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.bind(("127.0.0.1", PORT))
    if int(subprocess.check_output(ADB + ["shell", "getprop", "ro.build.version.sdk"])) >= 37:
        subprocess.run(ADB + ["shell", "pm", "grant", PACKAGE,
                              "android.permission.ACCESS_LOCAL_NETWORK"], check=True)
    with TemporaryDirectory() as tmp:
        run(Path(tmp) / "test.sqlite3")
