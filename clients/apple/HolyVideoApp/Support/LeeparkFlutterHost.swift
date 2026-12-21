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
    private var failureViewController: UIViewController?

    private init() {}

    func makeViewController() -> UIViewController {
        if let viewController {
            return viewController
        }
        if let failureViewController {
            return failureViewController
        }
        let engine = FlutterEngine(name: "lee_park")
        self.engine = engine
        // 必须先 run() 创建 shell，然后才能调用 setMethodCallHandler 注册通道；
        // Flutter 引擎在未 run 时设置消息处理会触发断言并终止进程。
        let started = engine.run()
        guard started else {
            NSLog("[LeePark] FlutterEngine.run() failed")
            let failure = UIHostingController(rootView: AnyView(
                VStack(spacing: 12) {
                    Image(systemName: "exclamationmark.triangle")
                        .font(.largeTitle)
                    Text("LeePark 启动失败")
                        .font(.headline)
                    Text("Flutter 引擎未能启动，请重新打开应用或检查构建产物。")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                        .multilineTextAlignment(.center)
                }
                .padding(24)
            ))
            failureViewController = failure
            return failure
        }
        // 引擎运行后立即注册插件与宿主通道：
        // 1. 必须在 run() 之后，否则 debug 引擎的 FlutterEngine 会断言崩溃；
        // 2. 这些调用与 run() 同在主线程同步执行，Dart 的启动序列尚未开始，
        //    因而 claimSourceEngine 等通道调用一定能命中已安装的处理器。
        GeneratedPluginRegistrant.register(with: engine)
        let channels = LeeparkNativeChannels(engine: engine)
        channels.install()
        self.nativeChannels = channels
        NSLog("[LeePark] FlutterEngine started; plugins and host channels installed")

        let controller = FlutterViewController(engine: engine, nibName: nil, bundle: nil)
        controller.view.backgroundColor = .systemBackground
        self.viewController = controller
        NSLog("[LeePark] FlutterViewController created")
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
