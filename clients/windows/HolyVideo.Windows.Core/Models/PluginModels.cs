using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;

namespace HolyVideo.Windows.Core.Models;

public sealed class PluginFeedInfo
{
    [JsonPropertyName("key")]
    public string Key { get; set; } = string.Empty;

    [JsonPropertyName("label")]
    public string Label { get; set; } = string.Empty;

    [JsonExtensionData]
    public Dictionary<string, JsonElement>? Extra { get; set; }
}

public sealed class PluginManifest
{
    [JsonPropertyName("apiVersion")]
    public JsonElement ApiVersion { get; set; }

    [JsonPropertyName("key")]
    public string Key { get; set; } = string.Empty;

    [JsonPropertyName("name")]
    public string Name { get; set; } = string.Empty;

    [JsonPropertyName("version")]
    public string Version { get; set; } = string.Empty;

    [JsonPropertyName("type")]
    public string Type { get; set; } = string.Empty;

    [JsonPropertyName("category")]
    public string Category { get; set; } = string.Empty;

    [JsonPropertyName("description")]
    public string Description { get; set; } = string.Empty;

    [JsonPropertyName("homepage")]
    public string Homepage { get; set; } = string.Empty;

    [JsonPropertyName("domains")]
    public List<string>? Domains { get; set; }

    [JsonPropertyName("feeds")]
    public List<PluginFeedInfo>? Feeds { get; set; }

    [JsonPropertyName("defaultFeed")]
    public string DefaultFeed { get; set; } = string.Empty;

    [JsonPropertyName("capabilities")]
    public Dictionary<string, JsonElement>? Capabilities { get; set; }

    [JsonExtensionData]
    public Dictionary<string, JsonElement>? Extra { get; set; }

    public string DisplaySummary()
    {
        var feeds = Feeds is { Count: > 0 }
            ? string.Join("、", Feeds.Select(f => string.IsNullOrWhiteSpace(f.Label) ? f.Key : $"{f.Label}({f.Key})"))
            : "无";
        return $"{Name} v{Version}（key={Key}，类型={Type}）\n{Description}\n首页：{Homepage}\n列表：{feeds}";
    }
}

public sealed class PluginItem
{
    public string Id { get; set; } = string.Empty;
    public string Title { get; set; } = string.Empty;
    public string Cover { get; set; } = string.Empty;
    public string Description { get; set; } = string.Empty;
    public string Url { get; set; } = string.Empty;
}

public sealed class PluginPageResult
{
    public List<PluginItem> Items { get; set; } = new();
    public int Page { get; set; }
    public bool HasNext { get; set; }
}

public sealed class PluginChapter
{
    public string Id { get; set; } = string.Empty;
    public string Title { get; set; } = string.Empty;
    public string Url { get; set; } = string.Empty;
}

public sealed class PluginDetail
{
    public string Id { get; set; } = string.Empty;
    public string Title { get; set; } = string.Empty;
    public string Cover { get; set; } = string.Empty;
    public string Description { get; set; } = string.Empty;
    public List<string> Tags { get; set; } = new();
    public List<PluginChapter> Chapters { get; set; } = new();
    public JsonNode? Raw { get; set; }

    public string DisplaySummary()
    {
        var tags = Tags.Count > 0 ? string.Join("、", Tags) : "无";
        return $"标题：{Title}\n编号：{Id}\n简介：{Description}\n标签：{tags}\n章节数：{Chapters.Count}";
    }
}

public sealed class PluginVideo
{
    [JsonPropertyName("url")]
    public string Url { get; set; } = string.Empty;

    [JsonPropertyName("label")]
    public string Label { get; set; } = string.Empty;

    [JsonPropertyName("quality")]
    public int? Quality { get; set; }

    [JsonPropertyName("format")]
    public string Format { get; set; } = string.Empty;

    [JsonPropertyName("preferred")]
    public bool Preferred { get; set; }

    [JsonPropertyName("headers")]
    public Dictionary<string, string>? Headers { get; set; }

    public string DisplayLabel()
    {
        var label = string.IsNullOrWhiteSpace(Label)
            ? (Quality.HasValue ? $"{Quality}P" : "视频")
            : Label;
        var format = string.IsNullOrWhiteSpace(Format) ? string.Empty : $" · {Format}";
        var preferred = Preferred ? " · 推荐" : string.Empty;
        return $"{label}{format}{preferred}";
    }
}
