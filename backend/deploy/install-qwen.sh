#!/bin/bash
# Run on Ubuntu x64 with the two pinned downloads in /opt/meijian-qwen.
set -euo pipefail
unit="$(dirname "$(realpath "$0")")/meijian-qwen.service"
cd /opt/meijian-qwen
sha256sum -c - <<'SUMS'
7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5  Qwen3-4B-Q4_K_M.gguf
20bc773e5520fd593df1cd7f51d9845f4b7e565296fbda940db739727358ba83  verified.tgz
SUMS
if ! test -d llama-b13368; then tar --no-same-owner -xzf verified.tgz; fi
systemd-analyze verify "$unit"
install -m 644 "$unit" /etc/systemd/system/meijian-qwen.service
systemctl daemon-reload
systemctl enable --now meijian-qwen
curl -fsS --retry 60 --retry-delay 1 --retry-connrefused http://127.0.0.1:18768/health
