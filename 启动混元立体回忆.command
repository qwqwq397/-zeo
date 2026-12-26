#!/bin/zsh
set -eu
cd "$(dirname "$0")"
umask 077
ulimit -c 0
print '正在启动连接本机后端的梅间模拟器。请使用自己的注册账号，示例花园只能看陶俑。'
backend/.venv/bin/python -B -u 本机启动.py --hy3d
cd backend
export ILOVEYOU_DB="$PWD/var/dev.sqlite3" ILOVEYOU_ENV=development
exec .venv/bin/python -B -u -m app.modules.portraits --follow-local-api
