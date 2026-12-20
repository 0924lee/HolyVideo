namespace HolyVideo.Windows.Core.Models;

/// <summary>跳转播放器页时传递的播放请求。</summary>
public sealed class PlayRequest
{
    public string Title { get; set; } = string.Empty;
    public string Subtitle { get; set; } = string.Empty;
    public string Url { get; set; } = string.Empty;
    public Dictionary<string, string>? Headers { get; set; }
    public string? CatalogId { get; set; }
    public string? ItemKey { get; set; }
    public string? PostId { get; set; }
    public string? Account { get; set; }
    public string? PreviewImageUrl { get; set; }
    public string? PostUrl { get; set; }
    public string? MediaType { get; set; }
    public long? StartPositionMs { get; set; }
    public double StartRate { get; set; } = 1.0;

    public bool HasHistoryIdentity => !string.IsNullOrWhiteSpace(ItemKey);
}

/// <summary>播放准备结果：本地回环地址或明确的能力缺失提示。</summary>
public sealed class PlaybackPreparation
{
    public bool Ready { get; set; }
    public string SourceUrl { get; set; } = string.Empty;
    public bool Proxied { get; set; }
    public string Message { get; set; } = string.Empty;
    public bool RequiresTdlib { get; set; }
    public bool RequiresPikPakResolve { get; set; }
}
