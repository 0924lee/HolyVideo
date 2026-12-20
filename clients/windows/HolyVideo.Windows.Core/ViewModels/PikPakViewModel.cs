using System.Collections.ObjectModel;
using System.Text.Json;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Logging;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.ViewModels;

/// <summary>PikPak 页 ViewModel：登录、分享链接解析、文件/详情 JSON 浏览与目录生成。</summary>
public sealed class PikPakViewModel : ViewModelBase
{
    public const string ConfigSecretService = "holyvideo.pikpak.config";
    public const string SessionSecretService = "holyvideo.pikpak.session";
    public const string SecretAccount = "default";

    private readonly IPikPakService _service;
    private readonly ISecretStore _secrets;
    private readonly IAppLogger _logger;

    private string _clientId = string.Empty;
    private string _clientSecret = string.Empty;
    private string _deviceId = string.Empty;
    private string _username = string.Empty;
    private string _password = string.Empty;
    private string _captchaToken = string.Empty;
    private string _signedInSummary = string.Empty;
    private string _statusMessage = string.Empty;
    private string _errorMessage = string.Empty;
    private bool _isBusy;
    private PikPakShareLinkResult? _shareResult;
    private PikPakShareInfo? _shareInfo;
    private PikPakFileDetail? _fileDetail;
    private string _listSummary = string.Empty;

    public ObservableCollection<PikPakNode> LoadedFiles { get; } = new();

    public string ClientId { get => _clientId; set => SetProperty(ref _clientId, value ?? string.Empty); }
    public string ClientSecret { get => _clientSecret; set => SetProperty(ref _clientSecret, value ?? string.Empty); }
    public string DeviceId { get => _deviceId; set => SetProperty(ref _deviceId, value ?? string.Empty); }
    public string Username { get => _username; set => SetProperty(ref _username, value ?? string.Empty); }
    public string Password { get => _password; set => SetProperty(ref _password, value ?? string.Empty); }
    public string CaptchaToken { get => _captchaToken; set => SetProperty(ref _captchaToken, value ?? string.Empty); }
    public string SignedInSummary { get => _signedInSummary; private set => SetProperty(ref _signedInSummary, value); }
    public string StatusMessage { get => _statusMessage; private set => SetProperty(ref _statusMessage, value); }
    public string ErrorMessage { get => _errorMessage; private set => SetProperty(ref _errorMessage, value); }
    public bool IsBusy { get => _isBusy; private set => SetProperty(ref _isBusy, value); }
    public PikPakShareLinkResult? ShareResult { get => _shareResult; private set => SetProperty(ref _shareResult, value); }
    public PikPakShareInfo? ShareInfo { get => _shareInfo; private set => SetProperty(ref _shareInfo, value); }
    public PikPakFileDetail? FileDetail { get => _fileDetail; private set => SetProperty(ref _fileDetail, value); }
    public string ListSummary { get => _listSummary; private set => SetProperty(ref _listSummary, value); }

    public PikPakViewModel(IPikPakService service, ISecretStore secrets, IAppLogger logger)
    {
        _service = service;
        _secrets = secrets;
        _logger = logger;
    }

    public async Task LoadSavedAsync()
    {
        ErrorMessage = string.Empty;
        try
        {
            var config = await _secrets.GetAsync(ConfigSecretService, SecretAccount);
            if (!string.IsNullOrWhiteSpace(config))
            {
                try
                {
                    if (System.Text.Json.Nodes.JsonNode.Parse(config!) is System.Text.Json.Nodes.JsonObject obj)
                    {
                        ClientId = JsonSupport.TryReadString(obj["clientId"]) ?? ClientId;
                        ClientSecret = JsonSupport.TryReadString(obj["clientSecret"]) ?? ClientSecret;
                        DeviceId = JsonSupport.TryReadString(obj["deviceId"]) ?? DeviceId;
                    }
                }
                catch (JsonException)
                {
                    // 忽略损坏的已保存配置。
                }
            }

            var session = await _secrets.GetAsync(SessionSecretService, SecretAccount);
            if (!string.IsNullOrWhiteSpace(session))
            {
                try
                {
                    var saved = JsonSerializer.Deserialize<PikPakSession>(session!, HvCoreClient.JsonOptions);
                    if (saved is not null)
                    {
                        var sub = string.IsNullOrWhiteSpace(saved.Sub) ? "（未返回账号 id）" : saved.Sub;
                        SignedInSummary = $"已保存登录会话：{sub}（令牌保存在 Windows 凭据管理器）";
                    }
                }
                catch (JsonException)
                {
                    // 忽略损坏的会话缓存。
                }
            }

            StatusMessage = "已读取本地保存的 PikPak 配置。";
        }
        catch (Exception exception)
        {
            ErrorMessage = $"读取凭据失败：{ErrorDescriber.Describe(exception)}";
        }
    }

    public async Task<bool> SignInAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        if (string.IsNullOrWhiteSpace(ClientId) || string.IsNullOrWhiteSpace(ClientSecret)
            || string.IsNullOrWhiteSpace(Username) || string.IsNullOrEmpty(Password))
        {
            ErrorMessage = "请填写 clientId、clientSecret、账号和密码。";
            return false;
        }

        IsBusy = true;
        try
        {
            var payload = new PikPakSignInPayload
            {
                ClientId = ClientId.Trim(),
                ClientSecret = ClientSecret.Trim(),
                DeviceId = DeviceId.Trim(),
                Username = Username.Trim(),
                Password = Password,
                CaptchaToken = CaptchaToken.Trim(),
            };
            var session = await _service.SignInAsync(payload, cancellationToken);

            var sessionJson = JsonSerializer.Serialize(session, HvCoreClient.JsonOptions);
            await _secrets.SetAsync(SessionSecretService, SecretAccount, sessionJson);
            var configJson = JsonSerializer.Serialize(
                new Dictionary<string, string>
                {
                    ["clientId"] = payload.ClientId,
                    ["clientSecret"] = payload.ClientSecret,
                    ["deviceId"] = payload.DeviceId,
                },
                HvCoreClient.JsonOptions);
            await _secrets.SetAsync(ConfigSecretService, SecretAccount, configJson);

            Password = string.Empty;
            CaptchaToken = string.Empty;
            var sub = string.IsNullOrWhiteSpace(session.Sub) ? "（未返回账号 id）" : session.Sub;
            SignedInSummary = $"登录成功：{sub}（令牌已保存到 Windows 凭据管理器）";
            StatusMessage = "PikPak 登录成功。";
            _logger.Info("PikPak 登录成功");
            return true;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            _logger.Warn($"PikPak 登录失败：{ErrorMessage}");
            return false;
        }
        finally
        {
            IsBusy = false;
        }
    }

    public async Task<PikPakShareLinkResult?> ParseShareLinkAsync(string text, CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        IsBusy = true;
        try
        {
            var result = await _service.ParseShareLinkAsync(text, cancellationToken);
            ShareResult = result;
            StatusMessage = $"分享 id：{result.ShareId}，提取码：{(string.IsNullOrEmpty(result.PassCode) ? "（无）" : result.PassCode)}";
            return result;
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

    /// <summary>kind: share（分享信息）/ files（文件列表）/ detail（文件详情）。</summary>
    public async Task<bool> ParseJsonAsync(string kind, string json, CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        IsBusy = true;
        try
        {
            switch (kind)
            {
                case "share":
                {
                    var info = await _service.ParseShareInfoAsync(json, cancellationToken);
                    ShareInfo = info;
                    FileDetail = null;
                    LoadedFiles.Clear();
                    foreach (var file in info.Files)
                    {
                        LoadedFiles.Add(file);
                    }

                    ListSummary = $"分享「{info.Title}」：{info.Files.Count} 个条目，状态 {info.ShareStatus}";
                    StatusMessage = ListSummary;
                    break;
                }

                case "detail":
                {
                    var detail = await _service.ParseDetailAsync(json, cancellationToken);
                    FileDetail = detail;
                    ShareInfo = null;
                    LoadedFiles.Clear();
                    LoadedFiles.Add(detail.Node);
                    ListSummary = $"{detail.Node.DisplayTitle}：{detail.Medias.Count} 个清晰度，共 {detail.Links.Count} 个链接";
                    StatusMessage = ListSummary;
                    break;
                }

                default:
                {
                    var list = await _service.ParseFilesAsync(json, cancellationToken);
                    ShareInfo = null;
                    FileDetail = null;
                    LoadedFiles.Clear();
                    foreach (var file in list.Files)
                    {
                        LoadedFiles.Add(file);
                    }

                    ListSummary = $"文件列表：{list.Files.Count} 个条目" + (string.IsNullOrEmpty(list.NextPageToken) ? "（没有下一页）" : "（有下一页）");
                    StatusMessage = ListSummary;
                    break;
                }
            }

            return true;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return false;
        }
        finally
        {
            IsBusy = false;
        }
    }

    public IReadOnlyList<PikPakNode> VideoNodes()
    {
        return LoadedFiles.Where(node => !node.Folder && !string.IsNullOrWhiteSpace(node.Id)).ToList();
    }

    public async Task<string?> BuildCatalogFromLoadedFilesAsync(
        string title,
        string accountId,
        string folderId,
        string folderPath,
        CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        var videos = VideoNodes();
        if (videos.Count == 0)
        {
            ErrorMessage = "当前解析结果里没有视频条目，无法生成目录。";
            return null;
        }

        IsBusy = true;
        try
        {
            var document = await _service.BuildCatalogDocumentAsync(
                title,
                accountId,
                folderId,
                folderPath,
                videos,
                cancellationToken);
            StatusMessage = $"已生成 PikPak 目录 JSON（{videos.Count} 个视频）。";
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
