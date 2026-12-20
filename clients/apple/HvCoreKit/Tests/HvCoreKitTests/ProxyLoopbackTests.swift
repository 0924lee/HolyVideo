import XCTest
import Foundation
import Darwin
@testable import HvCoreKit

private struct RawHTTPResponse {
    let status: Int
    let headers: [String: String]
    let body: Data
}

private func sendAll(_ fd: Int32, _ data: Data) {
    data.withUnsafeBytes { raw in
        guard let base = raw.bindMemory(to: UInt8.self).baseAddress else { return }
        var sent = 0
        while sent < raw.count {
            let written = send(fd, base + sent, raw.count - sent, 0)
            if written <= 0 {
                break
            }
            sent += written
        }
    }
}

private func loopbackAddress() -> in_addr {
    var address = in_addr()
    address.s_addr = "127.0.0.1".withCString { inet_addr($0) }
    return address
}

private final class MockUpstreamServer: @unchecked Sendable {
    let port: UInt16
    private var listenFD: Int32
    private let lock = NSLock()
    private var stopped = false
    private var captured: [[String: String]] = []
    private let queue = DispatchQueue(label: "holyvideo.test.mock-upstream")

    init() throws {
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        guard fd >= 0 else {
            throw NSError(domain: "MockUpstream", code: Int(errno), userInfo: [NSLocalizedDescriptionKey: "socket 失败"])
        }
        var reuse: Int32 = 1
        _ = setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &reuse, socklen_t(MemoryLayout<Int32>.size))

        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = 0
        addr.sin_addr = loopbackAddress()
        let bindResult = withUnsafePointer(to: &addr) { pointer in
            pointer.withMemoryRebound(to: sockaddr.self, capacity: 1) { rebound in
                bind(fd, rebound, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        guard bindResult == 0 else {
            let code = errno
            close(fd)
            throw NSError(domain: "MockUpstream", code: Int(code), userInfo: [NSLocalizedDescriptionKey: "bind 失败"])
        }
        guard listen(fd, 8) == 0 else {
            let code = errno
            close(fd)
            throw NSError(domain: "MockUpstream", code: Int(code), userInfo: [NSLocalizedDescriptionKey: "listen 失败"])
        }
        var bound = sockaddr_in()
        var boundLength = socklen_t(MemoryLayout<sockaddr_in>.size)
        let nameResult = withUnsafeMutablePointer(to: &bound) { pointer in
            pointer.withMemoryRebound(to: sockaddr.self, capacity: 1) { rebound in
                getsockname(fd, rebound, &boundLength)
            }
        }
        guard nameResult == 0 else {
            let code = errno
            close(fd)
            throw NSError(domain: "MockUpstream", code: Int(code), userInfo: [NSLocalizedDescriptionKey: "getsockname 失败"])
        }
        self.port = UInt16(bigEndian: bound.sin_port)
        self.listenFD = fd
        let flags = fcntl(fd, F_GETFL, 0)
        _ = fcntl(fd, F_SETFL, flags | O_NONBLOCK)
        queue.async { [weak self] in
            guard let self = self else { return }
            self.acceptLoop(fd)
        }
    }

    deinit {
        stop()
    }

    func stop() {
        lock.lock()
        if stopped {
            lock.unlock()
            return
        }
        stopped = true
        let fd = listenFD
        listenFD = -1
        lock.unlock()
        if fd >= 0 {
            close(fd)
        }
    }

    func snapshot() -> [[String: String]] {
        lock.lock()
        defer { lock.unlock() }
        return captured
    }

    private func isStopped() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return stopped
    }

    private func acceptLoop(_ fd: Int32) {
        while !isStopped() {
            let client = accept(fd, nil, nil)
            if client >= 0 {
                handleClient(client)
            } else {
                usleep(5_000)
            }
        }
    }

    private func handleClient(_ client: Int32) {
        defer { close(client) }
        var timeout = timeval()
        timeout.tv_sec = 3
        timeout.tv_usec = 0
        _ = setsockopt(client, SOL_SOCKET, SO_RCVTIMEO, &timeout, socklen_t(MemoryLayout<timeval>.size))

        var buffer: [UInt8] = []
        buffer.reserveCapacity(2048)
        var byte: UInt8 = 0
        while buffer.count < 65_536 {
            let n = read(client, &byte, 1)
            if n <= 0 { break }
            buffer.append(byte)
            if buffer.count >= 4
                && buffer[buffer.count - 4] == 13
                && buffer[buffer.count - 3] == 10
                && buffer[buffer.count - 2] == 13
                && buffer[buffer.count - 1] == 10 {
                break
            }
        }

        let text = String(decoding: buffer, as: UTF8.self)
        let lines = text.components(separatedBy: "\r\n").filter { !$0.isEmpty }
        var headers: [String: String] = [:]
        for line in lines.dropFirst() {
            guard let index = line.firstIndex(of: ":") else { continue }
            let name = line[..<index].trimmingCharacters(in: .whitespaces).lowercased()
            let value = line[line.index(after: index)...].trimmingCharacters(in: .whitespaces)
            if !name.isEmpty {
                headers[name] = value
            }
        }
        lock.lock()
        captured.append(headers)
        lock.unlock()

        let response = "HTTP/1.1 206 Partial Content\r\n"
            + "Content-Type: video/mp4\r\n"
            + "Content-Length: 5\r\n"
            + "Content-Range: bytes 0-4/11\r\n"
            + "Accept-Ranges: bytes\r\n"
            + "Connection: close\r\n\r\n"
            + "hello"
        sendAll(client, Data(response.utf8))
        _ = shutdown(client, SHUT_WR)

        // 优雅半关闭后继续读取直到对端关闭或超时，避免对端缓冲区仍有未读数据时触发 RST。
        var drain = [UInt8](repeating: 0, count: 256)
        while true {
            let n = drain.withUnsafeMutableBytes { read(client, $0.baseAddress, $0.count) }
            if n <= 0 { break }
        }
    }
}

private func rawHTTPGet(port: UInt16, path: String, headers: [String: String]) throws -> RawHTTPResponse {
    let fd = socket(AF_INET, SOCK_STREAM, 0)
    guard fd >= 0 else {
        throw NSError(domain: "RawHTTP", code: Int(errno), userInfo: [NSLocalizedDescriptionKey: "socket 失败"])
    }
    defer { close(fd) }

    var timeout = timeval()
    timeout.tv_sec = 10
    timeout.tv_usec = 0
    _ = setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &timeout, socklen_t(MemoryLayout<timeval>.size))
    _ = setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &timeout, socklen_t(MemoryLayout<timeval>.size))

    var addr = sockaddr_in()
    addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
    addr.sin_family = sa_family_t(AF_INET)
    addr.sin_port = port.bigEndian
    addr.sin_addr = loopbackAddress()
    let connectResult = withUnsafePointer(to: &addr) { pointer in
        pointer.withMemoryRebound(to: sockaddr.self, capacity: 1) { rebound in
            connect(fd, rebound, socklen_t(MemoryLayout<sockaddr_in>.size))
        }
    }
    guard connectResult == 0 else {
        throw NSError(domain: "RawHTTP", code: Int(errno), userInfo: [NSLocalizedDescriptionKey: "connect 失败 errno=\(errno)"])
    }

    var request = "GET \(path) HTTP/1.1\r\nHost: 127.0.0.1:\(port)\r\n"
    for (name, value) in headers {
        request += "\(name): \(value)\r\n"
    }
    request += "Connection: close\r\n\r\n"
    sendAll(fd, Data(request.utf8))

    var response = Data()
    var buffer = [UInt8](repeating: 0, count: 4096)
    while true {
        let n = buffer.withUnsafeMutableBytes { read(fd, $0.baseAddress, $0.count) }
        if n <= 0 { break }
        response.append(contentsOf: buffer[0..<n])
    }

    let separator = Data("\r\n\r\n".utf8)
    guard let range = response.range(of: separator) else {
        throw NSError(domain: "RawHTTP", code: 1, userInfo: [NSLocalizedDescriptionKey: "HTTP 响应缺少头部结束标记"])
    }
    let headData = response.subdata(in: 0..<range.lowerBound)
    let body = response.subdata(in: range.upperBound..<response.endIndex)
    let headText = String(decoding: headData, as: UTF8.self)
    let lines = headText.components(separatedBy: "\r\n")
    guard let statusLine = lines.first else {
        throw NSError(domain: "RawHTTP", code: 2, userInfo: [NSLocalizedDescriptionKey: "HTTP 响应缺少状态行"])
    }
    let parts = statusLine.split(separator: " ")
    guard parts.count >= 2, let status = Int(parts[1]) else {
        throw NSError(domain: "RawHTTP", code: 3, userInfo: [NSLocalizedDescriptionKey: "HTTP 状态行无法解析：\(statusLine)"])
    }
    var responseHeaders: [String: String] = [:]
    for line in lines.dropFirst() {
        guard let index = line.firstIndex(of: ":") else { continue }
        let name = line[..<index].trimmingCharacters(in: .whitespaces).lowercased()
        let value = line[line.index(after: index)...].trimmingCharacters(in: .whitespaces)
        responseHeaders[name] = value
    }
    return RawHTTPResponse(status: status, headers: responseHeaders, body: body)
}

final class ProxyLoopbackTests: XCTestCase {
    func testProxyForwardsRangeAndCustomHeaders() async throws {
        let server = try MockUpstreamServer()
        defer { server.stop() }

        let client = try HvCoreClient.open()
        defer { client.close() }
        let proxy = ProxyService(client: client)

        let info = try await proxy.start(port: 0)
        XCTAssertTrue(info.address.hasPrefix("127.0.0.1:"))
        XCTAssertGreaterThan(info.port, 0)
        XCTAssertTrue(info.baseUrl.hasPrefix("http://127.0.0.1:"))

        let upstreamURL = "http://127.0.0.1:\(server.port)/media/clip.mp4"
        let localURLString = try await proxy.addRoute(
            url: upstreamURL,
            headers: [
                "Referer": "https://site.example/watch",
                "Cookie": "sid=ffi",
                "User-Agent": "FFIProxy/1.0"
            ]
        )
        XCTAssertTrue(localURLString.hasPrefix("http://127.0.0.1:"))
        let localURL = try XCTUnwrap(URL(string: localURLString))
        let localPort = try XCTUnwrap(localURL.port.flatMap { UInt16(exactly: $0) })

        let response = try rawHTTPGet(port: localPort, path: localURL.path, headers: ["Range": "bytes=0-4"])
        XCTAssertEqual(response.status, 206)
        XCTAssertEqual(String(decoding: response.body, as: UTF8.self), "hello")
        XCTAssertEqual(response.headers["content-range"], "bytes 0-4/11")

        let captured = server.snapshot()
        XCTAssertEqual(captured.count, 1)
        let upstreamHeaders = captured[0]
        XCTAssertEqual(upstreamHeaders["range"], "bytes=0-4")
        XCTAssertEqual(upstreamHeaders["referer"], "https://site.example/watch")
        XCTAssertEqual(upstreamHeaders["cookie"], "sid=ffi")
        XCTAssertEqual(upstreamHeaders["user-agent"], "FFIProxy/1.0")

        let status = try await proxy.status()
        XCTAssertTrue(status.running)
        XCTAssertEqual(status.routes, 1)

        let stopped = try await proxy.stop()
        XCTAssertTrue(stopped)
        let statusAfter = try await proxy.status()
        XCTAssertFalse(statusAfter.running)
    }
}
