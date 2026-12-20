using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.Services;

/// <summary>本地回环流媒体代理服务（绑定 127.0.0.1，自定义 Referer/Cookie/UA）。</summary>
public sealed class ProxyService : IProxyService
{
    private readonly IHvCoreClient _client;

    public ProxyService(IHvCoreClient client)
    {
        _client = client;
    }

    public async Task<ProxyInfo> StartAsync(int port = 0, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("proxy.start", new Dictionary<string, object?> { ["port"] = port }, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<ProxyInfo>(value) ?? new ProxyInfo();
    }

    public async Task<string> AddRouteAsync(string url, IReadOnlyDictionary<string, string>? headers = null, CancellationToken cancellationToken = default)
    {
        var payload = new Dictionary<string, object?> { ["url"] = url };
        if (headers is { Count: > 0 })
        {
            payload["headers"] = headers.ToDictionary(pair => pair.Key, pair => pair.Value);
        }

        var value = await _client.CallAsync("proxy.add_route", payload, cancellationToken).ConfigureAwait(false);
        var localUrl = value is JsonObject obj && JsonSupport.TryReadString(obj["localUrl"], out var local) ? local : string.Empty;
        if (string.IsNullOrWhiteSpace(localUrl))
        {
            throw new HvCoreException("PROXY", "代理未返回本地回环地址。");
        }

        return localUrl;
    }

    public async Task<ProxyStatus> GetStatusAsync(CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("proxy.status", null, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<ProxyStatus>(value) ?? new ProxyStatus();
    }

    public async Task<bool> StopAsync(CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("proxy.stop", null, cancellationToken).ConfigureAwait(false);
        return value is JsonObject obj && JsonSupport.TryReadBool(obj["stopped"], out var stopped) && stopped;
    }
}
