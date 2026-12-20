// LeePark 入口说明页：不修改 leepark/，不伪造已集成状态。
@Component
export struct LeeparkTab {
  build() {
    Scroll() {
      Column({ space: 12 }) {
        Column({ space: 6 }) {
          Text('LeePark（秘密基地）')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .width('100%')
          Text('LeePark 是仓库中独立 Flutter 工程（leepark/）实现的多源客户端，包含站点插件、漫画、小说、音声与小游戏等能力。本 HarmonyOS 客户端只提供说明入口，不修改 leepark/ 目录，也没有伪造“已集成”状态。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 8 }) {
          Text('当前状态（HarmonyOS NEXT）')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Text('未内嵌 Flutter 模块')
            .fontSize(13)
            .fontWeight(FontWeight.Medium)
            .fontColor('#D97706')
            .width('100%')
          Text('本次第 4 关的鸿蒙目标是原生 ArkUI（ArkTS）客户端 + Rust core 的 N-API 封装，不包含 Flutter 引擎、Flutter for OpenHarmony 产物或 leepark/ 编译结果。HarmonyOS 无法像 Windows 版那样查找并启动一个独立的外部 leepark 可执行文件。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 8 }) {
          Text('Flutter 模块独立接入方式（供后续单独构建）')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Text('1. 在仓库外的独立流水线或独立工作副本中，按 OpenHarmony Flutter 适配版本构建 Flutter module / HAR（leepark/ 源码无需改动，具体命令以所选 Flutter OHOS 分支文档为准）。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
          Text('2. 在宿主 HarmonyOS 工程中建立独立 Har 模块或 OHPM 包接入 Flutter 引擎与 FlutterAbility/FlutterPage，并配置平台通道（MethodChannel）同步明暗主题、设置与播放/代理能力。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
          Text('3. LeePark 侧通过平台通道调用宿主的本地播放器、回环代理或设置服务；宿主不修改 leepark/ 目录中的任何文件，也不依赖其源码路径。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
          Text('4. 许可证保持 GPL-3.0-only；不得复制 HGhubX、Hentai-Park、FlClash/prism_ui、KernelSU 的源码或图标资源。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 6 }) {
          Text('为什么不在此构建中直接打包')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Text('• Flutter 模块需要 Flutter OHOS 引擎、独立版本管理与 HAR 构建流程，会显著增加未签名 HAP 构建失败面。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
          Text('• leepark/ 是独立 Flutter 工程，本任务明确要求不修改 leepark/。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
          Text('• 先在 HarmonyOS 原生壳中把 core FFI、播放器、回环代理、插件源与设置打通，再按独立流水线接入 Flutter 模块，便于定位问题并保持未签名构建可复现。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)
      }
      .padding(12)
      .width('100%')
    }
    .width('100%')
    .height('100%')
  }
}
