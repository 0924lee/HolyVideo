import Foundation
import CHvCore

/// `hv_core` v1 C-ABI 的基础调用封装。所有字符串在返回后立即复制并由 `hv_string_free` 释放。
public enum HvCoreNative {
    public static let expectedApiVersion: UInt32 = 1
    public static let libraryName = "hv_core"

    public static func apiVersion() -> UInt32 {
        hv_api_version()
    }

    public static func versionJson() -> String {
        takeString(hv_version_json())
    }

    public static func lastError() -> String {
        takeString(hv_last_error())
    }

    public static func freeString(_ pointer: UnsafeMutablePointer<CChar>?) {
        hv_string_free(pointer)
    }

    internal static func takeString(_ pointer: UnsafeMutablePointer<CChar>?) -> String {
        guard let pointer = pointer else {
            return ""
        }
        defer { hv_string_free(pointer) }
        return String(cString: pointer)
    }

    internal static func withOptionalCString<T>(_ value: String?, _ body: (UnsafePointer<CChar>?) -> T) -> T {
        guard let value = value else {
            return body(nil)
        }
        return value.withCString { body($0) }
    }
}
