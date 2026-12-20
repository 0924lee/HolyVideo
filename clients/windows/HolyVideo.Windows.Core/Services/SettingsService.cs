using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.Services;

/// <summary>基于 core SQLite settings 表的键值设置服务（非敏感设置）。</summary>
public sealed class SettingsService : ISettingsService
{
    private readonly IHvCoreClient _client;

    public SettingsService(IHvCoreClient client)
    {
        _client = client;
    }

    public async Task<string?> GetAsync(string key, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync(
            "storage.get_setting",
            new Dictionary<string, object?> { ["key"] = key },
            cancellationToken).ConfigureAwait(false);
        if (value is JsonObject obj && obj["value"] is JsonValue text && text.TryGetValue<string>(out var result))
        {
            return result;
        }

        return null;
    }

    public async Task SetAsync(string key, string value, CancellationToken cancellationToken = default)
    {
        await _client.CallAsync(
            "storage.set_setting",
            new Dictionary<string, object?> { ["key"] = key, ["value"] = value },
            cancellationToken).ConfigureAwait(false);
    }

    public async Task<IReadOnlyDictionary<string, string>> GetAllAsync(CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("storage.all_settings", null, cancellationToken).ConfigureAwait(false);
        var result = new Dictionary<string, string>(StringComparer.Ordinal);
        if (value is JsonObject obj)
        {
            foreach (var pair in obj)
            {
                if (pair.Value is JsonValue text && text.TryGetValue<string>(out var settingValue))
                {
                    result[pair.Key] = settingValue;
                }
            }
        }

        return result;
    }

    public async Task<bool> DeleteAsync(string key, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync(
            "storage.delete_setting",
            new Dictionary<string, object?> { ["key"] = key },
            cancellationToken).ConfigureAwait(false);
        return value is JsonObject obj && JsonSupport.TryReadBool(obj["deleted"], out var deleted) && deleted;
    }
}
