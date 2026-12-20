using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Logging;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.ViewModels;

/// <summary>设置页 ViewModel：主题、数据目录（引导配置）、日志导出、tdjson 与 LeePark 路径。</summary>
public sealed class SettingsViewModel : ViewModelBase
{
    private readonly ISettingsService _settings;
    private readonly BootstrapConfigStore _bootstrap;
    private readonly IAppLogger _logger;

    private string _theme = "default";
    private string _tdJsonPath = string.Empty;
    private string _leeparkPath = string.Empty;
    private string _dataDirectory = string.Empty;
    private string _currentDataDirectory = string.Empty;
    private string _logFilePath = string.Empty;
    private string _statusMessage = string.Empty;
    private string _errorMessage = string.Empty;

    public string Theme { get => _theme; set => SetProperty(ref _theme, value ?? "default"); }
    public string TdJsonPath { get => _tdJsonPath; set => SetProperty(ref _tdJsonPath, value ?? string.Empty); }
    public string LeeparkPath { get => _leeparkPath; set => SetProperty(ref _leeparkPath, value ?? string.Empty); }
    public string DataDirectory { get => _dataDirectory; set => SetProperty(ref _dataDirectory, value ?? string.Empty); }
    public string CurrentDataDirectory { get => _currentDataDirectory; private set => SetProperty(ref _currentDataDirectory, value); }
    public string LogFilePath { get => _logFilePath; private set => SetProperty(ref _logFilePath, value); }
    public string StatusMessage { get => _statusMessage; private set => SetProperty(ref _statusMessage, value); }
    public string ErrorMessage { get => _errorMessage; private set => SetProperty(ref _errorMessage, value); }

    public SettingsViewModel(ISettingsService settings, BootstrapConfigStore bootstrap, IAppLogger logger)
    {
        _settings = settings;
        _bootstrap = bootstrap;
        _logger = logger;
    }

    public async Task LoadAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        try
        {
            Theme = NormalizeTheme(await _settings.GetAsync(SettingKeys.Theme, cancellationToken));
            TdJsonPath = await _settings.GetAsync(SettingKeys.TdJsonPath, cancellationToken) ?? string.Empty;
            LeeparkPath = await _settings.GetAsync(SettingKeys.LeeparkPath, cancellationToken) ?? string.Empty;
            var fileSettings = _bootstrap.Load();
            DataDirectory = fileSettings.DataDirectory ?? string.Empty;
            CurrentDataDirectory = _bootstrap.ResolveDataDirectory(fileSettings);
            LogFilePath = _logger.LogFilePath;
            StatusMessage = "设置已加载。";
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
        }
    }

    public static string NormalizeTheme(string? theme)
    {
        return (theme ?? string.Empty).Trim().ToLowerInvariant() switch
        {
            "light" => "light",
            "dark" => "dark",
            _ => "default",
        };
    }

    public async Task<bool> SaveThemeAsync(string? theme, CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        var normalized = NormalizeTheme(theme);
        try
        {
            await _settings.SetAsync(SettingKeys.Theme, normalized, cancellationToken);
            Theme = normalized;
            StatusMessage = "已保存主题设置。";
            return true;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return false;
        }
    }

    public async Task<bool> SaveTdJsonPathAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        try
        {
            await _settings.SetAsync(SettingKeys.TdJsonPath, TdJsonPath.Trim(), cancellationToken);
            StatusMessage = "已保存 tdjson 路径（下次 Telegram 检测时生效）。";
            return true;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return false;
        }
    }

    public async Task<bool> SaveLeeparkPathAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        try
        {
            await _settings.SetAsync(SettingKeys.LeeparkPath, LeeparkPath.Trim(), cancellationToken);
            StatusMessage = "已保存 LeePark 路径。";
            return true;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return false;
        }
    }

    public bool SaveDataDirectory()
    {
        ErrorMessage = string.Empty;
        try
        {
            var fileSettings = _bootstrap.Load();
            var trimmed = DataDirectory.Trim();
            fileSettings.DataDirectory = trimmed.Length == 0 ? null : trimmed;
            _bootstrap.Save(fileSettings);
            CurrentDataDirectory = _bootstrap.ResolveDataDirectory(fileSettings);
            DataDirectory = fileSettings.DataDirectory ?? string.Empty;
            StatusMessage = $"已保存数据目录，下次启动生效：{CurrentDataDirectory}";
            _logger.Info($"数据目录设置已保存：{CurrentDataDirectory}");
            return true;
        }
        catch (Exception exception)
        {
            ErrorMessage = $"保存数据目录失败：{ErrorDescriber.Describe(exception)}";
            return false;
        }
    }

    /// <summary>读取最近的日志文本，由设置页在用户选定保存位置后写出。</summary>
    public string ReadLogText()
    {
        var text = _logger.ReadLogTail();
        return string.IsNullOrEmpty(text) ? "（日志为空）" : text;
    }
}
