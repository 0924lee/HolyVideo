using HolyVideo.Windows.Core.Utilities;
using HolyVideo.Windows.Core.ViewModels;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace HolyVideo.Windows.Views;

public sealed partial class TelegramPage : Page
{
    private readonly TelegramViewModel? _vm;

    public TelegramPage()
    {
        InitializeComponent();

        var service = App.Runtime.Telegram;
        var settings = App.Runtime.Settings;
        if (service is null || settings is null)
        {
            StatusText.Text = "核心未初始化：" + (App.Runtime.InitializationError ?? "未知错误");
            return;
        }

        _vm = new TelegramViewModel(service, settings);
        foreach (var stage in _vm.Stages)
        {
            var item = new ComboBoxItem
            {
                Content = $"{stage.UpdateName} → {stage.Phase}（{stage.Description}）",
                Tag = stage.UpdateName,
            };
            AuthPhaseCombo.Items.Add(item);
            if (stage.UpdateName == "authorizationStateWaitPhoneNumber")
            {
                AuthPhaseCombo.SelectedItem = item;
            }
        }

        if (AuthPhaseCombo.SelectedIndex < 0 && AuthPhaseCombo.Items.Count > 0)
        {
            AuthPhaseCombo.SelectedIndex = 0;
        }

        StagesText.Text = string.Join(
            "\n",
            _vm.Stages.Select(stage => $"{stage.UpdateName} → {stage.Phase} · {stage.Description}"));
        VideosJsonBox.Text =
            "[\n" +
            "  {\n" +
            "    \"chatId\": -1001234567890,\n" +
            "    \"messageId\": 1,\n" +
            "    \"dateUnix\": 1769918400,\n" +
            "    \"caption\": \"示例视频\",\n" +
            "    \"width\": 1920,\n" +
            "    \"height\": 1080,\n" +
            "    \"durationSec\": 12,\n" +
            "    \"mime\": \"video/mp4\",\n" +
            "    \"albumId\": 0,\n" +
            "    \"protectedContent\": false,\n" +
            "    \"username\": \"demochan\"\n" +
            "  }\n" +
            "]";

        Loaded += async (_, _) => await LoadInitialAsync();
    }

    private async Task LoadInitialAsync()
    {
        if (_vm is null)
        {
            return;
        }

        await _vm.LoadSettingsAsync();
        TdJsonPathBox.Text = _vm.TdJsonPath;
        await _vm.DetectTdJsonAsync();
        TdJsonSummaryText.Text = _vm.TdJsonSummary;
        UpdateMessages();
    }

    private void UpdateMessages()
    {
        if (_vm is null)
        {
            return;
        }

        StatusText.Text = _vm.StatusMessage;
        ErrorText.Text = _vm.ErrorMessage;
        TdJsonSummaryText.Text = string.IsNullOrEmpty(_vm.TdJsonSummary) ? TdJsonSummaryText.Text : _vm.TdJsonSummary;
    }

    private async void OnSaveTdJsonClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        _vm.TdJsonPath = TdJsonPathBox.Text ?? string.Empty;
        await _vm.SaveTdJsonPathAsync();
        UpdateMessages();
    }

    private async void OnDetectTdJsonClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        _vm.TdJsonPath = TdJsonPathBox.Text ?? string.Empty;
        await _vm.DetectTdJsonAsync();
        TdJsonSummaryText.Text = _vm.TdJsonSummary;
        UpdateMessages();
    }

    private async void OnCheckPhaseClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        var updateName = (AuthPhaseCombo.SelectedItem as ComboBoxItem)?.Tag as string ?? _vm.AuthPhaseInput;
        await _vm.CheckAuthPhaseAsync(updateName);
        AuthPhaseSummaryText.Text = _vm.AuthPhaseSummary;
        UpdateMessages();
    }

    private async void OnParseLinkClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        _vm.LinkInput = LinkInputBox.Text ?? string.Empty;
        await _vm.ParseLinkAsync();
        LinkSummaryText.Text = _vm.LinkSummary;
        UpdateMessages();
    }

    private async void OnBuildCatalogClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        var document = await _vm.BuildCatalogDocumentAsync(
            CatalogTitleBox.Text ?? string.Empty,
            CatalogUsernameBox.Text ?? string.Empty,
            CatalogChatIdBox.Text ?? string.Empty,
            VideosJsonBox.Text ?? string.Empty);
        UpdateMessages();
        if (document is null)
        {
            CatalogSummaryText.Text = _vm.ErrorMessage;
            return;
        }

        var preview = document.Length > 400 ? document[..400] + "…" : document;
        CatalogSummaryText.Text = "已生成目录 JSON：\n" + preview;
    }

    private async void OnImportCatalogClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        if (string.IsNullOrWhiteSpace(_vm.CatalogDocument))
        {
            ErrorText.Text = "请先点击“生成目录”。";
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
            var fileName = $"telegram-{DateTime.Now:yyyyMMdd-HHmmss}.json";
            var imported = await catalogs.ImportCatalogAsync(_vm.CatalogDocument, fileName);
            StatusText.Text = $"已导入到主目录：{imported.Record.DisplayTitle}（{imported.Record.ClipCount} 个片段）。";
            ErrorText.Text = string.Empty;
        }
        catch (Exception exception)
        {
            ErrorText.Text = "导入失败：" + ErrorDescriber.Describe(exception);
        }
    }
}
