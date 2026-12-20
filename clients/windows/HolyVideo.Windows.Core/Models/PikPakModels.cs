using System.Text.Json.Serialization;

namespace HolyVideo.Windows.Core.Models;

public sealed class PikPakShareLinkResult
{
    [JsonPropertyName("shareId")]
    public string ShareId { get; set; } = string.Empty;

    [JsonPropertyName("passCode")]
    public string PassCode { get; set; } = string.Empty;

    [JsonPropertyName("canonicalUrl")]
    public string CanonicalUrl { get; set; } = string.Empty;
}

public sealed class PikPakVariant
{
    [JsonPropertyName("mediaId")]
    public string MediaId { get; set; } = string.Empty;

    [JsonPropertyName("label")]
    public string Label { get; set; } = string.Empty;

    [JsonPropertyName("width")]
    public int Width { get; set; }

    [JsonPropertyName("height")]
    public int Height { get; set; }

    [JsonPropertyName("bitRate")]
    public int BitRate { get; set; }

    [JsonPropertyName("original")]
    public bool Original { get; set; }
}

public sealed class PikPakNode
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = string.Empty;

    [JsonPropertyName("name")]
    public string Name { get; set; } = string.Empty;

    [JsonPropertyName("folder")]
    public bool Folder { get; set; }

    [JsonPropertyName("mime")]
    public string Mime { get; set; } = string.Empty;

    [JsonPropertyName("extension")]
    public string Extension { get; set; } = string.Empty;

    [JsonPropertyName("size")]
    public long Size { get; set; }

    [JsonPropertyName("hash")]
    public string Hash { get; set; } = string.Empty;

    [JsonPropertyName("thumbnail")]
    public string Thumbnail { get; set; } = string.Empty;

    [JsonPropertyName("durationSec")]
    public long DurationSec { get; set; }

    [JsonPropertyName("width")]
    public int Width { get; set; }

    [JsonPropertyName("height")]
    public int Height { get; set; }

    [JsonPropertyName("variants")]
    public List<PikPakVariant> Variants { get; set; } = new();

    [JsonIgnore]
    public string DisplayTitle => Folder ? $"[目录] {Name}" : Name;

    [JsonIgnore]
    public string DisplaySubtitle
    {
        get
        {
            var parts = new List<string>();
            if (Width > 0 && Height > 0)
            {
                parts.Add($"{Width}×{Height}");
            }

            if (DurationSec > 0)
            {
                parts.Add($"{DurationSec} 秒");
            }

            if (Size > 0)
            {
                parts.Add(FormatSize(Size));
            }

            if (!string.IsNullOrWhiteSpace(Extension))
            {
                parts.Add(Extension);
            }

            return string.Join(" · ", parts);
        }
    }

    public static string FormatSize(long bytes)
    {
        if (bytes < 1024)
        {
            return $"{bytes} B";
        }

        if (bytes < 1024 * 1024)
        {
            return $"{bytes / 1024.0:F1} KB";
        }

        if (bytes < 1024L * 1024 * 1024)
        {
            return $"{bytes / (1024.0 * 1024):F1} MB";
        }

        return $"{bytes / (1024.0 * 1024 * 1024):F2} GB";
    }
}

public sealed class PikPakFileList
{
    [JsonPropertyName("files")]
    public List<PikPakNode> Files { get; set; } = new();

    [JsonPropertyName("nextPageToken")]
    public string NextPageToken { get; set; } = string.Empty;

    [JsonPropertyName("syncTime")]
    public string SyncTime { get; set; } = string.Empty;

    [JsonPropertyName("version")]
    public string Version { get; set; } = string.Empty;

    [JsonPropertyName("versionOutdated")]
    public bool VersionOutdated { get; set; }
}

public sealed class PikPakDownloadLink
{
    [JsonPropertyName("url")]
    public string Url { get; set; } = string.Empty;

    [JsonPropertyName("token")]
    public string Token { get; set; } = string.Empty;

    [JsonPropertyName("expire")]
    public string Expire { get; set; } = string.Empty;
}

public sealed class PikPakVideoInfo
{
    [JsonPropertyName("width")]
    public int Width { get; set; }

    [JsonPropertyName("height")]
    public int Height { get; set; }

    [JsonPropertyName("duration")]
    public long Duration { get; set; }

    [JsonPropertyName("bitRate")]
    public long BitRate { get; set; }

    [JsonPropertyName("frameRate")]
    public int FrameRate { get; set; }

    [JsonPropertyName("videoCodec")]
    public string VideoCodec { get; set; } = string.Empty;

    [JsonPropertyName("audioCodec")]
    public string AudioCodec { get; set; } = string.Empty;
}

public sealed class PikPakMediaDetail
{
    [JsonPropertyName("mediaId")]
    public string MediaId { get; set; } = string.Empty;

    [JsonPropertyName("mediaName")]
    public string MediaName { get; set; } = string.Empty;

    [JsonPropertyName("resolutionName")]
    public string ResolutionName { get; set; } = string.Empty;

    [JsonPropertyName("isOrigin")]
    public bool IsOrigin { get; set; }

    [JsonPropertyName("isDefault")]
    public bool IsDefault { get; set; }

    [JsonPropertyName("url")]
    public string? Url { get; set; }

    [JsonPropertyName("video")]
    public PikPakVideoInfo? Video { get; set; }

    [JsonIgnore]
    public string DisplayTitle => string.IsNullOrWhiteSpace(ResolutionName)
        ? (string.IsNullOrWhiteSpace(MediaName) ? MediaId : MediaName)
        : ResolutionName;
}

public sealed class PikPakFileDetail
{
    [JsonPropertyName("node")]
    public PikPakNode Node { get; set; } = new();

    [JsonPropertyName("webContentLink")]
    public string WebContentLink { get; set; } = string.Empty;

    [JsonPropertyName("downloadUrl")]
    public string? DownloadUrl { get; set; }

    [JsonPropertyName("links")]
    public Dictionary<string, PikPakDownloadLink> Links { get; set; } = new();

    [JsonPropertyName("medias")]
    public List<PikPakMediaDetail> Medias { get; set; } = new();
}

public sealed class PikPakShareInfo
{
    [JsonPropertyName("shareStatus")]
    public string ShareStatus { get; set; } = string.Empty;

    [JsonPropertyName("shareStatusText")]
    public string ShareStatusText { get; set; } = string.Empty;

    [JsonPropertyName("passCodeToken")]
    public string PassCodeToken { get; set; } = string.Empty;

    [JsonPropertyName("title")]
    public string Title { get; set; } = string.Empty;

    [JsonPropertyName("fileNum")]
    public string FileNum { get; set; } = string.Empty;

    [JsonPropertyName("expirationAt")]
    public string ExpirationAt { get; set; } = string.Empty;

    [JsonPropertyName("ownerId")]
    public string OwnerId { get; set; } = string.Empty;

    [JsonPropertyName("files")]
    public List<PikPakNode> Files { get; set; } = new();

    [JsonPropertyName("nextPageToken")]
    public string NextPageToken { get; set; } = string.Empty;

    [JsonPropertyName("forbidFollow")]
    public bool ForbidFollow { get; set; }
}

public sealed class PikPakSession
{
    [JsonPropertyName("accessToken")]
    public string AccessToken { get; set; } = string.Empty;

    [JsonPropertyName("refreshToken")]
    public string RefreshToken { get; set; } = string.Empty;

    [JsonPropertyName("sub")]
    public string Sub { get; set; } = string.Empty;

    [JsonPropertyName("expiresAtMillis")]
    public long ExpiresAtMillis { get; set; }

    [JsonPropertyName("profileId")]
    public string ProfileId { get; set; } = string.Empty;

    [JsonPropertyName("deviceId")]
    public string DeviceId { get; set; } = string.Empty;

    [JsonPropertyName("scope")]
    public string Scope { get; set; } = string.Empty;
}

public sealed class PikPakSignInPayload
{
    public string ClientId { get; set; } = string.Empty;
    public string ClientSecret { get; set; } = string.Empty;
    public string DeviceId { get; set; } = string.Empty;
    public string Username { get; set; } = string.Empty;
    public string Password { get; set; } = string.Empty;
    public string CaptchaToken { get; set; } = string.Empty;
    public string UserBase { get; set; } = string.Empty;
    public string DriveBase { get; set; } = string.Empty;
}
