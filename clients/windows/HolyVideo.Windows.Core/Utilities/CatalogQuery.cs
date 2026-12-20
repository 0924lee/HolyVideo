using HolyVideo.Windows.Core.Models;

namespace HolyVideo.Windows.Core.Utilities;

public sealed class ClipGroup
{
    public string Key { get; init; } = string.Empty;
    public string Title { get; init; } = string.Empty;
    public List<ClipRecord> Items { get; init; } = new();
}

/// <summary>目录片段的搜索、筛选与分组纯逻辑。</summary>
public static class CatalogQuery
{
    public const string GroupNone = "none";
    public const string GroupAccount = "account";
    public const string GroupMediaType = "mediaType";
    public const string GroupDate = "date";

    public const string FilterAll = "all";
    public const string FilterPlayable = "playable";
    public const string FilterVideo = "video";
    public const string FilterPikPak = "pikpak";
    public const string FilterTelegram = "telegram";

    public static IEnumerable<ClipRecord> Filter(IEnumerable<ClipRecord> clips, string? searchText, string? filterMode)
    {
        var search = (searchText ?? string.Empty).Trim();
        var mode = string.IsNullOrWhiteSpace(filterMode) ? FilterAll : filterMode!;

        foreach (var clip in clips)
        {
            if (!MatchesFilter(clip, mode))
            {
                continue;
            }

            if (search.Length > 0 && !MatchesSearch(clip, search))
            {
                continue;
            }

            yield return clip;
        }
    }

    public static bool MatchesFilter(ClipRecord clip, string mode)
    {
        return mode switch
        {
            FilterPlayable => clip.IsPlayable,
            FilterVideo => string.Equals(clip.MediaType, "video", StringComparison.OrdinalIgnoreCase)
                || clip.Mp4Url.StartsWith("http://", StringComparison.OrdinalIgnoreCase)
                || clip.Mp4Url.StartsWith("https://", StringComparison.OrdinalIgnoreCase),
            FilterPikPak => string.Equals(clip.MediaType, "pikpak", StringComparison.OrdinalIgnoreCase),
            FilterTelegram => string.Equals(clip.MediaType, "telegram", StringComparison.OrdinalIgnoreCase),
            _ => true,
        };
    }

    public static bool MatchesSearch(ClipRecord clip, string search)
    {
        return Contains(clip.Caption, search)
            || Contains(clip.Account, search)
            || Contains(clip.PostId, search)
            || Contains(clip.MediaKey, search)
            || Contains(clip.CreatedAtShanghai, search);
    }

    private static bool Contains(string? value, string search)
    {
        return !string.IsNullOrEmpty(value) && value.Contains(search, StringComparison.OrdinalIgnoreCase);
    }

    public static List<ClipGroup> FilterAndGroup(
        IEnumerable<ClipRecord> clips,
        string? searchText,
        string? filterMode,
        string? groupBy)
    {
        var filtered = Filter(clips, searchText, filterMode).ToList();
        var mode = string.IsNullOrWhiteSpace(groupBy) ? GroupNone : groupBy!;

        string KeyOf(ClipRecord clip) => mode switch
        {
            GroupAccount => (clip.Account ?? string.Empty).Trim().TrimStart('@').ToLowerInvariant(),
            GroupMediaType => string.IsNullOrWhiteSpace(clip.MediaType) ? "unknown" : clip.MediaType.ToLowerInvariant(),
            GroupDate => ExtractDate(clip.CreatedAtShanghai),
            _ => "all",
        };

        string TitleOf(string key) => mode switch
        {
            GroupNone => "全部片段",
            GroupAccount => string.IsNullOrEmpty(key) ? "未知账号" : $"@{key}",
            GroupMediaType => key switch
            {
                "video" => "视频",
                "pikpak" => "PikPak",
                "telegram" => "Telegram",
                "unknown" => "未知类型",
                _ => key,
            },
            GroupDate => string.IsNullOrEmpty(key) ? "未知日期" : key,
            _ => key,
        };

        var groups = new List<ClipGroup>();
        var index = new Dictionary<string, ClipGroup>(StringComparer.Ordinal);
        foreach (var clip in filtered)
        {
            var key = KeyOf(clip);
            if (!index.TryGetValue(key, out var group))
            {
                group = new ClipGroup { Key = key, Title = TitleOf(key), Items = new List<ClipRecord>() };
                index[key] = group;
                groups.Add(group);
            }

            group.Items.Add(clip);
        }

        if (mode == GroupNone)
        {
            // 不分组时保持排序后的单组顺序。
            return groups;
        }

        return groups;
    }

    private static string ExtractDate(string? createdAtShanghai)
    {
        var text = (createdAtShanghai ?? string.Empty).Trim();
        if (text.Length >= 10)
        {
            return text[..10];
        }

        return text;
    }
}
