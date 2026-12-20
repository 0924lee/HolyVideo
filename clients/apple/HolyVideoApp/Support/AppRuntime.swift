import Foundation
import SwiftUI
import Combine
import HvCoreKit

/// 应用级运行时：Application Support 数据目录、hv_core 会话、各业务服务与 Keychain。
@MainActor
final class AppRuntime: ObservableObject {
    @Published private(set) var initializationError: String? = nil
    @Published private(set) var coreVersion: CoreVersionInfo? = nil
    @Published private(set) var theme: String = "default"

    let dataRootDirectory: URL
    let dataDirectory: URL
    let databasePath: URL
    let catalogDirectory: URL
    let logDirectory: URL
    let client: HvCoreClient?
    let settings: SettingsService?
    let catalogs: CatalogService?
    let library: LibraryService?
    let proxy: ProxyService?
    let playback: PlaybackService?
    let xcollect: XCollectService?
    let pikpak: PikPakService?
    let telegram: TelegramService?
    let plugins: PluginService?
    let secrets: SecretStore
    let logger: AppLogger
    let versionJson: String

    private var bootstrapped = false

    var unavailableMessage: String {
        "核心未初始化：\(initializationError ?? "未知错误")"
    }

    init() {
        let fileManager = FileManager.default
        let appSupport = fileManager.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? fileManager.temporaryDirectory
        let root = appSupport.appendingPathComponent("HolyVideo", isDirectory: true)
        let dataDir = root.appendingPathComponent("data", isDirectory: true)
        let catalogDir = dataDir.appendingPathComponent("catalogs", isDirectory: true)
        let logDir = root.appendingPathComponent("logs", isDirectory: true)
        let dbURL = dataDir.appendingPathComponent("holyvideo.db")

        try? fileManager.createDirectory(at: catalogDir, withIntermediateDirectories: true)
        try? fileManager.createDirectory(at: logDir, withIntermediateDirectories: true)

        let logger = AppLogger(directory: logDir)
        let secrets = KeychainSecretStore()
        let versionJson = HvCoreClient.versionJson()

        var openedClient: HvCoreClient?
        var versionInfo: CoreVersionInfo?
        var initError: String?
        do {
            let client = try HvCoreClient.open(databasePath: dbURL.path)
            openedClient = client
            versionInfo = try? client.sessionInfo()
            logger.info("已打开核心会话：\(dbURL.path)")
        } catch {
            let described = ErrorDescriber.describe(error)
            initError = described
            logger.error("初始化 hv_core 会话失败：\(described)")
        }

        self.dataRootDirectory = root
        self.dataDirectory = dataDir
        self.catalogDirectory = catalogDir
        self.logDirectory = logDir
        self.databasePath = dbURL
        self.logger = logger
        self.secrets = secrets
        self.versionJson = versionJson
        self.client = openedClient

        if let client = openedClient {
            let proxy = ProxyService(client: client)
            self.proxy = proxy
            self.playback = PlaybackService(proxy: proxy)
            self.settings = SettingsService(client: client)
            self.catalogs = CatalogService(client: client, catalogDirectory: catalogDir)
            self.library = LibraryService(client: client)
            self.xcollect = XCollectService(client: client)
            self.pikpak = PikPakService(client: client)
            self.telegram = TelegramService(client: client)
            self.plugins = PluginService(client: client)
        } else {
            self.proxy = nil
            self.playback = nil
            self.settings = nil
            self.catalogs = nil
            self.library = nil
            self.xcollect = nil
            self.pikpak = nil
            self.telegram = nil
            self.plugins = nil
        }

        self.coreVersion = versionInfo
        self.initializationError = initError
    }

    func bootstrap() async {
        guard !bootstrapped else { return }
        bootstrapped = true
        if let settings = settings, let stored = try? await settings.get(SettingKeys.theme) {
            theme = SettingsService.normalizeTheme(stored)
        }
    }

    func setTheme(_ raw: String) async {
        let normalized = SettingsService.normalizeTheme(raw)
        theme = normalized
        guard let settings = settings else { return }
        do {
            try await settings.set(SettingKeys.theme, value: normalized)
        } catch {
            logger.warn("保存主题设置失败：\(ErrorDescriber.describe(error))")
        }
    }

    func collectDiagnostics() async -> String {
        var lines: [String] = []
        lines.append("核心库：\(HvCoreClient.libraryName)（静态链接 hv_core）")
        lines.append("hv_api_version：\(HvCoreNative.apiVersion())（期望 \(HvCoreNative.expectedApiVersion)）")
        lines.append("versionJson：\(versionJson)")
        if let client = client, let info = try? client.sessionInfo() {
            lines.append("会话：核心 \(info.coreVersion)，apiVersion \(info.apiVersion)，crates=\(info.crates.joined(separator: ","))")
        } else if let error = initializationError {
            lines.append("初始化错误：\(error)")
        }
        if let proxy = proxy, let status = try? await proxy.status() {
            if status.running {
                lines.append("回环代理：运行中 \(status.address ?? "127.0.0.1")，路由 \(status.routes) 条")
            } else {
                lines.append("回环代理：未运行")
            }
        } else {
            lines.append("回环代理：不可用")
        }
        if let catalogs = catalogs, let list = try? await catalogs.listCatalogs() {
            lines.append("本地目录数：\(list.count)")
        }
        lines.append("数据目录：\(dataDirectory.path)")
        lines.append("数据库：\(databasePath.path)")
        lines.append("目录 JSON：\(catalogDirectory.path)")
        lines.append("日志文件：\(logger.logFilePath)")
        let logTail = logger.readLogTail()
        lines.append("— 日志末尾 —")
        lines.append(logTail.isEmpty ? "（日志为空）" : logTail)
        return lines.joined(separator: "\n")
    }
}
