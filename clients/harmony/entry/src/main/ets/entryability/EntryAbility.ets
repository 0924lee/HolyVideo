import { AbilityConstant, UIAbility, Want } from '@kit.AbilityKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { window } from '@kit.ArkUI';
import { initRuntime, shutdownRuntime } from '../services/AppRuntime';

export default class EntryAbility extends UIAbility {
  onCreate(want: Want, launchParam: AbilityConstant.LaunchParam): void {
    hilog.info(0x0000, 'HolyVideo', 'EntryAbility onCreate');
    initRuntime(this.context);
  }

  onWindowStageCreate(windowStage: window.WindowStage): void {
    windowStage.loadContent('pages/Index');
    hilog.info(0x0000, 'HolyVideo', 'EntryAbility loaded pages/Index');
  }

  onDestroy(): void {
    shutdownRuntime();
    hilog.info(0x0000, 'HolyVideo', 'EntryAbility onDestroy');
  }
}
