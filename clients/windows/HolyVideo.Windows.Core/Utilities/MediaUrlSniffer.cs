namespace HolyVideo.Windows.Core.Utilities;

public sealed record SniffedMedia(string Url, string ContentType, string PageUrl);

/// <summary>判断 WebView2 网络响应是否可能是可播放媒体地址。</summary>
public static class MediaUrlSniffer
{
    private static readonly string[] Extensions =
    {
        ".mp4", ".m3u8", ".mpd", ".webm", ".mov", ".mkv", ".ts", ".flv",
    };

    public static bool IsLikelyMediaUrl(string? url, string? contentType = null)
    {
        if (!string.IsNullOrWhiteSpace(contentType))
        {
            var type = contentType.ToLowerInvariant();
            if (type.Contains("video/") ||
                type.Contains("mpegurl") ||
                type.Contains("dash+xml") ||
                type.Contains("octet-stream"))
            {
                return true;
            }
        }

        if (string.IsNullOrWhiteSpace(url))
        {
            return false;
        }

        if (!Uri.TryCreate(url, UriKind.Absolute, out var uri))
        {
            return false;
        }

        if (uri.Scheme != Uri.UriSchemeHttp && uri.Scheme != Uri.UriSchemeHttps)
        {
            return false;
        }

        var path = uri.AbsolutePath.ToLowerInvariant();
        foreach (var extension in Extensions)
        {
            if (path.EndsWith(extension, StringComparison.Ordinal))
            {
                return true;
            }
        }

        return false;
    }
}
