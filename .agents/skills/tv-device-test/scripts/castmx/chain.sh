#!/usr/bin/env bash
# 挨个跑几组, 日志放 $CASTMX_STATE: chain.sh quick_from_off off mixed; 只跑几格: uv run python -X utf8 -u off.py 84517 "手机小窗"
cd "$(dirname "$0")" || exit 1
for g in "$@"; do uv run python -X utf8 -u "$g.py" 84517 > "$CASTMX_STATE/$g.log" 2>&1; done
grep -hE "^###|判定|没跑成|!!" $(printf "$CASTMX_STATE/%s.log " "$@")
