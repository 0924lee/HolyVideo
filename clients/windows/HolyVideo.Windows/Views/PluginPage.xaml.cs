using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;
using HolyVideo.Windows.Core.ViewModels;
using HolyVideo.Windows.Platform;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.Web.WebView2.Core;

namespace HolyVideo.Windows.Views;

public sealed partial class PluginPage : Page
{
    private readonly PluginViewModel? _vm;
    private readonly DispatcherQueue _dispatcher;
    private readonly HashSet<string> _sniffSeen = new(StringComparer.OrdinalIgnoreCase);
    private bool _webViewBusy;
    private bool _webViewReady;

    public PluginPage()
    {
        InitializeComponent();
        _dispatcher = DispatcherQueue;
        var service = App.Runtime.Plugins;
        if (service is null)
        {
            StatusText.Text = "核心未初始化：" + (App.Runtime.InitializationError ?? "未知错误");
            return;
        }

        _vm = new PluginViewModel(service, App.Runtime.Logger);
        Loaded += async (_, _) => await InitializeWebViewAsync();
    }

    private async Task InitializeWebViewAsync()
    {
        if (_webViewReady || _webViewBusy)
        {
            return;
        }

        _webViewBusy = true;
        try
        {
            var userData = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "HolyVideo",
                "WebView2");
            Directory.CreateDirectory(userData);
            var environment = await CoreWebView2Environment.CreateWithOptionsAsync(null, userData, new CoreWebView2EnvironmentOptions());
            await SnifferWeb.EnsureCoreWebView2Async(environment);
            var core = SnifferWeb.CoreWebView2;
            if (core is null)
            {
                SniffStatusText.Text = "WebView2 初始化失败：CoreWebView2 为空。";
                return;
            }

            core.WebResourceResponseReceived += (sender, args) => OnWebResponseReceived(core, args);
            core.NavigationCompleted += (sender, args) =>
            {
                _dispatcher.TryEnqueue(() =>
                {
                    if (args.IsSuccess)
                    {
                        SniffStatusText.Text = $"已打开网页：{core.Source}";
                    }
                    else
                    {
                        SniffStatusText.Text = $"网页加载失败：{args.WebErrorStatus}";
                    }
                });
            };
            _webViewReady = true;
            SniffStatusText.Text = "WebView2 已就绪，正在监听视频响应（.mp4/.m3u8/.webm 等）。";
        }
        catch (Exception exception)
        {
            SniffStatusText.Text = "WebView2 初始化失败：" + exception.Message
                + "\n请安装 Microsoft Edge WebView2 Runtime 后重试。";
            App.Runtime.Logger.Warn("WebView2 初始化失败：" + exception.Message);
        }
        finally
        {
            _webViewBusy = false;
        }
    }

    private void OnWebResponseReceived(CoreWebView2 sender, CoreWebView2WebResourceResponseReceivedEventArgs args)
    {
        try
        {
            var url = args.Request.Uri;
            var contentType = string.Empty;
            try
            {
                contentType = args.Response.Headers.GetHeader("Content-Type") ?? string.Empty;
            }
            catch
            {
                // 部分响应没有 Content-Type。
            }

            if (!MediaUrlSniffer.IsLikelyMediaUrl(url, contentType))
            {
                return;
            }

            var pageUrl = string.Empty;
            try
            {
                pageUrl = sender.Source;
            }
            catch
            {
                // 忽略 Source 读取错误。
            }

            var media = new SniffedMedia(url, contentType, pageUrl);
            _dispatcher.TryEnqueue(() => AddSniffedMedia(media));
        }
        catch
        {
            // 嗅探回调异常不影响 WebView2。
        }
    }

    private void AddSniffedMedia(SniffedMedia media)
    {
        if (_sniffSeen.Count >= 120 || !_sniffSeen.Add(media.Url))
        {
            return;
        }

        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

        var left = new StackPanel { Spacing = 2 };
        left.Children.Add(new TextBlock { Text = media.Url, FontSize = 12, TextWrapping = TextWrapping.Wrap });
        var meta = string.IsNullOrWhiteSpace(media.ContentType) ? "未知 Content-Type" : media.ContentType;
        left.Children.Add(new TextBlock { Text = meta, FontSize = 11, Opacity = 0.65 });
        Grid.SetColumn(left, 0);
        grid.Children.Add(left);

        var play = new Button { Content = "播放" };
        play.Click += async (_, _) => await PlaySniffedAsync(media);
        Grid.SetColumn(play, 1);
        grid.Children.Add(play);

        SniffedPanel.Children.Add(new Border
        {
            Background = UiBrushes.Card,
            CornerRadius = new CornerRadius(6),
            Padding = new Thickness(10, 6, 10, 6),
            Child = grid,
        });
        SniffStatusText.Text = $"已嗅探到 {_sniffSeen.Count} 个候选媒体地址。";
    }

    private async Task PlaySniffedAsync(SniffedMedia media)
    {
        var headers = new Dictionary<string, string>();
        if (!string.IsNullOrWhiteSpace(media.PageUrl))
        {
            headers["Referer"] = media.PageUrl;
        }

        try
        {
            if (_webViewReady)
            {
                var core = SnifferWeb.CoreWebView2;
                if (core is not null)
                {
                    var cookies = await core.CookieManager.GetCookiesAsync(media.Url);
                    var parts = new List<string>();
                    foreach (var cookie in cookies)
                    {
                        if (!string.IsNullOrEmpty(cookie.Name))
                        {
                            parts.Add($"{cookie.Name}={cookie.Value}");
                        }
                    }

                    if (parts.Count > 0)
                    {
                        headers["Cookie"] = string.Join("; ", parts);
                    }
                }
            }
        }
        catch (Exception exception)
        {
            App.Runtime.Logger.Warn("读取 WebView2 Cookie 失败：" + exception.Message);
        }

        var request = new PlayRequest
        {
            Title = "WebView2 嗅探媒体",
            Subtitle = string.IsNullOrWhiteSpace(media.PageUrl) ? media.ContentType : $"来源页面：{media.PageUrl}",
            Url = media.Url,
            Headers = headers,
            MediaType = "webview",
        };
        App.CurrentWindow.NavigateTo(typeof(PlayerPage), request);
    }

    private void UpdateMessages()
    {
        if (_vm is null)
        {
            return;
        }

        StatusText.Text = _vm.StatusMessage;
        ErrorText.Text = _vm.ErrorMessage;
    }

    private string? ResolveAssetPath(string fileName)
    {
        var candidates = new[]
        {
            Path.Combine(AppContext.BaseDirectory, "Assets", fileName),
            Path.Combine(AppContext.BaseDirectory, fileName),
        };
        return candidates.FirstOrDefault(File.Exists);
    }

    private async void OnPickScriptClick(object sender, RoutedEventArgs e)
    {
        try
        {
            var file = await UiHelpers.PickOpenFileAsync(".js");
            if (file is null)
            {
                return;
            }

            ScriptBox.Text = await UiHelpers.ReadTextAsync(file);
            if (string.IsNullOrWhiteSpace(KeyBox.Text))
            {
                KeyBox.Text = Path.GetFileNameWithoutExtension(file.Name);
            }

            ManifestText.Text = $"已选择脚本：{file.Name}";
            ErrorText.Text = string.Empty;
        }
        catch (Exception exception)
        {
            ErrorText.Text = "读取脚本失败：" + ErrorDescriber.Describe(exception);
        }
    }

    private async void OnLoadSampleClick(object sender, RoutedEventArgs e)
    {
        try
        {
            var sample = ResolveAssetPath("leehaven.js");
            if (sample is null)
            {
                ErrorText.Text = "未找到随包示例脚本 Assets/leehaven.js。";
                return;
            }

            ScriptBox.Text = await File.ReadAllTextAsync(sample);
            KeyBox.Text = "Leehaven";
            var runtimePath = ResolveAssetPath("park_runtime.js");
            ManifestText.Text = runtimePath is null
                ? "已载入内置示例 Leehaven.js；未找到 Assets/park_runtime.js。"
                : $"已载入内置示例 Leehaven.js（随包运行时：{runtimePath}）。";
            ErrorText.Text = string.Empty;
        }
        catch (Exception exception)
        {
            ErrorText.Text = "读取示例脚本失败：" + ErrorDescriber.Describe(exception);
        }
    }

    private async void OnLoadPluginClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        var manifest = await _vm.LoadAsync(KeyBox.Text ?? string.Empty, ScriptBox.Text ?? string.Empty);
        UpdateMessages();
        if (manifest is null)
        {
            return;
        }

        ManifestText.Text = _vm.ManifestSummary;
        FeedCombo.Items.Clear();
        foreach (var feed in manifest.Feeds ?? new List<PluginFeedInfo>())
        {
            var label = string.IsNullOrWhiteSpace(feed.Label) ? feed.Key : $"{feed.Label}（{feed.Key}）";
            var item = new ComboBoxItem { Content = label, Tag = feed.Key };
            FeedCombo.Items.Add(item);
            if (string.Equals(feed.Key, _vm.FeedKey, StringComparison.OrdinalIgnoreCase))
            {
                FeedCombo.SelectedItem = item;
            }
        }

        if (FeedCombo.SelectedIndex < 0 && FeedCombo.Items.Count > 0)
        {
            FeedCombo.SelectedIndex = 0;
        }

        ItemsPanel.Children.Clear();
        VideosPanel.Children.Clear();
        ItemsSummaryText.Text = string.Empty;
        DetailText.Text = string.Empty;
        ChaptersCombo.Items.Clear();
    }

    private async void OnUnloadClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        await _vm.UnloadAsync();
        if (_vm.LoadedKey is null)
        {
            ManifestText.Text = string.Empty;
            FeedCombo.Items.Clear();
            ItemsPanel.Children.Clear();
            VideosPanel.Children.Clear();
            ItemsSummaryText.Text = string.Empty;
            DetailText.Text = string.Empty;
            ChaptersCombo.Items.Clear();
        }

        UpdateMessages();
    }

    private async void OnFeedClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        _vm.FeedKey = (FeedCombo.SelectedItem as ComboBoxItem)?.Tag as string ?? string.Empty;
        _vm.PageText = PageBox.Text ?? "1";
        await _vm.LoadFeedAsync();
        PopulateItems();
        UpdateMessages();
    }

    private async void OnSearchClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        _vm.SearchKeyword = KeywordBox.Text ?? string.Empty;
        _vm.PageText = PageBox.Text ?? "1";
        await _vm.SearchAsync();
        PopulateItems();
        UpdateMessages();
    }

    private void PopulateItems()
    {
        ItemsPanel.Children.Clear();
        if (_vm is null)
        {
            return;
        }

        ItemsSummaryText.Text = $"{_vm.StatusMessage}（列表只显示前 50 条）";
        var index = 0;
        foreach (var item in _vm.Items)
        {
            if (index++ >= 50)
            {
                break;
            }

            var grid = new Grid();
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

            var left = new StackPanel { Spacing = 2 };
            left.Children.Add(new TextBlock
            {
                Text = string.IsNullOrWhiteSpace(item.Title) ? item.Id : item.Title,
                TextWrapping = TextWrapping.Wrap,
            });
            var meta = $"id：{item.Id}";
            if (!string.IsNullOrWhiteSpace(item.Description))
            {
                meta += $" · {item.Description}";
            }

            left.Children.Add(new TextBlock { Text = meta, FontSize = 12, Opacity = 0.7, TextWrapping = TextWrapping.Wrap });
            Grid.SetColumn(left, 0);
            grid.Children.Add(left);

            var detail = new Button { Content = "详情" };
            detail.Click += async (_, _) => await LoadDetailAsync(item);
            Grid.SetColumn(detail, 1);
            grid.Children.Add(detail);

            ItemsPanel.Children.Add(new Border
            {
                Background = UiBrushes.Card,
                CornerRadius = new CornerRadius(6),
                Padding = new Thickness(10, 8, 10, 8),
                Child = grid,
            });
        }

        if (_vm.Items.Count == 0)
        {
            ItemsPanel.Children.Add(new TextBlock { Text = "没有条目。", Opacity = 0.7 });
        }
    }

    private async Task LoadDetailAsync(PluginItem item)
    {
        if (_vm is null)
        {
            return;
        }

        var id = string.IsNullOrWhiteSpace(item.Id) ? item.Title : item.Id;
        var detail = await _vm.LoadDetailAsync(id);
        UpdateMessages();
        if (detail is null)
        {
            return;
        }

        DetailText.Text = detail.DisplaySummary();
        ChaptersCombo.Items.Clear();
        if (detail.Chapters.Count > 0)
        {
            foreach (var chapter in detail.Chapters)
            {
                var label = string.IsNullOrWhiteSpace(chapter.Title) ? chapter.Id : $"{chapter.Title}（{chapter.Id}）";
                ChaptersCombo.Items.Add(new ComboBoxItem { Content = label, Tag = chapter.Id });
            }
        }
        else
        {
            ChaptersCombo.Items.Add(new ComboBoxItem { Content = "默认（_）", Tag = "_" });
        }

        ChaptersCombo.SelectedIndex = 0;
        VideosPanel.Children.Clear();
    }

    private async void OnLoadVideosClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        var id = _vm.Detail?.Id;
        if (string.IsNullOrWhiteSpace(id))
        {
            ErrorText.Text = "请先从列表点击“详情”，再提取播放地址。";
            return;
        }

        var episode = (ChaptersCombo.SelectedItem as ComboBoxItem)?.Tag as string ?? "_";
        await _vm.LoadVideosAsync(id, episode);
        PopulateVideos();
        UpdateMessages();
    }

    private void PopulateVideos()
    {
        VideosPanel.Children.Clear();
        if (_vm is null)
        {
            return;
        }

        foreach (var video in _vm.Videos)
        {
            var grid = new Grid();
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

            var left = new StackPanel { Spacing = 2 };
            left.Children.Add(new TextBlock { Text = video.DisplayLabel(), TextWrapping = TextWrapping.Wrap });
            left.Children.Add(new TextBlock { Text = video.Url, FontSize = 11, Opacity = 0.65, TextWrapping = TextWrapping.Wrap });
            if (video.Headers is { Count: > 0 })
            {
                left.Children.Add(new TextBlock
                {
                    Text = "请求头：" + string.Join(", ", video.Headers.Select(pair => $"{pair.Key}={pair.Value}")),
                    FontSize = 11,
                    Opacity = 0.55,
                    TextWrapping = TextWrapping.Wrap,
                });
            }

            Grid.SetColumn(left, 0);
            grid.Children.Add(left);

            var play = new Button { Content = "播放" };
            play.Click += (_, _) => PlayPluginVideo(video);
            Grid.SetColumn(play, 1);
            grid.Children.Add(play);

            VideosPanel.Children.Add(new Border
            {
                Background = UiBrushes.Card,
                CornerRadius = new CornerRadius(6),
                Padding = new Thickness(10, 8, 10, 8),
                Child = grid,
            });
        }

        if (_vm.Videos.Count == 0)
        {
            VideosPanel.Children.Add(new TextBlock { Text = "没有提取到播放地址。", Opacity = 0.7 });
        }
    }

    private void PlayPluginVideo(PluginVideo video)
    {
        var request = new PlayRequest
        {
            Title = string.IsNullOrWhiteSpace(_vm?.Detail?.Title) ? "插件视频" : _vm!.Detail!.Title,
            Subtitle = video.DisplayLabel(),
            Url = video.Url,
            Headers = video.Headers,
            MediaType = "plugin",
        };
        App.CurrentWindow.NavigateTo(typeof(PlayerPage), request);
    }

    private async void OnOpenWebClick(object sender, RoutedEventArgs e)
    {
        if (!_webViewReady)
        {
            await InitializeWebViewAsync();
            if (!_webViewReady)
            {
                return;
            }
        }

        var url = (UrlBox.Text ?? string.Empty).Trim();
        if (url.Length == 0)
        {
            ErrorText.Text = "请输入要打开的网页地址。";
            return;
        }

        if (!url.StartsWith("http://", StringComparison.OrdinalIgnoreCase)
            && !url.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
        {
            url = "https://" + url;
            UrlBox.Text = url;
        }

        try
        {
            var core = SnifferWeb.CoreWebView2;
            if (core is null)
            {
                ErrorText.Text = "WebView2 尚未就绪。";
                return;
            }

            core.Navigate(url);
            ErrorText.Text = string.Empty;
        }
        catch (Exception exception)
        {
            ErrorText.Text = "打开网页失败：" + ErrorDescriber.Describe(exception);
        }
    }
}
