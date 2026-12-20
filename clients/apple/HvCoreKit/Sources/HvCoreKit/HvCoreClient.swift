import Foundation
import CHvCore

/// `hv_core` v1 会话客户端：线程安全的 JSON FFI 封装，解析统一信封并映射错误。
/// 对应 Windows 端 `HvCoreClient`，同时提供 Swift async/await 接口与异步任务轮询。
public final class HvCoreClient: @unchecked Sendable {
    private let lock = NSLock()
    private var handle: UInt64
    private var closed = false

    private static let workQueue = DispatchQueue(label: "holyvideo.hv-core.ffi", attributes: .concurrent)

    private init(handle: UInt64) {
        self.handle = handle
    }

    deinit {
        close()
    }

    public var libraryName: String { HvCoreNative.libraryName }

    public static func versionJson() -> String {
        HvCoreNative.versionJson()
    }

    public static func lastError() -> String {
        HvCoreNative.lastError()
    }

    public var isOpen: Bool {
        lock.lock()
        defer { lock.unlock() }
        return !closed && handle != 0
    }

    /// 校验 `hv_api_version() == 1` 并创建会话。`databasePath` 为空或 ":memory:" 时使用内存 SQLite。
    public static func open(databasePath: String? = nil) throws -> HvCoreClient {
        let apiVersion = HvCoreNative.apiVersion()
        guard apiVersion == HvCoreNative.expectedApiVersion else {
            throw HvCoreError(
                code: "FFI_VERSION",
                message: "hv_core ABI 版本不兼容：期望 \(HvCoreNative.expectedApiVersion)，实际 \(apiVersion)。"
            )
        }

        var config: [String: Any] = [:]
        if let rawPath = databasePath?.trimmingCharacters(in: .whitespacesAndNewlines), !rawPath.isEmpty {
            config["databasePath"] = rawPath
        }
        let configJson = try HvJSON.serializeObject(config)
        let created = configJson.withCString { hv_session_create($0) }
        guard created != 0 else {
            throw lastErrorError(fallback: "会话创建失败。")
        }
        return HvCoreClient(handle: created)
    }

    /// 销毁会话并释放核心资源。可重复调用；此后调用会抛出 `SESSION_CLOSED`。
    public func close() {
        lock.lock()
        if closed {
            lock.unlock()
            return
        }
        closed = true
        let current = handle
        handle = 0
        lock.unlock()

        if current != 0 {
            _ = hv_session_destroy(current)
        }
    }

    public func sessionInfo() throws -> CoreVersionInfo {
        let raw = try lockedRawCall { handle in
            HvCoreNative.takeString(hv_session_info(handle))
        }
        let value = try Self.parseEnvelope(raw)
        return try HvJSON.decode(CoreVersionInfo.self, from: value)
    }

    /// 同步调用（内部加锁串行化同一会话的全部 C 调用）。
    public func callSync(_ method: String, payload: [String: Any]? = nil) throws -> Any {
        let payloadJson = try HvJSON.serializeObject(payload ?? [String: Any]())
        let raw = try lockedRawCall { handle in
            method.withCString { methodPointer in
                payloadJson.withCString { payloadPointer in
                    HvCoreNative.takeString(hv_session_call(handle, methodPointer, payloadPointer))
                }
            }
        }
        return try Self.parseEnvelope(raw)
    }

    /// 在后台队列执行一次同步 FFI 调用，不阻塞主线程。
    public func call(_ method: String, payload: [String: Any]? = nil) async throws -> Any {
        let box = PayloadBox(payload)
        return try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Any, Error>) in
            Self.workQueue.async {
                do {
                    continuation.resume(returning: try self.callSync(method, payload: box.value))
                } catch {
                    continuation.resume(throwing: error)
                }
            }
        }
    }

    /// 提交异步任务（`hv_task_submit`）并轮询 `hv_task_poll` 直到 done/failed/cancelled。
    public func executeTask(
        _ method: String,
        payload: [String: Any]? = nil,
        pollInterval: TimeInterval = 0.1,
        onState: (@Sendable (String) -> Void)? = nil
    ) async throws -> Any {
        try Task.checkCancellation()
        let payloadJson = try HvJSON.serializeObject(payload ?? [String: Any]())
        let box = JSONStringBox(payloadJson)
        let taskHandle: UInt64 = try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<UInt64, Error>) in
            Self.workQueue.async {
                do {
                    let submitted = try self.submitTaskSync(method: method, payloadJson: box.value)
                    continuation.resume(returning: submitted)
                } catch {
                    continuation.resume(throwing: error)
                }
            }
        }

        let intervalNs = UInt64(max(0.005, pollInterval) * 1_000_000_000)
        while true {
            if Task.isCancelled {
                _ = hv_task_cancel(taskHandle)
                throw CancellationError()
            }

            let raw = HvCoreNative.takeString(hv_task_poll(taskHandle))
            let state = try Self.parseTaskPoll(raw)

            switch state {
            case .pending, .running:
                onState?(state.name)
                do {
                    try await Task.sleep(nanoseconds: intervalNs)
                } catch {
                    _ = hv_task_cancel(taskHandle)
                    throw CancellationError()
                }
            case .done(let value):
                onState?("done")
                return value
            case .failed:
                onState?("failed")
                throw Self.buildError(fromRawEnvelope: raw)
            case .cancelled:
                onState?("cancelled")
                throw CancellationError()
            }
        }
    }

    public func cancelTask(_ taskHandle: UInt64) -> Bool {
        hv_task_cancel(taskHandle) == 1
    }

    // MARK: - 内部实现

    private struct PayloadBox: @unchecked Sendable {
        let value: [String: Any]?

        init(_ value: [String: Any]?) {
            self.value = value
        }
    }

    private struct JSONStringBox: @unchecked Sendable {
        let value: String

        init(_ value: String) {
            self.value = value
        }
    }

    private func lockedRawCall(_ body: (UInt64) throws -> String) throws -> String {
        lock.lock()
        defer { lock.unlock() }
        guard !closed && handle != 0 else {
            throw HvCoreError(code: "SESSION_CLOSED", message: "核心会话已关闭。")
        }
        return try body(handle)
    }

    private func submitTaskSync(method: String, payloadJson: String) throws -> UInt64 {
        lock.lock()
        defer { lock.unlock() }
        guard !closed && handle != 0 else {
            throw HvCoreError(code: "SESSION_CLOSED", message: "核心会话已关闭。")
        }
        let id: UInt64 = method.withCString { methodPointer in
            payloadJson.withCString { payloadPointer in
                hv_task_submit(handle, methodPointer, payloadPointer)
            }
        }
        guard id != 0 else {
            throw Self.lastErrorError(fallback: "异步任务提交失败。")
        }
        return id
    }

    private static func lastErrorError(fallback: String) -> HvCoreError {
        let raw = HvCoreNative.lastError()
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            return HvCoreError(code: "FFI", message: fallback)
        }
        if let data = trimmed.data(using: .utf8),
           let object = try? JSONSerialization.jsonObject(with: data),
           let dict = object as? [String: Any] {
            return buildError(fromErrorObject: dict, rawJson: raw)
        }
        return HvCoreError(code: "FFI", message: "\(fallback) \(raw)", rawJson: raw)
    }

    private static func parseEnvelope(_ raw: String) throws -> Any {
        guard !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw HvCoreError(code: "FFI", message: "核心返回了空响应。")
        }
        guard let data = raw.data(using: .utf8),
              let object = try? JSONSerialization.jsonObject(with: data),
              let envelope = object as? [String: Any] else {
            throw HvCoreError(code: "FFI", message: "核心返回的 JSON 信封无效。", rawJson: raw)
        }
        guard let apiVersion = HvJSON.anyInt(envelope["apiVersion"]) else {
            throw HvCoreError(code: "FFI", message: "核心响应缺少 apiVersion。", rawJson: raw)
        }
        guard apiVersion == Int(HvCoreNative.expectedApiVersion) else {
            throw HvCoreError(
                code: "FFI_VERSION",
                message: "核心响应 apiVersion 不兼容：期望 \(HvCoreNative.expectedApiVersion)，实际 \(apiVersion)。",
                rawJson: raw
            )
        }
        guard let ok = HvJSON.anyBool(envelope["ok"]) else {
            throw HvCoreError(code: "FFI", message: "核心信封缺少 ok 字段。", rawJson: raw)
        }
        if ok {
            return envelope["value"] ?? NSNull()
        }
        throw buildError(fromEnvelope: envelope, rawJson: raw)
    }

    private static func buildError(fromRawEnvelope raw: String) -> HvCoreError {
        guard let data = raw.data(using: .utf8),
              let object = try? JSONSerialization.jsonObject(with: data),
              let envelope = object as? [String: Any] else {
            return HvCoreError(code: "FFI", message: "核心返回的任务错误信封无效。", rawJson: raw)
        }
        return buildError(fromEnvelope: envelope, rawJson: raw)
    }

    private static func buildError(fromEnvelope envelope: [String: Any], rawJson: String) -> HvCoreError {
        guard let errorObject = envelope["error"] as? [String: Any] else {
            return HvCoreError(code: "FFI", message: "核心返回了失败状态但没有 error 字段。", rawJson: rawJson)
        }
        return buildError(fromErrorObject: errorObject, rawJson: rawJson)
    }

    private static func buildError(fromErrorObject errorObject: [String: Any], rawJson: String?) -> HvCoreError {
        let code = (errorObject["code"] as? String) ?? "FFI"
        let message = (errorObject["message"] as? String) ?? code
        let status = HvJSON.anyInt(errorObject["status"])
        var diagnostics: [String: String] = [:]
        if let rawDiagnostics = errorObject["diagnostics"] as? [String: Any] {
            for (key, value) in rawDiagnostics {
                if let text = value as? String {
                    diagnostics[key] = text
                } else {
                    diagnostics[key] = String(describing: value)
                }
            }
        }
        return HvCoreError(code: code, message: message, status: status, diagnostics: diagnostics, rawJson: rawJson)
    }

    private enum TaskPollState {
        case pending
        case running
        case done(Any)
        case failed
        case cancelled

        var name: String {
            switch self {
            case .pending: return "pending"
            case .running: return "running"
            case .done(_): return "done"
            case .failed: return "failed"
            case .cancelled: return "cancelled"
            }
        }
    }

    private static func parseTaskPoll(_ raw: String) throws -> TaskPollState {
        guard !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw HvCoreError(code: "FFI", message: "核心返回了空的任务状态。")
        }
        guard let data = raw.data(using: .utf8),
              let object = try? JSONSerialization.jsonObject(with: data),
              let envelope = object as? [String: Any] else {
            throw HvCoreError(code: "FFI", message: "核心返回的任务状态不是有效 JSON。", rawJson: raw)
        }
        guard let apiVersion = HvJSON.anyInt(envelope["apiVersion"]) else {
            throw HvCoreError(code: "FFI", message: "核心响应缺少 apiVersion。", rawJson: raw)
        }
        guard apiVersion == Int(HvCoreNative.expectedApiVersion) else {
            throw HvCoreError(
                code: "FFI_VERSION",
                message: "核心响应 apiVersion 不兼容：期望 \(HvCoreNative.expectedApiVersion)，实际 \(apiVersion)。",
                rawJson: raw
            )
        }
        guard let state = envelope["state"] as? String else {
            throw buildError(fromEnvelope: envelope, rawJson: raw)
        }
        switch state {
        case "pending":
            return .pending
        case "running":
            return .running
        case "done":
            let ok = HvJSON.anyBool(envelope["ok"]) ?? false
            if ok {
                return .done(envelope["value"] ?? NSNull())
            }
            throw buildError(fromEnvelope: envelope, rawJson: raw)
        case "failed":
            throw buildError(fromEnvelope: envelope, rawJson: raw)
        case "cancelled":
            return .cancelled
        default:
            throw HvCoreError(code: "FFI", message: "未知的任务状态：\(state)", rawJson: raw)
        }
    }
}
