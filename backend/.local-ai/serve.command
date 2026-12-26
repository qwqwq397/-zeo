#!/bin/zsh
set -eu
cd -- "${0:A:h}"
exec ./llama-server \
    --model ./Qwen3-4B-Q4_K_M.gguf --alias meijian-qwen \
    --host 127.0.0.1 --port 8766 --offline --no-webui --no-slots \
    --no-agent --cors-origins localhost --no-cors-credentials \
    --parallel 1 --threads 4 --ctx-size 12288 --batch-size 512 --ubatch-size 256 \
    --flash-attn on --cache-type-k q8_0 --cache-type-v q8_0 \
    --cache-ram 0 --no-cache-prompt --sleep-idle-seconds 240 \
    --reasoning off \
    --log-disable
