#!/usr/bin/env bash
# Cross-compile the subscription rustls client into jniLibs for the app.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/android-sdk}}"
if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  ndk="$(find "$sdk/ndk" -mindepth 1 -maxdepth 1 -type d | sort | tail -n 1)"
else
  ndk="$ANDROID_NDK_HOME"
fi
host_prebuilt=""
for candidate in linux-x86_64 windows-x86_64; do
  if [[ -x "$ndk/toolchains/llvm/prebuilt/$candidate/bin/llvm-ar" || -x "$ndk/toolchains/llvm/prebuilt/$candidate/bin/llvm-ar.exe" ]]; then
    host_prebuilt="$candidate"
    break
  fi
done
if [[ -z "$host_prebuilt" ]]; then
  echo "找不到 Android NDK，订阅通道的 rustls 库无法编译。" >&2
  exit 1
fi
exe_suffix=""
clang_suffix=""
if [[ "$host_prebuilt" == windows-* ]]; then
  exe_suffix=".exe"
  clang_suffix=".cmd"
fi

tools="$ndk/toolchains/llvm/prebuilt/$host_prebuilt/bin"
out="$root/app/build/cms-tls/jniLibs"
manifest="$root/rust/cms-tls/Cargo.toml"
api=26

export PATH="${HOME}/.cargo/bin:${PATH}"
if ! command -v cargo >/dev/null 2>&1; then
  echo "找不到 cargo，订阅通道的 rustls 库无法编译。" >&2
  exit 1
fi

build_one() {
  local target="$1"
  local clang="$2"
  local abi="$3"
  local upper
  upper="$(printf '%s' "$target" | tr 'a-z-' 'A-Z_')"
  export "CC_${target//-/_}=$clang"
  export "AR_${target//-/_}=$tools/llvm-ar${exe_suffix}"
  export "CARGO_TARGET_${upper}_LINKER=$clang"
  export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
  cargo build --release --target "$target" --manifest-path "$manifest"
  mkdir -p "$out/$abi"
  cp "$root/rust/cms-tls/target/$target/release/libcms_tls.so" "$out/$abi/libcms_tls.so"
}

build_one aarch64-linux-android "$tools/aarch64-linux-android${api}-clang${clang_suffix}" arm64-v8a
build_one armv7-linux-androideabi "$tools/armv7a-linux-androideabi${api}-clang${clang_suffix}" armeabi-v7a
build_one x86_64-linux-android "$tools/x86_64-linux-android${api}-clang${clang_suffix}" x86_64
