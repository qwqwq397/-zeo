#!/bin/zsh
set -eu
cd -- "${0:A:h}"
exec backend/.venv/bin/python -u 本机启动.py --pai --stop "$@"
