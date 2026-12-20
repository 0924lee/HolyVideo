using HolyVideo.Windows.Core.Utilities;
using HolyVideo.Windows.Core.ViewModels;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace HolyVideo.Windows.Views;

public sealed partial class LeeparkPage : Page
{
    private readonly LeeparkViewModel? _vm;

    public LeeparkPage()
    {
        InitializeComponent();
        var settings = App.Runtime.Settings;
        if (settings is null)
        {
            StatusText.Text = "核心未初始化：" + (App.Runtime.InitializationError ?? "未知错误");
            LaunchButton.IsEnabled = false;
            return;
        }

        _vm = new LeeparkViewModel(App.Runtime.Leepark, settings);
        Loaded += async (_, _) => await LoadInitialAsync();
    }

    private async Task LoadInitialAsync()
    {
        if (_vm is null)
        {
            return;
        }

        await _vm.LoadAsync();
        LeeparkPathBox.Text = _vm.LeeparkPath;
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
        DetectionText.Text = _vm.Found
            ? "已找到：" + _vm.DetectedPath
            : "未找到可执行文件，请按下方说明配置。";
        LaunchButton.IsEnabled = !string.IsNullOrWhiteSpace(_vm.DetectedPath) || !string.IsNullOrWhiteSpace(LeeparkPathBox.Text);
    }

    private async void OnSaveClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        _vm.LeeparkPath = LeeparkPathBox.Text ?? string.Empty;
        await _vm.SavePathAsync();
        UpdateMessages();
    }

    private void OnDetectClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        _vm.LeeparkPath = LeeparkPathBox.Text ?? string.Empty;
        _vm.Detect();
        UpdateMessages();
    }

    private void OnLaunchClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        _vm.LeeparkPath = LeeparkPathBox.Text ?? string.Empty;
        _vm.Launch();
        UpdateMessages();
    }
}
