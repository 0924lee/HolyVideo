#!/usr/bin/env bash
# Build the LeePark Flutter module as Android AARs for the HolyVideo host.
# Requires Flutter 3.47.x (Dart >= 3.13.5). The SDK is not stored in git.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
if [[ -z "${FLUTTER_ROOT:-}" ]]; then
  if [[ -x /opt/flutter/bin/flutter ]]; then
    FLUTTER_ROOT=/opt/flutter
  elif [[ -x "$HOME/flutter-sdk/flutter/bin/flutter" ]]; then
    FLUTTER_ROOT="$HOME/flutter-sdk/flutter"
  fi
fi
FLUTTER_BIN="${FLUTTER_ROOT:-}/bin/flutter"
if [[ ! -x "$FLUTTER_BIN" ]]; then
  if command -v flutter >/dev/null 2>&1; then
    FLUTTER_BIN="$(command -v flutter)"
  else
    echo "需要 Flutter 3.47（Dart 3.13.5 及以上）。设置 FLUTTER_ROOT。" >&2
    exit 1
  fi
fi
export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
"$FLUTTER_BIN" --version
"$FLUTTER_BIN" pub get
python3 "$ROOT/tools/patch_webview_profile.py"
# An existing android/ app makes `flutter build aar` build that application
# instead of the add-to-app module. Move it aside for this command only.
HOST_ANDROID=""
restore_android() {
  if [[ -n "$HOST_ANDROID" && -d "$HOST_ANDROID" && ! -d "$ROOT/android" ]]; then
    mv "$HOST_ANDROID" "$ROOT/android"
  fi
}
trap restore_android EXIT
if [[ -d "$ROOT/android" ]]; then
  HOST_ANDROID="$(mktemp -d)/android"
  mv "$ROOT/android" "$HOST_ANDROID"
fi
# Drop a partial module wrapper that was generated while android/ still existed.
rm -rf "$ROOT/.android"
# debug 给可调试变体，release 给 nodebug / release。profile 不进宿主。
REPO="$ROOT/build/host/outputs/repo/com/Leepark/Lee_park"
RELEASE_AAR="$REPO/flutter_release/1.0/flutter_release-1.0.aar"
DEBUG_AAR="$REPO/flutter_debug/1.0/flutter_debug-1.0.aar"
if [[ -f "$RELEASE_AAR" && -f "$DEBUG_AAR" ]]; then
  newest="$(find "$ROOT/lib" "$ROOT/assets" "$ROOT/pubspec.yaml" "$ROOT/pubspec.lock" "$ROOT/tools/patch_webview_profile.py" -type f -printf '%T@\n' | sort -n | tail -1)"
  built="$(stat -c %Y "$RELEASE_AAR")"
  if awk -v built="$built" -v newest="$newest" 'BEGIN { exit !(built + 0 >= newest + 0) }'; then
    echo "LeePark AAR 已是最新，跳过重新编译。"
    exit 0
  fi
fi
"$FLUTTER_BIN" build aar --no-profile --build-number=1.0
