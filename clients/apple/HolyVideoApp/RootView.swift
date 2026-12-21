import Foundation
import SwiftUI

@MainActor
struct RootView: View {
    @StateObject private var runtime = AppRuntime()
    @State private var selectedTab = 0
    @State private var didApplyScreenshotTab = false

    var body: some View {
        TabView(selection: $selectedTab) {
            LibraryHomeView()
                .tabItem { Label("片库", systemImage: "books.vertical") }
                .tag(0)
            PluginView()
                .tabItem { Label("插件", systemImage: "puzzlepiece.extension") }
                .tag(1)
            CollectHubView()
                .tabItem { Label("采集", systemImage: "tray.and.arrow.down") }
                .tag(2)
            LeeparkView(isActive: selectedTab == 3)
                .tabItem { Label("LeePark", systemImage: "sparkles") }
                .tag(3)
            SettingsView()
                .tabItem { Label("设置", systemImage: "gearshape") }
                .tag(4)
        }
        .tint(.blue)
        .preferredColorScheme(preferredScheme)
        .environmentObject(runtime)
        .safeAreaInset(edge: .top, spacing: 0) {
            if let error = runtime.initializationError {
                Text("核心初始化失败：\(error)")
                    .font(.footnote)
                    .foregroundColor(.white)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(Color.red)
            }
        }
        .onAppear {
            applyScreenshotTabIfNeeded()
        }
        .task {
            await startRuntime()
        }
    }

    private func applyScreenshotTabIfNeeded() {
        guard !didApplyScreenshotTab else { return }
        didApplyScreenshotTab = true
        if let tab = Self.screenshotTab(from: ProcessInfo.processInfo.arguments) {
            selectedTab = tab
        }
    }

    /// 解析自动化截图参数 `-hvScreenshotTab <tab>`（兼容 `-hvScreenshotTab=<tab>`）。
    /// 未传入或值未知时返回 nil，保持默认标签页行为不变。
    private static func screenshotTab(from arguments: [String]) -> Int? {
        let normalized = arguments.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        var rawValue: String?
        for (index, argument) in normalized.enumerated() {
            if argument == "-hvScreenshotTab", index + 1 < normalized.count {
                rawValue = normalized[index + 1]
                break
            }
            let prefix = "-hvScreenshotTab="
            if argument.hasPrefix(prefix) {
                rawValue = String(argument.dropFirst(prefix.count))
                break
            }
        }
        guard let value = rawValue?.lowercased() else { return nil }
        switch value {
        case "library":
            return 0
        case "plugin":
            return 1
        case "collect":
            return 2
        case "leepark":
            return 3
        case "settings":
            return 4
        default:
            return nil
        }
    }

    private func startRuntime() async {
        await runtime.bootstrap()
    }

    private var preferredScheme: ColorScheme? {
        switch runtime.theme {
        case "light":
            return .light
        case "dark":
            return .dark
        default:
            return nil
        }
    }
}
