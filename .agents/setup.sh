#!/usr/bin/env bash
# 幂等配置 HolyVideo 的编译、测试与打包环境（无交互、不含密钥）。
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/android-sdk}}"
NDK_VERSION="28.2.13676358"
NDK_DIR="${SDK_DIR}/ndk/${NDK_VERSION}"
RUST_VERSION="1.100.1"
RUST_TARGETS=(
  aarch64-linux-android
  armv7-linux-androideabi
  x86_64-linux-android
)

# 1. Android SDK / NDK 组件
export ANDROID_HOME="$SDK_DIR"
export ANDROID_SDK_ROOT="$SDK_DIR"
export PATH="${SDK_DIR}/cmdline-tools/latest/bin:${SDK_DIR}/platform-tools:${PATH}"

if command -v sdkmanager >/dev/null 2>&1; then
  missing_pkgs=()
  [[ -d "${SDK_DIR}/platforms/android-37.0" ]] || missing_pkgs+=("platforms;android-37.0")
  [[ -d "${SDK_DIR}/platforms/android-37.2" ]] || missing_pkgs+=("platforms;android-37.2")
  [[ -d "${SDK_DIR}/build-tools/36.0.0" ]] || missing_pkgs+=("build-tools;36.0.0")
  [[ -d "${SDK_DIR}/cmake/3.22.1" ]] || missing_pkgs+=("cmake;3.22.1")
  [[ -x "${NDK_DIR}/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-ar" ]] || missing_pkgs+=("ndk;${NDK_VERSION}")

  if [[ "${#missing_pkgs[@]}" -gt 0 ]]; then
    yes | sdkmanager --licenses >/dev/null || true
    sdkmanager --install "${missing_pkgs[@]}"
  fi
else
  echo "警告：未找到 sdkmanager，请确认已安装 Android cmdline-tools 并设置 ANDROID_HOME。" >&2
  exit 1
fi

if [[ ! -f "${REPO_ROOT}/local.properties" ]]; then
  printf 'sdk.dir=%s\n' "$SDK_DIR" > "${REPO_ROOT}/local.properties"
fi

# 2. Rust 工具链与 Android 目标
export RUSTUP_HOME="${RUSTUP_HOME:-$HOME/.rustup}"
export CARGO_HOME="${CARGO_HOME:-$HOME/.cargo}"
export PATH="${CARGO_HOME}/bin:${PATH}"

if ! command -v rustup >/dev/null 2>&1; then
  curl --proto '=https' --tlsv1.2 -fsSL https://sh.rustup.rs | sh -s -- -y --default-toolchain "$RUST_VERSION" --profile minimal
fi

if ! rustup toolchain list | grep -q "^${RUST_VERSION}"; then
  rustup toolchain install "$RUST_VERSION" --profile minimal
fi
rustup default "$RUST_VERSION" >/dev/null

installed_targets="$(rustup target list --installed --toolchain "$RUST_VERSION")"
missing_targets=()
for t in "${RUST_TARGETS[@]}"; do
  if ! grep -qxF "$t" <<<"$installed_targets"; then
    missing_targets+=("$t")
  fi
done
if [[ "${#missing_targets[@]}" -gt 0 ]]; then
  rustup target add --toolchain "$RUST_VERSION" "${missing_targets[@]}"
fi

# 3. 查找 libclang 目录（rquickjs bindgen 需要）
LIBCLANG_DIR="${LIBCLANG_PATH:-}"
if [[ -z "$LIBCLANG_DIR" ]]; then
  for candidate in /usr/lib/llvm-18/lib /usr/lib/llvm-17/lib /usr/lib/llvm-19/lib /usr/lib/x86_64-linux-gnu; do
    if compgen -G "${candidate}/libclang*.so*" >/dev/null; then
      LIBCLANG_DIR="$candidate"
      break
    fi
  done
fi

# 4. 调试签名证书（若已有官方备份或本地证书则保持不变）
official_ks="/workspace/keystore-backup-2026-11-29/debug.keystore"
local_official_ks="${HOME}/.android/holyvideo-debug.keystore"
local_debug_ks="${HOME}/.android/debug.keystore"
if [[ ! -f "$official_ks" && ! -f "$local_official_ks" && ! -f "$local_debug_ks" ]]; then
  mkdir -p "${HOME}/.android"
  keytool -genkeypair \
    -keystore "$local_debug_ks" \
    -storepass android \
    -alias androiddebugkey \
    -keypass android \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10950 \
    -dname "CN=Android Debug,O=Android,C=US"
fi

# 5. 持久化环境变量到 ~/.bashrc（移除非交互提前返回保护）
touch "${HOME}/.bashrc"
sed -i '/case \$- in/,/esac/d' "${HOME}/.bashrc" 2>/dev/null || true

bash_exports=(
  "export ANDROID_HOME=\"${SDK_DIR}\""
  "export ANDROID_SDK_ROOT=\"${SDK_DIR}\""
  "export ANDROID_NDK_HOME=\"${NDK_DIR}\""
  "export ANDROID_NDK=\"${NDK_DIR}\""
  "export ANDROID_NDK_ROOT=\"${NDK_DIR}\""
  "export RUSTUP_HOME=\"${RUSTUP_HOME}\""
  "export CARGO_HOME=\"${CARGO_HOME}\""
  "export PATH=\"${CARGO_HOME}/bin:${SDK_DIR}/cmdline-tools/latest/bin:${SDK_DIR}/platform-tools:\$PATH\""
)
if [[ -n "$LIBCLANG_DIR" ]]; then
  bash_exports+=("export LIBCLANG_PATH=\"${LIBCLANG_DIR}\"")
fi
for line in "${bash_exports[@]}"; do
  grep -qxF "$line" "${HOME}/.bashrc" || echo "$line" >> "${HOME}/.bashrc"
done

# 6. Gradle 默认配置（HTTP 重试、镜像规避 429、测试堆 2g 防止 Robolectric OOM）
mkdir -p "${HOME}/.gradle/init.d"
if [[ ! -f "${HOME}/.gradle/gradle.properties" ]]; then
  cat > "${HOME}/.gradle/gradle.properties" <<'EOF'
org.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=768m -XX:+HeapDumpOnOutOfMemoryError -Dfile.encoding=UTF-8
org.gradle.vfs.watch=false
systemProp.org.gradle.internal.http.connectionTimeout=120000
systemProp.org.gradle.internal.http.socketTimeout=120000
systemProp.org.gradle.internal.repository.max.tentatives=8
systemProp.org.gradle.internal.repository.initial.backoff=2000
EOF
fi

if [[ ! -f "${HOME}/.gradle/init.d/maven-central-mirror.gradle" ]]; then
  cat > "${HOME}/.gradle/init.d/maven-central-mirror.gradle" <<'EOF'
def gcsMavenCentral = 'https://maven-central.storage-download.googleapis.com/maven2/'

gradle.settingsEvaluated { settings ->
    [settings.pluginManagement.repositories, settings.dependencyResolutionManagement.repositories].each { handler ->
        handler.all { repo ->
            if (repo instanceof org.gradle.api.artifacts.repositories.MavenArtifactRepository) {
                def url = repo.url.toString()
                if (url.startsWith('https://repo.maven.apache.org/maven2') || url.startsWith('https://repo1.maven.org/maven2')) {
                    repo.setUrl(gcsMavenCentral)
                }
            }
        }
    }
}

allprojects {
    buildscript {
        repositories.all { repo ->
            if (repo instanceof org.gradle.api.artifacts.repositories.MavenArtifactRepository) {
                def url = repo.url.toString()
                if (url.startsWith('https://repo.maven.apache.org/maven2') || url.startsWith('https://repo1.maven.org/maven2')) {
                    repo.setUrl(gcsMavenCentral)
                }
            }
        }
    }
    tasks.withType(Test).configureEach {
        systemProperty 'robolectric.dependency.repo.url', gcsMavenCentral
        maxHeapSize = '2048m'
    }
}
EOF
fi

# 7. 输出就绪摘要
echo "[setup] ANDROID_HOME=${SDK_DIR}"
echo "[setup] NDK=${NDK_DIR}"
echo "[setup] LIBCLANG_PATH=${LIBCLANG_DIR:-unset}"
echo "[setup] $(java -version 2>&1 | head -n 1)"
echo "[setup] $(rustc --version)"
echo "[setup] $(python3 --version)"
