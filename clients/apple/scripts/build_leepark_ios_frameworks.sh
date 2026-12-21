#!/usr/bin/env bash
# 为 leepark/ 构建 iOS add-to-app XCFrameworks：
# - Debug/：Debug 模式产物（模拟器 App.framework 必须包含 kernel_blob.bin，供模拟器/调试引擎使用）。
# - Release/：Release 模式产物（真机 App.framework 使用 AOT 二进制）。
#
# 设计要点：
# - 只在隔离临时副本中构建，绝不修改仓库里的 leepark/（包括 pubspec.lock）。
# - 在副本中接入 tools/ios_webview.py，给 flutter_inappwebview_ios 的
#   InAppWebView.swift / WebViewChannelDelegate.swift 打作品隔离补丁，不改 Pub 缓存。
# - 产物写入 clients/apple/Frameworks/LeePark/{Debug,Release}/（被 clients/apple/.gitignore 忽略），
#   并把 flutter build ios-framework 自动收集的额外传递框架分别写入各目录的
#   extra-frameworks.txt，供宿主构建阶段嵌入。
#
# 运行要求：macOS + Xcode + CocoaPods + Python 3 + Flutter 3.50.x（Dart >= 3.14.0）。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
APPLE_DIR="$(cd "$SCRIPT_DIR/.." && pwd -P)"
REPO_ROOT="$(cd "$APPLE_DIR/../.." && pwd -P)"
LEEPARK_SRC="$REPO_ROOT/leepark"
FLUTTER_BIN="${FLUTTER:-flutter}"
OUTPUT_DIR="${LEEPARK_IOS_FRAMEWORKS_OUT:-$APPLE_DIR/Frameworks/LeePark}"
DEBUG_DIR="$OUTPUT_DIR/Debug"
RELEASE_DIR="$OUTPUT_DIR/Release"
KEEP_WORKDIR="${KEEP_LEEPARK_IOS_WORKDIR:-0}"

if [[ "$(uname -s)" != "Darwin" ]]; then
  echo "错误：flutter build ios-framework 仅支持在 macOS 上执行。" >&2
  exit 1
fi

for required in "$FLUTTER_BIN" pod python3; do
  if ! command -v "$required" >/dev/null 2>&1; then
    echo "错误：找不到必需工具：$required" >&2
    exit 1
  fi
done

echo "=== 工具链版本 ==="
"$FLUTTER_BIN" --version
pod --version
python3 --version

WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/leepark-ios-frameworks.XXXXXX")"
cleanup() {
  if [[ "$KEEP_WORKDIR" == "1" ]]; then
    echo "保留 LeePark iOS 构建副本：$WORK_DIR"
  else
    rm -rf "$WORK_DIR"
  fi
}
trap cleanup EXIT

COPY_DIR="$WORK_DIR/leepark"
mkdir -p "$COPY_DIR"
for item in pubspec.yaml pubspec.lock lib assets shaders tools/ios_webview.py; do
  src="$LEEPARK_SRC/$item"
  if [[ ! -e "$src" ]]; then
    echo "错误：缺少 leepark/$item" >&2
    exit 1
  fi
  mkdir -p "$COPY_DIR/$(dirname "$item")"
  cp -R "$src" "$COPY_DIR/$item"
done

cd "$COPY_DIR"
echo "=== flutter pub get（隔离副本，使用已跟踪的 pubspec.lock）==="
"$FLUTTER_BIN" pub get

python3 - "$COPY_DIR" <<'PY'
"""在隔离副本中准备 .ios/Podfile：为 flutter_inappwebview_ios 接入 ios_webview.py 补丁。"""
from pathlib import Path
import json
import shutil
import sys

copy_dir = Path(sys.argv[1]).resolve()
deps_path = copy_dir / '.flutter-plugins-dependencies'
deps = json.loads(deps_path.read_text(encoding='utf-8'))

spm = deps.get('swift_package_manager_enabled', {}).get('ios')
if spm:
    raise SystemExit('iOS 仍启用 Swift Package Manager；leepark/pubspec.yaml 应禁用 SPM 以走 CocoaPods')

plugins = deps.get('plugins', {}).get('ios', [])
if not plugins:
    raise SystemExit('.flutter-plugins-dependencies 中没有 iOS 插件')

ios_dir = copy_dir / '.ios'
podfile_path = ios_dir / 'Podfile'
if not podfile_path.is_file():
    raise SystemExit(f'flutter pub get 未生成 Podfile：{podfile_path}')

# 1. 复制 flutter_inappwebview_ios 的 ios pod 目录到副本，并用 leepark/tools/ios_webview.py 打补丁。
webview = next((p for p in plugins if p['name'] == 'flutter_inappwebview_ios'), None)
if webview is None:
    raise SystemExit('未找到 flutter_inappwebview_ios 插件')
if webview.get('shared_darwin_source'):
    raise SystemExit('flutter_inappwebview_ios 目录结构与预期不一致（出现 shared_darwin_source）')
webview_source = Path(webview['path'].rstrip('/')) / 'ios'
if not webview_source.is_dir():
    raise SystemExit(f'flutter_inappwebview_ios ios 目录不存在：{webview_source}')

patched_dir = ios_dir / 'Flutter' / 'ephemeral' / 'ParkWebView' / 'flutter_inappwebview_ios'
if patched_dir.exists():
    shutil.rmtree(patched_dir)
patched_dir.parent.mkdir(parents=True, exist_ok=True)
shutil.copytree(webview_source, patched_dir)
# 原 podspec 通过 ../LICENSE 引用插件根目录的许可证文件，补齐该相对路径。
license_file = Path(webview['path'].rstrip('/')) / 'LICENSE'
if license_file.is_file():
    shutil.copy2(license_file, patched_dir.parent / 'LICENSE')

patcher_path = copy_dir / 'tools' / 'ios_webview.py'
patcher_ns = {'__name__': 'leepark_ios_webview_patch'}
exec(compile(patcher_path.read_text(encoding='utf-8'), str(patcher_path), 'exec'), patcher_ns)
patch = patcher_ns['patch']

for filename in ('InAppWebView.swift', 'WebViewChannelDelegate.swift'):
    matches = list(patched_dir.rglob(filename))
    if len(matches) != 1:
        raise SystemExit(f'在 flutter_inappwebview_ios 副本中找到 {len(matches)} 个 {filename}')
    target = matches[0]
    original = target.read_text(encoding='utf-8')
    patched = patch(filename, original)
    target.write_text(patched, encoding='utf-8')

channel_text = next(patched_dir.rglob('WebViewChannelDelegate.swift')).read_text(encoding='utf-8')
view_text = next(patched_dir.rglob('InAppWebView.swift')).read_text(encoding='utf-8')
if 'parkPrivateVideo' not in channel_text or 'parkGameProfile' not in channel_text:
    raise SystemExit('ios_webview.py 补丁未写入 WebViewChannelDelegate.swift')
if 'parkGameIdentifier' not in view_text:
    raise SystemExit('ios_webview.py 补丁未写入 InAppWebView.swift')

# 2. 生成插件 symlink 与显式 pod 声明：flutter_inappwebview_ios 指向补丁副本，其余指向原插件。
symlinks_root = ios_dir / '.symlinks'
if symlinks_root.exists():
    shutil.rmtree(symlinks_root)
plugins_link_dir = symlinks_root / 'plugins'
plugins_link_dir.mkdir(parents=True)

pod_lines = []
for plugin in plugins:
    if plugin.get('native_build', True) is False:
        continue
    name = plugin['name']
    if name == 'flutter_inappwebview_ios':
        pod_path = str(patched_dir)
    else:
        plugin_root = Path(plugin['path'].rstrip('/'))
        platform_dir = 'darwin' if plugin.get('shared_darwin_source') else 'ios'
        link = plugins_link_dir / name
        link.symlink_to(plugin_root, target_is_directory=True)
        pod_path = f'.symlinks/plugins/{name}/{platform_dir}'
    escaped = pod_path.replace("'", "'\\''")
    pod_lines.append(f"  pod '{name}', :path => '{escaped}'")

podfile = podfile_path.read_text(encoding='utf-8')
anchor = '  flutter_install_all_ios_pods File.dirname(File.realpath(__FILE__))'
if podfile.count(anchor) != 1:
    raise SystemExit('Podfile 模板已变化：未找到唯一的 flutter_install_all_ios_pods 调用行')
replacement = (
    '  flutter_install_ios_engine_pod File.dirname(File.realpath(__FILE__))\n'
    + '\n'.join(pod_lines)
)
podfile_path.write_text(podfile.replace(anchor, replacement, 1), encoding='utf-8')
print(f'已为 {len(pod_lines)} 个 iOS 插件生成 Podfile 声明，其中 flutter_inappwebview_ios 使用补丁副本。')
PY

# 确保 .ios 目录时间戳不早于 pubspec.yaml，避免 Flutter 重新生成模块壳覆盖我们的 Podfile。
touch "$COPY_DIR/.ios"

mkdir -p "$OUTPUT_DIR"
rm -rf "$DEBUG_DIR" "$RELEASE_DIR"
LOG_FILE="$OUTPUT_DIR/build-ios-framework.log"
: > "$LOG_FILE"
echo "=== flutter build ios-framework（Debug：模拟器 JIT + kernel_blob.bin）==="
if ! "$FLUTTER_BIN" build ios-framework \
  --no-codesign \
  --debug --no-profile --no-release \
  --output "$OUTPUT_DIR" 2>&1 | tee -a "$LOG_FILE"; then
  echo "错误：flutter build ios-framework（Debug）失败，完整日志：$LOG_FILE" >&2
  exit 1
fi
echo "=== flutter build ios-framework（Release：真机 AOT）==="
if ! "$FLUTTER_BIN" build ios-framework \
  --no-codesign \
  --no-debug --no-profile --release \
  --output "$OUTPUT_DIR" 2>&1 | tee -a "$LOG_FILE"; then
  echo "错误：flutter build ios-framework（Release）失败，完整日志：$LOG_FILE" >&2
  exit 1
fi

python3 - "$COPY_DIR" "$DEBUG_DIR" "$RELEASE_DIR" <<'PY'
"""校验 Debug/Release 产物完整性并生成各自的额外传递框架清单。"""
from pathlib import Path
import json
import plistlib
import sys

copy_dir = Path(sys.argv[1])
mode_dirs = {
    'Debug': Path(sys.argv[2]),
    'Release': Path(sys.argv[3]),
}

# 确认 flutter build 期间没有重新生成 .ios 模块壳导致 WebView 补丁丢失。
patched_dir = copy_dir / '.ios' / 'Flutter' / 'ephemeral' / 'ParkWebView' / 'flutter_inappwebview_ios'
if not patched_dir.is_dir():
    raise SystemExit('.ios 模块壳在构建期间被重新生成，ParkWebView 补丁副本已丢失')
podfile_text = (copy_dir / '.ios' / 'Podfile').read_text(encoding='utf-8')
if 'ParkWebView' not in podfile_text:
    raise SystemExit('.ios/Podfile 在构建期间被重新生成，flutter_inappwebview_ios 补丁路径丢失')
podfile_lock = copy_dir / '.ios' / 'Podfile.lock'
if podfile_lock.is_file() and 'ParkWebView' not in podfile_lock.read_text(encoding='utf-8'):
    raise SystemExit('Podfile.lock 未引用 ParkWebView 补丁副本，flutter_inappwebview_ios 可能未使用补丁')

deps = json.loads((copy_dir / '.flutter-plugins-dependencies').read_text(encoding='utf-8'))
native_plugins = [
    p['name'] for p in deps.get('plugins', {}).get('ios', []) if p.get('native_build', True)
]
required = list(dict.fromkeys([
    'Flutter',
    'App',
    'FlutterPluginRegistrant',
    *native_plugins,
    'objective_c',
    'sqlite3',
]))

def load_info(xcf, mode_name):
    info_path = xcf / 'Info.plist'
    if not info_path.is_file():
        raise SystemExit(f'[{mode_name}] 缺少 {xcf.name}/Info.plist：{info_path}')
    info = plistlib.loads(info_path.read_bytes())
    libraries = info.get('AvailableLibraries', [])
    print(f'[{mode_name}] {xcf.name} AvailableLibraries 摘要：')
    if not libraries:
        print('  （无）')
    for lib in libraries:
        identifier = lib.get('LibraryIdentifier', '?')
        library_path = lib.get('LibraryPath', '?')
        archs = ', '.join(lib.get('SupportedArchitectures', [])) or '?'
        variant = lib.get('SupportedPlatformVariant') or 'device'
        platform = lib.get('SupportedPlatform', '?')
        print(
            f'  - platform={platform} variant={variant} '
            f'LibraryIdentifier={identifier} LibraryPath={library_path} archs={archs}'
        )
    return info

def select_ios_slices(mode_name, name, xcf, info):
    device = None
    simulator = None
    for lib in info.get('AvailableLibraries', []):
        if lib.get('SupportedPlatform') != 'ios':
            continue
        archs = lib.get('SupportedArchitectures', [])
        variant = lib.get('SupportedPlatformVariant')
        if variant == 'simulator':
            if 'arm64' in archs:
                simulator = lib
        elif variant in (None, '', 'device') and 'arm64' in archs:
            device = lib
    if device is None:
        raise SystemExit(f'[{mode_name}] {name}.xcframework 缺少真机 arm64 slice')
    if simulator is None:
        raise SystemExit(f'[{mode_name}] {name}.xcframework 缺少模拟器 arm64 slice')
    return device, simulator

def resolve_framework_dir(xcf, lib):
    resolved = xcf / lib['LibraryIdentifier'] / lib['LibraryPath']
    return resolved if resolved.is_dir() else resolved.parent

def verify_library(mode_name, xcf, name, label, lib):
    identifier = lib.get('LibraryIdentifier', '')
    library_path = lib.get('LibraryPath', '')
    if not identifier or not library_path:
        raise SystemExit(
            f'[{mode_name}] {name}.xcframework {label} slice 的 AvailableLibraries 缺少 LibraryIdentifier/LibraryPath：{lib}'
        )
    resolved = xcf / identifier / library_path
    if resolved.is_dir():
        # .framework / .appex 是目录 bundle，LibraryPath 指向 bundle 本身，
        # 真正的 Mach-O 二进制位于 bundle 内部且通常与去掉扩展名的 bundle 同名。
        bundle_name = resolved.name
        executable_name = bundle_name
        for suffix in ('.framework', '.appex'):
            if bundle_name.endswith(suffix):
                executable_name = bundle_name[: -len(suffix)]
                break
        bundle_plist = resolved / 'Info.plist'
        if not bundle_plist.is_file() or bundle_plist.stat().st_size == 0:
            raise SystemExit(
                f'[{mode_name}] {name}.xcframework {label} bundle 缺少非空 Info.plist：{bundle_plist}'
            )
        executable = resolved / executable_name
        if not executable.is_file() or executable.stat().st_size == 0:
            raise SystemExit(
                f'[{mode_name}] {name}.xcframework {label}二进制缺失：{resolved}'
                f'（bundle 内缺少非空可执行文件 {executable_name}）'
            )
        return resolved
    if resolved.is_file():
        if resolved.stat().st_size == 0:
            raise SystemExit(f'[{mode_name}] {name}.xcframework {label}二进制为空：{resolved}')
        return resolved
    raise SystemExit(f'[{mode_name}] {name}.xcframework {label}二进制缺失：{resolved}')

for mode_name, mode_dir in mode_dirs.items():
    if not mode_dir.is_dir():
        raise SystemExit(f'未生成 {mode_name} 产物目录：{mode_dir}')

    actual = sorted(
        entry.name[: -len('.xcframework')]
        for entry in mode_dir.iterdir()
        if entry.is_dir() and entry.name.endswith('.xcframework')
    )
    missing = [name for name in required if name not in actual]
    if missing:
        raise SystemExit(
            f'[{mode_name}] 缺少必需的 XCFramework：' + ', '.join(missing)
            + '\n实际产物：' + ', '.join(actual)
        )

    infos = {}
    for name in actual:
        xcf = mode_dir / f'{name}.xcframework'
        infos[name] = load_info(xcf, mode_name)

    for name in required:
        xcf = mode_dir / f'{name}.xcframework'
        device_lib, simulator_lib = select_ios_slices(mode_name, name, xcf, infos[name])
        device = verify_library(mode_name, xcf, name, '真机', device_lib)
        simulator = verify_library(mode_name, xcf, name, '模拟器', simulator_lib)
        print(
            f'OK [{mode_name}] {name}.xcframework'
            f'（device={device.relative_to(xcf)}, simulator={simulator.relative_to(xcf)}）'
        )

    # 检查 App.xcframework 两个 iOS slice 都包含 flutter_assets/NativeAssetsManifest.json，
    # 并确认 native assets（sqlite3 / objective_c）已被收集。
    app_xcf = mode_dir / 'App.xcframework'
    device_lib, simulator_lib = select_ios_slices(mode_name, 'App', app_xcf, infos['App'])
    device_framework = resolve_framework_dir(app_xcf, device_lib)
    simulator_framework = resolve_framework_dir(app_xcf, simulator_lib)
    for kind, framework_dir in (('device', device_framework), ('simulator', simulator_framework)):
        manifest = framework_dir / 'flutter_assets' / 'NativeAssetsManifest.json'
        if not manifest.is_file():
            raise SystemExit(
                f'[{mode_name}] App.xcframework {kind} slice 缺少 NativeAssetsManifest.json：{manifest}'
            )
        text = manifest.read_text(encoding='utf-8')
        for asset in ('sqlite3', 'objective_c'):
            if asset not in text:
                raise SystemExit(
                    f'[{mode_name}] App.xcframework {kind} slice 的 NativeAssetsManifest.json 缺少 {asset}'
                )
    print(f'OK [{mode_name}] App.xcframework 两个 slice 均包含 sqlite3 / objective_c native assets 清单')

    if mode_name == 'Debug':
        kernel_blob = simulator_framework / 'flutter_assets' / 'kernel_blob.bin'
        if not kernel_blob.is_file() or kernel_blob.stat().st_size == 0:
            raise SystemExit(
                f'Debug 模拟器 App.framework 缺少非空 flutter_assets/kernel_blob.bin：{kernel_blob}'
            )
        print(
            'OK Debug 模拟器 App.framework 含非空 kernel_blob.bin'
            f'（{kernel_blob.stat().st_size} 字节）'
        )
    else:
        flutter_assets = device_framework / 'flutter_assets'
        aot_binary = device_framework / 'App'
        if not flutter_assets.is_dir():
            raise SystemExit(f'Release 真机 App.framework 缺少 flutter_assets 目录：{flutter_assets}')
        if not aot_binary.is_file() or aot_binary.stat().st_size == 0:
            raise SystemExit(f'Release 真机 App.framework 缺少非空 AOT 二进制：{aot_binary}')
        print(
            'OK Release 真机 App.framework 含 flutter_assets 与非空 AOT 二进制'
            f'（{aot_binary.stat().st_size} 字节，不要求 kernel_blob.bin）'
        )

    extras = [name for name in actual if name not in set(required)]
    extra_file = mode_dir / 'extra-frameworks.txt'
    extra_file.write_text('\n'.join(extras) + ('\n' if extras else ''), encoding='utf-8')
    print(f'[{mode_name}] 必需框架：' + ', '.join(required))
    print(f'[{mode_name}] 额外传递框架：' + (', '.join(extras) if extras else '（无）'))
PY

python3 - "$DEBUG_DIR" "$RELEASE_DIR" <<'PY'
"""仅清理 Debug/Release 中 native assets 冲突框架的 dSYM、DebugSymbolsPath 与旧签名。

Flutter 3.50.2 的 produceXCFramework 会把共享 native_assets 目录下的全部 dSYM
复制进 objective_c.xcframework 与 sqlite3.xcframework，导致宿主 ProcessXCFramework
重复产出同名 dSYM。这里只处理这两个冲突框架，不改动任何其它 XCFramework 的
Info.plist、内部文件或代码签名。
"""
from pathlib import Path
import hashlib
import plistlib
import shutil
import sys

target_names = ('objective_c', 'sqlite3')

def sha256_file(path):
    digest = hashlib.sha256()
    with path.open('rb') as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b''):
            digest.update(chunk)
    return digest.hexdigest()

def tree_snapshot(root):
    snapshot = {}
    for path in sorted(root.rglob('*')):
        rel = path.relative_to(root).as_posix()
        if path.is_symlink():
            snapshot[rel] = ('symlink', str(path.readlink()))
        elif path.is_dir():
            snapshot[rel] = ('dir', '')
        elif path.is_file():
            snapshot[rel] = ('file', sha256_file(path))
    return snapshot

def is_dsym_entry(path):
    name = path.name
    return name.endswith('.dSYM') or name == 'dSYMs' or name.endswith('.dSYMs')

def strip_debug_symbols_path(node):
    changed = False
    if isinstance(node, dict):
        if 'DebugSymbolsPath' in node:
            del node['DebugSymbolsPath']
            changed = True
        for value in list(node.values()):
            changed = strip_debug_symbols_path(value) or changed
    elif isinstance(node, list):
        for item in node:
            changed = strip_debug_symbols_path(item) or changed
    return changed

def has_debug_symbols_path(node):
    if isinstance(node, dict):
        return 'DebugSymbolsPath' in node or any(has_debug_symbols_path(v) for v in node.values())
    if isinstance(node, list):
        return any(has_debug_symbols_path(v) for v in node)
    return False

def remove_path(path):
    if path.is_dir() and not path.is_symlink():
        shutil.rmtree(path)
    else:
        path.unlink()

def clean_directory(raw_dir):
    release_dir = Path(raw_dir).resolve()
    label = release_dir.name or str(release_dir)
    if not release_dir.is_dir():
        raise SystemExit(f'[{label}] 清理失败：目录不存在：{release_dir}')

    all_names = sorted(
        entry.name[: -len('.xcframework')]
        for entry in release_dir.iterdir()
        if entry.is_dir() and entry.name.endswith('.xcframework')
    )
    missing_targets = [name for name in target_names if name not in all_names]
    if missing_targets:
        raise SystemExit(f'[{label}] 清理失败：缺少目标 XCFramework：' + ', '.join(missing_targets))

    target_paths = {name: release_dir / f'{name}.xcframework' for name in target_names}
    protected_paths = {
        name: release_dir / f'{name}.xcframework'
        for name in all_names
        if name not in target_paths
    }
    missing_protected = [name for name in ('Flutter', 'App') if name not in protected_paths]
    if missing_protected:
        raise SystemExit(
            f'[{label}] 清理失败：缺少受保护 XCFramework：' + ', '.join(missing_protected)
        )

    def protected_state():
        state = {}
        for name, xcf in protected_paths.items():
            info_path = xcf / 'Info.plist'
            if not info_path.is_file():
                raise SystemExit(
                    f'[{label}] 清理失败：受保护框架 {name}.xcframework 缺少 Info.plist：{info_path}'
                )
            state[name] = {
                'info_sha256': sha256_file(info_path),
                'tree': tree_snapshot(xcf),
            }
        return state

    # 清理前记录 Flutter / App 以及其余非目标 XCFramework 的 Info.plist 哈希与目录树快照。
    before = protected_state()

    removed_dsyms = []
    cleaned_plists = []
    removed_code_signatures = []

    for name in target_names:
        xcf = target_paths[name]
        if not xcf.is_dir():
            raise SystemExit(f'[{label}] 清理失败：{name}.xcframework 不是目录：{xcf}')

        # 先按层级从深到浅删除目标 XCFramework 内部的 .dSYM / dSYMs，避免父目录删除后继续访问失效路径。
        dsym_entries = sorted(
            (path for path in xcf.rglob('*') if is_dsym_entry(path)),
            key=lambda path: (len(path.parts), path.as_posix()),
            reverse=True,
        )
        for path in dsym_entries:
            if not path.exists() and not path.is_symlink():
                continue
            rel = path.relative_to(release_dir).as_posix()
            remove_path(path)
            removed_dsyms.append(rel)

        info_path = xcf / 'Info.plist'
        if not info_path.is_file():
            raise SystemExit(f'[{label}] 清理失败：{name}.xcframework 缺少 Info.plist：{info_path}')
        info = plistlib.loads(info_path.read_bytes())
        if strip_debug_symbols_path(info):
            info_path.write_bytes(plistlib.dumps(info, fmt=plistlib.FMT_XML, sort_keys=False))
            cleaned_plists.append(info_path.relative_to(release_dir).as_posix())

        # Info.plist 已按需改写；删除该 XCFramework 内部所有旧 _CodeSignature，
        # 避免 ProcessXCFramework 仍按旧签名校验。
        signature_entries = sorted(
            (path for path in xcf.rglob('_CodeSignature') if path.is_dir() or path.is_symlink()),
            key=lambda path: (len(path.parts), path.as_posix()),
            reverse=True,
        )
        for path in signature_entries:
            if not path.exists() and not path.is_symlink():
                continue
            rel = path.relative_to(release_dir).as_posix()
            remove_path(path)
            removed_code_signatures.append(rel)

    # 清理后断言 1：objective_c / sqlite3 无残留 dSYM、DebugSymbolsPath 与 _CodeSignature。
    leftover_dsyms = []
    dirty_plists = []
    leftover_signatures = []
    for name in target_names:
        xcf = target_paths[name]
        leftover_dsyms.extend(
            path.relative_to(release_dir).as_posix()
            for path in xcf.rglob('*')
            if is_dsym_entry(path)
        )
        info_path = xcf / 'Info.plist'
        if has_debug_symbols_path(plistlib.loads(info_path.read_bytes())):
            dirty_plists.append(info_path.relative_to(release_dir).as_posix())
        leftover_signatures.extend(
            path.relative_to(release_dir).as_posix()
            for path in xcf.rglob('_CodeSignature')
        )
    if leftover_dsyms:
        raise SystemExit(f'[{label}] 清理后仍残留 dSYM：' + ', '.join(leftover_dsyms))
    if dirty_plists:
        raise SystemExit(f'[{label}] 清理后 Info.plist 仍含 DebugSymbolsPath：' + ', '.join(dirty_plists))
    if leftover_signatures:
        raise SystemExit(f'[{label}] 清理后仍残留 _CodeSignature：' + ', '.join(leftover_signatures))

    # 清理后断言 2：Flutter / App 及其余非目标 XCFramework 的 Info.plist 与内部文件均未被修改。
    after = protected_state()
    changed_plists = [
        name for name in protected_paths
        if after[name]['info_sha256'] != before[name]['info_sha256']
    ]
    if changed_plists:
        raise SystemExit(
            f'[{label}] 清理误改了非目标 XCFramework 的 Info.plist：' + ', '.join(changed_plists)
        )
    changed_trees = [
        name for name in protected_paths
        if after[name]['tree'] != before[name]['tree']
    ]
    if changed_trees:
        raise SystemExit(
            f'[{label}] 清理误改了非目标 XCFramework 的内部文件：' + ', '.join(changed_trees)
        )

    print(f'[{label}] 已移除 dSYM/dSYMs：' + (', '.join(removed_dsyms) if removed_dsyms else '（无）'))
    print(
        f'[{label}] 已移除 DebugSymbolsPath 的 Info.plist：'
        + (', '.join(cleaned_plists) if cleaned_plists else '（无）')
    )
    print(
        f'[{label}] 已移除旧 _CodeSignature：'
        + (', '.join(removed_code_signatures) if removed_code_signatures else '（无）')
    )
    for name in ('Flutter', 'App'):
        print(
            f'[{label}] 已校验 {name}.xcframework/Info.plist sha256 未变：'
            f'{before[name]["info_sha256"]}'
        )
    print(f'[{label}] 已校验其余 {len(protected_paths) - 2} 个非目标 XCFramework 的 Info.plist 与内部文件未变')

if len(sys.argv) < 2:
    raise SystemExit('清理失败：未提供 XCFramework 目录')
for raw_dir in sys.argv[1:]:
    clean_directory(raw_dir)
PY

echo "=== LeePark iOS frameworks 构建完成 ==="
for mode_dir in "$DEBUG_DIR" "$RELEASE_DIR"; do
  echo "输出目录：$mode_dir"
  for xcf in "$mode_dir"/*.xcframework; do
    if [[ -d "$xcf" ]]; then
      echo "  $(basename "$xcf")"
    fi
  done
done
