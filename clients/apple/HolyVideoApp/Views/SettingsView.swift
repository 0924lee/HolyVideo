import Foundation
import SwiftUI
import UIKit
import HvCoreKit

@MainActor
struct SettingsView: View {
    @EnvironmentObject private var runtime: AppRuntime

    @State private var selectedTheme = "default"
    @State private var proxyStatus: ProxyStatus?
    @State private var diagnostics = ""
    @State private var statusMessage = ""
    @State private var errorMessage = ""
    @State private var isLoading = false
    @State private var didLoadInitial = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    SectionCard("外观") {
                        HStack {
                            Text("主题").font(.subheadline)
                            Spacer()
                            Picker("主题", selection: $selectedTheme) {
                                Text("跟随系统").tag("default")
                                Text("浅色").tag("light")
                                Text("深色").tag("dark")
                            }
                            .pickerStyle(.menu)
                        }
                    }

                    SectionCard("数据目录（Application Support）") {
                        VStack(alignment: .leading, spacing: 8) {
                            infoBlock("数据目录", runtime.dataDirectory.path)
                            infoBlock("SQLite 数据库", runtime.databasePath.path)
                            infoBlock("目录 JSON", runtime.catalogDirectory.path)
                            infoBlock("日志文件", runtime.logger.logFilePath)
                            Text("iOS 沙盒内固定使用 Application Support/HolyVideo；卸载应用会同时清除本地数据库、目录 JSON 与日志。")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                    }

                    SectionCard("回环代理状态") {
                        VStack(alignment: .leading, spacing: 8) {
                            if let status = proxyStatus {
                                Text(status.running ? "运行中：\(status.address ?? "127.0.0.1")（路由 \(status.routes) 条）" : "未运行")
                                    .font(.subheadline)
                            } else {
                                Text("尚未刷新状态。").font(.subheadline).foregroundColor(.secondary)
                            }
                            Text("仅绑定 127.0.0.1，用于转发带自定义 Referer/Cookie/UA 与 Range 的远端流媒体请求；播放时自动启动，路由表随会话释放。")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                            HStack(spacing: 8) {
                                Button("刷新状态") {
                                    _ = Task { await refreshProxyStatus() }
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                                Button("停止代理") {
                                    _ = Task { await stopProxy() }
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                            }
                        }
                    }

                    SectionCard("诊断") {
                        VStack(alignment: .leading, spacing: 8) {
                            HStack(spacing: 8) {
                                Button("刷新诊断") {
                                    _ = Task { await refreshDiagnostics() }
                                }
                                .buttonStyle(.borderedProminent)
                                .controlSize(.small)
                                Button("复制诊断") {
                                    UIPasteboard.general.string = diagnostics
                                    statusMessage = "已复制诊断信息。"
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                                .disabled(diagnostics.isEmpty)
                                if isLoading {
                                    ProgressView()
                                }
                            }
                            ScrollView {
                                Text(diagnostics.isEmpty ? "点击“刷新诊断”查看核心版本、代理状态与日志末尾。" : diagnostics)
                                    .font(.system(.caption2, design: .monospaced))
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .textSelection(.enabled)
                            }
                            .frame(maxHeight: 220)
                            .padding(8)
                            .background(Color(uiColor: UIColor.tertiarySystemBackground))
                            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                        }
                    }

                    SectionCard("关于与许可证（GPL-3.0-only）") {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("HolyVideo iOS 客户端").font(.subheadline).fontWeight(.semibold)
                            Text("许可证：GPL-3.0-only（完整协议见仓库根目录 LICENSE）。本客户端独立重写，未复制 HGhubX、Hentai-Park、FlClash/prism_ui、KernelSU 的源码或图标。")
                                .font(.caption)
                                .foregroundColor(.secondary)
                            Text("与 X、Telegram、PikPak、TikTok 及其他内容站点无隶属关系；仅供成年人在当地法律允许的范围内使用。")
                                .font(.caption)
                                .foregroundColor(.secondary)
                            Text("当前为未签名构建，IPA 侧载需要自行签名（AltStore/SideStore/TrollStore 或开发者证书）；不包含自动更新或 OTA。")
                                .font(.caption)
                                .foregroundColor(.secondary)
                            if let info = runtime.coreVersion {
                                Text("core \(info.coreVersion) · apiVersion \(info.apiVersion) · \(info.crates.count) 个 crate")
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                            } else {
                                Text("core 会话未初始化。")
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                            }
                        }
                    }

                    MessageArea(status: statusMessage, error: errorMessage)
                }
                .padding(16)
            }
            .navigationTitle("设置")
            .task {
                await loadInitialState()
                await refreshProxyStatus()
                await refreshDiagnostics()
            }
            .onChange(of: selectedTheme) { newValue in
                _ = Task { await runtime.setTheme(newValue) }
            }
        }
    }

    private func loadInitialState() async {
        if !didLoadInitial {
            didLoadInitial = true
            selectedTheme = runtime.theme
        }
    }

    private func infoBlock(_ label: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(label).font(.caption2).foregroundColor(.secondary)
            Text(value).font(.caption).textSelection(.enabled)
        }
    }

    private func refreshProxyStatus() async {
        guard let proxy = runtime.proxy else {
            proxyStatus = nil
            return
        }
        do {
            proxyStatus = try await proxy.status()
        } catch {
            proxyStatus = nil
            errorMessage = "读取代理状态失败：\(ErrorDescriber.describe(error))"
        }
    }

    private func stopProxy() async {
        guard let proxy = runtime.proxy else {
            errorMessage = runtime.unavailableMessage
            return
        }
        do {
            let stopped = try await proxy.stop()
            statusMessage = stopped ? "已停止本地回环代理。" : "本地回环代理未运行。"
            errorMessage = ""
            proxyStatus = try? await proxy.status()
        } catch {
            errorMessage = "停止代理失败：\(ErrorDescriber.describe(error))"
        }
    }

    private func refreshDiagnostics() async {
        isLoading = true
        diagnostics = await runtime.collectDiagnostics()
        isLoading = false
    }
}
