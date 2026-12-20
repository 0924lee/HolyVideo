using System.Text.Json.Serialization;

namespace HolyVideo.Windows.Core.Interop;

/// <summary>
/// 来自 hv_core v1 错误信封或本地 FFI 边界的异常。
/// </summary>
public sealed class HvCoreException : Exception
{
    public string Code { get; }
    public int? Status { get; }
    public IReadOnlyDictionary<string, string> Diagnostics { get; }
    public string? RawJson { get; }

    public HvCoreException(
        string code,
        string message,
        int? status = null,
        IReadOnlyDictionary<string, string>? diagnostics = null,
        string? rawJson = null,
        Exception? innerException = null)
        : base(string.IsNullOrWhiteSpace(message) ? code : message, innerException)
    {
        Code = string.IsNullOrWhiteSpace(code) ? "FFI" : code;
        Status = status;
        Diagnostics = diagnostics ?? new Dictionary<string, string>();
        RawJson = rawJson;
    }
}

internal sealed class HvErrorPayload
{
    [JsonPropertyName("code")]
    public string? Code { get; set; }

    [JsonPropertyName("message")]
    public string? Message { get; set; }

    [JsonPropertyName("status")]
    public int? Status { get; set; }

    [JsonPropertyName("diagnostics")]
    public Dictionary<string, string>? Diagnostics { get; set; }
}
