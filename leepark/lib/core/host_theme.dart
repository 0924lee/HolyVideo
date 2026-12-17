import 'package:flutter/material.dart';

import '../engine/platform_bridge.dart';

/// 宿主 HolyVideo 经 [LeeParkThemeSnapshot] 同步过来的完整外观。
///
/// 主题选择、强调色、Monet、模糊、液态玻璃与悬浮底栏均由宿主统一控制；
/// 宿主已在原生侧按 Android SDK 门槛计算 blur / glass 生效值。
@immutable
class HostAppearance {
  const HostAppearance({
    required this.mode,
    this.accent = 0xFF3482FF,
    this.monet = false,
    this.blur = false,
    this.glass = false,
    this.floatingBar = true,
    this.customBackground = false,
    this.backgroundOpacity = 100,
  });

  final ThemeMode mode;
  final int accent;
  final bool monet;
  final bool blur;
  final bool glass;
  final bool floatingBar;
  final bool customBackground;
  final int backgroundOpacity;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is HostAppearance &&
          other.mode == mode &&
          other.accent == accent &&
          other.monet == monet &&
          other.blur == blur &&
          other.glass == glass &&
          other.floatingBar == floatingBar &&
          other.customBackground == customBackground &&
          other.backgroundOpacity == backgroundOpacity;

  @override
  int get hashCode => Object.hash(
    mode,
    accent,
    monet,
    blur,
    glass,
    floatingBar,
    customBackground,
    backgroundOpacity,
  );

  static HostAppearance? fromMap(Map<Object?, Object?> map) {
    final mode = HostTheme.parse((map['theme'] as String?)?.toLowerCase());
    if (mode == null) return null;
    bool flag(String key, {required bool fallback}) {
      final value = map[key];
      return value is bool ? value : fallback;
    }

    int number(String key, int fallback) {
      final value = map[key];
      if (value is num) return value.toInt();
      if (value is String) return int.tryParse(value, radix: 16) ?? fallback;
      return fallback;
    }

    return HostAppearance(
      mode: mode,
      accent: number('accent', 0xFF3482FF),
      monet: flag('monet', fallback: false),
      blur: flag('blur', fallback: false),
      glass: flag('glass', fallback: false),
      floatingBar: flag('floatingBar', fallback: true),
      customBackground: flag('customBackground', fallback: false),
      backgroundOpacity: number('backgroundOpacity', 100).clamp(0, 100),
    );
  }
}

/// 宿主 HolyVideo 的主题覆盖。有值时 LeePark 跟随宿主，不写回 settings.json。
class HostTheme {
  HostTheme._();

  static const defaultAccent = 0xFF3482FF;

  static final ValueNotifier<ThemeMode?> override = ValueNotifier<ThemeMode?>(
    null,
  );
  static final ValueNotifier<HostAppearance?> appearance =
      ValueNotifier<HostAppearance?>(null);

  static bool get hasHost => appearance.value != null || override.value != null;

  static HostAppearance? get current => appearance.value;

  static bool get monet => appearance.value?.monet ?? false;
  static bool get blur => appearance.value?.blur ?? false;
  static bool get liquidGlass => appearance.value?.glass ?? false;
  static bool get floatingBar => appearance.value?.floatingBar ?? true;

  static ThemeMode? parse(String? raw) => switch (raw) {
    'system' => ThemeMode.system,
    'light' => ThemeMode.light,
    'dark' => ThemeMode.dark,
    _ => null,
  };

  static Future<void> refresh() async {
    final raw = await PlatformBridge.getHostAppearance();
    final parsed = raw == null ? null : HostAppearance.fromMap(raw);
    if (parsed != null) {
      appearance.value = parsed;
      override.value = parsed.mode;
      return;
    }
    final mode = parse(await PlatformBridge.getHostTheme());
    appearance.value = mode == null ? null : HostAppearance(mode: mode);
    override.value = mode;
  }
}
