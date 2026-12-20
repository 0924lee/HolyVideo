using System.Text.Json;
using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;

namespace HolyVideo.Windows.Core.Utilities;

/// <summary>解析 Park 插件 feed/search/detail/videos 的原始 JSON 返回值。</summary>
public static class PluginResultParser
{
    public static PluginPageResult ParsePage(JsonNode? node, int fallbackPage)
    {
        var result = new PluginPageResult { Page = fallbackPage };
        if (node is null)
        {
            return result;
        }

        JsonArray? items = null;
        if (node is JsonArray array)
        {
            items = array;
        }
        else if (node is JsonObject obj)
        {
            items = obj["items"] as JsonArray ?? obj["list"] as JsonArray ?? obj["data"] as JsonArray;
            if (JsonSupport.TryReadInt(obj["page"]) is { } page)
            {
                result.Page = page;
            }

            if (JsonSupport.TryReadBool(obj["hasNext"], out var hasNext))
            {
                result.HasNext = hasNext;
            }
        }

        if (items is not null)
        {
            foreach (var itemNode in items)
            {
                if (itemNode is not JsonObject itemObject)
                {
                    continue;
                }

                var item = ParseItem(itemObject);
                if (!string.IsNullOrWhiteSpace(item.Id) || !string.IsNullOrWhiteSpace(item.Title))
                {
                    result.Items.Add(item);
                }
            }
        }

        return result;
    }

    public static PluginItem ParseItem(JsonObject obj)
    {
        return new PluginItem
        {
            Id = ReadString(obj, "id") ?? ReadString(obj, "slug") ?? string.Empty,
            Title = ReadString(obj, "title") ?? ReadString(obj, "name") ?? string.Empty,
            Cover = ReadString(obj, "cover") ?? ReadString(obj, "image") ?? ReadString(obj, "thumbnail") ?? string.Empty,
            Description = ReadString(obj, "description") ?? ReadString(obj, "desc") ?? string.Empty,
            Url = ReadString(obj, "url") ?? string.Empty,
        };
    }

    public static PluginDetail ParseDetail(JsonNode? node)
    {
        var detail = new PluginDetail { Raw = node?.DeepClone() };
        if (node is not JsonObject obj)
        {
            return detail;
        }

        detail.Id = ReadString(obj, "id") ?? string.Empty;
        detail.Title = ReadString(obj, "title") ?? ReadString(obj, "name") ?? string.Empty;
        detail.Cover = ReadString(obj, "cover") ?? string.Empty;
        detail.Description = ReadString(obj, "description") ?? ReadString(obj, "summary") ?? string.Empty;

        if (obj["tags"] is JsonArray tags)
        {
            foreach (var tag in tags)
            {
                if (JsonSupport.TryReadString(tag, out var text) && !string.IsNullOrWhiteSpace(text))
                {
                    detail.Tags.Add(text);
                }
            }
        }

        if (obj["chapters"] is JsonArray chapters)
        {
            foreach (var chapter in chapters)
            {
                if (chapter is not JsonObject chapterObject)
                {
                    continue;
                }

                detail.Chapters.Add(new PluginChapter
                {
                    Id = ReadString(chapterObject, "id") ?? string.Empty,
                    Title = ReadString(chapterObject, "title") ?? string.Empty,
                    Url = ReadString(chapterObject, "url") ?? string.Empty,
                });
            }
        }

        return detail;
    }

    private static string? ReadString(JsonObject obj, string key)
    {
        if (obj[key] is JsonValue value && value.TryGetValue<string>(out var text))
        {
            return text;
        }

        return null;
    }
}

/// <summary>从目录片段构造播放请求（含 PikPak/Telegram 引用提示）。</summary>
public static class ClipPlayback
{
    public static PlayRequest BuildRequest(ClipRecord clip, CatalogRecord? catalog, long? startPositionMs = null)
    {
        var url = ResolveStreamUrl(clip);
        return new PlayRequest
        {
            Title = clip.DisplayTitle,
            Subtitle = string.Join(" · ", new[]
            {
                catalog?.DisplayTitle ?? string.Empty,
                clip.Account,
                clip.DurationLabel,
                clip.ResolutionLabel,
            }.Where(part => !string.IsNullOrWhiteSpace(part))),
            Url = url,
            CatalogId = clip.CatalogId,
            ItemKey = clip.ItemKey,
            PostId = clip.PostId,
            Account = clip.Account,
            PreviewImageUrl = clip.PreviewImageUrl,
            PostUrl = clip.PostUrl,
            MediaType = clip.MediaType,
            StartPositionMs = startPositionMs,
        };
    }

    public static string ResolveStreamUrl(ClipRecord clip)
    {
        if (clip.Mp4Url.StartsWith("http://", StringComparison.OrdinalIgnoreCase)
            || clip.Mp4Url.StartsWith("https://", StringComparison.OrdinalIgnoreCase)
            || clip.Mp4Url.StartsWith("holyvideo-pp://", StringComparison.OrdinalIgnoreCase)
            || clip.Mp4Url.StartsWith("holyvideo-tg://", StringComparison.OrdinalIgnoreCase)
            || clip.Mp4Url.StartsWith("file://", StringComparison.OrdinalIgnoreCase))
        {
            return clip.Mp4Url;
        }

        if (!string.IsNullOrWhiteSpace(clip.VariantsJson))
        {
            try
            {
                var variants = JsonSerializer.Deserialize<List<SourceVariant>>(clip.VariantsJson, HvCoreClient.JsonOptions);
                var direct = variants?.FirstOrDefault(v =>
                    v.Url.StartsWith("http://", StringComparison.OrdinalIgnoreCase)
                    || v.Url.StartsWith("https://", StringComparison.OrdinalIgnoreCase)
                    || v.Url.StartsWith("holyvideo-pp://", StringComparison.OrdinalIgnoreCase));
                if (direct is not null && !string.IsNullOrWhiteSpace(direct.Url))
                {
                    return direct.Url;
                }
            }
            catch (JsonException)
            {
                // 忽略损坏的 variantsJson，继续按 mediaKey 推断。
            }
        }

        if (string.Equals(clip.MediaType, "pikpak", StringComparison.OrdinalIgnoreCase)
            && clip.MediaKey.StartsWith("pp1.", StringComparison.Ordinal))
        {
            var parts = clip.MediaKey.Split('.');
            if (parts.Length == 5)
            {
                var media = parts[3] == "-" ? "-" : parts[3];
                return $"holyvideo-pp://{parts[1]}/{parts[2]}/{media}";
            }
        }

        return string.Empty;
    }
}
