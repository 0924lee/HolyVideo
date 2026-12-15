#!/usr/bin/env bash
# Build libhv_qjs.so from the vendored MIT QuickJS sources.
# Android ABIs match libcms_tls.so and use 16 KB pages. A linux library is
# written for JVM unit tests. quickjs-libc is not compiled.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
src="$root/third_party/quickjs"
bridge="$root/native/hv_qjs.c"
common=(
  -D_GNU_SOURCE
  -O2
  -fPIC
  -fwrapv
  -Wall
  -Wno-unused-parameter
  -Wno-sign-compare
  -Wno-missing-field-initializers
  -I"$src"
  -I"$root/native"
)
objects=(
  "$src/quickjs.c"
  "$src/libregexp.c"
  "$src/libunicode.c"
  "$src/cutils.c"
  "$src/libbf.c"
  "$bridge"
)

build_host() {
  local out="$root/app/src/test/resources/natives/linux-x86_64"
  local jni="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}/include"
  mkdir -p "$out"
  gcc -shared "${common[@]}" -I"$jni" -I"$jni/linux" "${objects[@]}" -lm -ldl -lpthread -o "$out/libhv_qjs.so"
  echo "host $out/libhv_qjs.so"
}

build_android() {
  local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/android-sdk}}"
  local ndk="${ANDROID_NDK_HOME:-}"
  if [[ -z "$ndk" ]]; then
    ndk="$(find "$sdk/ndk" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort | tail -n 1 || true)"
  fi
  local host_prebuilt=""
  for candidate in linux-x86_64 windows-x86_64; do
    if [[ -n "$ndk" && ( -x "$ndk/toolchains/llvm/prebuilt/$candidate/bin/clang" || -x "$ndk/toolchains/llvm/prebuilt/$candidate/bin/clang.exe" ) ]]; then
      host_prebuilt="$candidate"
      break
    fi
  done
  if [[ -z "$host_prebuilt" ]]; then
    echo "找不到 Android NDK，插件运行时的 so 无法编译。" >&2
    return 1
  fi
  local clang_suffix=""
  if [[ "$host_prebuilt" == windows-* ]]; then
    clang_suffix=".cmd"
  fi
  local tools="$ndk/toolchains/llvm/prebuilt/$host_prebuilt/bin"
  local jni="$ndk/toolchains/llvm/prebuilt/$host_prebuilt/sysroot/usr/include"
  local out="$root/app/build/plugin-qjs/jniLibs"
  local api=26
  build_one() {
    local clang="$1"
    local abi="$2"
    mkdir -p "$out/$abi"
    "$clang" -shared "${common[@]}" -I"$jni" "${objects[@]}" \
      -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 \
      -lm -ldl -llog -o "$out/$abi/libhv_qjs.so"
    echo "android $abi"
  }
  build_one "$tools/aarch64-linux-android${api}-clang${clang_suffix}" arm64-v8a
  build_one "$tools/armv7a-linux-androideabi${api}-clang${clang_suffix}" armeabi-v7a
  build_one "$tools/x86_64-linux-android${api}-clang${clang_suffix}" x86_64
}

mode="${1:-host}"
case "$mode" in
  host) build_host ;;
  android) build_android ;;
  all) build_host && build_android ;;
  *) echo "用法: build-quickjs.sh [host|android|all]" >&2; exit 2 ;;
esac
