using System.Text.Json.Serialization;

namespace HolyVideo.Windows.Core.Models;

public sealed class TdJsonStatus
{
    [JsonPropertyName("loaded")]
    public bool Loaded { get; set; }

    [JsonPropertyName("path")]
    public string? Path { get; set; }

    [JsonPropertyName("error")]
    public string? Error { get; set; }
}

public sealed class TelegramTarget
{
    [JsonPropertyName("username")]
    public string Username { get; set; } = string.Empty;

    [JsonPropertyName("invite")]
    public string Invite { get; set; } = string.Empty;

    [JsonPropertyName("chatId")]
    public long ChatId { get; set; }

    [JsonPropertyName("needsExplicitJoin")]
    public bool NeedsExplicitJoin { get; set; }

    public string DisplaySummary()
    {
        if (!string.IsNullOrWhiteSpace(Username))
        {
            return $"频道/用户：@{Username}";
        }

        if (!string.IsNullOrWhiteSpace(Invite))
        {
            return $"邀请链接：{Invite}（需要显式加入）";
        }

        return $"chatId：{ChatId}";
    }
}

public sealed class TelegramVideoMessage
{
    [JsonPropertyName("chatId")]
    public long ChatId { get; set; }

    [JsonPropertyName("messageId")]
    public long MessageId { get; set; }

    [JsonPropertyName("dateUnix")]
    public long DateUnix { get; set; }

    [JsonPropertyName("caption")]
    public string Caption { get; set; } = string.Empty;

    [JsonPropertyName("width")]
    public int Width { get; set; }

    [JsonPropertyName("height")]
    public int Height { get; set; }

    [JsonPropertyName("durationSec")]
    public int DurationSec { get; set; }

    [JsonPropertyName("mime")]
    public string Mime { get; set; } = string.Empty;

    [JsonPropertyName("albumId")]
    public long AlbumId { get; set; }

    [JsonPropertyName("protectedContent")]
    public bool ProtectedContent { get; set; }

    [JsonPropertyName("username")]
    public string Username { get; set; } = string.Empty;
}
