import Foundation
import UIKit
import Flutter

/// LeePark 在 iOS 上实际会调用的宿主通道实现：
/// - `Lee_park/platform`：启动序列无 try/catch 的 `claimSourceEngine`，以及安全降级的平台能力；
/// - `Lee_park/downloads`：用有限的后台任务（beginBackgroundTask）管理下载租约，
///   到期时回调 Dart `interrupted`，对应 leepark/docs/DEVELOPMENT.md 的 iOS 行为。
final class LeeparkNativeChannels {
    private let platformChannel: FlutterMethodChannel
    private let downloadsChannel: FlutterMethodChannel

    private var backgroundTask: UIBackgroundTaskIdentifier = .invalid
    private var activeDownloads = 0
    private var lastProgress: Double?

    init(engine: FlutterEngine) {
        platformChannel = FlutterMethodChannel(
            name: "Lee_park/platform",
            binaryMessenger: engine.binaryMessenger
        )
        downloadsChannel = FlutterMethodChannel(
            name: "Lee_park/downloads",
            binaryMessenger: engine.binaryMessenger
        )
    }

    func install() {
        platformChannel.setMethodCallHandler { [weak self] call, result in
            guard let self else {
                result(FlutterMethodNotImplemented)
                return
            }
            self.handlePlatformCall(call, result: result)
        }
        downloadsChannel.setMethodCallHandler { [weak self] call, result in
            guard let self else {
                result(FlutterMethodNotImplemented)
                return
            }
            self.handleDownloadsCall(call, result: result)
        }
        NSLog("[LeePark] native channels installed")
    }

    // MARK: - Lee_park/platform

    private func handlePlatformCall(_ call: FlutterMethodCall, result: FlutterResult) {
        switch call.method {
        case "claimSourceEngine":
            // iOS 启动序列无 try/catch 调用该方法；当前同步引擎即源引擎，直接成功返回。
            NSLog("[LeePark] claimSourceEngine")
            result(nil)

        case "excludeFromBackup":
            let paths = call.arguments as? [String] ?? []
            var succeeded = true
            for path in paths where !path.isEmpty {
                var url = URL(fileURLWithPath: path)
                var values = URLResourceValues()
                values.isExcludedFromBackup = true
                do {
                    try url.setResourceValues(values)
                } catch {
                    succeeded = false
                }
            }
            result(succeeded)

        case "watchBarRegion":
            // Dart 允许 null 并保持默认安全区；不伪造未经验证的栏区域。
            result(nil)

        case "setWebViewProxy":
            result(false)

        case "startVoicePlayback":
            result(false)

        case "videoLevels":
            result(nil)

        case "activateNovelSerif":
            result(false)

        case "isolateWebVideo", "attachWebGame", "sendWebGameKey":
            result(false)

        case "scheduleSubscriptions", "subscriptionEngineReady", "setAuthenticating",
             "setSecure", "stopVoicePlayback", "updateVoicePlayback",
             "setVideoBrightness", "setVideoVolume", "resetVideoBrightness",
             "releaseWebVideo", "releaseWebGame":
            // Dart 侧这些调用均为可选能力或已捕获异常；返回成功避免无意义的
            // MissingPluginException 日志，功能按 iOS 降级路径工作。
            result(nil)

        default:
            result(FlutterMethodNotImplemented)
        }
    }

    // MARK: - Lee_park/downloads

    private func handleDownloadsCall(_ call: FlutterMethodCall, result: FlutterResult) {
        switch call.method {
        case "update":
            let arguments = call.arguments as? [String: Any]
            let count = max(0, (arguments?["count"] as? NSNumber)?.intValue ?? 0)
            updateLease(count: count)
            result(nil)

        case "progress":
            let arguments = call.arguments as? [String: Any]
            lastProgress = (arguments?["value"] as? NSNumber)?.doubleValue
            result(nil)

        default:
            result(FlutterMethodNotImplemented)
        }
    }

    private func updateLease(count: Int) {
        activeDownloads = count
        if count > 0 {
            if backgroundTask == .invalid {
                backgroundTask = UIApplication.shared.beginBackgroundTask(
                    withName: "LeeParkBackgroundDownloads"
                ) { [weak self] in
                    self?.handleBackgroundTaskExpiration()
                }
            }
        } else {
            endBackgroundTask()
        }
    }

    private func handleBackgroundTaskExpiration() {
        // 有限后台时间到期：通知 Dart 取消正在进行的任务并保留断点，随后结束后台任务。
        downloadsChannel.invokeMethod("interrupted", arguments: nil)
        lastProgress = nil
        endBackgroundTask()
    }

    private func endBackgroundTask() {
        guard backgroundTask != .invalid else { return }
        let task = backgroundTask
        backgroundTask = .invalid
        UIApplication.shared.endBackgroundTask(task)
    }
}
