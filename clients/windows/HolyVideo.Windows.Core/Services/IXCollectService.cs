using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Models;

namespace HolyVideo.Windows.Core.Services;

public interface IXCollectService
{
    Task<XCollectResult> CollectAsync(
        XCollectRequestModel request,
        CancellationToken cancellationToken = default,
        Action<string>? onState = null);

    Task<JsonNode?> ParseUserAsync(string json, CancellationToken cancellationToken = default);
    Task<JsonNode?> ParseTimelineAsync(string json, CancellationToken cancellationToken = default);
    Task<JsonNode?> ParseTweetAsync(string json, CancellationToken cancellationToken = default);
}
