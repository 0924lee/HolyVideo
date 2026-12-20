using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;
using HolyVideo.Windows.Core.ViewModels;
using HolyVideo.Windows.Platform;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace HolyVideo.Windows.Views;

public sealed partial class PikPakPage : Page
{
    private readonly PikPakViewModel? _vm;

    public PikPakPage()
    {
        InitializeComponent();
        ParseKindCombo.Items.Add(new ComboBoxItem { Content = "分享信息", Tag = "share" });
        ParseKindCombo.Items.Add(new ComboBoxItem { Content = "文件列表", Tag = "files" });
        ParseKindCombo.Items.Add(new ComboBoxItem { Content = "文件详情", Tag = "detail" });
        ParseKindCombo.SelectedIndex = 0;

        var service = App.Runtime.PikPak;
        if (service is null)
        {
            StatusText.Text = "核心未初始化：" + (App.Runtime.InitializationError ?? "未知错误");
            return;
        }

        _vm = new PikPakViewModel(service, App.Runtime.Secrets, App.Runtime.Logger);
        Loaded += async (_, _) => await LoadInitialAsync();
    }

    private async Task LoadInitialAsync()
    {
        if (_vm is null)
        {
            return;
        }

        await _vm.LoadSavedAsync();
        PasswordInputBox.Password = _vm.Password;
        UpdateMessages();
    }

    private void SyncFromViewModel()
    {
        if (_vm is null)
        {
            return;
        }

        ClientIdBox.Text = _vm.ClientId;
        ClientSecretBox.Password = _vm.ClientSecret;
        DeviceIdBox.Text = _vm.DeviceId;
        UsernameBox.Text = _vm.Username;
        PasswordInputBox.Password = _vm.Password;
        CaptchaBox.Text = _vm.CaptchaToken;
        SignedInText.Text = _vm.SignedInSummary;
    }

    private void SyncToViewModel()
    {
        if (_vm is null)
        {
            return;
        }

        _vm.ClientId = ClientIdBox.Text ?? string.Empty;
        _vm.ClientSecret = ClientSecretBox.Password ?? string.Empty;
        _vm.DeviceId = DeviceIdBox.Text ?? string.Empty;
        _vm.Username = UsernameBox.Text ?? string.Empty;
        _vm.Password = PasswordInputBox.Password ?? string.Empty;
        _vm.CaptchaToken = CaptchaBox.Text ?? string.Empty;
    }

    private void UpdateMessages()
    {
        if (_vm is null)
        {
            return;
        }

        StatusText.Text = _vm.StatusMessage;
        ErrorText.Text = _vm.ErrorMessage;
        ShareResultText.Text = _vm.ShareResult is null
            ? string.Empty
            : $"shareId：{_vm.ShareResult.ShareId}\n提取码：{(_vm.ShareResult.PassCode.Length == 0 ? "（无）" : _vm.ShareResult.PassCode)}\n{_vm.ShareResult.CanonicalUrl}";
        ListSummaryText.Text = _vm.ListSummary;
    }

    private void PopulateResults()
    {
        FilesPanel.Children.Clear();
        DetailPanel.Children.Clear();
        if (_vm is null)
        {
            return;
        }

        foreach (var node in _vm.LoadedFiles)
        {
            var panel = new StackPanel { Spacing = 2 };
            panel.Children.Add(new TextBlock { Text = node.DisplayTitle, TextWrapping = TextWrapping.Wrap });
            var subtitle = node.DisplaySubtitle;
            if (!string.IsNullOrWhiteSpace(subtitle))
            {
                panel.Children.Add(new TextBlock { Text = subtitle, FontSize = 12, Opacity = 0.7, TextWrapping = TextWrapping.Wrap });
            }

            if (!string.IsNullOrWhiteSpace(node.Id))
            {
                panel.Children.Add(new TextBlock { Text = $"id：{node.Id}", FontSize = 11, Opacity = 0.55, TextWrapping = TextWrapping.Wrap });
            }

            FilesPanel.Children.Add(new Border
            {
                Background = UiBrushes.Card,
                CornerRadius = new CornerRadius(6),
                Padding = new Thickness(10, 8, 10, 8),
                Child = panel,
            });
        }

        var detail = _vm.FileDetail;
        if (detail is null)
        {
            return;
        }

        if (!string.IsNullOrWhiteSpace(detail.DownloadUrl))
        {
            DetailPanel.Children.Add(BuildPlayRow("原文件直链", detail.DownloadUrl!, detail.Node.DisplaySubtitle));
        }

        foreach (var media in detail.Medias)
        {
            if (string.IsNullOrWhiteSpace(media.Url))
            {
                continue;
            }

            var label = media.DisplayTitle;
            var sub = media.Video is null ? string.Empty : $"{media.Video.Width}×{media.Video.Height} · {media.Video.BitRate} bps";
            DetailPanel.Children.Add(BuildPlayRow(label, media.Url!, sub));
        }
    }

    private Border BuildPlayRow(string title, string url, string subtitle)
    {
        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

        var left = new StackPanel { Spacing = 2 };
        left.Children.Add(new TextBlock { Text = title, TextWrapping = TextWrapping.Wrap });
        if (!string.IsNullOrWhiteSpace(subtitle))
        {
            left.Children.Add(new TextBlock { Text = subtitle, FontSize = 12, Opacity = 0.7 });
        }

        left.Children.Add(new TextBlock { Text = url, FontSize = 11, Opacity = 0.55, TextWrapping = TextWrapping.Wrap });
        Grid.SetColumn(left, 0);
        grid.Children.Add(left);

        var play = new Button { Content = "播放" };
        play.Click += (_, _) => PlayDirect(title, url, subtitle);
        Grid.SetColumn(play, 1);
        grid.Children.Add(play);

        return new Border
        {
            Background = UiBrushes.Card,
            CornerRadius = new CornerRadius(6),
            Padding = new Thickness(10, 8, 10, 8),
            Margin = new Thickness(0, 0, 0, 4),
            Child = grid,
        };
    }

    private void PlayDirect(string title, string url, string subtitle)
    {
        var request = new PlayRequest
        {
            Title = title,
            Subtitle = string.IsNullOrWhiteSpace(subtitle) ? "PikPak" : subtitle,
            Url = url,
            MediaType = "pikpak",
            Headers = new Dictionary<string, string> { ["Referer"] = "https://mypikpak.com/" },
        };
        App.CurrentWindow.NavigateTo(typeof(PlayerPage), request);
    }

    private static string SelectedKind(ComboBox combo)
    {
        return (combo.SelectedItem as ComboBoxItem)?.Tag as string ?? "files";
    }

    private async void OnLoadSavedClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        await _vm.LoadSavedAsync();
        PasswordInputBox.Password = _vm.Password;
        UpdateMessages();
    }

    private async void OnSignInClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        SyncToViewModel();
        await _vm.SignInAsync();
        PasswordInputBox.Password = _vm.Password;
        CaptchaBox.Text = _vm.CaptchaToken;
        SignedInText.Text = _vm.SignedInSummary;
        UpdateMessages();
    }

    private async void OnParseShareClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        await _vm.ParseShareLinkAsync(ShareInputBox.Text ?? string.Empty);
        UpdateMessages();
    }

    private async void OnParseJsonClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        await _vm.ParseJsonAsync(SelectedKind(ParseKindCombo), JsonInputBox.Text ?? string.Empty);
        if (_vm.ShareInfo is not null)
        {
            if (string.IsNullOrWhiteSpace(CatalogTitleBox.Text))
            {
                CatalogTitleBox.Text = _vm.ShareInfo.Title;
            }

            if (string.IsNullOrWhiteSpace(CatalogAccountBox.Text))
            {
                CatalogAccountBox.Text = _vm.ShareInfo.OwnerId;
            }
        }

        if (_vm.FileDetail is not null && string.IsNullOrWhiteSpace(CatalogTitleBox.Text))
        {
            CatalogTitleBox.Text = _vm.FileDetail.Node.Name;
        }

        PopulateResults();
        UpdateMessages();
    }

    private async void OnBuildCatalogClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        var document = await _vm.BuildCatalogFromLoadedFilesAsync(
            CatalogTitleBox.Text ?? string.Empty,
            CatalogAccountBox.Text ?? string.Empty,
            CatalogFolderIdBox.Text ?? string.Empty,
            CatalogFolderPathBox.Text ?? string.Empty);
        UpdateMessages();
        if (document is null)
        {
            return;
        }

        var catalogs = App.Runtime.Catalogs;
        if (catalogs is null)
        {
            ErrorText.Text = "核心未初始化，无法导入目录。";
            return;
        }

        try
        {
            var fileName = $"pikpak-{DateTime.Now:yyyyMMdd-HHmmss}.json";
            var imported = await catalogs.ImportCatalogAsync(document, fileName);
            StatusText.Text = $"已生成并导入主目录：{imported.Record.DisplayTitle}（{imported.Record.ClipCount} 个片段）。";
            ErrorText.Text = string.Empty;
        }
        catch (Exception exception)
        {
            ErrorText.Text = "导入目录失败：" + ErrorDescriber.Describe(exception);
        }
    }
}
