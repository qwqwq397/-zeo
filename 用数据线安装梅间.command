#!/bin/zsh
set -eu
cd -- "${0:A:h}"
if [[ -x backend/.venv/bin/python ]]; then
    exec backend/.venv/bin/python -u 制作工具/usb_install.py
fi
exec python3 -u 制作工具/usb_install.py
