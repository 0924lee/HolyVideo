import Foundation
import CoreFoundation
#if canImport(Security)
import Security
#endif

/// 敏感凭据存储抽象：iOS 使用 Keychain，测试使用内存实现。
public protocol SecretStore: Sendable {
    func setSecret(_ secret: String, service: String, account: String) async throws
    func getSecret(service: String, account: String) async throws -> String?
    func deleteSecret(service: String, account: String) async throws -> Bool
}

public enum SecretServices {
    public static let xCookies = "holyvideo.x.cookies"
    public static let pikPakConfig = "holyvideo.pikpak.config"
    public static let pikPakSession = "holyvideo.pikpak.session"
    public static let defaultAccount = "default"
}

public enum SettingKeys {
    public static let theme = "ui.theme"
    public static let tdJsonPath = "telegram.tdjsonPath"
    public static let leeparkPath = "leepark.path"
    public static let xLastHandle = "x.lastHandle"
    public static let xIncludeRetweets = "x.includeRetweets"
    public static let xSkipReplies = "x.skipReplies"
    public static let xKeepForeignVideos = "x.keepForeignVideos"
    public static let pluginLastKey = "plugin.lastKey"
}

/// 进程内凭据存储（单元测试与无 Keychain 环境）。
public final class InMemorySecretStore: SecretStore, @unchecked Sendable {
    private let lock = NSLock()
    private var storage: [String: String] = [:]

    public init() {}

    public func setSecret(_ secret: String, service: String, account: String) async throws {
        try setSecretSync(secret, service: service, account: account)
    }

    public func getSecret(service: String, account: String) async throws -> String? {
        try getSecretSync(service: service, account: account)
    }

    public func deleteSecret(service: String, account: String) async throws -> Bool {
        try deleteSecretSync(service: service, account: account)
    }

    private func setSecretSync(_ secret: String, service: String, account: String) throws {
        try Self.validate(service: service, account: account)
        lock.lock()
        defer { lock.unlock() }
        storage["\(service):\(account)"] = secret
    }

    private func getSecretSync(service: String, account: String) throws -> String? {
        try Self.validate(service: service, account: account)
        lock.lock()
        defer { lock.unlock() }
        return storage["\(service):\(account)"]
    }

    private func deleteSecretSync(service: String, account: String) throws -> Bool {
        try Self.validate(service: service, account: account)
        lock.lock()
        defer { lock.unlock() }
        return storage.removeValue(forKey: "\(service):\(account)") != nil
    }

    private static func validate(service: String, account: String) throws {
        if service.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw HvCoreError(code: "KEYCHAIN", message: "service 不能为空。")
        }
        if account.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw HvCoreError(code: "KEYCHAIN", message: "account 不能为空。")
        }
        if service.contains("\0") || account.contains("\0") {
            throw HvCoreError(code: "KEYCHAIN", message: "service/account 不能包含 NUL 字符。")
        }
    }
}

#if canImport(Security)
/// iOS/macOS Keychain 凭据存储：`kSecClassGenericPassword`，
/// 可访问性为 `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`，不写入日志或目录。
public final class KeychainSecretStore: SecretStore, @unchecked Sendable {
    public init() {}

    public func setSecret(_ secret: String, service: String, account: String) async throws {
        try Self.validate(service: service, account: account)
        let data = Data(secret.utf8)
        let query = Self.baseQuery(service: service, account: account)
        var addQuery = query
        addQuery[kSecValueData as String] = data
        addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly as String
        addQuery[kSecAttrLabel as String] = "HolyVideo"

        let addStatus = SecItemAdd(addQuery as CFDictionary, nil)
        if addStatus == errSecDuplicateItem {
            let attributes: [String: Any] = [
                kSecValueData as String: data,
                kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly as String
            ]
            let updateStatus = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
            guard updateStatus == errSecSuccess else {
                throw HvCoreError(code: "KEYCHAIN", message: "更新 Keychain 凭据失败（OSStatus \(updateStatus)）。")
            }
            return
        }
        guard addStatus == errSecSuccess else {
            throw HvCoreError(code: "KEYCHAIN", message: "写入 Keychain 凭据失败（OSStatus \(addStatus)）。")
        }
    }

    public func getSecret(service: String, account: String) async throws -> String? {
        try Self.validate(service: service, account: account)
        var query = Self.baseQuery(service: service, account: account)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecItemNotFound {
            return nil
        }
        guard status == errSecSuccess else {
            throw HvCoreError(code: "KEYCHAIN", message: "读取 Keychain 凭据失败（OSStatus \(status)）。")
        }
        guard let data = item as? Data else {
            return nil
        }
        guard let text = String(data: data, encoding: .utf8) else {
            throw HvCoreError(code: "KEYCHAIN", message: "Keychain 中的凭据不是合法 UTF-8。")
        }
        return text
    }

    public func deleteSecret(service: String, account: String) async throws -> Bool {
        try Self.validate(service: service, account: account)
        let status = SecItemDelete(Self.baseQuery(service: service, account: account) as CFDictionary)
        if status == errSecItemNotFound {
            return false
        }
        guard status == errSecSuccess else {
            throw HvCoreError(code: "KEYCHAIN", message: "删除 Keychain 凭据失败（OSStatus \(status)）。")
        }
        return true
    }

    private static func baseQuery(service: String, account: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword as String,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
    }

    private static func validate(service: String, account: String) throws {
        if service.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw HvCoreError(code: "KEYCHAIN", message: "service 不能为空。")
        }
        if account.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw HvCoreError(code: "KEYCHAIN", message: "account 不能为空。")
        }
        if service.contains("\0") || account.contains("\0") {
            throw HvCoreError(code: "KEYCHAIN", message: "service/account 不能包含 NUL 字符。")
        }
    }
}
#endif
