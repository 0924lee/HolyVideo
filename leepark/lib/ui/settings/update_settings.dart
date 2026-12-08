import 'package:flutter/material.dart';

import '../../core/localization.dart';
import '../../core/settings.dart';

class UpdateSettings extends StatelessWidget {
  const UpdateSettings({super.key});

  @override
  Widget build(BuildContext context) {
    final settings = AppSettings.instance;
    return ListenableBuilder(
      listenable: settings,
      builder: (context, _) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SwitchListTile.adaptive(
            secondary: const Icon(Icons.extension_outlined),
            title: SelectionContainer.disabled(child: Text(tr('启动时检查插件更新'))),
            subtitle: SelectionContainer.disabled(
              child: Text(tr('每次启动检查官方插件，有更新时提示，确认后才安装。')),
            ),
            value: settings.autoSourceUpdates,
            onChanged: (value) => settings.autoSourceUpdates = value,
          ),
        ],
      ),
    );
  }
}
