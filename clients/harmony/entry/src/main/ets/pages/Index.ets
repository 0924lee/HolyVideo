// 主页面：片库、插件、采集、LeePark、设置五个底部标签页。
import { getRuntime } from '../services/AppRuntime';
import { LibraryTab } from '../views/LibraryTab';
import { PluginTab } from '../views/PluginTab';
import { CollectTab } from '../views/CollectTab';
import { LeeparkTab } from '../views/LeeparkTab';
import { SettingsTab } from '../views/SettingsTab';

@Entry
@Component
struct Index {
  @State theme: string = 'default';
  @State initError: string = '';

  aboutToAppear(): void {
    const runtime = getRuntime();
    this.initError = runtime.initializationError;
    this.startRuntime();
  }

  async startRuntime(): Promise<void> {
    const runtime = getRuntime();
    try {
      await runtime.bootstrap();
      this.theme = runtime.theme;
    } catch (error) {
      // bootstrap 内部已记录错误，这里不覆盖界面。
    }
  }

  build() {
    Column() {
      if (this.initError.length > 0) {
        Text(`核心初始化失败：${this.initError}`)
          .fontSize(12)
          .fontColor('#FFFFFF')
          .backgroundColor('#DC2626')
          .padding(8)
          .width('100%')
      }
      Tabs({ barPosition: BarPosition.End }) {
        TabContent() {
          LibraryTab()
        }
        .tabBar('片库')

        TabContent() {
          PluginTab()
        }
        .tabBar('插件')

        TabContent() {
          CollectTab()
        }
        .tabBar('采集')

        TabContent() {
          LeeparkTab()
        }
        .tabBar('LeePark')

        TabContent() {
          SettingsTab({ theme: $theme })
        }
        .tabBar('设置')
      }
      .layoutWeight(1)
      .width('100%')
    }
    .width('100%')
    .height('100%')
    .backgroundColor(this.theme === 'dark' ? '#111827' : '#F3F4F6')
  }
}
