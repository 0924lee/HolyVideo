import Foundation
import CoreFoundation

/// `hv-ffi` v1 统一错误信封映射（对应 C# `HvCoreException`）。
/// `code` 为稳定错误码（如 UNSUPPORTED、VALIDATION、SESSION_CLOSED），`message` 面向用户。
public struct HvCoreError: Error, LocalizedError, CustomStringConvertible, Equatable, Sendable {
    public let code: String
    public let message: String
    public let status: Int?
    public let diagnostics: [String: String]
    public let rawJson: String?

    public init(
        code: String,
        message: String,
        status: Int? = nil,
        diagnostics: [String: String] = [:],
        rawJson: String? = nil
    ) {
        let trimmedCode = code.trimmingCharacters(in: .whitespacesAndNewlines)
        self.code = trimmedCode.isEmpty ? "FFI" : trimmedCode
        let trimmedMessage = message.trimmingCharacters(in: .whitespacesAndNewlines)
        self.message = trimmedMessage.isEmpty ? self.code : message
        self.status = status
        self.diagnostics = diagnostics
        self.rawJson = rawJson
    }

    public var errorDescription: String? { message }

    public var description: String { "[\(code)] \(message)" }
}

/// 把任意错误转成 UI 可显示的一行文本，与 Windows 端 `ErrorDescriber` 一致。
public enum ErrorDescriber {
    public static func describe(_ error: Error) -> String {
        if let core = error as? HvCoreError {
            var text = "[\(core.code)] \(core.message)"
            if let status = core.status {
                text += "（HTTP \(status)）"
            }
            return text
        }
        if error is CancellationError {
            return "操作已取消。"
        }
        return error.localizedDescription
    }
}

/// JSON 工具：FFI 的 payload 与返回值都用 `JSONSerialization` 的 `Any` 表示，避免丢失未知字段。
public enum HvJSON {
    public static func serializeObject(_ object: [String: Any]) throws -> String {
        guard JSONSerialization.isValidJSONObject(object) else {
            throw HvCoreError(code: "JSON", message: "请求参数不是有效的 JSON 对象。")
        }
        do {
            let data = try JSONSerialization.data(withJSONObject: object, options: [])
            return String(decoding: data, as: UTF8.self)
        } catch {
            throw HvCoreError(code: "JSON", message: "无法序列化请求 JSON：\(error.localizedDescription)")
        }
    }

    public static func encodeAny<T: Encodable>(_ value: T) throws -> Any {
        do {
            let data = try JSONEncoder().encode(value)
            return try JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed])
        } catch {
            throw HvCoreError(code: "JSON", message: "无法编码模型 JSON：\(error.localizedDescription)")
        }
    }

    public static func encodeObject<T: Encodable>(_ value: T) throws -> [String: Any] {
        let any = try encodeAny(value)
        guard let object = any as? [String: Any] else {
            throw HvCoreError(code: "JSON", message: "模型编码结果不是 JSON 对象。")
        }
        return object
    }

    public static func decode<T: Decodable>(_ type: T.Type, from value: Any) throws -> T {
        if value is NSNull {
            throw HvCoreError(code: "JSON", message: "核心返回了 null，无法解码为 \(T.self)。")
        }
        do {
            let data = try JSONSerialization.data(withJSONObject: value, options: [.fragmentsAllowed])
            return try JSONDecoder().decode(type, from: data)
        } catch {
            throw HvCoreError(code: "JSON", message: "无法解析核心返回的 JSON：\(error.localizedDescription)")
        }
    }

    public static func decodeIfPresent<T: Decodable>(_ type: T.Type, from value: Any) throws -> T? {
        if value is NSNull {
            return nil
        }
        return try decode(type, from: value)
    }

    public static func anyString(_ value: Any?) -> String? {
        guard let value = value, !(value is NSNull) else { return nil }
        if let text = value as? String { return text }
        return nil
    }

    private static func isBooleanNumber(_ value: Any) -> Bool {
        guard let number = value as? NSNumber else { return false }
        return CFGetTypeID(number as CFTypeRef) == CFBooleanGetTypeID()
    }

    public static func anyInt(_ value: Any?) -> Int? {
        guard let value = value, !(value is NSNull) else { return nil }
        if isBooleanNumber(value) { return nil }
        if let number = value as? NSNumber { return number.intValue }
        if let text = value as? String { return Int(text.trimmingCharacters(in: .whitespacesAndNewlines)) }
        return nil
    }

    public static func anyBool(_ value: Any?) -> Bool? {
        guard let value = value, !(value is NSNull) else { return nil }
        if isBooleanNumber(value) {
            return (value as? NSNumber)?.boolValue
        }
        if let text = value as? String {
            switch text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
            case "true", "1", "yes": return true
            case "false", "0", "no": return false
            default: return nil
            }
        }
        return nil
    }
}

/// 插件 manifest 等动态结构使用的通用 JSON 值。
public enum JSONValue: Codable, Equatable, Sendable {
    case string(String)
    case number(Double)
    case bool(Bool)
    case object([String: JSONValue])
    case array([JSONValue])
    case null

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() {
            self = .null
        } else if let flag = try? container.decode(Bool.self) {
            self = .bool(flag)
        } else if let number = try? container.decode(Double.self) {
            self = .number(number)
        } else if let text = try? container.decode(String.self) {
            self = .string(text)
        } else if let array = try? container.decode([JSONValue].self) {
            self = .array(array)
        } else if let object = try? container.decode([String: JSONValue].self) {
            self = .object(object)
        } else {
            throw DecodingError.dataCorruptedError(in: container, debugDescription: "不支持的 JSON 值。")
        }
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        switch self {
        case .null: try container.encodeNil()
        case .bool(let flag): try container.encode(flag)
        case .number(let number): try container.encode(number)
        case .string(let text): try container.encode(text)
        case .array(let array): try container.encode(array)
        case .object(let object): try container.encode(object)
        }
    }

    public var stringValue: String? {
        if case .string(let text) = self { return text }
        return nil
    }

    public var boolValue: Bool? {
        if case .bool(let flag) = self { return flag }
        return nil
    }

    public var intValue: Int? {
        if case .number(let number) = self { return Int(number) }
        if case .string(let text) = self { return Int(text) }
        return nil
    }

    public var objectValue: [String: JSONValue]? {
        if case .object(let object) = self { return object }
        return nil
    }

    public var arrayValue: [JSONValue]? {
        if case .array(let array) = self { return array }
        return nil
    }

    public static func from(any value: Any?) -> JSONValue {
        guard let value = value, !(value is NSNull) else { return .null }
        if let text = value as? String { return .string(text) }
        if let number = value as? NSNumber {
            if CFGetTypeID(number as CFTypeRef) == CFBooleanGetTypeID() {
                return .bool(number.boolValue)
            }
            return .number(number.doubleValue)
        }
        if let flag = value as? Bool {
            return .bool(flag)
        }
        if let array = value as? [Any] {
            return .array(array.map { JSONValue.from(any: $0) })
        }
        if let dict = value as? [String: Any] {
            var out: [String: JSONValue] = [:]
            for (key, child) in dict {
                out[key] = JSONValue.from(any: child)
            }
            return .object(out)
        }
        return .null
    }
}
