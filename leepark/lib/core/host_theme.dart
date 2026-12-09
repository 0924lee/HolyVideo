import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';

import '../engine/platform_bridge.dart';

/// 宿主 HolyVideo 的主题覆盖。有值时 LeePark 跟随宿主，不写回 settings.json。
class HostTheme {
  HostTheme._();

  static final ValueNotifier<ThemeMode?> override = ValueNotifier<ThemeMode?>(
    null,
  );

  static bool get hasHost => override.value != null;

  static ThemeMode? parse(String? raw) => switch (raw) {
    'system' => ThemeMode.system,
    'light' => ThemeMode.light,
    'dark' => ThemeMode.dark,
    _ => null,
  };

  static Future<void> refresh() async {
    override.value = parse(await PlatformBridge.getHostTheme());
  }
}
