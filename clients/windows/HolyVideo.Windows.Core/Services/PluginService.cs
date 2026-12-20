using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.Services;

/// <summary>Park 插件源服务（rquickjs 真实执行 park_runtime.js 插件脚本）。</summary>
public sealed class PluginService : IPluginService
{
    private readonly IHvCoreClient _client;

    public PluginService(IHvCoreClient client)
    {
        _client = client;
    }

    public async Task<PluginManifest> LoadAsync(string key, string script, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync(
            "plugin.load",
            new Dictionary<string, object?> { ["key"] = key, ["script"] = script },
            cancellationToken).ConfigureAwait(false);
        if (value is JsonObject wrapper && wrapper["manifest"] is JsonNode manifestNode)
        {
            var manifest = JsonSupport.Deserialize<PluginManifest>(manifestNode);
            if (manifest is not null)
            {
                return manifest;
            }
        }

        throw new HvCoreException("PLUGIN", "核心返回了空的插件清单。");
    }

    public async Task<bool> UnloadAsync(string key, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync(
            "plugin.unload",
            new Dictionary<string, object?> { ["key"] = key },
            cancellationToken).ConfigureAwait(false);
        return value is JsonObject obj && JsonSupport.TryReadBool(obj["unloaded"], out var unloaded) && unloaded;
    }

    public async Task<PluginManifest?> ManifestAsync(string key, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync(
            "plugin.manifest",
            new Dictionary<string, object?> { ["key"] = key },
            cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<PluginManifest>(value);
    }

    public async Task<PluginPageResult> FeedAsync(string key, string feed, int page = 1, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync(
            "plugin.feed",
            new Dictionary<string, object?>
            {
                ["key"] = key,
                ["feed"] = feed,
                ["request"] = new Dictionary<string, object?> { ["page"] = page },
            },
            cancellationToken).ConfigureAwait(false);
        return PluginResultParser.ParsePage(value, page);
    }

    public async Task<PluginPageResult> SearchAsync(string key, string keyword, int page = 1, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync(
            "plugin.search",
            new Dictionary<string, object?>
            {
                ["key"] = key,
                ["request"] = new Dictionary<string, object?>
                {
                    ["keyword"] = keyword,
                    ["page"] = page,
                },
            },
            cancellationToken).ConfigureAwait(false);
        return PluginResultParser.ParsePage(value, page);
    }

    public async Task<PluginDetail> DetailAsync(string key, string id, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync(
            "plugin.detail",
            new Dictionary<string, object?> { ["key"] = key, ["id"] = id },
            cancellationToken).ConfigureAwait(false);
        return PluginResultParser.ParseDetail(value);
    }

    public async Task<IReadOnlyList<PluginVideo>> VideosAsync(string key, string id, string? episodeId = null, CancellationToken cancellationToken = default)
    {
        var payload = new Dictionary<string, object?>
        {
            ["key"] = key,
            ["id"] = id,
            ["episodeId"] = string.IsNullOrWhiteSpace(episodeId) ? "_" : episodeId,
        };
        var value = await _client.CallAsync("plugin.videos", payload, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<List<PluginVideo>>(value) ?? new List<PluginVideo>();
    }
}
