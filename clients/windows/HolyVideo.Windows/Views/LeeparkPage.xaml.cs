using System.Diagnostics;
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
        var sharedDataDirectory = Path.Combine(App.Runtime.DataDirectory, "leepark");
        SharedDataDirText.Text = "共享数据目录：" + sharedDataDirectory;
        var settings = App.Runtime.Settings;
        if (settings is null)
        {
            IntegrationBadgeText.Text = "LeePark 暂不可用";
            DetectionText.Text = "核心未初始化：" + (App.Runtime.InitializationError ?? "未知错误");
            LaunchButton.IsEnabled = false;
            RefreshButton.IsEnabled = false;
            OpenDataButton.IsEnabled = false;
            return;
        }

        _vm = new LeeparkViewModel(App.Runtime.Leepark, settings, sharedDataDirectory);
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
        if (_vm.Found)
        {
            IntegrationBadgeText.Text = "已检测到随包 LeePark 模块，可一键启动";
            DetectionText.Text = "已找到 LeePark 可执行文件：" + _vm.DetectedPath;
            DetectedPathText.Text = "可执行文件路径：" + _vm.DetectedPath;
            ModuleInfoText.Text = string.IsNullOrWhiteSpace(_vm.ModuleSummary)
                ? "模块信息：Flutter Windows 独立进程"
                : "模块信息：" + _vm.ModuleSummary + " · Flutter Windows 独立进程";
        }
        else
        {
            IntegrationBadgeText.Text = "未检测到 LeePark 模块";
            DetectionText.Text = "未找到随包 leepark\\leepark.exe；请确认发布目录包含 leepark 子目录，或在下方手动指定路径后点击“保存路径”。";
            DetectedPathText.Text = string.Empty;
            ModuleInfoText.Text = string.Empty;
        }

        if (!string.IsNullOrWhiteSpace(_vm.SharedDataDirectory))
        {
            SharedDataDirText.Text = "共享数据目录：" + _vm.SharedDataDirectory + "（启动时通过 HV_LEEPARK_DATA_DIR 传给 LeePark）";
        }

        LaunchButton.IsEnabled = _vm.Found || !string.IsNullOrWhiteSpace(LeeparkPathBox.Text);
    }

    private async void OnSaveClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        _vm.LeeparkPath = LeeparkPathBox.Text ?? string.Empty;
        await _vm.SavePathAsync();
        LeeparkPathBox.Text = _vm.LeeparkPath;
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

    private void OnOpenDataClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null || string.IsNullOrWhiteSpace(_vm.SharedDataDirectory))
        {
            return;
        }

        try
        {
            Directory.CreateDirectory(_vm.SharedDataDirectory);
            Process.Start(new ProcessStartInfo
            {
                FileName = "explorer.exe",
                Arguments = "\"" + _vm.SharedDataDirectory + "\"",
                UseShellExecute = true,
            });
            ErrorText.Text = string.Empty;
            StatusText.Text = "已打开共享数据目录：" + _vm.SharedDataDirectory;
        }
        catch (Exception exception)
        {
            ErrorText.Text = "打开共享数据目录失败：" + ErrorDescriber.Describe(exception);
        }
    }
}
