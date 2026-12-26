"""Operator entry point. Secrets are never command-line arguments or APK settings."""

import argparse
import getpass
import json
import os
import sqlite3
import sys
import warnings
from contextlib import closing
from datetime import datetime, timezone
from pathlib import Path
from tempfile import NamedTemporaryFile

from app.db.database import db_path
from app.environment import BETA
from app.modules.portraits.cloud_worker import run
from app.modules.portraits.tencent import valid_key

CREDENTIAL = "tokenhub.json"


def account(username: str) -> tuple[int, int]:
    # Do not accidentally create a new database or grant access to a future signup.
    with closing(sqlite3.connect(db_path.as_uri() + "?mode=ro", uri=True)) as db:
        row = db.execute(
            "SELECT id FROM users WHERE username=? AND NOT EXISTS "
            "(SELECT 1 FROM portrait_sample_gardens WHERE user_id=users.id)", (username,),
        ).fetchone()
        if not row:
            raise SystemExit("未找到这个账号。请先在当前环境注册并登录梅间，不能使用示例花园。")
        attempts = db.execute("SELECT COUNT(*) FROM portrait_cloud_jobs WHERE submitted_at IS NOT NULL")
        return row[0], attempts.fetchone()[0]


def prompt() -> dict:
    if not sys.stdin.isatty():
        raise SystemExit("请使用交互式终端，密钥不能通过命令参数或普通输入传入。")
    name = input("允许生成的梅间用户名（已注册的普通账号）  ").strip()
    uid, used = account(name)
    print(f"此数据库已尝试提交 {used} 次。单次约 25 积分，免费包优先，后付费标准价约 3 元。")
    print("请先在腾讯云确认有可用体验包并关闭后付费。这里的上限不代表云端余额。")
    value = input("设置累计提交次数上限，首次直接回车为 1，以后回车不增加上限  ").strip()
    if value and (not value.isascii() or not value.isdecimal() or len(value) > 8 or int(value) < 1):
        raise SystemExit("请输入正整数。")
    limit = int(value) if value else max(1, used)
    print(f"本次最多还可提交 {max(0, limit - used)} 次。仅在手机确认外发后提交新任务。")
    return {"username": name, "uid": uid, "limit": limit, "key": read_key()}


def read_key() -> str:
    if not sys.stdin.isatty():
        raise SystemExit("请在交互式终端输入密钥。")
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        secret = getpass.getpass("粘贴腾讯云 Key 列复制的完整密钥（输入时不可见），然后回车  ").strip()
    if not valid_key(secret):
        raise SystemExit("密钥格式不符合要求。请复制 Key 栏的原值，勿使用左侧 ID 或带星号的文本。")
    return secret


def free_plan() -> tuple[int, datetime]:
    # Limits are configured separately from the API key. A legacy credential
    # alone must never enable a shared paid endpoint.
    limit = int(os.environ["MEIJIAN_PORTRAIT_MAX_ATTEMPTS"])
    until = datetime.fromisoformat(os.environ["MEIJIAN_PORTRAIT_FREE_UNTIL"])
    if not BETA or until.tzinfo is None or not 1 <= limit <= 99_999_999:
        raise SystemExit("请配置内测共享额度和带时区的免费体验截止时间。")
    return limit, until.astimezone(timezone.utc).replace(tzinfo=None)


def main():
    os.umask(0o077)
    parser = argparse.ArgumentParser(description="梅间 · 混元立体回忆")
    options = parser.add_mutually_exclusive_group()
    options.add_argument("--configure-beta", action="store_true")
    options.add_argument("--systemd", action="store_true")
    options.add_argument("--follow-local-api", action="store_true")
    args = parser.parse_args()
    marker = db_path.parent / "api.pid"
    session = marker.read_bytes() if args.follow_local_api else None
    if args.configure_beta:
        if os.geteuid() or db_path != Path("/var/lib/meijian-media/beta/garden.sqlite3"):
            raise SystemExit("请使用 Ubuntu 内测服务的管理员配置入口。")
        config = {"key": read_key()}
        path = Path("/etc/meijian-media") / CREDENTIAL
        with NamedTemporaryFile(mode="w", dir=path.parent, delete=False) as out:
            temporary = Path(out.name)
            try:
                json.dump(config, out)
                out.flush()
                os.fsync(out.fileno())
                temporary.replace(path)
            finally:
                temporary.unlink(missing_ok=True)
        print("已保存到仅管理员可读的凭据文件，重启独立生成服务后生效。")
        return
    until = None
    if args.systemd:
        uid = None
        limit, until = free_plan()
        config = json.loads((Path(os.environ["CREDENTIALS_DIRECTORY"]) / CREDENTIAL).read_text())
    else:
        config = prompt()
        uid, _ = account(config["username"])
        if uid != config["uid"]:
            raise SystemExit("本机账号已变更，请重新配置。")
        limit = config["limit"]
    if (not valid_key(config["key"]) or type(limit) is not int
            or not 1 <= limit <= 99_999_999):
        raise SystemExit("三维授权无效，请重新配置。")

    def active():
        # The Mac launcher removes the marker on stop and replaces it on restart.
        return session is None or (marker.exists() and marker.read_bytes() == session)

    run(uid, limit, config["key"], active, free_until=until)


if __name__ == "__main__":
    try:
        main()
    except (KeyboardInterrupt, EOFError, getpass.GetPassWarning):
        raise SystemExit("已停止，未继续读取密钥。") from None
    except sqlite3.Error:
        raise SystemExit("当前数据库尚未准备好。请先启动更新后的梅间后端并注册账号。") from None
    except (OSError, KeyError, TypeError, ValueError):
        raise SystemExit("无法读取或保存三维授权。请检查凭据配置和本地文件权限。") from None
