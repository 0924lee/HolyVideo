#!/usr/bin/env python3
# 手动 Android CI 的临时版本覆盖，以及 ci-metadata.json。
#
# apply：读出仓库里的 versionName / versionCode。两个输入都空则不改文件。
#        两个都填写则只改 runner 工作区里钉住当前版本的位置，并写出
#        version-override.diff。只填一个，或格式不对，直接失败。
#        docs/CHANGELOG.md 保留仓库原文，历史条目不改写。
# metadata：把这次运行的版本和步骤结果写成 ci-metadata.json。
#
# 这些改动不提交回仓库。

from __future__ import annotations

import json
import os
import re
import subprocess
import sys
from pathlib import Path

GRADLE = "app/build.gradle.kts"
TELEGRAM = "app/src/main/java/com/holyvideo/app/telegram/TelegramClient.kt"
COMPOSE_TEST = "app/src/test/java/com/holyvideo/app/ui/ComposeHostTest.kt"
LAUNCHER_TEST = "app/src/test/java/com/holyvideo/app/ui/LauncherIconTest.kt"
UPDATE_SHEET_TEST = "app/src/test/java/com/holyvideo/app/ui/UpdateSheetThemeTest.kt"
README = "README.md"

PIN_FILES = (
    GRADLE,
    TELEGRAM,
    COMPOSE_TEST,
    LAUNCHER_TEST,
    UPDATE_SHEET_TEST,
    README,
)

# 这些路径会提到版本，但不是这次构建要改的版本钉。扫描剩余版本串时跳过：
# - 工作流说明和本脚本里的例子，避免「例如 1.2.3」在仓库版本刚好变成这个号时被当成漏改。
# - docs/CHANGELOG.md。同一份文件里既有当前版本，也有每一条历史记录。
#   整份替换会改写历史条目，所以覆盖时不动这个文件。
SKIP_SCAN = {
    ".github/scripts/ci-version.py",
    ".github/workflows/android.yml",
    "docs/CHANGELOG.md",
}

# 建议的发布版本串：数字分段，后面可以接字母、数字、点、下划线或连字符。
VERSION_NAME_RE = re.compile(r"^[0-9]+(\.[0-9]+)*([a-zA-Z0-9._-]*)?$")
# Android 的 versionCode 是 32 位正整数。前导零在 Kotlin 里不是合法字面量。
VERSION_CODE_MAX = 2147483647

NOTE = (
    "CI APK uses runner default debug cert. "
    "Not for OTA or overlaying the installed delivery build."
)
METADATA_KEYS = (
    "schemaVersion",
    "sourceRepo",
    "gitRef",
    "gitSha",
    "workflow",
    "workflowRunId",
    "workflowRunUrl",
    "runTests",
    "assembleApk",
    "testOutcome",
    "assembleOutcome",
    "variant",
    "versionName",
    "versionCode",
    "sourceVersionName",
    "sourceVersionCode",
    "versionOverridden",
    "ciApkArtifact",
    "testReportArtifact",
    "ciApkIsDelivery",
    "note",
)
OUTCOMES = ("success", "failure", "skipped")


def die(message: str) -> None:
    print(f"::error::{message}", file=sys.stderr)
    raise SystemExit(1)


def repo_root() -> Path:
    override = os.environ.get("HV_REPO_ROOT", "").strip()
    if override:
        return Path(override).resolve()
    return Path(__file__).resolve().parents[2]


def runner_temp() -> Path:
    raw = os.environ.get("RUNNER_TEMP", "").strip()
    if raw:
        return Path(raw)
    return Path("/tmp")


def state_path() -> Path:
    return runner_temp() / "holyvideo-version-state.json"


def metadata_dir() -> Path:
    return runner_temp() / "ci-metadata"


def read_text(path: Path) -> str:
    try:
        return path.read_bytes().decode("utf-8")
    except UnicodeDecodeError:
        die(f"{path} 不是 UTF-8 文本。")
    raise AssertionError


def git(root: Path, *args: str, check: bool = True) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["git", "--no-pager", "-c", "core.autocrlf=false", "-c", "core.quotepath=false", *args],
        cwd=root,
        check=check,
        text=True,
        capture_output=True,
    )


def name_pattern(value: str) -> re.Pattern[str]:
    return re.compile(r"(?<![A-Za-z0-9.])" + re.escape(value) + r"(?![A-Za-z0-9.])")


def code_pattern(value: str) -> re.Pattern[str]:
    return re.compile(
        r"(?<![A-Za-z0-9_])versionCode(\s*=\s*|\s+)" + re.escape(value) + r"(?!\d)"
    )


def replace_name_tokens(text: str, old: str, new: str) -> tuple[str, int]:
    count = 0

    def repl(_match: re.Match[str]) -> str:
        nonlocal count
        count += 1
        return new

    return name_pattern(old).sub(repl, text), count


def replace_version_codes(text: str, old: str, new: str) -> tuple[str, int]:
    count = 0

    def repl(match: re.Match[str]) -> str:
        nonlocal count
        count += 1
        return "versionCode" + match.group(1) + new

    return code_pattern(old).sub(repl, text), count


def require_count(count: int, expected: int, description: str, exact: bool) -> None:
    if exact and count != expected:
        die(f"{description}：需要恰好 {expected} 处，实际 {count} 处。")
    if not exact and count < expected:
        die(f"{description}：需要至少 {expected} 处，实际 {count} 处。")


def classify_inputs(name: str, code: str) -> tuple[str, int] | None:
    """返回要覆盖的版本。两个都空则返回 None。"""
    if name == "" and code == "":
        return None
    if name == "" or code == "":
        die(
            "version_name 和 version_code 必须成对提供。"
            "两个都留空表示按仓库现状构建；两个都填写才会覆盖。"
            f"当前 version_name={name!r}，version_code={code!r}。"
        )
    if VERSION_NAME_RE.fullmatch(name) is None:
        die(
            f"version_name 不是合理的发布版本串：{name!r}。"
            "需要由数字分段组成，例如 1.2.3，后缀只能是字母、数字、点、下划线或连字符。"
        )
    if re.fullmatch(r"[1-9][0-9]*", code) is None:
        die(f"version_code 必须是正整数，不能是 0、负数或带前导零：{code!r}。")
    value = int(code)
    if value > VERSION_CODE_MAX:
        die(f"version_code 超过 Android 整型上限 {VERSION_CODE_MAX}：{code}。")
    return name, value


def parse_gradle(text: str) -> tuple[str, str]:
    names = re.findall(r'(?m)^[ \t]*versionName = "([^"]+)"[ \t]*$', text)
    codes = re.findall(r"(?m)^[ \t]*versionCode = ([0-9]+)[ \t]*$", text)
    if len(names) != 1 or len(codes) != 1:
        die(
            "无法从 app/build.gradle.kts 读出唯一的 versionName / versionCode："
            f"versionName {len(names)} 处，versionCode {len(codes)} 处。"
        )
    return names[0], codes[0]


def replace_gradle(text: str, old_name: str, new_name: str, old_code: str, new_code: str) -> str:
    name_re = re.compile(
        r'(?m)^([ \t]*versionName = ")' + re.escape(old_name) + r'("[ \t]*)$'
    )
    code_re = re.compile(
        r"(?m)^([ \t]*versionCode = )" + re.escape(old_code) + r"([ \t]*)$"
    )

    def name_repl(match: re.Match[str]) -> str:
        return f"{match.group(1)}{new_name}{match.group(2)}"

    def code_repl(match: re.Match[str]) -> str:
        return f"{match.group(1)}{new_code}{match.group(2)}"

    updated, name_count = name_re.subn(name_repl, text)
    updated, code_count = code_re.subn(code_repl, updated)
    require_count(name_count, 1, "app/build.gradle.kts 的 versionName 赋值", exact=True)
    require_count(code_count, 1, "app/build.gradle.kts 的 versionCode 赋值", exact=True)
    return updated


def find_tdlib_call(text: str) -> tuple[int, int]:
    marker = "TdApi.SetTdlibParameters("
    starts = []
    cursor = 0
    while True:
        found = text.find(marker, cursor)
        if found < 0:
            break
        starts.append(found)
        cursor = found + len(marker)
    if len(starts) != 1:
        die(f"TelegramClient.kt 里的 SetTdlibParameters 调用有 {len(starts)} 处，需要恰好 1 处。")
    open_index = starts[0] + len(marker) - 1
    depth = 0
    index = open_index
    while index < len(text):
        char = text[index]
        if char == '"':
            index += 1
            while index < len(text) and text[index] != '"':
                if text[index] == "\\":
                    index += 2
                    continue
                index += 1
            index += 1
            continue
        if char == "(":
            depth += 1
        elif char == ")":
            depth -= 1
            if depth == 0:
                return starts[0], index + 1
        index += 1
    die("TelegramClient.kt 里的 SetTdlibParameters 括号不配对。")
    return starts[0], len(text)


def replace_application_version(text: str, old: str, new: str) -> str:
    call_start, call_end = find_tdlib_call(text)
    tokens = list(name_pattern(old).finditer(text))
    require_count(len(tokens), 1, "TelegramClient.kt 里的 applicationVersion", exact=True)
    token = tokens[0]
    if token.start() < call_start or token.end() > call_end:
        die("TelegramClient.kt 里的版本串不在 SetTdlibParameters 调用中。")
    if text[token.start() - 1] != '"' or text[token.end()] != '"':
        die("TelegramClient.kt 的 applicationVersion 不是独立的双引号字符串。")
    return text[: token.start()] + new + text[token.end() :]


def ensure_clean(root: Path, paths: tuple[str, ...]) -> None:
    proc = git(root, "status", "--porcelain", "--", *paths, check=False)
    dirty = [line for line in proc.stdout.splitlines() if line.strip()]
    if dirty:
        die(
            "这些文件相对 HEAD 已有改动，拒绝覆盖，以免 version-override.diff 混进别的修改：\n"
            + "\n".join(dirty)
        )


def scan_leftovers(root: Path, old_name: str, new_name: str, old_code: str, new_code: str) -> None:
    """名字或版本号确实变了时，确认工作区里不再留着仓库原始版本。"""
    check_name = new_name != old_name
    check_code = new_code != old_code
    if not check_name and not check_code:
        return
    name_re = name_pattern(old_name)
    code_re = code_pattern(old_code)
    new_re = name_pattern(new_name)
    listed = git(root, "ls-files", "-z").stdout
    problems: list[str] = []
    for rel in listed.split("\0"):
        if not rel or rel in SKIP_SCAN:
            continue
        path = root / rel
        if not path.is_file():
            continue
        data = path.read_bytes()
        if b"\0" in data:
            continue
        try:
            text = data.decode("utf-8")
        except UnicodeDecodeError:
            continue
        # 新版本名可能把旧版本名当成前缀（例如 1.2.3 覆盖成 1.2.3-rc1）。
        # 先把新版本名涂掉，再找旧版本名。
        masked = new_re.sub(lambda match: " " * len(match.group(0)), text)
        original_lines = text.splitlines()
        for line_no, line in enumerate(masked.splitlines(), 1):
            name_hit = check_name and name_re.search(line) is not None
            code_hit = check_code and code_re.search(line) is not None
            if name_hit or code_hit:
                shown = original_lines[line_no - 1].strip()
                problems.append(f"{rel}:{line_no}: {shown}")
    if problems:
        preview = "\n".join(problems[:40])
        die("覆盖后这些位置仍钉着仓库原始版本，脚本没有改到：\n" + preview)


def write_diff(root: Path, dest: Path) -> bool:
    proc = subprocess.run(
        [
            "git",
            "--no-pager",
            "-c",
            "core.autocrlf=false",
            "-c",
            "core.quotepath=false",
            "diff",
            "--no-color",
            "--binary",
            "HEAD",
            "--",
            *PIN_FILES,
        ],
        cwd=root,
        check=True,
        stdout=subprocess.PIPE,
    )
    diff = proc.stdout
    if not diff.strip():
        if dest.exists():
            dest.unlink()
        return False
    if not diff.endswith(b"\n"):
        diff += b"\n"
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_bytes(diff)
    check = subprocess.run(
        ["git", "apply", "--reverse", "--check", "--whitespace=nowarn", str(dest)],
        cwd=root,
        capture_output=True,
        text=True,
    )
    if check.returncode != 0:
        detail = (check.stderr or check.stdout or "").strip()
        die(f"version-override.diff 无法反向贴回当前工作区：\n{detail}")
    return True


def write_state(
    source_name: str,
    source_code: int,
    version_name: str,
    version_code: int,
    overridden: bool,
) -> None:
    payload = {
        "sourceVersionName": source_name,
        "sourceVersionCode": source_code,
        "versionName": version_name,
        "versionCode": version_code,
        "versionOverridden": overridden,
    }
    path = state_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def append_summary(text: str) -> None:
    path = os.environ.get("GITHUB_STEP_SUMMARY", "").strip()
    if not path:
        return
    with open(path, "a", encoding="utf-8") as handle:
        handle.write(text)
        if not text.endswith("\n"):
            handle.write("\n")


def summary_for(source_name: str, source_code: int, version_name: str, version_code: int, overridden: bool, diff_written: bool) -> str:
    cert = "本次 APK 仍由 runner 默认调试证书签名，不是交付包。\n"
    if not overridden:
        return (
            "## 版本覆盖\n\n"
            f"未覆盖版本。按仓库现状构建：{source_name}（versionCode {source_code}）。\n\n"
            f"{cert}"
        )
    lines = [
        "## 版本覆盖",
        "",
        "已在 runner 上临时覆盖版本。这些改动不会提交回仓库。",
        f"- 仓库原始版本：{source_name}（versionCode {source_code}）",
        f"- 本次构建版本：{version_name}（versionCode {version_code}）",
    ]
    if diff_written:
        lines.append("- 文本差异在 ci-metadata 产物的 version-override.diff，可按同一提交复现。")
    elif version_name == source_name and version_code == source_code:
        lines.append("- 请求的版本与仓库现状相同，工作区没有文本差异。")
    lines.extend(["", cert])
    return "\n".join(lines)


def patch_known_file(rel: str, text: str, old_name: str, new_name: str, old_code: str, new_code: str) -> str:
    if rel == GRADLE:
        return replace_gradle(text, old_name, new_name, old_code, new_code)
    if rel == TELEGRAM:
        return replace_application_version(text, old_name, new_name)
    updated, name_count = replace_name_tokens(text, old_name, new_name)
    updated, code_count = replace_version_codes(updated, old_code, new_code)
    if rel in (COMPOSE_TEST, LAUNCHER_TEST):
        require_count(name_count, 1, f"{rel} 里的版本名", exact=False)
        require_count(code_count, 1, f"{rel} 里的 versionCode", exact=False)
    elif rel == UPDATE_SHEET_TEST:
        require_count(name_count, 1, f"{rel} 里的版本名", exact=False)
    elif rel == README:
        require_count(name_count, 1, "README.md 里的当前版本名", exact=False)
        require_count(code_count, 1, "README.md 里的当前 versionCode", exact=False)
    else:
        die(f"没有为 {rel} 准备覆盖规则。")
    print(f"{rel}：版本名 {name_count} 处，versionCode {code_count} 处")
    return updated


def cmd_apply() -> None:
    root = repo_root()
    requested = classify_inputs(
        os.environ.get("HV_VERSION_NAME", "").strip(),
        os.environ.get("HV_VERSION_CODE", "").strip(),
    )
    gradle_path = root / GRADLE
    if not gradle_path.is_file():
        die(f"找不到 {GRADLE}。")
    source_name, source_code_text = parse_gradle(read_text(gradle_path))
    if not re.fullmatch(r"[1-9][0-9]*", source_code_text):
        die(f"仓库里的 versionCode 不是十进制正整数：{source_code_text!r}。")
    source_code = int(source_code_text)
    print(f"仓库原始版本：{source_name}（versionCode {source_code}）")

    diff_path = metadata_dir() / "version-override.diff"
    if requested is None:
        if diff_path.exists():
            diff_path.unlink()
        write_state(source_name, source_code, source_name, source_code, False)
        append_summary(summary_for(source_name, source_code, source_name, source_code, False, False))
        print("未覆盖版本。按仓库现状构建。")
        print(f"::notice::构建版本 {source_name}（versionCode {source_code}），未覆盖")
        return

    new_name, new_code = requested
    new_code_text = str(new_code)
    print(f"覆盖为：{new_name}（versionCode {new_code}）")
    for rel in PIN_FILES:
        if not (root / rel).is_file():
            die(f"找不到版本位置 {rel}。")
    ensure_clean(root, PIN_FILES)

    originals = {rel: (root / rel).read_bytes() for rel in PIN_FILES}
    try:
        changed: list[str] = []
        for rel in PIN_FILES:
            updated = patch_known_file(
                rel,
                originals[rel].decode("utf-8"),
                source_name,
                new_name,
                source_code_text,
                new_code_text,
            )
            data = updated.encode("utf-8")
            if data != originals[rel]:
                (root / rel).write_bytes(data)
                changed.append(rel)
        scan_leftovers(root, source_name, new_name, source_code_text, new_code_text)
        diff_written = write_diff(root, diff_path)
        if (new_name != source_name or new_code_text != source_code_text) and not diff_written:
            die("版本已经改变，但相对 HEAD 没有产生 diff。")
    except BaseException:
        for rel, data in originals.items():
            (root / rel).write_bytes(data)
        raise

    if changed:
        print("已修改：")
        for rel in changed:
            print(f"- {rel}")
    else:
        print("请求的版本与仓库现状相同，工作区没有文本改动。")
    if diff_written:
        print(f"已写入 {diff_path}")
    write_state(source_name, source_code, new_name, new_code, True)
    append_summary(summary_for(source_name, source_code, new_name, new_code, True, diff_written))
    print(
        f"::notice::构建版本 {new_name}（versionCode {new_code}），"
        f"仓库原始版本 {source_name}（versionCode {source_code}）"
    )


def parse_bool(raw: str, label: str) -> bool:
    value = raw.strip().lower()
    if value == "true":
        return True
    if value == "false":
        return False
    die(f"{label} 必须是 true 或 false，实际是 {raw!r}。")
    return False


def parse_outcome(raw: str, label: str) -> str:
    value = raw.strip()
    if value in OUTCOMES:
        return value
    # 约定只接受三种结果。取消没有对应枚举，记成 failure，产物才能被解析。
    if value == "cancelled":
        print(f"::warning::{label} 的结果是 cancelled，按 failure 写入 ci-metadata。", file=sys.stderr)
        return "failure"
    if value == "":
        print(f"::warning::{label} 没有结果，按 skipped 写入 ci-metadata。", file=sys.stderr)
        return "skipped"
    die(f"{label} 必须是 success、failure 或 skipped，实际是 {value!r}。")
    return "failure"


def load_state() -> dict[str, object]:
    path = state_path()
    if not path.is_file():
        die(f"找不到版本状态 {path}。需要先成功执行 apply。")
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        die(f"版本状态不是 JSON：{exc}。")
    if not isinstance(data, dict):
        die("版本状态的 JSON 必须是对象。")
    return data


def require_state_str(data: dict[str, object], key: str) -> str:
    value = data.get(key)
    if not isinstance(value, str) or value == "":
        die(f"版本状态缺少字符串 {key}。")
    return value


def require_state_int(data: dict[str, object], key: str) -> int:
    value = data.get(key)
    if type(value) is not int:
        die(f"版本状态里的 {key} 必须是整数。")
    return value


def require_state_bool(data: dict[str, object], key: str) -> bool:
    value = data.get(key)
    if type(value) is not bool:
        die(f"版本状态里的 {key} 必须是布尔值。")
    return value


def build_metadata() -> dict[str, object]:
    state = load_state()
    source_name = require_state_str(state, "sourceVersionName")
    version_name = require_state_str(state, "versionName")
    source_code = require_state_int(state, "sourceVersionCode")
    version_code = require_state_int(state, "versionCode")
    overridden = require_state_bool(state, "versionOverridden")
    if not overridden and (version_name != source_name or version_code != source_code):
        die("未覆盖时，构建版本必须与仓库原始版本相同。")

    sha = os.environ.get("HV_GIT_SHA", os.environ.get("GITHUB_SHA", "")).strip()
    if re.fullmatch(r"[0-9a-fA-F]{40}", sha) is None:
        die(f"gitSha 必须是 40 位十六进制，实际是 {sha!r}。")
    ref = os.environ.get("HV_GIT_REF", os.environ.get("GITHUB_REF_NAME", "")).strip()
    if ref == "":
        die("gitRef 为空。")
    raw_id = os.environ.get("HV_RUN_ID", os.environ.get("GITHUB_RUN_ID", "")).strip()
    if re.fullmatch(r"0|[1-9][0-9]*", raw_id) is None:
        die(f"workflowRunId 必须是非负整数，实际是 {raw_id!r}。")
    run_id = int(raw_id)
    url = os.environ.get("HV_RUN_URL", "").strip()
    if url == "":
        server = os.environ.get("GITHUB_SERVER_URL", "https://github.com").rstrip("/")
        repository = os.environ.get("GITHUB_REPOSITORY", "0924lee/HolyVideo").strip("/")
        url = f"{server}/{repository}/actions/runs/{run_id}"

    payload: dict[str, object] = {
        "schemaVersion": 1,
        "sourceRepo": "0924lee/HolyVideo",
        "gitRef": ref,
        "gitSha": sha.lower(),
        "workflow": "android.yml",
        "workflowRunId": run_id,
        "workflowRunUrl": url,
        "runTests": parse_bool(os.environ.get("HV_RUN_TESTS", ""), "runTests"),
        "assembleApk": parse_bool(os.environ.get("HV_ASSEMBLE_APK", ""), "assembleApk"),
        "testOutcome": parse_outcome(os.environ.get("HV_TEST_OUTCOME", ""), "testOutcome"),
        "assembleOutcome": parse_outcome(os.environ.get("HV_ASSEMBLE_OUTCOME", ""), "assembleOutcome"),
        "variant": "nodebug",
        "versionName": version_name,
        "versionCode": version_code,
        "sourceVersionName": source_name,
        "sourceVersionCode": source_code,
        "versionOverridden": overridden,
        "ciApkArtifact": "nodebug-apk",
        "testReportArtifact": "debug-unit-test-reports",
        "ciApkIsDelivery": False,
        "note": NOTE,
    }
    if tuple(payload) != METADATA_KEYS:
        die("ci-metadata.json 的字段与约定不一致。")
    return payload


def cmd_metadata() -> None:
    payload = build_metadata()
    dest = metadata_dir() / "ci-metadata.json"
    dest.parent.mkdir(parents=True, exist_ok=True)
    encoded = json.dumps(payload, ensure_ascii=False, indent=2) + "\n"
    dest.write_bytes(encoded.encode("utf-8"))
    print(f"已写入 {dest}")


def main(argv: list[str]) -> None:
    if len(argv) != 2 or argv[1] not in {"apply", "metadata"}:
        die("用法：python3 .github/scripts/ci-version.py apply|metadata")
    if argv[1] == "apply":
        cmd_apply()
    else:
        cmd_metadata()


if __name__ == "__main__":
    main(sys.argv)
