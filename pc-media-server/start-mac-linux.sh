#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if [ $# -gt 0 ]; then
  exec python3 kino_server.py "$@"
else
  exec python3 kino_server.py --pick
fi
