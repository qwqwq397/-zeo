#!/bin/zsh
set -eu
cd -- "${0:A:h}"
exec /usr/bin/python3 -u 制作工具/扫码安装.py "$@"
