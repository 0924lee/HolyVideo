#!/usr/bin/env bash
# 跑指定的 Gradle 任务。依赖下载若遇到 Maven 429，或测试进程内存不足，最多再试两次。
# 断言失败、编译错误不会重试。
set -euo pipefail

label="${1:?需要一个日志标签}"
shift
if [[ "$#" -lt 1 ]]; then
  echo "::error::没有 Gradle 任务" >&2
  exit 1
fi

root="$(cd "$(dirname "$0")/../.." && pwd)"
init_script="${root}/.github/android-ci.init.gradle"
cd "$root"

if [[ ! -f "$init_script" ]]; then
  echo "::error::找不到 ${init_script}" >&2
  exit 1
fi

# 命令行 -D 优先于仓库 gradle.properties。守护进程保持 2g，
# 测试进程的 2g 由 android-ci.init.gradle 单独设置。
# 不要把 -Djava.awt.headless 放进这段值：Gradle 会把它从守护进程参数里拆掉。
jvmargs="-Xmx2g -XX:+HeapDumpOnOutOfMemoryError -Dfile.encoding=UTF-8"

for attempt in 1 2 3; do
  log="${RUNNER_TEMP:-/tmp}/android-ci-${label}-${attempt}.log"
  set +e
  ./gradlew "$@" \
    --stacktrace \
    --init-script "$init_script" \
    "-Dorg.gradle.jvmargs=${jvmargs}" \
    "-Dorg.gradle.workers.max=2" \
    2>&1 | tee "$log"
  code="${PIPESTATUS[0]}"
  set -e
  if [[ "$code" -eq 0 ]]; then
    exit 0
  fi
  if [[ "$attempt" -lt 3 ]] && grep -E -q \
    'status( code)?:? 429|HTTP/1\.[01] 429| 429 Too Many Requests|OutOfMemoryError|Java heap space|Metaspace' \
    "$log"; then
    wait_seconds="$((attempt * 30))"
    echo "::warning::${label} 第 ${attempt} 次失败，日志里有 Maven 429 或内存不足，${wait_seconds} 秒后重试"
    sleep "$wait_seconds"
    continue
  fi
  echo "::error::${label} 失败，退出码 ${code}" >&2
  exit "$code"
done
