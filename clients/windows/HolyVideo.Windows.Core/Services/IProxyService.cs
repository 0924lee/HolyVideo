using HolyVideo.Windows.Core.Models;

namespace HolyVideo.Windows.Core.Services;

public interface IProxyService
{
    Task<ProxyInfo> StartAsync(int port = 0, CancellationToken cancellationToken = default);
    Task<string> AddRouteAsync(string url, IReadOnlyDictionary<string, string>? headers = null, CancellationToken cancellationToken = default);
    Task<ProxyStatus> GetStatusAsync(CancellationToken cancellationToken = default);
    Task<bool> StopAsync(CancellationToken cancellationToken = default);
}
