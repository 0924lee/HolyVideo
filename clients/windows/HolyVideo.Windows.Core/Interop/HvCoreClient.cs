using System.Text.Json;
using System.Text.Json.Nodes;

namespace HolyVideo.Windows.Core.Interop;

/// <summary>
/// hv_core.dll 会话客户端。负责 UTF-8 编组、信封解析、异常映射和异步任务轮询。
/// </summary>
public sealed class HvCoreClient : IHvCoreClient
{
    /// <summary>与 Rust core 一致的 JSON 序列化选项（camelCase 属性名，忽略 null）。</summary>
    public static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        PropertyNameCaseInsensitive = true,
        DefaultIgnoreCondition = System.Text.Json.Serialization.JsonIgnoreCondition.WhenWritingNull,
        Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
    };

    private static readonly JsonNodeOptions NodeOptions = new() { PropertyNameCaseInsensitive = true };

    private readonly object _handleGate = new();
    private ulong _handle;
    private bool _disposed;

    private HvCoreClient(ulong handle)
    {
        _handle = handle;
    }

    public string LibraryName => HvCoreNative.LibraryName;

    public bool IsOpen
    {
        get
        {
            lock (_handleGate)
            {
                return !_disposed && _handle != 0;
            }
        }
    }

    /// <summary>
    /// 校验 hv_api_version == 1 并创建会话。databasePath 为空或 ":memory:" 时使用内存 SQLite。
    /// </summary>
    public static HvCoreClient Open(string? databasePath = null)
    {
        HvCoreNative.EnsureInitialized();

        uint apiVersion;
        try
        {
            apiVersion = HvCoreNative.ApiVersion();
        }
        catch (Exception error) when (error is DllNotFoundException or EntryPointNotFoundException or BadImageFormatException)
        {
            throw new HvCoreException(
                "FFI_LIBRARY",
                $"无法加载 {HvCoreNative.LibraryName}。请确认 hv_core.dll 位于应用目录，或设置 HV_CORE_LIB 指向它。",
                innerException: error);
        }

        if (apiVersion != HvCoreNative.ExpectedApiVersion)
        {
            throw new HvCoreException(
                "FFI_VERSION",
                $"hv_core ABI 版本不兼容：期望 {HvCoreNative.ExpectedApiVersion}，实际 {apiVersion}。");
        }

        var configJson = string.IsNullOrWhiteSpace(databasePath)
            ? "{}"
            : JsonSerializer.Serialize(new Dictionary<string, object?> { ["databasePath"] = databasePath }, JsonOptions);

        var configPtr = HvCoreNative.AllocUtf8(configJson);
        try
        {
            var handle = HvCoreNative.SessionCreate(configPtr);
            if (handle == 0)
            {
                throw ParseLastError("会话创建失败。");
            }

            return new HvCoreClient(handle);
        }
        finally
        {
            HvCoreNative.FreeUtf8(configPtr);
        }
    }

    public JsonNode? Call(string method, object? payload = null)
    {
        var handle = CurrentHandle();
        var methodPtr = HvCoreNative.AllocUtf8(method);
        var payloadPtr = HvCoreNative.AllocUtf8(SerializePayload(payload));
        try
        {
            var raw = HvCoreNative.SessionCall(handle, methodPtr, payloadPtr);
            return ParseEnvelope(raw);
        }
        finally
        {
            HvCoreNative.FreeUtf8(methodPtr);
            HvCoreNative.FreeUtf8(payloadPtr);
        }
    }

    public async Task<JsonNode?> CallAsync(
        string method,
        object? payload = null,
        CancellationToken cancellationToken = default)
    {
        cancellationToken.ThrowIfCancellationRequested();
        return await Task.Run(() => Call(method, payload), cancellationToken).ConfigureAwait(false);
    }

    public async Task<JsonNode?> ExecuteTaskAsync(
        string method,
        object? payload = null,
        TimeSpan? pollInterval = null,
        CancellationToken cancellationToken = default,
        Action<string>? onState = null)
    {
        var handle = CurrentHandle();
        var interval = pollInterval ?? TimeSpan.FromMilliseconds(100);

        var methodPtr = HvCoreNative.AllocUtf8(method);
        var payloadPtr = HvCoreNative.AllocUtf8(SerializePayload(payload));
        ulong taskHandle;
        try
        {
            taskHandle = HvCoreNative.TaskSubmit(handle, methodPtr, payloadPtr);
        }
        finally
        {
            HvCoreNative.FreeUtf8(methodPtr);
            HvCoreNative.FreeUtf8(payloadPtr);
        }

        if (taskHandle == 0)
        {
            throw ParseLastError("异步任务提交失败。");
        }

        while (true)
        {
            if (cancellationToken.IsCancellationRequested)
            {
                HvCoreNative.TaskCancel(taskHandle);
                cancellationToken.ThrowIfCancellationRequested();
            }

            var raw = HvCoreNative.TaskPoll(taskHandle);
            JsonNode? node;
            try
            {
                node = string.IsNullOrWhiteSpace(raw) ? null : JsonNode.Parse(raw, NodeOptions);
            }
            catch (JsonException error)
            {
                throw new HvCoreException("FFI", "核心返回的任务状态不是有效 JSON。", rawJson: raw, innerException: error);
            }

            if (node is not JsonObject obj)
            {
                throw new HvCoreException("FFI", "核心返回了空的任务状态。", rawJson: raw);
            }

            // 任务不存在等错误走统一错误信封。
            if (!obj.ContainsKey("state"))
            {
                throw BuildErrorFromEnvelope(obj, raw);
            }

            EnsureApiVersion(obj, raw);
            var state = obj["state"]?.GetValue<string>() ?? string.Empty;
            switch (state)
            {
                case "pending":
                case "running":
                    onState?.Invoke(state);
                    try
                    {
                        await Task.Delay(interval, cancellationToken).ConfigureAwait(false);
                    }
                    catch (OperationCanceledException)
                    {
                        HvCoreNative.TaskCancel(taskHandle);
                        throw;
                    }
                    break;

                case "done":
                    if (obj["ok"] is JsonValue okNode && okNode.TryGetValue<bool>(out var ok) && ok)
                    {
                        onState?.Invoke(state);
                        return obj["value"]?.DeepClone();
                    }

                    throw BuildErrorFromEnvelope(obj, raw);

                case "failed":
                    onState?.Invoke(state);
                    throw BuildErrorFromEnvelope(obj, raw);

                case "cancelled":
                    onState?.Invoke(state);
                    throw new OperationCanceledException("核心异步任务已取消。");

                default:
                    throw new HvCoreException("FFI", $"未知的任务状态：{state}", rawJson: raw);
            }
        }
    }

    public JsonNode? GetSessionInfo()
    {
        var handle = CurrentHandle();
        var raw = HvCoreNative.SessionInfo(handle);
        return ParseEnvelope(raw);
    }

    public string VersionJson()
    {
        return HvCoreNative.VersionJson();
    }

    public string LastError()
    {
        return HvCoreNative.LastError();
    }

    public void Dispose()
    {
        ulong handle;
        lock (_handleGate)
        {
            if (_disposed)
            {
                return;
            }

            _disposed = true;
            handle = _handle;
            _handle = 0;
        }

        if (handle != 0)
        {
            try
            {
                HvCoreNative.SessionDestroy(handle);
            }
            catch
            {
                // Dispose 不应因 DLL 已卸载等原因抛出。
            }
        }
    }

    private ulong CurrentHandle()
    {
        lock (_handleGate)
        {
            if (_disposed || _handle == 0)
            {
                throw new HvCoreException("SESSION_CLOSED", "核心会话已关闭。");
            }

            return _handle;
        }
    }

    private static string SerializePayload(object? payload)
    {
        return payload switch
        {
            null => "{}",
            string text => string.IsNullOrWhiteSpace(text) ? "{}" : text,
            JsonNode node => node.ToJsonString(JsonOptions),
            _ => JsonSerializer.Serialize(payload, JsonOptions),
        };
    }

    private static JsonNode? ParseEnvelope(string raw)
    {
        if (string.IsNullOrWhiteSpace(raw))
        {
            throw new HvCoreException("FFI", "核心返回了空响应。");
        }

        JsonNode? node;
        try
        {
            node = JsonNode.Parse(raw, NodeOptions);
        }
        catch (JsonException error)
        {
            throw new HvCoreException("FFI", "核心返回的 JSON 信封无效。", rawJson: raw, innerException: error);
        }

        if (node is not JsonObject envelope)
        {
            throw new HvCoreException("FFI", "核心返回的不是 JSON 对象信封。", rawJson: raw);
        }

        EnsureApiVersion(envelope, raw);

        if (envelope["ok"] is JsonValue okValue && okValue.TryGetValue<bool>(out var ok))
        {
            if (ok)
            {
                return envelope["value"]?.DeepClone();
            }

            throw BuildErrorFromEnvelope(envelope, raw);
        }

        throw new HvCoreException("FFI", "核心信封缺少 ok 字段。", rawJson: raw);
    }

    private static void EnsureApiVersion(JsonObject node, string raw)
    {
        if (node["apiVersion"] is JsonValue versionValue && versionValue.TryGetValue<int>(out var version))
        {
            if (version != HvCoreNative.ExpectedApiVersion)
            {
                throw new HvCoreException(
                    "FFI_VERSION",
                    $"核心响应 apiVersion 不兼容：期望 {HvCoreNative.ExpectedApiVersion}，实际 {version}。",
                    rawJson: raw);
            }

            return;
        }

        throw new HvCoreException("FFI", "核心响应缺少 apiVersion。", rawJson: raw);
    }

    private static HvCoreException BuildErrorFromEnvelope(JsonObject envelope, string raw)
    {
        var errorNode = envelope["error"] as JsonObject;
        if (errorNode is null)
        {
            return new HvCoreException("FFI", "核心返回了失败状态但没有 error 字段。", rawJson: raw);
        }

        return BuildErrorFromObject(errorNode, raw);
    }

    private static HvCoreException BuildErrorFromObject(JsonObject errorNode, string? raw)
    {
        var code = ReadString(errorNode, "code") ?? "FFI";
        var message = ReadString(errorNode, "message") ?? code;
        int? status = null;
        if (errorNode["status"] is JsonValue statusValue && statusValue.TryGetValue<int>(out var statusInt))
        {
            status = statusInt;
        }

        Dictionary<string, string>? diagnostics = null;
        if (errorNode["diagnostics"] is JsonObject diagnosticsNode)
        {
            diagnostics = new Dictionary<string, string>();
            foreach (var pair in diagnosticsNode)
            {
                var text = pair.Value is JsonValue value && value.TryGetValue<string>(out var s)
                    ? s
                    : pair.Value?.ToJsonString() ?? string.Empty;
                diagnostics[pair.Key] = text;
            }
        }

        return new HvCoreException(code, message, status, diagnostics, raw);
    }

    private static HvCoreException ParseLastError(string fallbackMessage)
    {
        var raw = HvCoreNative.LastError();
        if (string.IsNullOrWhiteSpace(raw))
        {
            return new HvCoreException("FFI", fallbackMessage);
        }

        try
        {
            if (JsonNode.Parse(raw, NodeOptions) is JsonObject obj)
            {
                return BuildErrorFromObject(obj, raw);
            }
        }
        catch (JsonException)
        {
            // 使用原始文本作为消息。
        }

        return new HvCoreException("FFI", $"{fallbackMessage} {raw}", rawJson: raw);
    }

    private static string? ReadString(JsonObject node, string key)
    {
        if (node[key] is JsonValue value && value.TryGetValue<string>(out var text))
        {
            return text;
        }

        return null;
    }
}
