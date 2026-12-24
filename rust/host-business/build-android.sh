#!/usr/bin/env bash
# Build libhost_business.so (pure host business helpers) for Android arm64-v8a
# and for local JVM unit tests. Does not touch cms-tls or park-ffi artifacts.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
manifest="$root/rust/host-business/Cargo.toml"
mode="${1:-android}"

export PATH="${HOME}/.cargo/bin:${PATH}"
if ! command -v cargo >/dev/null 2>&1; then
  echo "找不到 cargo，宿主业务库无法编译。" >&2
  exit 1
fi

build_host() {
  local out="$root/app/build/host-business/linux-x86_64"
  mkdir -p "$out"
  export RUSTFLAGS=""
  cargo build --release --offline --target x86_64-unknown-linux-gnu --manifest-path "$manifest"
  cp "$root/rust/host-business/target/x86_64-unknown-linux-gnu/release/libhost_business.so" "$out/libhost_business.so"
  echo "host $out/libhost_business.so"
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
    echo "找不到 Android NDK，宿主业务库无法编译。" >&2
    exit 1
  fi
  local exe_suffix=""
  local clang_suffix=""
  if [[ "$host_prebuilt" == windows-* ]]; then
    exe_suffix=".exe"
    clang_suffix=".cmd"
  fi
  local tools="$ndk/toolchains/llvm/prebuilt/$host_prebuilt/bin"
  local out="$root/app/build/host-business/jniLibs"
  local target="aarch64-linux-android"
  local clang="$tools/aarch64-linux-android26-clang${clang_suffix}"
  export "CC_aarch64_linux_android=$clang"
  export "AR_aarch64_linux_android=$tools/llvm-ar${exe_suffix}"
  export "CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=$clang"
  export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384"
  cargo build --release --offline --target "$target" --manifest-path "$manifest"
  mkdir -p "$out/arm64-v8a"
  cp "$root/rust/host-business/target/$target/release/libhost_business.so" "$out/arm64-v8a/libhost_business.so"
  echo "android arm64-v8a $out/arm64-v8a/libhost_business.so"
}

case "$mode" in
  host) build_host ;;
  android) build_android ;;
  all) build_host && build_android ;;
  *) echo "用法: build-android.sh [host|android|all]" >&2; exit 2 ;;
esac
