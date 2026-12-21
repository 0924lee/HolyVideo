#!/usr/bin/env bash
# Xcode 构建阶段脚本：嵌入 flutter build ios-framework 生成的额外传递框架
# （例如 flutter_inappwebview_ios 依赖的 swift-collections 子框架）。
# 已知的 Flutter/App/插件/native assets 框架由 XcodeGen 的 dependencies 负责链接与嵌入；
# 此脚本只拷贝 Release/extra-frameworks.txt 中列出的额外框架，避免遗漏导致 dyld 启动崩溃。
set -euo pipefail

RELEASE_DIR="${SRCROOT}/Frameworks/LeePark/Release"
LIST_FILE="${RELEASE_DIR}/extra-frameworks.txt"
if [[ ! -f "$LIST_FILE" ]]; then
  exit 0
fi

DEST_DIR="${TARGET_BUILD_DIR}/${FRAMEWORKS_FOLDER_PATH}"
mkdir -p "$DEST_DIR"

is_simulator=0
if [[ "${PLATFORM_NAME:-}" == "iphonesimulator" ]]; then
  is_simulator=1
fi

while IFS= read -r framework_name; do
  [[ -z "$framework_name" ]] && continue
  xcf="${RELEASE_DIR}/${framework_name}.xcframework"
  if [[ ! -d "$xcf" ]]; then
    echo "error: 缺少额外 LeePark 框架：${xcf}" >&2
    exit 1
  fi

  slice=""
  for candidate in "$xcf"/*; do
    [[ -d "$candidate" ]] || continue
    name="${candidate##*/}"
    [[ "$name" == ios-* ]] || continue
    if [[ $is_simulator -eq 1 ]]; then
      if [[ "$name" == *-simulator && "$name" == *arm64* ]]; then
        slice="$candidate"
        break
      fi
    else
      if [[ "$name" != *-simulator && "$name" == *arm64* ]]; then
        slice="$candidate"
        break
      fi
    fi
  done
  if [[ -z "$slice" ]]; then
    echo "error: ${framework_name}.xcframework 没有匹配 ${PLATFORM_NAME:-unknown} arm64 的 slice" >&2
    exit 1
  fi

  framework_src=""
  for entry in "$slice"/*.framework; do
    if [[ -d "$entry" ]]; then
      framework_src="$entry"
      break
    fi
  done
  if [[ -z "$framework_src" ]]; then
    echo "error: ${slice} 下没有 .framework" >&2
    exit 1
  fi

  framework_base="${framework_src##*/}"
  if [[ -d "${DEST_DIR}/${framework_base}" ]]; then
    echo "额外 LeePark 框架已由 Xcode 嵌入，跳过：${framework_base}"
    continue
  fi
  ditto "$framework_src" "${DEST_DIR}/${framework_base}"
  echo "已嵌入额外 LeePark 框架：${framework_base}"
done < "$LIST_FILE"
