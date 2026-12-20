using System.Text.Json.Nodes;

namespace HolyVideo.Windows.Core.Interop;

/// <summary>
/// 对 v1 会话门面的托管封装：会话生命周期、JSON 信封解析、错误异常与异步任务轮询。
/// </summary>
public interface IHvCoreClient : IDisposable
{
    string LibraryName { get; }
    bool IsOpen { get; }

    /// <summary>同步调用 hv_session_call 并返回成功信封中的 value（已从信封分离）。</summary>
    JsonNode? Call(string method, object? payload = null);

    /// <summary>在后台线程执行同步调用，避免阻塞 WinUI 线程。</summary>
    Task<JsonNode?> CallAsync(string method, object? payload = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// 使用 hv_task_submit + hv_task_poll 执行异步任务（如 x.collect），
    /// 取消时调用 hv_task_cancel。
    /// </summary>
    Task<JsonNode?> ExecuteTaskAsync(
        string method,
        object? payload = null,
        TimeSpan? pollInterval = null,
        CancellationToken cancellationToken = default,
        Action<string>? onState = null);

    JsonNode? GetSessionInfo();
    string VersionJson();
    string LastError();
}
