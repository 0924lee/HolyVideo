using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.Services;

public sealed class TelegramService : ITelegramService
{
    private readonly IHvCoreClient _client;

    public TelegramService(IHvCoreClient client)
    {
        _client = client;
    }

    public async Task<TdJsonStatus> GetTdJsonStatusAsync(string? configuredPath = null, CancellationToken cancellationToken = default)
    {
        if (!string.IsNullOrWhiteSpace(configuredPath))
        {
            // core 的 DynamicTdJson::load_default 优先读取 HV_TDJSON_PATH。
            Environment.SetEnvironmentVariable("HV_TDJSON_PATH", configuredPath!.Trim());
        }

        var value = await _client.CallAsync("telegram.tdjson_status", null, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<TdJsonStatus>(value) ?? new TdJsonStatus { Loaded = false, Error = "核心未返回 tdjson 状态。" };
    }

    public async Task<TelegramTarget?> ParseLinkAsync(string input, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("telegram.links", new Dictionary<string, object?> { ["input"] = input }, cancellationToken).ConfigureAwait(false);
        if (value is null)
        {
            return null;
        }

        return JsonSupport.Deserialize<TelegramTarget>(value);
    }

    public async Task<string?> GetAuthPhaseAsync(string updateName, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("telegram.auth_phase", new Dictionary<string, object?> { ["name"] = updateName }, cancellationToken).ConfigureAwait(false);
        return value is null ? null : JsonSupport.TryReadString(value);
    }

    public async Task<string> BuildCatalogDocumentAsync(
        string title,
        string username,
        long chatId,
        IReadOnlyList<TelegramVideoMessage> videos,
        CancellationToken cancellationToken = default)
    {
        var payload = new Dictionary<string, object?>
        {
            ["title"] = title,
            ["username"] = username,
            ["chatId"] = chatId,
            ["videos"] = videos,
        };
        var value = await _client.CallAsync("telegram.catalog_document", payload, cancellationToken).ConfigureAwait(false);
        if (value is JsonObject obj && JsonSupport.TryReadString(obj["json"], out var document))
        {
            return document;
        }

        throw new HvCoreException("TELEGRAM", "核心未返回 Telegram 目录文档。");
    }
}
