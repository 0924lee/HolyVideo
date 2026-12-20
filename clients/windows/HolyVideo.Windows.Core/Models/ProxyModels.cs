using System.Text.Json.Serialization;

namespace HolyVideo.Windows.Core.Models;

public sealed class ProxyInfo
{
    [JsonPropertyName("address")]
    public string Address { get; set; } = string.Empty;

    [JsonPropertyName("port")]
    public int Port { get; set; }

    [JsonPropertyName("baseUrl")]
    public string BaseUrl { get; set; } = string.Empty;
}

public sealed class ProxyRoute
{
    [JsonPropertyName("localUrl")]
    public string LocalUrl { get; set; } = string.Empty;
}

public sealed class ProxyStatus
{
    [JsonPropertyName("running")]
    public bool Running { get; set; }

    [JsonPropertyName("address")]
    public string? Address { get; set; }

    [JsonPropertyName("routes")]
    public int Routes { get; set; }
}
