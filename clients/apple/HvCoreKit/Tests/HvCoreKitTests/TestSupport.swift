import Foundation
import XCTest
@testable import HvCoreKit

enum TestSupport {
    static func fixtureText(_ name: String) throws -> String {
        let nsName = name as NSString
        let base = nsName.deletingPathExtension
        let ext = nsName.pathExtension
        var candidates: [URL] = []
        if let url = Bundle.module.url(forResource: name, withExtension: nil, subdirectory: "Fixtures") {
            candidates.append(url)
        }
        if let url = Bundle.module.url(forResource: base, withExtension: ext, subdirectory: "Fixtures") {
            candidates.append(url)
        }
        if let resourceURL = Bundle.module.resourceURL {
            candidates.append(resourceURL.appendingPathComponent("Fixtures").appendingPathComponent(name))
            candidates.append(resourceURL.appendingPathComponent(name))
        }
        for url in candidates where FileManager.default.fileExists(atPath: url.path) {
            return try String(contentsOf: url, encoding: .utf8)
        }
        throw NSError(
            domain: "HvCoreKitTests",
            code: 1,
            userInfo: [NSLocalizedDescriptionKey: "找不到测试资源 \(name)，候选路径：\(candidates.map(\.path))"]
        )
    }

    static func tempDirectory(_ prefix: String) throws -> URL {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("\(prefix)-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    static func decodeJSON(_ text: String) -> Any? {
        guard let data = text.data(using: .utf8) else { return nil }
        return try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed])
    }

    static func expectSyncError(_ expectedCode: String?, file: StaticString = #filePath, line: UInt = #line, _ body: () throws -> Void) -> HvCoreError? {
        do {
            try body()
            XCTFail("预期抛出 HvCoreError", file: file, line: line)
            return nil
        } catch let error as HvCoreError {
            if let expectedCode = expectedCode {
                XCTAssertEqual(error.code, expectedCode, "实际消息：\(error.message)", file: file, line: line)
            }
            return error
        } catch {
            XCTFail("预期 HvCoreError，实际 \(error)", file: file, line: line)
            return nil
        }
    }

    static func expectAsyncError(_ expectedCode: String?, file: StaticString = #filePath, line: UInt = #line, _ body: () async throws -> Void) async -> HvCoreError? {
        do {
            try await body()
            XCTFail("预期抛出 HvCoreError", file: file, line: line)
            return nil
        } catch let error as HvCoreError {
            if let expectedCode = expectedCode {
                XCTAssertEqual(error.code, expectedCode, "实际消息：\(error.message)", file: file, line: line)
            }
            return error
        } catch {
            XCTFail("预期 HvCoreError，实际 \(error)", file: file, line: line)
            return nil
        }
    }
}
