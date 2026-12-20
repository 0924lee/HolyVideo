using System.Text.Json;
using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;

namespace HolyVideo.Windows.Core.Utilities;

public static class JsonSupport
{
    public static T? Deserialize<T>(JsonNode? node)
    {
        return node is null ? default : node.Deserialize<T>(HvCoreClient.JsonOptions);
    }

    public static string? TryReadString(JsonNode? node)
    {
        if (node is JsonValue value && value.TryGetValue<string>(out var text))
        {
            return text;
        }

        return null;
    }

    public static bool TryReadString(JsonNode? node, out string text)
    {
        if (node is JsonValue value && value.TryGetValue<string>(out var result))
        {
            text = result ?? string.Empty;
            return true;
        }

        text = string.Empty;
        return false;
    }

    public static bool TryReadBool(JsonNode? node, out bool result)
    {
        if (node is JsonValue value && value.TryGetValue<bool>(out var flag))
        {
            result = flag;
            return true;
        }

        result = false;
        return false;
    }

    public static int? TryReadInt(JsonNode? node)
    {
        if (node is JsonValue value)
        {
            if (value.TryGetValue<int>(out var intValue))
            {
                return intValue;
            }

            if (value.TryGetValue<long>(out var longValue))
            {
                return (int)longValue;
            }
        }

        return null;
    }
}
