using System.Text.Json;
using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Logging;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.ViewModels;

/// <summary>X 采集页 ViewModel：Cookie 安全存取、粘贴解析、异步采集与结果导入数据。</summary>
public sealed class XCollectViewModel : ViewModelBase
{
    public const string SecretService = "holyvideo.x.cookies";
    public const string SecretAccount = "default";

    private readonly IXCollectService _service;
    private readonly ISecretStore _secrets;
    private readonly IAppLogger _logger;

    private string _handle = string.Empty;
    private string _authToken = string.Empty;
    private string _ct0 = string.Empty;
    private bool _includeRetweets;
    private bool _skipReplies;
    private bool _keepForeignVideos;
    private string _limitText = "0";
    private bool _isBusy;
    private string _taskState = string.Empty;
    private string _statusMessage = string.Empty;
    private string _errorMessage = string.Empty;
    private XCollectResult? _result;
    private string _resultSummary = string.Empty;

    public string Handle { get => _handle; set => SetProperty(ref _handle, value ?? string.Empty); }
    public string AuthToken { get => _authToken; set => SetProperty(ref _authToken, value ?? string.Empty); }
    public string Ct0 { get => _ct0; set => SetProperty(ref _ct0, value ?? string.Empty); }
    public bool IncludeRetweets { get => _includeRetweets; set => SetProperty(ref _includeRetweets, value); }
    public bool SkipReplies { get => _skipReplies; set => SetProperty(ref _skipReplies, value); }
    public bool KeepForeignVideos { get => _keepForeignVideos; set => SetProperty(ref _keepForeignVideos, value); }
    public string LimitText { get => _limitText; set => SetProperty(ref _limitText, value ?? string.Empty); }
    public bool IsBusy { get => _isBusy; private set => SetProperty(ref _isBusy, value); }
    public string TaskState { get => _taskState; private set => SetProperty(ref _taskState, value); }
    public string StatusMessage { get => _statusMessage; private set => SetProperty(ref _statusMessage, value); }
    public string ErrorMessage { get => _errorMessage; private set => SetProperty(ref _errorMessage, value); }
    public XCollectResult? Result { get => _result; private set => SetProperty(ref _result, value); }
    public string ResultSummary { get => _resultSummary; private set => SetProperty(ref _resultSummary, value); }

    public XCollectViewModel(IXCollectService service, ISecretStore secrets, IAppLogger logger)
    {
        _service = service;
        _secrets = secrets;
        _logger = logger;
    }

    public async Task LoadSavedCookieAsync()
    {
        ErrorMessage = string.Empty;
        try
        {
            var saved = await _secrets.GetAsync(SecretService, SecretAccount);
            if (string.IsNullOrWhiteSpace(saved))
            {
                StatusMessage = "尚未保存 X Cookie。";
                return;
            }

            if (!TryApplySavedCookie(saved!))
            {
                var parsed = XCookieParser.Parse(saved);
                if (parsed.Success)
                {
                    AuthToken = parsed.AuthToken;
                    Ct0 = parsed.Ct0;
                }
            }

            StatusMessage = "已从 Windows 凭据管理器读取 X Cookie。";
        }
        catch (Exception exception)
        {
            ErrorMessage = $"读取凭据失败：{ErrorDescriber.Describe(exception)}";
        }
    }

    private bool TryApplySavedCookie(string saved)
    {
        try
        {
            if (JsonNode.Parse(saved) is not JsonObject obj)
            {
                return false;
            }

            var auth = JsonSupport.TryReadString(obj["authToken"]) ?? JsonSupport.TryReadString(obj["auth_token"]);
            var ct0 = JsonSupport.TryReadString(obj["ct0"]);
            if (string.IsNullOrWhiteSpace(auth) || string.IsNullOrWhiteSpace(ct0))
            {
                return false;
            }

            AuthToken = auth!;
            Ct0 = ct0!;
            return true;
        }
        catch (JsonException)
        {
            return false;
        }
    }

    public bool ApplyPastedCookie(string pasted)
    {
        ErrorMessage = string.Empty;
        var parsed = XCookieParser.Parse(pasted);
        if (!parsed.Success)
        {
            ErrorMessage = parsed.Error ?? "Cookie 解析失败。";
            return false;
        }

        AuthToken = parsed.AuthToken;
        Ct0 = parsed.Ct0;
        StatusMessage = "已从粘贴内容解析 auth_token 和 ct0。";
        return true;
    }

    public async Task<bool> SaveCookieAsync()
    {
        ErrorMessage = string.Empty;
        if (!XCookieParser.IsValidHeaderValue(AuthToken) || !XCookieParser.IsValidHeaderValue(Ct0))
        {
            ErrorMessage = "auth_token 和 ct0 都必须填写，且不能包含换行或分号。";
            return false;
        }

        try
        {
            var secret = JsonSerializer.Serialize(
                new Dictionary<string, string>
                {
                    ["authToken"] = AuthToken.Trim(),
                    ["ct0"] = Ct0.Trim(),
                },
                HvCoreClient.JsonOptions);
            await _secrets.SetAsync(SecretService, SecretAccount, secret);
            StatusMessage = "已保存到 Windows 凭据管理器。";
            _logger.Info("已更新 X Cookie 凭据");
            return true;
        }
        catch (Exception exception)
        {
            ErrorMessage = $"保存凭据失败：{ErrorDescriber.Describe(exception)}";
            return false;
        }
    }

    public async Task<XCollectResult?> CollectAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        Result = null;
        ResultSummary = string.Empty;

        var handle = Handle.Trim();
        if (handle.Length == 0)
        {
            ErrorMessage = "请填写要采集的 X 博主用户名。";
            return null;
        }

        if (!XCookieParser.IsValidHeaderValue(AuthToken) || !XCookieParser.IsValidHeaderValue(Ct0))
        {
            ErrorMessage = "请填写有效的 auth_token 和 ct0（不会写入日志或目录）。";
            return null;
        }

        if (!int.TryParse(LimitText.Trim(), out var limit) || limit < 0)
        {
            ErrorMessage = "数量上限必须是非负整数（0 表示不限制）。";
            return null;
        }

        var request = new XCollectRequestModel
        {
            Handle = handle,
            AuthToken = AuthToken.Trim(),
            Ct0 = Ct0.Trim(),
            IncludeRetweets = IncludeRetweets,
            SkipReplies = SkipReplies,
            KeepForeignVideos = KeepForeignVideos,
            Limit = limit,
        };

        IsBusy = true;
        TaskState = "pending";
        try
        {
            var result = await _service.CollectAsync(
                request,
                cancellationToken,
                state => TaskState = state);
            Result = result;
            ResultSummary = result.BuildSummary();
            StatusMessage = $"采集完成：保留 {result.Kept} 条。";
            _logger.Info($"X 采集完成：@{result.Account}，保留 {result.Kept} 条，完整={result.Complete}");
            return result;
        }
        catch (OperationCanceledException)
        {
            StatusMessage = "已取消采集。";
            _logger.Info("X 采集已取消");
            return null;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            _logger.Warn($"X 采集失败：{ErrorMessage}");
            return null;
        }
        finally
        {
            IsBusy = false;
            TaskState = string.Empty;
        }
    }
}
