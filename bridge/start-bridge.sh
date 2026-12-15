#!/usr/bin/env bash
# Prompt3D 브리지 실행 (Termux/proot 안에서 실행하고 켜 둔다)
set -e
cd "$(dirname "$0")"
mkdir -p ../out ../agent
exec python3 bridge.py