import Foundation

/// 轻量文件日志：写入 Application Support/HolyVideo/logs/holyvideo.log，不记录凭据。
final class AppLogger: @unchecked Sendable {
    let directory: URL
    private let lock = NSLock()
    private let formatter = ISO8601DateFormatter()

    var logFilePath: String {
        directory.appendingPathComponent("holyvideo.log").path
    }

    init(directory: URL) {
        self.directory = directory
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    func info(_ message: String) {
        write("INFO", message)
    }

    func warn(_ message: String) {
        write("WARN", message)
    }

    func error(_ message: String) {
        write("ERROR", message)
    }

    func readLogTail(maxBytes: Int = 64 * 1024) -> String {
        lock.lock()
        defer { lock.unlock() }
        guard let data = try? Data(contentsOf: URL(fileURLWithPath: logFilePath)), !data.isEmpty else {
            return ""
        }
        let slice = data.count > maxBytes ? data.suffix(maxBytes) : data
        return String(decoding: slice, as: UTF8.self)
    }

    private func write(_ level: String, _ message: String) {
        lock.lock()
        defer { lock.unlock() }
        let line = "\(formatter.string(from: Date())) [\(level)] \(message)\n"
        guard let data = line.data(using: .utf8) else { return }
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let url = URL(fileURLWithPath: logFilePath)
        if FileManager.default.fileExists(atPath: url.path), let handle = FileHandle(forWritingAtPath: url.path) {
            handle.seekToEndOfFile()
            handle.write(data)
            handle.closeFile()
        } else {
            try? data.write(to: url, options: .atomic)
        }
    }
}
