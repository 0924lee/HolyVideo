namespace HolyVideo.Windows.Core.Interop;

/// <summary>
/// 安全凭据存储抽象。Windows 上由 Windows Credential Locker 实现，测试使用内存实现。
/// 不允许把 Cookie、密码或会话令牌明文写入普通文件。
/// </summary>
public interface ISecretStore
{
    Task SetAsync(string service, string account, string secret);
    Task<string?> GetAsync(string service, string account);
    Task<bool> DeleteAsync(string service, string account);
}
