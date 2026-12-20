using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.ViewModels;

/// <summary>
/// 播放器页 ViewModel：优先把带自定义 Referer/Cookie/UA 的远端流通过
/// proxy.start + proxy.add_route 转为 127.0.0.1 本地回环地址；对暂不支持的引用给出明确提示。
/// </summary>
public sealed class PlayerViewModel : ViewModelBase
{
    private readonly IProxyService _proxy;
    private string _statusMessage = string.Empty;
    private string _errorMessage = string.Empty;
    private bool _isBusy;

    public string StatusMessage { get => _statusMessage; private set => SetProperty(ref _statusMessage, value); }
    public string ErrorMessage { get => _errorMessage; private set => SetProperty(ref _errorMessage, value); }
    public bool IsBusy { get => _isBusy; private set => SetProperty(ref _isBusy, value); }

    public PlayerViewModel(IProxyService proxy)
    {
        _proxy = proxy;
    }

    public async Task<PlaybackPreparation> PrepareAsync(PlayRequest request, CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        StatusMessage = string.Empty;
        var url = (request.Url ?? string.Empty).Trim();

        if (url.Length == 0)
        {
            if (string.Equals(request.MediaType, "telegram", StringComparison.OrdinalIgnoreCase))
            {
                return Fail(new PlaybackPreparation
                {
                    RequiresTdlib = true,
                    Message = "该条目是 Telegram 媒体引用。真实拉流需要平台壳持有 TDLib 会话并提供本地分块缓冲；v1 FFI 暂未暴露该能力。",
                });
            }

            if (string.Equals(request.MediaType, "pikpak", StringComparison.OrdinalIgnoreCase))
            {
                return Fail(new PlaybackPreparation
                {
                    RequiresPikPakResolve = true,
                    Message = "该条目是 PikPak 引用，目录中不包含 CDN 签名地址。请在 PikPak 页解析文件详情直链后播放。",
                });
            }

            return Fail(new PlaybackPreparation { Message = "没有可播放的地址。" });
        }

        if (url.StartsWith("http://", StringComparison.OrdinalIgnoreCase)
            || url.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
        {
            IsBusy = true;
            try
            {
                await _proxy.StartAsync(0, cancellationToken);
                var localUrl = await _proxy.AddRouteAsync(url, request.Headers, cancellationToken);
                IsBusy = false;
                StatusMessage = $"已通过本地回环代理播放：{localUrl}";
                return new PlaybackPreparation
                {
                    Ready = true,
                    SourceUrl = localUrl,
                    Proxied = true,
                    Message = StatusMessage,
                };
            }
            catch (Exception exception)
            {
                IsBusy = false;
                return Fail(new PlaybackPreparation { Message = $"无法建立本地代理：{ErrorDescriber.Describe(exception)}" });
            }
        }

        if (url.StartsWith("holyvideo-pp://", StringComparison.OrdinalIgnoreCase))
        {
            return Fail(new PlaybackPreparation
            {
                RequiresPikPakResolve = true,
                Message = "该条目是 PikPak 引用（holyvideo-pp://），不包含会过期的 CDN 签名。请在 PikPak 页解析文件详情直链后播放，或导入含直链的目录。",
            });
        }

        if (url.StartsWith("holyvideo-tg://", StringComparison.OrdinalIgnoreCase))
        {
            return Fail(new PlaybackPreparation
            {
                RequiresTdlib = true,
                Message = "该条目是 Telegram 媒体引用（holyvideo-tg://）。真实拉流依赖平台壳接入 TDLib 会话，v1 暂不支持直接播放。",
            });
        }

        if (url.StartsWith("file://", StringComparison.OrdinalIgnoreCase))
        {
            StatusMessage = "本地文件直接播放。";
            return new PlaybackPreparation { Ready = true, SourceUrl = url, Proxied = false, Message = StatusMessage };
        }

        if (Path.IsPathRooted(url) && File.Exists(url))
        {
            StatusMessage = "本地文件直接播放。";
            return new PlaybackPreparation { Ready = true, SourceUrl = url, Proxied = false, Message = StatusMessage };
        }

        return Fail(new PlaybackPreparation { Message = $"不支持的播放地址协议：{url}" });
    }

    private PlaybackPreparation Fail(PlaybackPreparation preparation)
    {
        preparation.Ready = false;
        ErrorMessage = preparation.Message;
        StatusMessage = preparation.Message;
        return preparation;
    }
}
