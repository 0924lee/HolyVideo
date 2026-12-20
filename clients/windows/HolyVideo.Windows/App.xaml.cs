using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Screenshot;
using Microsoft.UI.Xaml;

namespace HolyVideo.Windows;

public partial class App : Application
{
    public static HolyVideoRuntime Runtime { get; private set; } = null!;
    public static MainWindow CurrentWindow { get; private set; } = null!;

    public App()
    {
        InitializeComponent();
        UnhandledException += OnUnhandledException;
    }

    protected override void OnLaunched(LaunchActivatedEventArgs args)
    {
        Runtime = HolyVideoRuntime.Initialize();
        CurrentWindow = new MainWindow();
        CurrentWindow.Activate();
        _ = ApplySavedThemeAsync();

        var screenshotDirectory = ScreenshotOptions.GetScreenshotDirectory(Environment.GetCommandLineArgs());
        if (!string.IsNullOrWhiteSpace(screenshotDirectory))
        {
            ScreenshotCoordinator.Start(CurrentWindow, screenshotDirectory);
        }
    }

    private static async Task ApplySavedThemeAsync()
    {
        try
        {
            var settings = Runtime.Settings;
            if (settings is null)
            {
                return;
            }

            var theme = await settings.GetAsync(SettingKeys.Theme);
            ApplyTheme(theme ?? "default");
        }
        catch
        {
            // 主题读取失败时保持默认主题。
        }
    }

    private void OnUnhandledException(object sender, Microsoft.UI.Xaml.UnhandledExceptionEventArgs e)
    {
        try
        {
            if (Runtime is not null)
            {
                Runtime.Logger.Error("未处理的 UI 异常", e.Exception);
            }
        }
        catch
        {
            // 忽略日志错误。
        }
    }

    /// <summary>把主题应用到主窗口根元素（ElementTheme 沿可视化树继承）。</summary>
    public static void ApplyTheme(string? theme)
    {
        if (CurrentWindow?.Content is not FrameworkElement root)
        {
            return;
        }

        root.RequestedTheme = (theme ?? "default").Trim().ToLowerInvariant() switch
        {
            "light" => ElementTheme.Light,
            "dark" => ElementTheme.Dark,
            _ => ElementTheme.Default,
        };
    }

    public static IntPtr GetWindowHandle()
    {
        return WinRT.Interop.WindowNative.GetWindowHandle(CurrentWindow);
    }
}
