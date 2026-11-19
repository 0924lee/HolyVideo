#!/usr/bin/env bash
# Copy attached videos.json catalogs into app assets when they are present.
# The build environment often does not have the original attachments.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
dest="$root/app/src/main/assets/catalogs"
mkdir -p "$dest"
shopt -s nullglob
for dir in /workspace/uploads "$root/uploads" "$HOME/uploads"; do
  [ -d "$dir" ] || continue
  for file in "$dir"/*.json; do
    base="$(basename "$file")"
    case "$base" in
      示例.json|sample.json) continue ;;
    esac
    cp -f "$file" "$dest/$base"
    echo "copied $file"
  done
done
