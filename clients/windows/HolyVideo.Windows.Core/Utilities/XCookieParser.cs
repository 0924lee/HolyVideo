namespace HolyVideo.Windows.Core.Utilities;

public sealed record XCookieParseResult(bool Success, string AuthToken, string Ct0, string? Error);

/// <summary>
/// 解析用户粘贴的 X Cookie（兼容 "auth_token=...; ct0=..."、多行键值、JSON）。
/// 只接受 auth_token 与 ct0 两个值，不读取浏览器。
/// </summary>
public static class XCookieParser
{
    public static XCookieParseResult Parse(string? pasted)
    {
        if (string.IsNullOrWhiteSpace(pasted))
        {
            return new XCookieParseResult(false, string.Empty, string.Empty, "请粘贴包含 auth_token 和 ct0 的 Cookie。");
        }

        var text = pasted!.Trim();
        var values = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);

        // 兼容 {"auth_token":"...","ct0":"..."} 或 {"authToken":"...","ct0":"..."}
        if (text.StartsWith('{'))
        {
            try
            {
                using var document = System.Text.Json.JsonDocument.Parse(text);
                if (document.RootElement.ValueKind == System.Text.Json.JsonValueKind.Object)
                {
                    foreach (var property in document.RootElement.EnumerateObject())
                    {
                        if (property.Value.ValueKind == System.Text.Json.JsonValueKind.String)
                        {
                            var key = NormalizeKey(property.Name);
                            var value = property.Value.GetString() ?? string.Empty;
                            if (!string.IsNullOrWhiteSpace(value))
                            {
                                values[key] = value.Trim();
                            }
                        }
                    }
                }
            }
            catch (System.Text.Json.JsonException)
            {
                return new XCookieParseResult(false, string.Empty, string.Empty, "JSON 格式的 Cookie 无法解析。");
            }
        }
        else
        {
            foreach (var rawSegment in text.Split(new[] { ';', '\n', '\r', '&' }, StringSplitOptions.RemoveEmptyEntries))
            {
                var segment = rawSegment.Trim();
                if (segment.Length == 0)
                {
                    continue;
                }

                var index = segment.IndexOf('=');
                if (index <= 0 || index == segment.Length - 1)
                {
                    continue;
                }

                var key = NormalizeKey(segment[..index]);
                var value = segment[(index + 1)..].Trim().Trim('"');
                if (!string.IsNullOrWhiteSpace(value))
                {
                    values[key] = value;
                }
            }
        }

        values.TryGetValue("auth_token", out var authToken);
        values.TryGetValue("ct0", out var ct0);

        if (string.IsNullOrWhiteSpace(authToken) || string.IsNullOrWhiteSpace(ct0))
        {
            return new XCookieParseResult(false, authToken ?? string.Empty, ct0 ?? string.Empty, "Cookie 里缺少 auth_token 或 ct0。");
        }

        if (!IsValidHeaderValue(authToken) || !IsValidHeaderValue(ct0))
        {
            return new XCookieParseResult(false, string.Empty, string.Empty, "Cookie 值里不能包含换行或分号。");
        }

        return new XCookieParseResult(true, authToken!, ct0!, null);
    }

    public static bool IsValidHeaderValue(string? value)
    {
        return !string.IsNullOrWhiteSpace(value)
            && value.IndexOfAny(new[] { '\r', '\n', ';' }) < 0;
    }

    private static string NormalizeKey(string raw)
    {
        var key = raw.Trim().ToLowerInvariant();
        return key switch
        {
            "auth_token" or "authtoken" => "auth_token",
            "ct0" => "ct0",
            _ => key,
        };
    }
}
