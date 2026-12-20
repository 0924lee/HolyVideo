using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.Services;

/// <summary>本地收藏与观看历史（不回写任何外部站点）。</summary>
public sealed class LibraryService : ILibraryService
{
    private readonly IHvCoreClient _client;

    public LibraryService(IHvCoreClient client)
    {
        _client = client;
    }

    public async Task<IReadOnlyList<FavoriteRecord>> ListFavoritesAsync(CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("storage.favorites", null, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<List<FavoriteRecord>>(value) ?? new List<FavoriteRecord>();
    }

    public async Task AddFavoriteAsync(FavoriteRecord favorite, CancellationToken cancellationToken = default)
    {
        await _client.CallAsync(
            "storage.upsert_favorite",
            new Dictionary<string, object?> { ["favorite"] = favorite },
            cancellationToken).ConfigureAwait(false);
    }

    public async Task<bool> RemoveFavoriteAsync(string siteKey, string dramaId, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync(
            "storage.delete_favorite",
            new Dictionary<string, object?> { ["siteKey"] = siteKey, ["dramaId"] = dramaId },
            cancellationToken).ConfigureAwait(false);
        return value is JsonObject obj && JsonSupport.TryReadBool(obj["deleted"], out var deleted) && deleted;
    }

    public async Task<IReadOnlyList<HistoryRecord>> ListHistoryAsync(CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("storage.history", null, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<List<HistoryRecord>>(value) ?? new List<HistoryRecord>();
    }

    public async Task SaveHistoryAsync(HistoryRecord history, CancellationToken cancellationToken = default)
    {
        await _client.CallAsync(
            "storage.upsert_history",
            new Dictionary<string, object?> { ["history"] = history },
            cancellationToken).ConfigureAwait(false);
    }

    public async Task<bool> RemoveHistoryAsync(string siteKey, string dramaId, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync(
            "storage.delete_history",
            new Dictionary<string, object?> { ["siteKey"] = siteKey, ["dramaId"] = dramaId },
            cancellationToken).ConfigureAwait(false);
        return value is JsonObject obj && JsonSupport.TryReadBool(obj["deleted"], out var deleted) && deleted;
    }
}
