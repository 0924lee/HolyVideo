using System.Collections.ObjectModel;
using HolyVideo.Windows.Core.Logging;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.ViewModels;

/// <summary>插件源页 ViewModel：加载 Park 脚本、feed/search/detail/videos 与播放地址。</summary>
public sealed class PluginViewModel : ViewModelBase
{
    private readonly IPluginService _service;
    private readonly IAppLogger _logger;

    private string _key = string.Empty;
    private string _script = string.Empty;
    private string? _loadedKey;
    private PluginManifest? _manifest;
    private string _manifestSummary = string.Empty;
    private string _feedKey = string.Empty;
    private string _searchKeyword = string.Empty;
    private string _pageText = "1";
    private string _statusMessage = string.Empty;
    private string _errorMessage = string.Empty;
    private bool _isBusy;
    private PluginDetail? _detail;

    public ObservableCollection<PluginItem> Items { get; } = new();
    public ObservableCollection<PluginVideo> Videos { get; } = new();

    public string Key { get => _key; set => SetProperty(ref _key, value ?? string.Empty); }
    public string Script { get => _script; set => SetProperty(ref _script, value ?? string.Empty); }
    public string? LoadedKey { get => _loadedKey; private set => SetProperty(ref _loadedKey, value); }
    public PluginManifest? Manifest { get => _manifest; private set => SetProperty(ref _manifest, value); }
    public string ManifestSummary { get => _manifestSummary; private set => SetProperty(ref _manifestSummary, value); }
    public string FeedKey { get => _feedKey; set => SetProperty(ref _feedKey, value ?? string.Empty); }
    public string SearchKeyword { get => _searchKeyword; set => SetProperty(ref _searchKeyword, value ?? string.Empty); }
    public string PageText { get => _pageText; set => SetProperty(ref _pageText, value ?? string.Empty); }
    public string StatusMessage { get => _statusMessage; private set => SetProperty(ref _statusMessage, value); }
    public string ErrorMessage { get => _errorMessage; private set => SetProperty(ref _errorMessage, value); }
    public bool IsBusy { get => _isBusy; private set => SetProperty(ref _isBusy, value); }
    public PluginDetail? Detail { get => _detail; private set => SetProperty(ref _detail, value); }

    public PluginViewModel(IPluginService service, IAppLogger logger)
    {
        _service = service;
        _logger = logger;
    }

    public async Task<PluginManifest?> LoadAsync(string key, string script, CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        var normalizedKey = (key ?? string.Empty).Trim();
        if (normalizedKey.Length == 0)
        {
            ErrorMessage = "请填写插件 key（文件名去掉 .js 即可）。";
            return null;
        }

        if (string.IsNullOrWhiteSpace(script))
        {
            ErrorMessage = "请选择或粘贴 Park 插件脚本（.js）。";
            return null;
        }

        IsBusy = true;
        try
        {
            var manifest = await _service.LoadAsync(normalizedKey, script, cancellationToken);
            LoadedKey = normalizedKey;
            Manifest = manifest;
            ManifestSummary = manifest.DisplaySummary();
            var feeds = manifest.Feeds ?? new List<PluginFeedInfo>();
            FeedKey = feeds.FirstOrDefault(f => string.Equals(f.Key, manifest.DefaultFeed, StringComparison.OrdinalIgnoreCase))?.Key
                ?? feeds.FirstOrDefault()?.Key
                ?? string.Empty;
            Items.Clear();
            Videos.Clear();
            Detail = null;
            StatusMessage = $"插件已加载：{manifest.Name} v{manifest.Version}";
            _logger.Info($"插件已加载：{normalizedKey} {manifest.Name} v{manifest.Version}");
            return manifest;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            _logger.Warn($"插件加载失败：{normalizedKey} {ErrorMessage}");
            return null;
        }
        finally
        {
            IsBusy = false;
        }
    }

    public async Task<bool> UnloadAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        if (string.IsNullOrWhiteSpace(LoadedKey))
        {
            StatusMessage = "当前没有已加载的插件。";
            return false;
        }

        try
        {
            var key = LoadedKey!;
            var unloaded = await _service.UnloadAsync(key, cancellationToken);
            if (unloaded)
            {
                LoadedKey = null;
                Manifest = null;
                ManifestSummary = string.Empty;
                Items.Clear();
                Videos.Clear();
                Detail = null;
                StatusMessage = "插件已卸载。";
            }
            else
            {
                StatusMessage = "插件未加载或已卸载。";
            }

            return unloaded;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return false;
        }
    }

    private bool TryParsePage(out int page)
    {
        if (!int.TryParse(PageText.Trim(), out page) || page < 1)
        {
            ErrorMessage = "页码必须是大于 0 的整数。";
            return false;
        }

        return true;
    }

    public async Task<bool> LoadFeedAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        if (string.IsNullOrWhiteSpace(LoadedKey))
        {
            ErrorMessage = "请先加载插件。";
            return false;
        }

        if (string.IsNullOrWhiteSpace(FeedKey))
        {
            ErrorMessage = "请选择首页列表 key。";
            return false;
        }

        if (!TryParsePage(out var page))
        {
            return false;
        }

        IsBusy = true;
        try
        {
            var result = await _service.FeedAsync(LoadedKey!, FeedKey.Trim(), page, cancellationToken);
            ReplaceItems(result);
            StatusMessage = $"首页 {FeedKey} 第 {result.Page} 页：{result.Items.Count} 条" + (result.HasNext ? "（有下一页）" : string.Empty);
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

    public async Task<bool> SearchAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        if (string.IsNullOrWhiteSpace(LoadedKey))
        {
            ErrorMessage = "请先加载插件。";
            return false;
        }

        if (string.IsNullOrWhiteSpace(SearchKeyword))
        {
            ErrorMessage = "请输入搜索关键词。";
            return false;
        }

        if (!TryParsePage(out var page))
        {
            return false;
        }

        IsBusy = true;
        try
        {
            var result = await _service.SearchAsync(LoadedKey!, SearchKeyword.Trim(), page, cancellationToken);
            ReplaceItems(result);
            StatusMessage = $"搜索“{SearchKeyword.Trim()}”第 {result.Page} 页：{result.Items.Count} 条" + (result.HasNext ? "（有下一页）" : string.Empty);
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

    public async Task<PluginDetail?> LoadDetailAsync(string id, CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        if (string.IsNullOrWhiteSpace(LoadedKey))
        {
            ErrorMessage = "请先加载插件。";
            return null;
        }

        IsBusy = true;
        try
        {
            var detail = await _service.DetailAsync(LoadedKey!, id, cancellationToken);
            Detail = detail;
            Videos.Clear();
            StatusMessage = $"详情：{detail.Title}";
            return detail;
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

    public async Task<IReadOnlyList<PluginVideo>> LoadVideosAsync(string id, string? episodeId = null, CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        if (string.IsNullOrWhiteSpace(LoadedKey))
        {
            ErrorMessage = "请先加载插件。";
            return Array.Empty<PluginVideo>();
        }

        IsBusy = true;
        try
        {
            var videos = await _service.VideosAsync(LoadedKey!, id, episodeId, cancellationToken);
            Videos.Clear();
            foreach (var video in videos)
            {
                Videos.Add(video);
            }

            StatusMessage = $"获取到 {videos.Count} 个播放地址。";
            return videos;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return Array.Empty<PluginVideo>();
        }
        finally
        {
            IsBusy = false;
        }
    }

    private void ReplaceItems(PluginPageResult result)
    {
        Items.Clear();
        foreach (var item in result.Items)
        {
            Items.Add(item);
        }
    }
}
