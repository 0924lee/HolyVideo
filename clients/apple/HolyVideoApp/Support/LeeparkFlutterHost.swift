import Foundation
import Combine
import SwiftUI
import UIKit
import Flutter
import FlutterPluginRegistrant

/// LeePark Flutter 引擎宿主：首次进入 LeePark 标签页时创建并运行 FlutterEngine，
/// 注册自动生成的插件与宿主通道，并提供一个可复用的 FlutterViewController。
@MainActor
final class LeeparkFlutterHost: ObservableObject {
    static let shared = LeeparkFlutterHost()

    private var engine: FlutterEngine?
    private var viewController: FlutterViewController?
    private var nativeChannels: LeeparkNativeChannels?

    private init() {}

    func makeViewController() -> UIViewController {
        if let viewController {
            return viewController
        }
        let engine = FlutterEngine(name: "lee_park")
        self.engine = engine
        // 先注册宿主通道，确保 Dart 启动序列里的 claimSourceEngine 一定能命中。
        let channels = LeeparkNativeChannels(engine: engine)
        channels.install()
        self.nativeChannels = channels
        _ = engine.run()
        GeneratedPluginRegistrant.register(with: engine)

        let controller = FlutterViewController(engine: engine, nibName: nil, bundle: nil)
        controller.view.backgroundColor = .systemBackground
        self.viewController = controller
        return controller
    }
}

/// 把 FlutterViewController 嵌入 SwiftUI 视图。
@MainActor
struct LeeparkFlutterViewControllerRepresentable: UIViewControllerRepresentable {
    let host: LeeparkFlutterHost

    func makeUIViewController(context: Context) -> UIViewController {
        host.makeViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
