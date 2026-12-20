using System.Collections.Concurrent;

namespace HolyVideo.Windows.Core.Interop;

/// <summary>仅用于测试的内存凭据存储，不落盘。</summary>
public sealed class InMemorySecretStore : ISecretStore
{
    private readonly ConcurrentDictionary<string, byte[]> _items = new(StringComparer.Ordinal);

    private static string KeyOf(string service, string account) => $"{service}:{account}";

    private static void Validate(string service, string account)
    {
        if (string.IsNullOrWhiteSpace(service))
        {
            throw new ArgumentException("service 不能为空。", nameof(service));
        }

        if (string.IsNullOrWhiteSpace(account))
        {
            throw new ArgumentException("account 不能为空。", nameof(account));
        }
    }

    public Task SetAsync(string service, string account, string secret)
    {
        Validate(service, account);
        ArgumentNullException.ThrowIfNull(secret);
        _items[KeyOf(service, account)] = System.Text.Encoding.UTF8.GetBytes(secret);
        return Task.CompletedTask;
    }

    public Task<string?> GetAsync(string service, string account)
    {
        Validate(service, account);
        if (_items.TryGetValue(KeyOf(service, account), out var bytes))
        {
            return Task.FromResult<string?>(System.Text.Encoding.UTF8.GetString(bytes));
        }

        return Task.FromResult<string?>(null);
    }

    public Task<bool> DeleteAsync(string service, string account)
    {
        Validate(service, account);
        return Task.FromResult(_items.TryRemove(KeyOf(service, account), out _));
    }
}
