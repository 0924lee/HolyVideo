#!/usr/bin/env bash
# Build the LeePark Flutter module as Android AARs for the HolyVideo host.
# Requires Flutter 3.50.x (Dart >= 3.14.0). The SDK is not stored in git.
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
    echo "需要 Flutter 3.50（Dart 3.14.0 及以上）。设置 FLUTTER_ROOT。" >&2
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
trap 'restore_android; rm -f "${INIT_GRADLE:-}"' EXIT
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
# flutter_local_notifications 23+ / androidx.core 1.19 要求 compileSdk>=37；
# Flutter 3.50 默认仍是 36。先生成 ephemeral .android，改 compileSdk 再打 AAR。
"$FLUTTER_BIN" build aar --no-profile --build-number=1.0 --config-only >/dev/null 2>&1 || true
if [[ ! -f "$ROOT/.android/Flutter/build.gradle" ]]; then
  # config-only 可能不可用；用一次会失败的 assemble 触发生成，或 pub get + create
  (cd "$ROOT" && "$FLUTTER_BIN" pub get >/dev/null)
fi
# 若仍无 .android，让正式 build 自己生成后我们再补丁重跑——见下方 patch 函数
patch_compile_sdk() {
  local f
  for f in "$ROOT/.android/Flutter/build.gradle" "$ROOT/.android/app/build.gradle"; do
    if [[ -f "$f" ]]; then
      sed -i 's/compileSdk = flutter.compileSdkVersion/compileSdk = 37/' "$f"
      echo "[leepark-aar] patched compileSdk=37 in $f"
    fi
  done
}
patch_compile_sdk
# Windows 上 Kotlin 增量缓存与独立编译 daemon 容易因文件锁关闭失败，插件 AAR 构建关闭增量并改为进程内编译。
patch_windows_kotlin() {
  if [[ "${OS:-}" == "Windows_NT" ]]; then
    local props="$ROOT/.android/gradle.properties"
    if [[ -f "$props" ]] && ! grep -q '^kotlin.incremental=' "$props"; then
      printf '\nkotlin.incremental=false\nkotlin.compiler.execution.strategy=in-process\n' >> "$props"
    fi
  fi
}
patch_windows_kotlin
if ! "$FLUTTER_BIN" build aar --no-profile --build-number=1.0; then
  # 首次生成可能在构建中途才写出模板；失败后补丁再跑一次
  patch_compile_sdk
  patch_windows_kotlin
  "$FLUTTER_BIN" build aar --no-profile --build-number=1.0
fi
