using HolyVideo.Windows.Core.Models;

namespace HolyVideo.Windows.Core.Services;

public interface IPluginService
{
    Task<PluginManifest> LoadAsync(string key, string script, CancellationToken cancellationToken = default);
    Task<bool> UnloadAsync(string key, CancellationToken cancellationToken = default);
    Task<PluginManifest?> ManifestAsync(string key, CancellationToken cancellationToken = default);
    Task<PluginPageResult> FeedAsync(string key, string feed, int page = 1, CancellationToken cancellationToken = default);
    Task<PluginPageResult> SearchAsync(string key, string keyword, int page = 1, CancellationToken cancellationToken = default);
    Task<PluginDetail> DetailAsync(string key, string id, CancellationToken cancellationToken = default);
    Task<IReadOnlyList<PluginVideo>> VideosAsync(string key, string id, string? episodeId = null, CancellationToken cancellationToken = default);
}
