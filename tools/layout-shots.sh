#!/usr/bin/env bash
# Extracts the layout pictures of a CI run from its job log: tools/layout-shots.sh <job-log> <out-dir>
set -euo pipefail
log=$1; out=$2; mkdir -p "$out"
awk -v out="$out" '
  { sub(/^\357\273\277/, ""); sub(/^[0-9TZ:.-]+ /, "") }
  /^@@SHOT / { name = $2; next }
  name != "" { print > (out "/" name ".b64"); close(out "/" name ".b64"); name = "" }
' "$log"
for f in "$out"/*.b64; do base64 -d "$f" > "${f%.b64}" && rm "$f"; done
ls "$out" | wc -l
