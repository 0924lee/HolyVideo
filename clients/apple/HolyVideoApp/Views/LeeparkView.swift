import SwiftUI

/// LeePark 标签页：在首次进入时启动 leepark/ Flutter 引擎并嵌入 FlutterViewController。
@MainActor
struct LeeparkView: View {
    let isActive: Bool
    @State private var started: Bool

    init(isActive: Bool) {
        self.isActive = isActive
        _started = State(initialValue: isActive)
    }

    var body: some View {
        ZStack {
            if started {
                LeeparkFlutterViewControllerRepresentable(host: LeeparkFlutterHost.shared)
                    .ignoresSafeArea(.keyboard)
            } else {
                Color.clear
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .onAppear {
            if isActive {
                started = true
            }
        }
        .onChange(of: isActive) { active in
            if active {
                started = true
            }
        }
    }
}
