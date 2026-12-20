using System.Text.Json;
using System.Text.Json.Serialization;

namespace HolyVideo.Windows.Core.Models;

/// <summary>目录 JSON 的 meta 对象（与 Android/CatalogParsers 的 snake_case 字段兼容）。</summary>
public sealed class CatalogMeta
{
    [JsonPropertyName("name")]
    public string Name { get; set; } = string.Empty;

    [JsonPropertyName("account")]
    public string Account { get; set; } = string.Empty;

    [JsonPropertyName("accounts")]
    public List<string>? Accounts { get; set; }

    [JsonPropertyName("post_count")]
    public long? PostCount { get; set; }

    [JsonPropertyName("source")]
    public string Source { get; set; } = string.Empty;

    [JsonPropertyName("folder_id")]
    public string FolderId { get; set; } = string.Empty;

    [JsonPropertyName("folder_path")]
    public string FolderPath { get; set; } = string.Empty;

    [JsonPropertyName("note")]
    public string Note { get; set; } = string.Empty;

    [JsonPropertyName("collected_at_shanghai")]
    public string CollectedAtShanghai { get; set; } = string.Empty;

    [JsonExtensionData]
    public Dictionary<string, JsonElement>? Extra { get; set; }
}

public sealed class SourceVariant
{
    [JsonPropertyName("url")]
    public string Url { get; set; } = string.Empty;

    [JsonPropertyName("width")]
    public int Width { get; set; }

    [JsonPropertyName("height")]
    public int Height { get; set; }

    [JsonPropertyName("bitRate")]
    public int BitRate { get; set; }

    [JsonPropertyName("contentType")]
    public string ContentType { get; set; } = string.Empty;

    [JsonPropertyName("label")]
    public string Label { get; set; } = string.Empty;

    [JsonPropertyName("mediaId")]
    public string? MediaId { get; set; }

    [JsonPropertyName("original")]
    public bool Original { get; set; }

    [JsonExtensionData]
    public Dictionary<string, JsonElement>? Extra { get; set; }
}

public sealed class VideoAsset
{
    [JsonPropertyName("media_key")]
    public string MediaKey { get; set; } = string.Empty;

    [JsonPropertyName("media_type")]
    public string MediaType { get; set; } = string.Empty;

    [JsonPropertyName("duration_ms")]
    public long DurationMs { get; set; }

    [JsonPropertyName("duration")]
    public string DurationLabel { get; set; } = string.Empty;

    [JsonPropertyName("width")]
    public int Width { get; set; }

    [JsonPropertyName("height")]
    public int Height { get; set; }

    [JsonPropertyName("preview_image_url")]
    public string PreviewImageUrl { get; set; } = string.Empty;

    [JsonPropertyName("best_mp4_url")]
    public string Mp4Url { get; set; } = string.Empty;

    [JsonPropertyName("best_mp4_bit_rate")]
    public int BitRate { get; set; }

    [JsonPropertyName("variants")]
    public List<SourceVariant>? Variants { get; set; }

    [JsonExtensionData]
    public Dictionary<string, JsonElement>? Extra { get; set; }
}

public sealed class CatalogPost
{
    [JsonPropertyName("account")]
    public string Account { get; set; } = string.Empty;

    [JsonPropertyName("id")]
    public string Id { get; set; } = string.Empty;

    [JsonPropertyName("url")]
    public string Url { get; set; } = string.Empty;

    [JsonPropertyName("caption")]
    public string Caption { get; set; } = string.Empty;

    [JsonPropertyName("created_at_shanghai")]
    public string CreatedAtShanghai { get; set; } = string.Empty;

    [JsonPropertyName("possibly_sensitive")]
    public bool PossiblySensitive { get; set; }

    [JsonPropertyName("videos")]
    public List<VideoAsset>? Videos { get; set; }

    [JsonExtensionData]
    public Dictionary<string, JsonElement>? Extra { get; set; }
}

public sealed class CatalogDocument
{
    [JsonPropertyName("meta")]
    public CatalogMeta Meta { get; set; } = new();

    [JsonPropertyName("posts")]
    public List<CatalogPost> Posts { get; set; } = new();

    [JsonExtensionData]
    public Dictionary<string, JsonElement>? Extra { get; set; }
}

/// <summary>catalog.parse 返回值（信封中的 value）。</summary>
public sealed class CatalogParseResult
{
    [JsonPropertyName("catalog")]
    public CatalogDocument Catalog { get; set; } = new();

    [JsonPropertyName("canonicalJson")]
    public string CanonicalJson { get; set; } = string.Empty;

    [JsonPropertyName("warnings")]
    public List<string> Warnings { get; set; } = new();

    [JsonPropertyName("postCount")]
    public int PostCount { get; set; }

    [JsonPropertyName("videoCount")]
    public int VideoCount { get; set; }

    [JsonPropertyName("clipCount")]
    public int ClipCount { get; set; }

    [JsonPropertyName("playableCount")]
    public int PlayableCount { get; set; }
}

/// <summary>catalog.build_clips 输出的单条可播放条目（camelCase）。</summary>
public sealed class FeedClip
{
    [JsonPropertyName("itemKey")]
    public string ItemKey { get; set; } = string.Empty;

    [JsonPropertyName("postId")]
    public string PostId { get; set; } = string.Empty;

    [JsonPropertyName("mediaKey")]
    public string MediaKey { get; set; } = string.Empty;

    [JsonPropertyName("account")]
    public string Account { get; set; } = string.Empty;

    [JsonPropertyName("postUrl")]
    public string PostUrl { get; set; } = string.Empty;

    [JsonPropertyName("caption")]
    public string Caption { get; set; } = string.Empty;

    [JsonPropertyName("createdAtShanghai")]
    public string CreatedAtShanghai { get; set; } = string.Empty;

    [JsonPropertyName("createdAtEpochMs")]
    public long CreatedAtEpochMs { get; set; }

    [JsonPropertyName("possiblySensitive")]
    public bool PossiblySensitive { get; set; }

    [JsonPropertyName("mediaType")]
    public string MediaType { get; set; } = string.Empty;

    [JsonPropertyName("durationMs")]
    public long DurationMs { get; set; }

    [JsonPropertyName("durationLabel")]
    public string DurationLabel { get; set; } = string.Empty;

    [JsonPropertyName("width")]
    public int Width { get; set; }

    [JsonPropertyName("height")]
    public int Height { get; set; }

    [JsonPropertyName("previewImageUrl")]
    public string PreviewImageUrl { get; set; } = string.Empty;

    [JsonPropertyName("mp4Url")]
    public string Mp4Url { get; set; } = string.Empty;

    [JsonPropertyName("bitRate")]
    public int BitRate { get; set; }

    [JsonPropertyName("variants")]
    public List<SourceVariant>? Variants { get; set; }

    [JsonPropertyName("sortIndex")]
    public int SortIndex { get; set; }
}

public sealed class ClipBuild
{
    [JsonPropertyName("clips")]
    public List<FeedClip> Clips { get; set; } = new();

    [JsonPropertyName("duplicatesSkipped")]
    public int DuplicatesSkipped { get; set; }
}

/// <summary>SQLite catalogs 表记录（storage.catalogs / storage.catalog）。</summary>
public sealed class CatalogRecord
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = string.Empty;

    [JsonPropertyName("name")]
    public string Name { get; set; } = string.Empty;

    [JsonPropertyName("sourceKind")]
    public string SourceKind { get; set; } = "imported";

    [JsonPropertyName("fileName")]
    public string FileName { get; set; } = string.Empty;

    [JsonPropertyName("storedPath")]
    public string StoredPath { get; set; } = string.Empty;

    [JsonPropertyName("importedAt")]
    public long ImportedAt { get; set; }

    [JsonPropertyName("clipCount")]
    public int ClipCount { get; set; }

    [JsonPropertyName("playableCount")]
    public int PlayableCount { get; set; }

    [JsonPropertyName("customName")]
    public string CustomName { get; set; } = string.Empty;

    [JsonPropertyName("sourcePlatform")]
    public string SourcePlatform { get; set; } = string.Empty;

    [JsonPropertyName("sourceAccounts")]
    public string SourceAccounts { get; set; } = string.Empty;

    [JsonPropertyName("refreshedAt")]
    public long RefreshedAt { get; set; }

    [JsonPropertyName("coverUrl")]
    public string CoverUrl { get; set; } = string.Empty;

    [JsonPropertyName("listOrder")]
    public int ListOrder { get; set; }

    [JsonIgnore]
    public string DisplayTitle => string.IsNullOrWhiteSpace(CustomName) ? Name : CustomName;

    [JsonIgnore]
    public string Summary => $"{SourcePlatform} · {ClipCount} 个片段 · {FileName}";
}

/// <summary>SQLite clips 表记录（storage.clips_for_catalog）。</summary>
public sealed class ClipRecord
{
    [JsonPropertyName("catalogId")]
    public string CatalogId { get; set; } = string.Empty;

    [JsonPropertyName("itemKey")]
    public string ItemKey { get; set; } = string.Empty;

    [JsonPropertyName("postId")]
    public string PostId { get; set; } = string.Empty;

    [JsonPropertyName("mediaKey")]
    public string MediaKey { get; set; } = string.Empty;

    [JsonPropertyName("account")]
    public string Account { get; set; } = string.Empty;

    [JsonPropertyName("postUrl")]
    public string PostUrl { get; set; } = string.Empty;

    [JsonPropertyName("caption")]
    public string Caption { get; set; } = string.Empty;

    [JsonPropertyName("createdAtShanghai")]
    public string CreatedAtShanghai { get; set; } = string.Empty;

    [JsonPropertyName("createdAtEpochMs")]
    public long CreatedAtEpochMs { get; set; }

    [JsonPropertyName("possiblySensitive")]
    public bool PossiblySensitive { get; set; }

    [JsonPropertyName("mediaType")]
    public string MediaType { get; set; } = string.Empty;

    [JsonPropertyName("durationMs")]
    public long DurationMs { get; set; }

    [JsonPropertyName("durationLabel")]
    public string DurationLabel { get; set; } = string.Empty;

    [JsonPropertyName("width")]
    public int Width { get; set; }

    [JsonPropertyName("height")]
    public int Height { get; set; }

    [JsonPropertyName("previewImageUrl")]
    public string PreviewImageUrl { get; set; } = string.Empty;

    [JsonPropertyName("mp4Url")]
    public string Mp4Url { get; set; } = string.Empty;

    [JsonPropertyName("bitRate")]
    public int BitRate { get; set; }

    [JsonPropertyName("sortIndex")]
    public int SortIndex { get; set; }

    [JsonPropertyName("variantsJson")]
    public string VariantsJson { get; set; } = "[]";

    [JsonIgnore]
    public string DisplayTitle => !string.IsNullOrWhiteSpace(Caption)
        ? Caption
        : (!string.IsNullOrWhiteSpace(MediaKey) ? MediaKey : ItemKey);

    [JsonIgnore]
    public bool IsPlayable => Mp4Url.StartsWith("http://", StringComparison.OrdinalIgnoreCase)
        || Mp4Url.StartsWith("https://", StringComparison.OrdinalIgnoreCase)
        || MediaType == "telegram"
        || MediaType == "pikpak";

    [JsonIgnore]
    public string ResolutionLabel => Width > 0 && Height > 0 ? $"{Width}×{Height}" : string.Empty;
}

/// <summary>SQLite favorites 表记录，只保存在本地，不回写站点。</summary>
public sealed class FavoriteRecord
{
    [JsonPropertyName("siteKey")]
    public string SiteKey { get; set; } = string.Empty;

    [JsonPropertyName("dramaId")]
    public string DramaId { get; set; } = string.Empty;

    [JsonPropertyName("title")]
    public string Title { get; set; } = string.Empty;

    [JsonPropertyName("coverUrl")]
    public string CoverUrl { get; set; } = string.Empty;

    [JsonPropertyName("rating")]
    public string Rating { get; set; } = string.Empty;

    [JsonPropertyName("categoryTag")]
    public string CategoryTag { get; set; } = string.Empty;

    [JsonPropertyName("totalEpisodes")]
    public int TotalEpisodes { get; set; }

    [JsonPropertyName("finished")]
    public int Finished { get; set; } = -1;

    [JsonPropertyName("stream")]
    public string Stream { get; set; } = string.Empty;

    [JsonPropertyName("createdAt")]
    public long CreatedAt { get; set; }
}

/// <summary>SQLite watch_history 表记录。</summary>
public sealed class HistoryRecord
{
    [JsonPropertyName("siteKey")]
    public string SiteKey { get; set; } = string.Empty;

    [JsonPropertyName("dramaId")]
    public string DramaId { get; set; } = string.Empty;

    [JsonPropertyName("title")]
    public string Title { get; set; } = string.Empty;

    [JsonPropertyName("coverUrl")]
    public string CoverUrl { get; set; } = string.Empty;

    [JsonPropertyName("episodeIndex")]
    public int EpisodeIndex { get; set; }

    [JsonPropertyName("episodeTitle")]
    public string EpisodeTitle { get; set; } = string.Empty;

    [JsonPropertyName("lineIndex")]
    public int LineIndex { get; set; }

    [JsonPropertyName("lineName")]
    public string LineName { get; set; } = string.Empty;

    [JsonPropertyName("totalEpisodes")]
    public int TotalEpisodes { get; set; }

    [JsonPropertyName("positionMs")]
    public long PositionMs { get; set; }

    [JsonPropertyName("durationMs")]
    public long DurationMs { get; set; }

    [JsonPropertyName("lastWatchedAt")]
    public long LastWatchedAt { get; set; }

    [JsonPropertyName("stream")]
    public string Stream { get; set; } = string.Empty;

    [JsonPropertyName("score")]
    public string Score { get; set; } = string.Empty;

    [JsonPropertyName("categoryTag")]
    public string CategoryTag { get; set; } = string.Empty;

    [JsonPropertyName("finished")]
    public int Finished { get; set; } = -1;
}

public sealed class PluginSourceRecord
{
    [JsonPropertyName("catalogId")]
    public string CatalogId { get; set; } = string.Empty;

    [JsonPropertyName("manifestId")]
    public string ManifestId { get; set; } = string.Empty;

    [JsonPropertyName("version")]
    public string Version { get; set; } = string.Empty;

    [JsonPropertyName("apiVersion")]
    public string ApiVersion { get; set; } = string.Empty;

    [JsonPropertyName("capabilities")]
    public string Capabilities { get; set; } = "{}";

    [JsonPropertyName("origins")]
    public string Origins { get; set; } = string.Empty;

    [JsonPropertyName("mediaOrigins")]
    public string MediaOrigins { get; set; } = string.Empty;

    [JsonPropertyName("publishOrigins")]
    public string PublishOrigins { get; set; } = string.Empty;

    [JsonPropertyName("updateUrls")]
    public string UpdateUrls { get; set; } = string.Empty;

    [JsonPropertyName("installedAt")]
    public long InstalledAt { get; set; }

    [JsonPropertyName("sourceUrl")]
    public string SourceUrl { get; set; } = string.Empty;

    [JsonPropertyName("previousVersion")]
    public string PreviousVersion { get; set; } = string.Empty;

    [JsonPropertyName("activeOrigin")]
    public string ActiveOrigin { get; set; } = string.Empty;

    [JsonPropertyName("coverAlgorithm")]
    public string CoverAlgorithm { get; set; } = string.Empty;

    [JsonPropertyName("coverKey")]
    public string CoverKey { get; set; } = string.Empty;

    [JsonPropertyName("coverIv")]
    public string CoverIv { get; set; } = string.Empty;
}
