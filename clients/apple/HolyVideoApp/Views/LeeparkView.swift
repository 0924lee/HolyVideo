import SwiftUI

@MainActor
struct LeeparkView: View {
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    SectionCard {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("LeePark（秘密基地）").font(.headline)
                            Text("LeePark 是仓库中独立 Flutter 工程（leepark/）实现的多源客户端，包含站点插件、漫画、小说、音声与小游戏等能力。本 iOS 客户端只提供说明入口，不修改 leepark/ 目录，也没有伪造“已集成”状态。")
                                .font(.footnote)
                                .foregroundColor(.secondary)
                        }
                    }

                    SectionCard("当前状态（iOS）") {
                        VStack(alignment: .leading, spacing: 6) {
                            Label("未内嵌 Flutter 模块", systemImage: "exclamationmark.triangle")
                                .font(.subheadline)
                                .foregroundColor(.orange)
                            Text("iOS 沙盒禁止像 Windows 版那样查找并启动一个独立的外部 leepark 可执行文件；Flutter 模块必须以 add-to-app 方式静态链接进宿主 App，并运行在同一进程内。本次第 3 关的 iOS 目标是原生 SwiftUI 客户端 + Rust core，不包含 Flutter 引擎与 leepark/ 产物。")
                                .font(.footnote)
                                .foregroundColor(.secondary)
                        }
                    }

                    SectionCard("Flutter 模块独立接入方式（供后续单独构建）") {
                        VStack(alignment: .leading, spacing: 8) {
                            integrationStep(
                                "1",
                                "在仓库外的独立流水线或独立工作副本中构建 Flutter 模块，leepark/ 源码无需改动：例如在 leepark/ 目录执行 flutter build ios-framework --output=<输出目录> --no-codesign，生成 Flutter.xcframework 及插件 frameworks（也可改用 Swift Package Manager 方式产出）。"
                            )
                            integrationStep(
                                "2",
                                "在宿主 Xcode 工程或单独 App target 中链接 Flutter.xcframework、App.framework/FlutterPluginRegistrant，配置 FlutterEngine 与 FlutterViewController 容器；iOS 不支持独立进程隔离，LeePark 与宿主运行在同一进程，需要自行通过 MethodChannel 同步明暗主题、设置与播放/代理能力。"
                            )
                            integrationStep(
                                "3",
                                "LeePark 侧通过平台通道调用宿主的本地播放器、回环代理或设置服务；宿主不修改 leepark/ 目录中的任何文件，也不依赖其源码路径。"
                            )
                            integrationStep(
                                "4",
                                "许可证保持 GPL-3.0-only；不得复制 HGhubX、Hentai-Park、FlClash/prism_ui、KernelSU 的源码或图标资源。"
                            )
                        }
                    }

                    SectionCard("为什么不在此构建中直接打包") {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("• Flutter 模块需要 Flutter SDK、CocoaPods/插件工具链与独立版本管理，构建体积和复杂度显著增加。")
                            Text("• leepark/ 是独立 Flutter 工程，本次任务明确要求不修改 leepark/。")
                            Text("• 先在 iOS 原生壳中把 core FFI、播放器、回环代理、插件源与设置打通，再按独立流水线接入 Flutter 模块，便于定位问题并保持未签名构建可复现。")
                        }
                        .font(.footnote)
                        .foregroundColor(.secondary)
                    }
                }
                .padding(16)
            }
            .navigationTitle("LeePark")
        }
    }

    private func integrationStep(_ index: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Text(index)
                .font(.caption)
                .fontWeight(.bold)
                .frame(width: 20, height: 20)
                .background(Color.blue.opacity(0.15))
                .foregroundColor(.blue)
                .clipShape(Circle())
            Text(text)
                .font(.footnote)
                .foregroundColor(.secondary)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}
