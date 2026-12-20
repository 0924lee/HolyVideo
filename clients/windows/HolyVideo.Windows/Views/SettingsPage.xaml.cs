using System.Text.Json;
using HolyVideo.Windows.Core.Utilities;
using HolyVideo.Windows.Core.ViewModels;
using HolyVideo.Windows.Platform;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace HolyVideo.Windows.Views;

public sealed partial class SettingsPage : Page
{
    private readonly SettingsViewModel? _vm;
    private bool _ready;
    private bool _suppressTheme;

    public SettingsPage()
    {
        InitializeComponent();
        ThemeCombo.Items.Add(new ComboBoxItem { Content = "跟随系统", Tag = "default" });
        ThemeCombo.Items.Add(new ComboBoxItem { Content = "浅色", Tag = "light" });
        ThemeCombo.Items.Add(new ComboBoxItem { Content = "深色", Tag = "dark" });
        ThemeCombo.SelectedIndex = 0;

        var settings = App.Runtime.Settings;
        if (settings is null)
        {
            ErrorText.Text = "核心未初始化：" + (App.Runtime.InitializationError ?? "未知错误");
            return;
        }

        _vm = new SettingsViewModel(settings, App.Runtime.Bootstrap, App.Runtime.Logger);
        VersionText.Text = BuildVersionText();
        Loaded += async (_, _) => await LoadInitialAsync();
    }

    private string BuildVersionText()
    {
        var lines = new List<string>
        {
            $"动态库：{HolyVideo.Windows.Core.Interop.HvCoreNative.LibraryName}",
            $"数据库：{App.Runtime.DatabasePath}",
            $"数据目录：{App.Runtime.DataDirectory}",
        };

        try
        {
            var version = App.Runtime.Client?.VersionJson();
            if (!string.IsNullOrWhiteSpace(version))
            {
                using var document = JsonDocument.Parse(version!);
                var root = document.RootElement;
                if (root.TryGetProperty("apiVersion", out var api))
                {
                    lines.Add($"core apiVersion：{api}");
                }

                if (root.TryGetProperty("coreVersion", out var core))
                {
                    lines.Add($"coreVersion：{core}");
                }

                if (root.TryGetProperty("crates", out var crates) && crates.ValueKind == JsonValueKind.Array)
                {
                    var names = new List<string>();
                    foreach (var crate in crates.EnumerateArray())
                    {
                        if (crate.ValueKind == JsonValueKind.String)
                        {
                            names.Add(crate.GetString() ?? string.Empty);
                        }
                    }

                    lines.Add("crates：" + string.Join(", ", names));
                }
            }
            else
            {
                lines.Add("core 版本信息不可用。");
            }
        }
        catch (Exception exception)
        {
            lines.Add("读取 core 版本失败：" + exception.Message);
        }

        return string.Join("\n", lines);
    }

    private async Task LoadInitialAsync()
    {
        if (_vm is null)
        {
            return;
        }

        _ready = false;
        await _vm.LoadAsync();
        TdJsonPathBox.Text = _vm.TdJsonPath;
        LeeparkPathBox.Text = _vm.LeeparkPath;
        DataDirBox.Text = _vm.DataDirectory;
        LogPathText.Text = "日志文件：" + _vm.LogFilePath;
        CurrentDataDirText.Text = "当前会话数据目录：" + _vm.CurrentDataDirectory;
        _suppressTheme = true;
        ThemeCombo.SelectedIndex = _vm.Theme switch
        {
            "light" => 1,
            "dark" => 2,
            _ => 0,
        };
        _suppressTheme = false;
        _ready = true;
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
    }

    private async void OnThemeChanged(object sender, SelectionChangedEventArgs e)
    {
        if (!_ready || _suppressTheme || _vm is null)
        {
            return;
        }

        var theme = (ThemeCombo.SelectedItem as ComboBoxItem)?.Tag as string ?? "default";
        App.ApplyTheme(theme);
        await _vm.SaveThemeAsync(theme);
        UpdateMessages();
    }

    private void OnSaveDataDirClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        _vm.DataDirectory = DataDirBox.Text ?? string.Empty;
        _vm.SaveDataDirectory();
        DataDirBox.Text = _vm.DataDirectory;
        CurrentDataDirText.Text = "下次启动生效的数据目录：" + _vm.CurrentDataDirectory;
        UpdateMessages();
    }

    private async void OnExportLogClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        try
        {
            var file = await UiHelpers.PickSaveFileAsync("holyvideo-log", "日志文件", ".log");
            if (file is null)
            {
                return;
            }

            await UiHelpers.WriteTextAsync(file, _vm.ReadLogText());
            StatusText.Text = $"日志已导出：{file.Name}";
            ErrorText.Text = string.Empty;
        }
        catch (Exception exception)
        {
            ErrorText.Text = "导出日志失败：" + ErrorDescriber.Describe(exception);
        }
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

    private async void OnSaveLeeparkClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        _vm.LeeparkPath = LeeparkPathBox.Text ?? string.Empty;
        await _vm.SaveLeeparkPathAsync();
        UpdateMessages();
    }
}
