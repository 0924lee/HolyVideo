using System.Text.Json.Serialization;

namespace HolyVideo.Windows.Core.Models;

public sealed class XCollectRequestModel
{
    [JsonPropertyName("handle")]
    public string Handle { get; set; } = string.Empty;

    [JsonPropertyName("userId")]
    public string UserId { get; set; } = string.Empty;

    [JsonPropertyName("authToken")]
    public string AuthToken { get; set; } = string.Empty;

    [JsonPropertyName("ct0")]
    public string Ct0 { get; set; } = string.Empty;

    [JsonPropertyName("includeRetweets")]
    public bool IncludeRetweets { get; set; }

    [JsonPropertyName("skipReplies")]
    public bool SkipReplies { get; set; }

    [JsonPropertyName("keepForeignVideos")]
    public bool KeepForeignVideos { get; set; }

    [JsonPropertyName("limit")]
    public int Limit { get; set; }
}

public sealed class XCollectResult
{
    [JsonPropertyName("account")]
    public string Account { get; set; } = string.Empty;

    [JsonPropertyName("ownerId")]
    public string OwnerId { get; set; } = string.Empty;

    [JsonPropertyName("json")]
    public string Json { get; set; } = string.Empty;

    [JsonPropertyName("markdown")]
    public string Markdown { get; set; } = string.Empty;

    [JsonPropertyName("kept")]
    public int Kept { get; set; }

    [JsonPropertyName("skippedRetweets")]
    public int SkippedRetweets { get; set; }

    [JsonPropertyName("skippedReplies")]
    public int SkippedReplies { get; set; }

    [JsonPropertyName("skippedNoVideo")]
    public int SkippedNoVideo { get; set; }

    [JsonPropertyName("skippedForeign")]
    public int SkippedForeign { get; set; }

    [JsonPropertyName("skippedSafety")]
    public int SkippedSafety { get; set; }

    [JsonPropertyName("safetyIds")]
    public List<string> SafetyIds { get; set; } = new();

    [JsonPropertyName("warnings")]
    public List<string> Warnings { get; set; } = new();

    [JsonPropertyName("complete")]
    public bool Complete { get; set; }

    public string BuildSummary()
    {
        var lines = new List<string>
        {
            $"账号：@{Account}（{Kept} 条保留，完整={Complete}）",
            $"跳过：转帖 {SkippedRetweets}，回复 {SkippedReplies}，无视频 {SkippedNoVideo}，非原创 {SkippedForeign}，安全过滤 {SkippedSafety}",
        };
        if (SafetyIds.Count > 0)
        {
            lines.Add($"安全过滤帖子 id：{string.Join(", ", SafetyIds.Take(20))}");
        }

        foreach (var warning in Warnings)
        {
            lines.Add($"提示：{warning}");
        }

        return string.Join(Environment.NewLine, lines);
    }
}
