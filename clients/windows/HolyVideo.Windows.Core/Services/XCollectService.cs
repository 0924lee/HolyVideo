using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.Services;

/// <summary>X 采集服务：x.collect 通过 FFI 异步任务执行（不阻塞会话轮询）。</summary>
public sealed class XCollectService : IXCollectService
{
    private readonly IHvCoreClient _client;

    public XCollectService(IHvCoreClient client)
    {
        _client = client;
    }

    public async Task<XCollectResult> CollectAsync(
        XCollectRequestModel request,
        CancellationToken cancellationToken = default,
        Action<string>? onState = null)
    {
        var payload = new Dictionary<string, object?>
        {
            ["handle"] = request.Handle,
            ["userId"] = request.UserId,
            ["authToken"] = request.AuthToken,
            ["ct0"] = request.Ct0,
            ["includeRetweets"] = request.IncludeRetweets,
            ["skipReplies"] = request.SkipReplies,
            ["keepForeignVideos"] = request.KeepForeignVideos,
            ["limit"] = request.Limit,
        };

        var value = await _client.ExecuteTaskAsync(
            "x.collect",
            payload,
            TimeSpan.FromMilliseconds(250),
            cancellationToken,
            onState).ConfigureAwait(false);

        var result = JsonSupport.Deserialize<XCollectResult>(value);
        if (result is null)
        {
            throw new HvCoreException("XCOLLECT", "核心返回了空的采集结果。");
        }

        return result;
    }

    public Task<JsonNode?> ParseUserAsync(string json, CancellationToken cancellationToken = default)
    {
        return _client.CallAsync("x.parse_user", new Dictionary<string, object?> { ["json"] = json }, cancellationToken);
    }

    public Task<JsonNode?> ParseTimelineAsync(string json, CancellationToken cancellationToken = default)
    {
        return _client.CallAsync("x.parse_timeline", new Dictionary<string, object?> { ["json"] = json }, cancellationToken);
    }

    public Task<JsonNode?> ParseTweetAsync(string json, CancellationToken cancellationToken = default)
    {
        return _client.CallAsync("x.parse_tweet", new Dictionary<string, object?> { ["json"] = json }, cancellationToken);
    }
}
