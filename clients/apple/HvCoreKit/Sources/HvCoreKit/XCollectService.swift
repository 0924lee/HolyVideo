import Foundation

/// X 采集服务：`x.collect` 通过异步任务执行（不阻塞会话调用），并封装解析辅助方法。
public final class XCollectService: @unchecked Sendable {
    private let client: HvCoreClient

    public init(client: HvCoreClient) {
        self.client = client
    }

    public func collect(
        request: XCollectRequestModel,
        pollInterval: TimeInterval = 0.25,
        onState: (@Sendable (String) -> Void)? = nil
    ) async throws -> XCollectResult {
        let payload: [String: Any] = [
            "handle": request.handle,
            "userId": request.userId,
            "authToken": request.authToken,
            "ct0": request.ct0,
            "includeRetweets": request.includeRetweets,
            "skipReplies": request.skipReplies,
            "keepForeignVideos": request.keepForeignVideos,
            "limit": request.limit
        ]
        let value = try await client.executeTask(
            "x.collect",
            payload: payload,
            pollInterval: pollInterval,
            onState: onState
        )
        return try HvJSON.decode(XCollectResult.self, from: value)
    }

    public func parseUser(json: String) async throws -> XUserProfile? {
        let value = try await client.call("x.parse_user", payload: ["json": json])
        if value is NSNull { return nil }
        return try HvJSON.decode(XUserProfile.self, from: value)
    }

    public func parseTimeline(json: String) async throws -> XTimelinePage {
        let value = try await client.call("x.parse_timeline", payload: ["json": json])
        return try HvJSON.decode(XTimelinePage.self, from: value)
    }

    public func parseTweet(json: String) async throws -> XRawPost? {
        let value = try await client.call("x.parse_tweet", payload: ["json": json])
        if value is NSNull { return nil }
        return try HvJSON.decode(XRawPost.self, from: value)
    }
}
