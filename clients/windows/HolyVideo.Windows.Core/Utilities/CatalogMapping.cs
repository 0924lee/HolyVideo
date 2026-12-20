using System.Text.Json;
using System.Text;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;

namespace HolyVideo.Windows.Core.Utilities;

/// <summary>目录导入/导出与记录转换的纯业务逻辑，便于单元测试。</summary>
public static class CatalogMapping
{
    public static string InferSourcePlatform(CatalogDocument document)
    {
        var declared = document.Meta.Source.Trim();
        if (!string.IsNullOrEmpty(declared))
        {
            return declared;
        }

        var posts = document.Posts;
        if (posts.Any(p => p.Videos?.Any(v => string.Equals(v.MediaType, "telegram", StringComparison.OrdinalIgnoreCase)) == true))
        {
            return "telegram";
        }

        if (posts.Any(p => p.Videos?.Any(v => string.Equals(v.MediaType, "pikpak", StringComparison.OrdinalIgnoreCase)) == true))
        {
            return "pikpak";
        }

        var urls = posts.Select(p => p.Url ?? string.Empty)
            .Concat(posts.SelectMany(p => p.Videos ?? new List<VideoAsset>()).Select(v => v.Mp4Url ?? string.Empty));
        if (urls.Any(url => url.Contains("x.com/", StringComparison.OrdinalIgnoreCase) || url.Contains("twitter.com/", StringComparison.OrdinalIgnoreCase)))
        {
            return "x";
        }

        return "imported";
    }

    public static string CollectAccounts(CatalogDocument document)
    {
        var accounts = new List<string>();
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        void Add(string? raw)
        {
            var name = (raw ?? string.Empty).Trim().TrimStart('@').Trim();
            if (name.Length == 0)
            {
                return;
            }

            foreach (var part in name.Split(new[] { ',', ';', ' ', '\n', '\r', '，' }, StringSplitOptions.RemoveEmptyEntries))
            {
                var cleaned = part.Trim().TrimStart('@').Trim();
                if (cleaned.Length > 0 && seen.Add(cleaned))
                {
                    accounts.Add(cleaned);
                }
            }
        }

        Add(document.Meta.Account);
        if (document.Meta.Accounts is not null)
        {
            foreach (var account in document.Meta.Accounts)
            {
                Add(account);
            }
        }

        foreach (var post in document.Posts)
        {
            Add(post.Account);
        }

        return string.Join(",", accounts.Take(64));
    }

    public static string? FindCoverUrl(CatalogDocument document)
    {
        foreach (var post in document.Posts)
        {
            var preview = post.Videos?.FirstOrDefault(v => !string.IsNullOrWhiteSpace(v.PreviewImageUrl))?.PreviewImageUrl;
            if (!string.IsNullOrWhiteSpace(preview))
            {
                return preview;
            }
        }

        return null;
    }

    public static CatalogRecord BuildRecord(
        CatalogParseResult parse,
        string id,
        string fileName,
        string storedPath,
        long importedAt)
    {
        var document = parse.Catalog;
        var name = !string.IsNullOrWhiteSpace(document.Meta.Name)
            ? document.Meta.Name.Trim()
            : (string.IsNullOrWhiteSpace(fileName) ? "未命名目录" : Path.GetFileNameWithoutExtension(fileName));

        return new CatalogRecord
        {
            Id = id,
            Name = name,
            SourceKind = "imported",
            FileName = string.IsNullOrWhiteSpace(fileName) ? $"{id}.json" : fileName,
            StoredPath = storedPath,
            ImportedAt = importedAt,
            ClipCount = parse.ClipCount,
            PlayableCount = parse.PlayableCount,
            CustomName = string.Empty,
            SourcePlatform = InferSourcePlatform(document),
            SourceAccounts = CollectAccounts(document),
            RefreshedAt = 0,
            CoverUrl = FindCoverUrl(document) ?? string.Empty,
            ListOrder = 0,
        };
    }

    public static ClipRecord ToClipRecord(string catalogId, FeedClip clip)
    {
        var variantsJson = clip.Variants is { Count: > 0 }
            ? JsonSerializer.Serialize(clip.Variants, HvCoreClient.JsonOptions)
            : "[]";

        return new ClipRecord
        {
            CatalogId = catalogId,
            ItemKey = clip.ItemKey,
            PostId = clip.PostId,
            MediaKey = clip.MediaKey,
            Account = clip.Account,
            PostUrl = clip.PostUrl,
            Caption = clip.Caption,
            CreatedAtShanghai = clip.CreatedAtShanghai,
            CreatedAtEpochMs = clip.CreatedAtEpochMs,
            PossiblySensitive = clip.PossiblySensitive,
            MediaType = clip.MediaType,
            DurationMs = clip.DurationMs,
            DurationLabel = clip.DurationLabel,
            Width = clip.Width,
            Height = clip.Height,
            PreviewImageUrl = clip.PreviewImageUrl,
            Mp4Url = clip.Mp4Url,
            BitRate = clip.BitRate,
            SortIndex = clip.SortIndex,
            VariantsJson = variantsJson,
        };
    }

    public static FavoriteRecord ToFavorite(ClipRecord clip, long? createdAtEpochSeconds = null)
    {
        return new FavoriteRecord
        {
            SiteKey = string.IsNullOrWhiteSpace(clip.CatalogId) ? "local" : clip.CatalogId,
            DramaId = string.IsNullOrWhiteSpace(clip.ItemKey) ? clip.MediaKey : clip.ItemKey,
            Title = clip.DisplayTitle,
            CoverUrl = clip.PreviewImageUrl,
            Rating = string.Empty,
            CategoryTag = clip.MediaType,
            TotalEpisodes = 1,
            Finished = 0,
            Stream = clip.Mp4Url,
            CreatedAt = createdAtEpochSeconds ?? DateTimeOffset.UtcNow.ToUnixTimeSeconds(),
        };
    }

    public static HistoryRecord ToHistory(
        ClipRecord clip,
        long positionMs,
        long durationMs,
        bool finished = false,
        long? watchedAtEpochSeconds = null)
    {
        return new HistoryRecord
        {
            SiteKey = string.IsNullOrWhiteSpace(clip.CatalogId) ? "local" : clip.CatalogId,
            DramaId = string.IsNullOrWhiteSpace(clip.ItemKey) ? clip.MediaKey : clip.ItemKey,
            Title = clip.DisplayTitle,
            CoverUrl = clip.PreviewImageUrl,
            EpisodeIndex = 0,
            EpisodeTitle = clip.DurationLabel,
            LineIndex = 0,
            LineName = string.Empty,
            TotalEpisodes = 1,
            PositionMs = Math.Max(0, positionMs),
            DurationMs = Math.Max(0, durationMs),
            LastWatchedAt = watchedAtEpochSeconds ?? DateTimeOffset.UtcNow.ToUnixTimeSeconds(),
            Stream = clip.Mp4Url,
            Score = string.Empty,
            CategoryTag = clip.MediaType,
            Finished = finished ? 1 : 0,
        };
    }

    public static HistoryRecord ToHistory(
        PlayRequest request,
        long positionMs,
        long durationMs,
        bool finished = false,
        long? watchedAtEpochSeconds = null)
    {
        return new HistoryRecord
        {
            SiteKey = string.IsNullOrWhiteSpace(request.CatalogId) ? "local" : request.CatalogId!,
            DramaId = request.ItemKey ?? request.Url,
            Title = string.IsNullOrWhiteSpace(request.Title) ? (request.ItemKey ?? "未命名视频") : request.Title,
            CoverUrl = request.PreviewImageUrl ?? string.Empty,
            EpisodeIndex = 0,
            EpisodeTitle = request.Subtitle,
            LineIndex = 0,
            LineName = string.Empty,
            TotalEpisodes = 1,
            PositionMs = Math.Max(0, positionMs),
            DurationMs = Math.Max(0, durationMs),
            LastWatchedAt = watchedAtEpochSeconds ?? DateTimeOffset.UtcNow.ToUnixTimeSeconds(),
            Stream = request.Url,
            Score = string.Empty,
            CategoryTag = request.MediaType ?? string.Empty,
            Finished = finished ? 1 : 0,
        };
    }

    public static string ComputeCatalogId(string canonicalJson)
    {
        var hash = System.Security.Cryptography.SHA256.HashData(Encoding.UTF8.GetBytes(canonicalJson));
        var hex = Convert.ToHexString(hash).ToLowerInvariant();
        return $"cat-{hex[..16]}";
    }
}
