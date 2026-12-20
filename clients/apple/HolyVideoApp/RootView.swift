import SwiftUI

@MainActor
struct RootView: View {
    @StateObject private var runtime = AppRuntime()
    @State private var selectedTab = 0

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
            LeeparkView()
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
        .task {
            await startRuntime()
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
