using System.Collections.Concurrent;
using System.Diagnostics;
using System.Text.Json;
using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Logging;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;

namespace HolyVideo.Windows.Tests;

internal sealed class FakeHvCoreClient : IHvCoreClient
{
    public List<(string Method, string Payload)> Calls { get; } = new();
    public Dictionary<string, JsonNode?> Responses { get; } = new(StringComparer.Ordinal);
    public bool Open { get; set; } = true;

    public string LibraryName => "hv_core.dll";
    public bool IsOpen => Open;

    public void SetNode(string method, JsonNode? node)
    {
        Responses[method] = node;
    }

    public void SetJson(string method, string json)
    {
        Responses[method] = JsonNode.Parse(json);
    }

    public JsonNode? Call(string method, object? payload = null)
    {
        var payloadText = payload switch
        {
            null => "{}",
            string text => text,
            _ => JsonSerializer.Serialize(payload, HvCoreClient.JsonOptions),
        };
        Calls.Add((method, payloadText));
        if (Responses.TryGetValue(method, out var node))
        {
            return node?.DeepClone();
        }

        throw new HvCoreException("UNSUPPORTED", "fake 没有配置方法 " + method);
    }

    public Task<JsonNode?> CallAsync(string method, object? payload = null, CancellationToken cancellationToken = default)
    {
        return Task.FromResult(Call(method, payload));
    }

    public Task<JsonNode?> ExecuteTaskAsync(
        string method,
        object? payload = null,
        TimeSpan? pollInterval = null,
        CancellationToken cancellationToken = default,
        Action<string>? onState = null)
    {
        onState?.Invoke("running");
        var result = Call(method, payload);
        onState?.Invoke("done");
        return Task.FromResult(result);
    }

    public JsonNode? GetSessionInfo() => JsonNode.Parse("{\"apiVersion\":1}");

    public string VersionJson() => "{\"apiVersion\":1,\"coreVersion\":\"0.1.0\"}";

    public string LastError() => string.Empty;

    public void Dispose()
    {
    }
}

internal sealed class FakeCatalogService : ICatalogService
{
    public List<CatalogRecord> Catalogs { get; } = new();
    public Dictionary<string, List<ClipRecord>> ClipsByCatalog { get; } = new();
    public Dictionary<string, string> Exports { get; } = new();
    public CatalogImportResult? NextImportResult { get; set; }
    public int DeleteCalls { get; private set; }

    public Task<CatalogParseResult> ParseAsync(string catalogJson, bool validate = true, CancellationToken cancellationToken = default)
    {
        return Task.FromResult(new CatalogParseResult { ClipCount = 0, PlayableCount = 0 });
    }

    public Task<ClipBuild> BuildClipsAsync(string catalogJson, CancellationToken cancellationToken = default)
    {
        return Task.FromResult(new ClipBuild());
    }

    public Task<IReadOnlyList<CatalogRecord>> ListCatalogsAsync(CancellationToken cancellationToken = default)
    {
        return Task.FromResult<IReadOnlyList<CatalogRecord>>(Catalogs.ToList());
    }

    public Task<CatalogRecord?> GetCatalogAsync(string catalogId, CancellationToken cancellationToken = default)
    {
        return Task.FromResult(Catalogs.FirstOrDefault(c => c.Id == catalogId));
    }

    public Task<CatalogImportResult> ImportCatalogAsync(string catalogJson, string? fileName = null, CancellationToken cancellationToken = default)
    {
        var result = NextImportResult ?? new CatalogImportResult
        {
            Record = new CatalogRecord { Id = "cat-imported", Name = "导入目录", ClipCount = 0, PlayableCount = 0 },
            Parse = new CatalogParseResult(),
        };
        if (Catalogs.All(c => c.Id != result.Record.Id))
        {
            Catalogs.Add(result.Record);
        }

        ClipsByCatalog[result.Record.Id] = result.Clips.ToList();
        Exports[result.Record.Id] = catalogJson;
        return Task.FromResult(result);
    }

    public Task<IReadOnlyList<ClipRecord>> LoadClipsAsync(string catalogId, CancellationToken cancellationToken = default)
    {
        var clips = ClipsByCatalog.TryGetValue(catalogId, out var list) ? list.ToList() : new List<ClipRecord>();
        return Task.FromResult<IReadOnlyList<ClipRecord>>(clips);
    }

    public Task<string> ExportCatalogJsonAsync(string catalogId, CancellationToken cancellationToken = default)
    {
        if (Exports.TryGetValue(catalogId, out var json))
        {
            return Task.FromResult(json);
        }

        throw new HvCoreException("NOT_FOUND", "目录源文件不存在。");
    }

    public Task<bool> DeleteCatalogAsync(string catalogId, CancellationToken cancellationToken = default)
    {
        DeleteCalls++;
        var removed = Catalogs.RemoveAll(c => c.Id == catalogId) > 0;
        ClipsByCatalog.Remove(catalogId);
        Exports.Remove(catalogId);
        return Task.FromResult(removed);
    }
}

internal sealed class FakeProxyService : IProxyService
{
    public ProxyInfo StartInfo { get; set; } = new() { Address = "127.0.0.1:41000", Port = 41000, BaseUrl = "http://127.0.0.1:41000/" };
    public string LocalUrl { get; set; } = "http://127.0.0.1:41000/route/test";
    public Exception? Failure { get; set; }
    public int StartCalls { get; private set; }
    public string? LastUrl { get; private set; }
    public IReadOnlyDictionary<string, string>? LastHeaders { get; private set; }
    public bool Stopped { get; private set; }

    public Task<ProxyInfo> StartAsync(int port = 0, CancellationToken cancellationToken = default)
    {
        StartCalls++;
        if (Failure is not null)
        {
            throw Failure;
        }

        return Task.FromResult(StartInfo);
    }

    public Task<string> AddRouteAsync(string url, IReadOnlyDictionary<string, string>? headers = null, CancellationToken cancellationToken = default)
    {
        if (Failure is not null)
        {
            throw Failure;
        }

        LastUrl = url;
        LastHeaders = headers;
        return Task.FromResult(LocalUrl);
    }

    public Task<ProxyStatus> GetStatusAsync(CancellationToken cancellationToken = default)
    {
        return Task.FromResult(new ProxyStatus { Running = !Stopped, Address = StartInfo.Address, Routes = 1 });
    }

    public Task<bool> StopAsync(CancellationToken cancellationToken = default)
    {
        Stopped = true;
        return Task.FromResult(true);
    }
}

internal sealed class FakeXCollectService : IXCollectService
{
    public XCollectResult Result { get; set; } = new()
    {
        Account = "DemoUser",
        OwnerId = "42",
        Json = "{\"meta\":{},\"posts\":[]}",
        Kept = 2,
        Complete = true,
    };

    public Exception? Failure { get; set; }
    public XCollectRequestModel? LastRequest { get; private set; }
    public List<string> States { get; } = new();

    public Task<XCollectResult> CollectAsync(XCollectRequestModel request, CancellationToken cancellationToken = default, Action<string>? onState = null)
    {
        LastRequest = request;
        onState?.Invoke("running");
        States.Add("running");
        if (Failure is not null)
        {
            throw Failure;
        }

        onState?.Invoke("done");
        States.Add("done");
        return Task.FromResult(Result);
    }

    public Task<JsonNode?> ParseUserAsync(string json, CancellationToken cancellationToken = default) => Task.FromResult<JsonNode?>(JsonNode.Parse("{}"));
    public Task<JsonNode?> ParseTimelineAsync(string json, CancellationToken cancellationToken = default) => Task.FromResult<JsonNode?>(JsonNode.Parse("{}"));
    public Task<JsonNode?> ParseTweetAsync(string json, CancellationToken cancellationToken = default) => Task.FromResult<JsonNode?>(null);
}

internal sealed class FakePikPakService : IPikPakService
{
    public Exception? Failure { get; set; }
    public PikPakSession Session { get; set; } = new() { AccessToken = "access-token-secret", RefreshToken = "refresh-token-secret", Sub = "user-1", DeviceId = "dev-1" };
    public PikPakShareLinkResult ShareLink { get; set; } = new() { ShareId = "abc12345", PassCode = "Xy9", CanonicalUrl = "https://mypikpak.com/s/abc12345?pass_code=Xy9" };
    public PikPakFileList FileList { get; set; } = new();
    public PikPakFileDetail Detail { get; set; } = new();
    public PikPakShareInfo ShareInfo { get; set; } = new();
    public string Document { get; set; } = "{\"meta\":{\"source\":\"pikpak\"},\"posts\":[]}";
    public PikPakSignInPayload? LastSignIn { get; private set; }
    public int LastVideoCount { get; private set; }
    public List<PikPakNode> LastNodes { get; } = new();

    private void ThrowIfFailed()
    {
        if (Failure is not null)
        {
            throw Failure;
        }
    }

    public Task<PikPakShareLinkResult> ParseShareLinkAsync(string text, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        return Task.FromResult(ShareLink);
    }

    public Task<PikPakFileList> ParseFilesAsync(string json, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        return Task.FromResult(FileList);
    }

    public Task<PikPakFileDetail> ParseDetailAsync(string json, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        return Task.FromResult(Detail);
    }

    public Task<PikPakShareInfo> ParseShareInfoAsync(string json, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        return Task.FromResult(ShareInfo);
    }

    public Task<string> BuildCatalogDocumentAsync(string title, string accountId, string folderId, string folderPath, IReadOnlyList<PikPakNode> videos, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        LastVideoCount = videos.Count;
        LastNodes.Clear();
        LastNodes.AddRange(videos);
        return Task.FromResult(Document);
    }

    public Task<PikPakSession> SignInAsync(PikPakSignInPayload payload, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        LastSignIn = payload;
        return Task.FromResult(Session);
    }
}

internal sealed class FakeTelegramService : ITelegramService
{
    public TdJsonStatus Status { get; set; } = new() { Loaded = false, Error = "missing" };
    public Dictionary<string, string> AuthPhases { get; } = new(StringComparer.Ordinal);
    public TelegramTarget? Target { get; set; }
    public string Document { get; set; } = "{\"meta\":{\"source\":\"telegram\"},\"posts\":[]}";
    public string? LastConfiguredPath { get; private set; }
    public string? LastUpdateName { get; private set; }
    public long LastChatId { get; private set; }
    public int LastVideoCount { get; private set; }

    public Task<TdJsonStatus> GetTdJsonStatusAsync(string? configuredPath = null, CancellationToken cancellationToken = default)
    {
        LastConfiguredPath = configuredPath;
        return Task.FromResult(Status);
    }

    public Task<TelegramTarget?> ParseLinkAsync(string input, CancellationToken cancellationToken = default)
    {
        return Task.FromResult(Target);
    }

    public Task<string?> GetAuthPhaseAsync(string updateName, CancellationToken cancellationToken = default)
    {
        LastUpdateName = updateName;
        return Task.FromResult<string?>(AuthPhases.TryGetValue(updateName, out var phase) ? phase : null);
    }

    public Task<string> BuildCatalogDocumentAsync(string title, string username, long chatId, IReadOnlyList<TelegramVideoMessage> videos, CancellationToken cancellationToken = default)
    {
        LastChatId = chatId;
        LastVideoCount = videos.Count;
        return Task.FromResult(Document);
    }
}

internal sealed class FakePluginService : IPluginService
{
    public PluginManifest Manifest { get; set; } = new()
    {
        Key = "demo",
        Name = "Demo Plugin",
        Version = "1.0.0",
        DefaultFeed = "home",
        Feeds = new List<PluginFeedInfo>
        {
            new() { Key = "home", Label = "首页" },
            new() { Key = "top", Label = "排行" },
        },
    };

    public PluginPageResult FeedResult { get; set; } = new();
    public PluginPageResult SearchResult { get; set; } = new();
    public PluginDetail DetailResult { get; set; } = new() { Id = "w1", Title = "详情一" };
    public List<PluginVideo> VideosResult { get; set; } = new();
    public Exception? Failure { get; set; }
    public bool UnloadResult { get; set; } = true;
    public string? LastKey { get; private set; }
    public string? LastFeed { get; private set; }
    public int LastPage { get; private set; }
    public string? LastSearch { get; private set; }
    public string? LastDetailId { get; private set; }
    public string? LastEpisode { get; private set; }

    private void ThrowIfFailed()
    {
        if (Failure is not null)
        {
            throw Failure;
        }
    }

    public Task<PluginManifest> LoadAsync(string key, string script, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        LastKey = key;
        return Task.FromResult(Manifest);
    }

    public Task<bool> UnloadAsync(string key, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        return Task.FromResult(UnloadResult);
    }

    public Task<PluginManifest?> ManifestAsync(string key, CancellationToken cancellationToken = default)
    {
        return Task.FromResult<PluginManifest?>(Manifest);
    }

    public Task<PluginPageResult> FeedAsync(string key, string feed, int page = 1, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        LastKey = key;
        LastFeed = feed;
        LastPage = page;
        return Task.FromResult(FeedResult);
    }

    public Task<PluginPageResult> SearchAsync(string key, string keyword, int page = 1, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        LastSearch = keyword;
        LastPage = page;
        return Task.FromResult(SearchResult);
    }

    public Task<PluginDetail> DetailAsync(string key, string id, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        LastDetailId = id;
        DetailResult.Id = id;
        return Task.FromResult(DetailResult);
    }

    public Task<IReadOnlyList<PluginVideo>> VideosAsync(string key, string id, string? episodeId = null, CancellationToken cancellationToken = default)
    {
        ThrowIfFailed();
        LastDetailId = id;
        LastEpisode = episodeId;
        return Task.FromResult<IReadOnlyList<PluginVideo>>(VideosResult);
    }
}

internal sealed class FakeSettingsService : ISettingsService
{
    public Dictionary<string, string> Values { get; } = new(StringComparer.Ordinal);

    public Task<string?> GetAsync(string key, CancellationToken cancellationToken = default)
    {
        return Task.FromResult(Values.TryGetValue(key, out var value) ? value : null);
    }

    public Task SetAsync(string key, string value, CancellationToken cancellationToken = default)
    {
        Values[key] = value;
        return Task.CompletedTask;
    }

    public Task<IReadOnlyDictionary<string, string>> GetAllAsync(CancellationToken cancellationToken = default)
    {
        return Task.FromResult<IReadOnlyDictionary<string, string>>(new Dictionary<string, string>(Values));
    }

    public Task<bool> DeleteAsync(string key, CancellationToken cancellationToken = default)
    {
        return Task.FromResult(Values.Remove(key));
    }
}

internal sealed class FakeLibraryService : ILibraryService
{
    public List<FavoriteRecord> Favorites { get; } = new();
    public List<HistoryRecord> History { get; } = new();

    public Task<IReadOnlyList<FavoriteRecord>> ListFavoritesAsync(CancellationToken cancellationToken = default)
        => Task.FromResult<IReadOnlyList<FavoriteRecord>>(Favorites.ToList());

    public Task AddFavoriteAsync(FavoriteRecord favorite, CancellationToken cancellationToken = default)
    {
        Favorites.RemoveAll(f => f.SiteKey == favorite.SiteKey && f.DramaId == favorite.DramaId);
        Favorites.Add(favorite);
        return Task.CompletedTask;
    }

    public Task<bool> RemoveFavoriteAsync(string siteKey, string dramaId, CancellationToken cancellationToken = default)
        => Task.FromResult(Favorites.RemoveAll(f => f.SiteKey == siteKey && f.DramaId == dramaId) > 0);

    public Task<IReadOnlyList<HistoryRecord>> ListHistoryAsync(CancellationToken cancellationToken = default)
        => Task.FromResult<IReadOnlyList<HistoryRecord>>(History.ToList());

    public Task SaveHistoryAsync(HistoryRecord history, CancellationToken cancellationToken = default)
    {
        History.RemoveAll(h => h.SiteKey == history.SiteKey && h.DramaId == history.DramaId);
        History.Add(history);
        return Task.CompletedTask;
    }

    public Task<bool> RemoveHistoryAsync(string siteKey, string dramaId, CancellationToken cancellationToken = default)
        => Task.FromResult(History.RemoveAll(h => h.SiteKey == siteKey && h.DramaId == dramaId) > 0);
}

internal sealed class FakeLeeparkLauncher : ILeeparkLauncher
{
    public LeeparkResolution Resolution { get; set; } = new(false, null, "未找到 LeePark");
    public LeeparkResolution LaunchResult { get; set; } = new(false, null, "未找到 LeePark");
    public string? LastPath { get; private set; }
    public string? LastSharedDataDirectory { get; private set; }
    public bool LaunchCalled { get; private set; }

    public LeeparkResolution Resolve(string? configuredPath, string? baseDirectory = null)
    {
        LastPath = configuredPath;
        return Resolution;
    }

    public LeeparkResolution Launch(string? configuredPath, string? baseDirectory = null, string? sharedDataDirectory = null)
    {
        LaunchCalled = true;
        LastPath = configuredPath;
        LastSharedDataDirectory = sharedDataDirectory;
        return LaunchResult;
    }
}

internal sealed class TestLogger : IAppLogger
{
    public string LogDirectory => Path.GetTempPath();
    public string LogFilePath => Path.Combine(LogDirectory, "holyvideo-test.log");
    public ConcurrentQueue<string> Lines { get; } = new();
    public int ErrorCount;

    public void Info(string message) => Lines.Enqueue("INFO " + message);
    public void Warn(string message) => Lines.Enqueue("WARN " + message);

    public void Error(string message, Exception? exception = null)
    {
        Interlocked.Increment(ref ErrorCount);
        Lines.Enqueue("ERROR " + message + (exception is null ? string.Empty : " " + exception.Message));
    }

    public string ReadLogTail(int maxChars = 200_000)
    {
        var text = string.Join(Environment.NewLine, Lines);
        return text.Length > maxChars ? text[^maxChars..] : text;
    }
}
