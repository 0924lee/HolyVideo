namespace HolyVideo.Windows.Core.Services;

public static class SettingKeys
{
    public const string Theme = "ui.theme";
    public const string TdJsonPath = "telegram.tdjsonPath";
    public const string LeeparkPath = "leepark.path";
    public const string XLastHandle = "x.lastHandle";
    public const string XIncludeRetweets = "x.includeRetweets";
    public const string XSkipReplies = "x.skipReplies";
    public const string XKeepForeignVideos = "x.keepForeignVideos";
    public const string PluginLastKey = "plugin.lastKey";
}

public interface ISettingsService
{
    Task<string?> GetAsync(string key, CancellationToken cancellationToken = default);
    Task SetAsync(string key, string value, CancellationToken cancellationToken = default);
    Task<IReadOnlyDictionary<string, string>> GetAllAsync(CancellationToken cancellationToken = default);
    Task<bool> DeleteAsync(string key, CancellationToken cancellationToken = default);
}
