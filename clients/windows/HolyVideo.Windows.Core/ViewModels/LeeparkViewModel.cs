using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.ViewModels;

/// <summary>LeePark（秘密基地）入口 ViewModel：检测并启动同目录或设置中配置的独立可执行文件。</summary>
public sealed class LeeparkViewModel : ViewModelBase
{
    private readonly ILeeparkLauncher _launcher;
    private readonly ISettingsService _settings;

    private string _leeparkPath = string.Empty;
    private string _detectedPath = string.Empty;
    private string _statusMessage = string.Empty;
    private string _errorMessage = string.Empty;
    private bool _found;

    public string LeeparkPath { get => _leeparkPath; set => SetProperty(ref _leeparkPath, value ?? string.Empty); }
    public string DetectedPath { get => _detectedPath; private set => SetProperty(ref _detectedPath, value); }
    public string StatusMessage { get => _statusMessage; private set => SetProperty(ref _statusMessage, value); }
    public string ErrorMessage { get => _errorMessage; private set => SetProperty(ref _errorMessage, value); }
    public bool Found { get => _found; private set => SetProperty(ref _found, value); }

    public LeeparkViewModel(ILeeparkLauncher launcher, ISettingsService settings)
    {
        _launcher = launcher;
        _settings = settings;
    }

    public async Task LoadAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        try
        {
            LeeparkPath = await _settings.GetAsync(SettingKeys.LeeparkPath, cancellationToken) ?? string.Empty;
            Detect();
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
        }
    }

    public async Task SavePathAsync(CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        try
        {
            await _settings.SetAsync(SettingKeys.LeeparkPath, LeeparkPath.Trim(), cancellationToken);
            Detect();
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
        }
    }

    public bool Detect()
    {
        var resolution = _launcher.Resolve(LeeparkPath);
        Found = resolution.Found;
        DetectedPath = resolution.ExecutablePath ?? string.Empty;
        if (resolution.Found)
        {
            StatusMessage = resolution.Message;
        }
        else
        {
            StatusMessage = resolution.Message;
        }

        return resolution.Found;
    }

    public bool Launch()
    {
        var resolution = _launcher.Launch(LeeparkPath);
        Found = resolution.Found;
        DetectedPath = resolution.ExecutablePath ?? string.Empty;
        StatusMessage = resolution.Message;
        ErrorMessage = resolution.Found ? string.Empty : resolution.Message;
        return resolution.Found;
    }
}
