import Foundation

public struct TdJsonStatus: Codable, Equatable, Sendable {
    public var loaded: Bool
    public var path: String?
    public var error: String?

    public init(loaded: Bool = false, path: String? = nil, error: String? = nil) {
        self.loaded = loaded
        self.path = path
        self.error = error
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.loaded = try container.decodeIfPresent(Bool.self, forKey: .loaded) ?? false
        self.path = try container.decodeIfPresent(String.self, forKey: .path)
        self.error = try container.decodeIfPresent(String.self, forKey: .error)
    }

    enum CodingKeys: String, CodingKey {
        case loaded, path, error
    }
}

public struct TelegramTarget: Codable, Equatable, Sendable {
    public var username: String
    public var invite: String
    public var chatId: Int64
    public var needsExplicitJoin: Bool

    public init(username: String = "", invite: String = "", chatId: Int64 = 0, needsExplicitJoin: Bool = false) {
        self.username = username
        self.invite = invite
        self.chatId = chatId
        self.needsExplicitJoin = needsExplicitJoin
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.username = try container.decodeIfPresent(String.self, forKey: .username) ?? ""
        self.invite = try container.decodeIfPresent(String.self, forKey: .invite) ?? ""
        self.chatId = try container.decodeIfPresent(Int64.self, forKey: .chatId) ?? 0
        self.needsExplicitJoin = try container.decodeIfPresent(Bool.self, forKey: .needsExplicitJoin) ?? false
    }

    enum CodingKeys: String, CodingKey {
        case username, invite, chatId, needsExplicitJoin
    }

    public func displaySummary() -> String {
        if !username.isEmpty {
            return "频道/用户：@\(username)"
        }
        if !invite.isEmpty {
            return "邀请链接：\(invite)（需要显式加入）"
        }
        return "chatId：\(chatId)"
    }
}

public struct TelegramVideoMessage: Codable, Equatable, Sendable {
    public var chatId: Int64
    public var messageId: Int64
    public var dateUnix: Int64
    public var caption: String
    public var width: Int
    public var height: Int
    public var durationSec: Int
    public var mime: String
    public var albumId: Int64
    public var protectedContent: Bool
    public var username: String

    public init(
        chatId: Int64 = 0,
        messageId: Int64 = 0,
        dateUnix: Int64 = 0,
        caption: String = "",
        width: Int = 0,
        height: Int = 0,
        durationSec: Int = 0,
        mime: String = "",
        albumId: Int64 = 0,
        protectedContent: Bool = false,
        username: String = ""
    ) {
        self.chatId = chatId
        self.messageId = messageId
        self.dateUnix = dateUnix
        self.caption = caption
        self.width = width
        self.height = height
        self.durationSec = durationSec
        self.mime = mime
        self.albumId = albumId
        self.protectedContent = protectedContent
        self.username = username
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.chatId = try container.decodeIfPresent(Int64.self, forKey: .chatId) ?? 0
        self.messageId = try container.decodeIfPresent(Int64.self, forKey: .messageId) ?? 0
        self.dateUnix = try container.decodeIfPresent(Int64.self, forKey: .dateUnix) ?? 0
        self.caption = try container.decodeIfPresent(String.self, forKey: .caption) ?? ""
        self.width = try container.decodeIfPresent(Int.self, forKey: .width) ?? 0
        self.height = try container.decodeIfPresent(Int.self, forKey: .height) ?? 0
        self.durationSec = try container.decodeIfPresent(Int.self, forKey: .durationSec) ?? 0
        self.mime = try container.decodeIfPresent(String.self, forKey: .mime) ?? ""
        self.albumId = try container.decodeIfPresent(Int64.self, forKey: .albumId) ?? 0
        self.protectedContent = try container.decodeIfPresent(Bool.self, forKey: .protectedContent) ?? false
        self.username = try container.decodeIfPresent(String.self, forKey: .username) ?? ""
    }

    enum CodingKeys: String, CodingKey {
        case chatId, messageId, dateUnix, caption, width, height
        case durationSec, mime, albumId, protectedContent, username
    }
}

public struct TelegramPhaseStage: Equatable, Sendable {
    public let updateName: String
    public let phase: String
    public let description: String

    public init(updateName: String, phase: String, description: String) {
        self.updateName = updateName
        self.phase = phase
        self.description = description
    }
}

/// 把 `telegram.auth_phase` 的阶段名映射为中文说明，并在 UI 展示完整状态机。
public enum TelegramAuthPhases {
    public static let stages: [TelegramPhaseStage] = [
        TelegramPhaseStage(updateName: "authorizationStateWaitTdlibParameters", phase: "Connecting", description: "等待 TDLib 参数（连接中）"),
        TelegramPhaseStage(updateName: "authorizationStateWaitPhoneNumber", phase: "NeedPhone", description: "需要输入手机号"),
        TelegramPhaseStage(updateName: "authorizationStateWaitCode", phase: "NeedCode", description: "需要输入登录验证码"),
        TelegramPhaseStage(updateName: "authorizationStateWaitEmailAddress", phase: "NeedEmail", description: "需要输入邮箱地址"),
        TelegramPhaseStage(updateName: "authorizationStateWaitEmailCode", phase: "NeedEmailCode", description: "需要输入邮箱验证码"),
        TelegramPhaseStage(updateName: "authorizationStateWaitPassword", phase: "NeedPassword", description: "需要输入两步验证密码"),
        TelegramPhaseStage(updateName: "authorizationStateWaitOtherDeviceConfirmation", phase: "NeedOtherDevice", description: "需要其他设备确认登录"),
        TelegramPhaseStage(updateName: "authorizationStateWaitRegistration", phase: "NeedRegistration", description: "需要注册 Telegram 账号"),
        TelegramPhaseStage(updateName: "authorizationStateWaitPremiumPurchase", phase: "NeedPremium", description: "需要 Premium 订阅"),
        TelegramPhaseStage(updateName: "authorizationStateReady", phase: "Ready", description: "已登录就绪"),
        TelegramPhaseStage(updateName: "authorizationStateLoggingOut", phase: "LoggingOut", description: "正在退出登录"),
        TelegramPhaseStage(updateName: "authorizationStateClosing", phase: "LoggingOut", description: "正在关闭"),
        TelegramPhaseStage(updateName: "authorizationStateClosed", phase: "Closed", description: "已关闭")
    ]

    public static func describe(_ phase: String?) -> String {
        guard let phase = phase, !phase.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            return "未知阶段"
        }
        for stage in stages where stage.phase.caseInsensitiveCompare(phase) == .orderedSame {
            return stage.description
        }
        switch phase {
        case "NeedCredentials": return "需要 API 凭据（api_id / api_hash）"
        case "ParametersFailed": return "TDLib 参数初始化失败"
        case "Unsupported": return "不支持的状态"
        default: return phase
        }
    }
}
