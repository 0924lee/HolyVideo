using System.Text.Json;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.ViewModels;

/// <summary>Telegram 页 ViewModel：tdjson 状态检测、授权阶段机展示、链接解析与目录生成。</summary>
public sealed class TelegramViewModel : ViewModelBase
{
    private readonly ITelegramService _service;
    private readonly ISettingsService _settings;

    private string _tdJsonPath = string.Empty;
    private string _tdJsonSummary = string.Empty;
    private string _authPhaseInput = "authorizationStateWaitPhoneNumber";
    private string _authPhaseResult = string.Empty;
    private string _authPhaseSummary = string.Empty;
    private string _linkInput = string.Empty;
    private TelegramTarget? _linkResult;
    private string _linkSummary = string.Empty;
    private string _statusMessage = string.Empty;
    private string _errorMessage = string.Empty;
    private bool _isBusy;
    private string _catalogDocument = string.Empty;

    public IReadOnlyList<TelegramPhaseStage> Stages => TelegramAuthPhases.Stages;

    public string TdJsonPath { get => _tdJsonPath; set => SetProperty(ref _tdJsonPath, value ?? string.Empty); }
    public string TdJsonSummary { get => _tdJsonSummary; private set => SetProperty(ref _tdJsonSummary, value); }
    public string AuthPhaseInput { get => _authPhaseInput; set => SetProperty(ref _authPhaseInput, value ?? string.Empty); }
    public string AuthPhaseResult { get => _authPhaseResult; private set => SetProperty(ref _authPhaseResult, value); }
    public string AuthPhaseSummary { get => _authPhaseSummary; private set => SetProperty(ref _authPhaseSummary, value); }
    public string LinkInput { get => _linkInput; set => SetProperty(ref _linkInput, value ?? string.Empty); }
    public TelegramTarget? LinkResult { get => _linkResult; private set => SetProperty(ref _linkResult, value); }
    public string LinkSummary { get => _linkSummary; private set => SetProperty(ref _linkSummary, value); }
    public string StatusMessage { get => _statusMessage; private set => SetProperty(ref _statusMessage, value); }
    public string ErrorMessage { get => _errorMessage; private set => SetProperty(ref _errorMessage, value); }
    public bool IsBusy { get => _isBusy; private set => SetProperty(ref _isBusy, value); }
    public string CatalogDocument { get => _catalogDocument; private set => SetProperty(ref _catalogDocument, value); }

    public TelegramViewModel(ITelegramService service, ISettingsService settings)
    {
        _service = service;
        _settings = settings;
    }

    public async Task LoadSettingsAsync(CancellationToken cancellationToken = default)
    {
        try
        {
            TdJsonPath = await _settings.GetAsync(SettingKeys.TdJsonPath, cancellationToken) ?? string.Empty;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
        }
    }

    public async Task SaveTdJsonPathAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        try
        {
            await _settings.SetAsync(SettingKeys.TdJsonPath, TdJsonPath.Trim(), cancellationToken);
            StatusMessage = "已保存 tdjson 路径设置。";
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
        }
    }

    public async Task<TdJsonStatus?> DetectTdJsonAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        IsBusy = true;
        try
        {
            var status = await _service.GetTdJsonStatusAsync(TdJsonPath, cancellationToken);
            if (status.Loaded)
            {
                TdJsonSummary = $"已检测到 tdjson：{status.Path}";
            }
            else
            {
                var detail = string.IsNullOrWhiteSpace(status.Error) ? string.Empty : $"\n详情：{status.Error}";
                TdJsonSummary =
                    "未检测到 tdjson 动态库（tdjson.dll）。" + detail +
                    "\n请将 tdjson.dll 放到应用目录或 PATH，或在设置页填写 tdjson.dll 的完整路径后再检测。" +
                    "\n注意：v1 core 仅提供 tdjson 动态加载抽象与登录状态机，真实 Telegram 登录/拉取媒体需要平台壳接入 TDLib 会话。";
            }

            return status;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return null;
        }
        finally
        {
            IsBusy = false;
        }
    }

    public async Task<string?> CheckAuthPhaseAsync(string? updateName = null, CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        var name = string.IsNullOrWhiteSpace(updateName) ? AuthPhaseInput.Trim() : updateName!.Trim();
        AuthPhaseInput = name;
        if (name.Length == 0)
        {
            ErrorMessage = "请输入 TDLib 的 authorizationState 名称。";
            return null;
        }

        try
        {
            var phase = await _service.GetAuthPhaseAsync(name, cancellationToken);
            if (phase is null)
            {
                AuthPhaseResult = string.Empty;
                AuthPhaseSummary = $"未知的 update 名称：{name}（core 返回 null）。";
            }
            else
            {
                AuthPhaseResult = phase;
                AuthPhaseSummary = $"{name} → {phase}：{TelegramAuthPhases.Describe(phase)}";
            }

            StatusMessage = "已解析登录授权阶段。";
            return phase;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return null;
        }
    }

    public async Task<TelegramTarget?> ParseLinkAsync(string? input = null, CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        var text = string.IsNullOrWhiteSpace(input) ? LinkInput.Trim() : input!.Trim();
        LinkInput = text;
        if (text.Length == 0)
        {
            ErrorMessage = "请输入 t.me 链接、@用户名 或 chatId。";
            return null;
        }

        try
        {
            var target = await _service.ParseLinkAsync(text, cancellationToken);
            LinkResult = target;
            LinkSummary = target?.DisplaySummary() ?? "无法识别为 Telegram 链接或 @用户名。";
            StatusMessage = "已解析 Telegram 链接。";
            return target;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return null;
        }
    }

    public async Task<string?> BuildCatalogDocumentAsync(
        string title,
        string username,
        string chatIdText,
        string videosJson,
        CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        if (!long.TryParse(chatIdText.Trim(), out var chatId))
        {
            ErrorMessage = "chatId 必须是整数（例如 -1001234567890）。";
            return null;
        }

        List<TelegramVideoMessage>? videos;
        try
        {
            videos = JsonSerializer.Deserialize<List<TelegramVideoMessage>>(videosJson, HvCoreClient.JsonOptions);
        }
        catch (JsonException exception)
        {
            ErrorMessage = $"视频 JSON 无效：{exception.Message}";
            return null;
        }

        if (videos is null)
        {
            ErrorMessage = "视频 JSON 必须是一个数组。";
            return null;
        }

        IsBusy = true;
        try
        {
            var document = await _service.BuildCatalogDocumentAsync(title, username, chatId, videos, cancellationToken);
            CatalogDocument = document;
            StatusMessage = $"已生成 Telegram 目录 JSON（{videos.Count} 条媒体）。";
            return document;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return null;
        }
        finally
        {
            IsBusy = false;
        }
    }
}
