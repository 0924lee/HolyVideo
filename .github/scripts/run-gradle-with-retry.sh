#!/usr/bin/env bash
# 跑指定的 Gradle 任务。依赖下载若遇到 Maven 429，或测试进程内存不足，最多再试两次。
# 断言失败、编译错误不会重试。
# 任务运行期间大约每 30 秒打一条心跳。Gradle 一结束就停掉心跳。
# 退出码以 Gradle 为准：和 tee 共用管道时读 PIPESTATUS[0]，不要读 $?。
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

tasks_text="$*"
heartbeat_pid=""

# 心跳写到标准错误，不进 tee 保存的 Gradle 日志，避免干扰 429 / OOM 判断。
# 先停掉循环再停掉它正在 wait 的 sleep，这样结束后不会再打出「仍在运行」。
stop_heartbeat() {
  local pid="${heartbeat_pid:-}"
  heartbeat_pid=""
  if [[ -z "$pid" ]]; then
    return 0
  fi
  if ! kill -0 "$pid" 2>/dev/null; then
    return 0
  fi
  local child
  local children=()
  while read -r child; do
    child="${child//[[:space:]]/}"
    if [[ -n "$child" ]]; then
      children+=("$child")
    fi
  done < <(ps -o pid= --ppid "$pid" 2>/dev/null || true)
  kill -TERM "$pid" 2>/dev/null || true
  local c
  for c in "${children[@]}"; do
    kill -TERM "$c" 2>/dev/null || true
  done
  wait "$pid" 2>/dev/null || true
  return 0
}

start_heartbeat() {
  local attempt="$1"
  local started
  started="$(date +%s)"
  stop_heartbeat
  # 子进程会继承 EXIT trap。清掉，避免心跳自己退出时再进来停一次。
  (
    trap - EXIT
    trap 'exit 0' TERM INT
    while true; do
      sleep 30 &
      sleep_pid=$!
      if ! wait "$sleep_pid"; then
        exit 0
      fi
      now="$(date +%s)"
      elapsed="$((now - started))"
      printf '[ci-heartbeat] %s（%s）第 %s 次仍在运行，已用时 %d 分 %d 秒\n' \
        "$label" "$tasks_text" "$attempt" "$((elapsed / 60))" "$((elapsed % 60))" >&2
    done
  ) &
  heartbeat_pid=$!
}

trap 'stop_heartbeat' EXIT

# 命令行 -D 优先于仓库 gradle.properties。守护进程保持 2g 并限制 Metaspace 512m，
# 与 android.yml 的 CI 参数保持一致；测试进程的 2g 由 android-ci.init.gradle 单独设置。
# 不要把 -Djava.awt.headless 放进这段值：Gradle 会把它从守护进程参数里拆掉。
jvmargs="-Xmx2g -XX:MaxMetaspaceSize=512m -XX:+HeapDumpOnOutOfMemoryError -Dfile.encoding=UTF-8"

# 与 android.yml 一致：命令行强制单 worker、关闭并行，
# 降低 8 GB runner 上 R8 等阶段的并行峰值内存。

for attempt in 1 2 3; do
  log="${RUNNER_TEMP:-/tmp}/android-ci-${label}-${attempt}.log"
  start_heartbeat "$attempt"
  set +e
  ./gradlew "$@" \
    --stacktrace \
    --init-script "$init_script" \
    "-Dorg.gradle.jvmargs=${jvmargs}" \
    "-Dorg.gradle.workers.max=1" \
    "-Dorg.gradle.parallel=false" \
    2>&1 | tee "$log"
  code="${PIPESTATUS[0]}"
  set -e
  stop_heartbeat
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
