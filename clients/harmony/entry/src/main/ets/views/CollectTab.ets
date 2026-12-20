// 采集页：X / PikPak / Telegram 子面板切换。
import { CollectXView } from './CollectXView';
import { CollectPikPakView } from './CollectPikPakView';
import { CollectTelegramView } from './CollectTelegramView';

@Component
export struct CollectTab {
  @State section: number = 0;

  build() {
    Column() {
      Row({ space: 6 }) {
        Button('X 采集')
          .fontSize(12)
          .backgroundColor(this.section === 0 ? '#2563EB' : '#E5E7EB')
          .fontColor(this.section === 0 ? '#FFFFFF' : '#111827')
          .onClick(() => {
            this.section = 0;
          })
        Button('PikPak')
          .fontSize(12)
          .backgroundColor(this.section === 1 ? '#2563EB' : '#E5E7EB')
          .fontColor(this.section === 1 ? '#FFFFFF' : '#111827')
          .onClick(() => {
            this.section = 1;
          })
        Button('Telegram')
          .fontSize(12)
          .backgroundColor(this.section === 2 ? '#2563EB' : '#E5E7EB')
          .fontColor(this.section === 2 ? '#FFFFFF' : '#111827')
          .onClick(() => {
            this.section = 2;
          })
      }
      .padding({ left: 12, right: 12, top: 8, bottom: 4 })
      .width('100%')

      if (this.section === 0) {
        CollectXView()
      } else if (this.section === 1) {
        CollectPikPakView()
      } else {
        CollectTelegramView()
      }
    }
    .width('100%')
    .height('100%')
  }
}
