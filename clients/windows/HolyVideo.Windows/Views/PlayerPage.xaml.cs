using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;
using HolyVideo.Windows.Core.ViewModels;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using Windows.Media.Core;
using Windows.Media.Playback;

namespace HolyVideo.Windows.Views;

public sealed partial class PlayerPage : Page
{
    private static readonly double[] Rates = { 0.5, 0.75, 1.0, 1.25, 1.5, 2.0 };

    private readonly PlayerViewModel? _vm;
    private readonly MediaPlayer? _player;
    private readonly DispatcherTimer? _timer;
    private readonly ILibraryService? _library;
    private readonly DispatcherQueue _dispatcher;
    private readonly bool _ready;
    private PlayRequest? _request;
    private bool _isFullScreen;
    private bool _updatingSlider;
    private bool _hasMedia;
    private double _pendingStartSeconds;
    private DateTime _lastHistorySave = DateTime.MinValue;

    public PlayerPage()
    {
        InitializeComponent();
        _dispatcher = DispatcherQueue;

        foreach (var rate in Rates)
        {
            RateCombo.Items.Add(new ComboBoxItem { Content = $"{rate:0.##}×" });
        }

        RateCombo.SelectedIndex = 2;
        _library = App.Runtime.Library;

        var proxy = App.Runtime.Proxy;
        if (proxy is null)
        {
            _ready = true;
            StatusText.Text = "核心未初始化：" + (App.Runtime.InitializationError ?? "未知错误");
            return;
        }

        _vm = new PlayerViewModel(proxy);
        _player = new MediaPlayer { AutoPlay = true };
        PlayerElement.SetMediaPlayer(_player);

        _player.MediaFailed += (sender, args) => _dispatcher.TryEnqueue(() => HandleMediaFailed(args));
        _player.MediaOpened += (sender, args) => _dispatcher.TryEnqueue(() => HandleMediaOpened(sender));
        _player.MediaEnded += (sender, args) => _dispatcher.TryEnqueue(HandleMediaEnded);
        _player.PlaybackSession.PlaybackStateChanged += (sender, args) =>
            _dispatcher.TryEnqueue(() => HandlePlaybackStateChanged(sender.PlaybackState));

        ProgressSlider.ValueChanged += (sender, args) =>
        {
            if (_updatingSlider || !_hasMedia || _player is null)
            {
                return;
            }

            try
            {
                _player.PlaybackSession.Position = TimeSpan.FromSeconds(Math.Max(0, args.NewValue));
            }
            catch
            {
                // 媒体未就绪时忽略拖动。
            }
        };

        _timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(500) };
        _timer.Tick += (sender, args) => OnTimerTick();
        _ready = true;
    }

    protected override async void OnNavigatedTo(NavigationEventArgs e)
    {
        base.OnNavigatedTo(e);
        _request = e.Parameter as PlayRequest;
        if (_request is null)
        {
            ErrorText.Text = "没有播放请求参数。";
            return;
        }

        TitleText.Text = string.IsNullOrWhiteSpace(_request.Title) ? "播放器" : _request.Title;
        SubtitleText.Text = _request.Subtitle;
        await PrepareAndPlayAsync();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e)
    {
        base.OnNavigatedFrom(e);
        if (_request is not null && _player is not null && _hasMedia)
        {
            _ = SaveHistoryAsync(false);
        }

        _timer?.Stop();
        if (_isFullScreen)
        {
            _isFullScreen = false;
            App.CurrentWindow.SetPlayerFullScreen(false);
        }

        if (_player is not null)
        {
            try
            {
                _player.Pause();
            }
            catch
            {
                // 忽略暂停失败。
            }
        }
    }

    private async Task PrepareAndPlayAsync()
    {
        if (_vm is null || _request is null || _player is null)
        {
            return;
        }

        ErrorText.Text = string.Empty;
        StatusText.Text = "正在准备播放地址…";
        LoadingRing.IsActive = true;
        try
        {
            var preparation = await _vm.PrepareAsync(_request);
            if (!preparation.Ready)
            {
                LoadingRing.IsActive = false;
                StatusText.Text = preparation.Message;
                ErrorText.Text = preparation.Message;
                return;
            }

            StatusText.Text = preparation.Message;
            if (!Uri.TryCreate(preparation.SourceUrl, UriKind.Absolute, out var uri))
            {
                LoadingRing.IsActive = false;
                ErrorText.Text = "播放地址不是有效的 URI：" + preparation.SourceUrl;
                return;
            }

            _hasMedia = false;
            _updatingSlider = true;
            ProgressSlider.Value = 0;
            ProgressSlider.Maximum = 1;
            _updatingSlider = false;
            _pendingStartSeconds = (_request.StartPositionMs ?? 0) / 1000.0;

            _player.PlaybackSession.PlaybackRate = _request.StartRate > 0 ? _request.StartRate : 1.0;
            _player.Source = MediaSource.CreateFromUri(uri);
            _timer?.Start();
        }
        catch (Exception exception)
        {
            LoadingRing.IsActive = false;
            ErrorText.Text = "播放准备失败：" + ErrorDescriber.Describe(exception);
            App.Runtime.Logger.Warn("播放准备失败：" + ErrorDescriber.Describe(exception));
        }
    }

    private void HandleMediaOpened(MediaPlayer sender)
    {
        _hasMedia = true;
        LoadingRing.IsActive = false;
        try
        {
            var session = sender.PlaybackSession;
            var duration = session.NaturalDuration;
            _updatingSlider = true;
            ProgressSlider.Maximum = Math.Max(1, duration.TotalSeconds);
            if (_pendingStartSeconds > 0 && _pendingStartSeconds < duration.TotalSeconds)
            {
                session.Position = TimeSpan.FromSeconds(_pendingStartSeconds);
            }

            _updatingSlider = false;
            DurationText.Text = FormatTime(duration);
            PositionText.Text = FormatTime(session.Position);
            SelectRateFor(session.PlaybackRate);
            sender.Play();
        }
        catch (Exception exception)
        {
            ErrorText.Text = "媒体打开后初始化失败：" + exception.Message;
        }
    }

    private void SelectRateFor(double rate)
    {
        if (RateCombo is null)
        {
            return;
        }

        for (var index = 0; index < Rates.Length; index++)
        {
            if (Math.Abs(Rates[index] - rate) < 0.01)
            {
                if (RateCombo.SelectedIndex != index)
                {
                    // 避免触发 OnRateChanged 时覆盖刚设置的倍速。
                    RateCombo.SelectedIndex = index;
                }

                return;
            }
        }
    }

    private void HandleMediaFailed(MediaPlayerFailedEventArgs args)
    {
        LoadingRing.IsActive = false;
        var message = $"播放失败（{args.Error}）：{args.ErrorMessage}";
        ErrorText.Text = message;
        StatusText.Text = "可以返回重试，或检查网络、本地代理与播放地址。";
        App.Runtime.Logger.Warn(message);
    }

    private void HandleMediaEnded()
    {
        LoadingRing.IsActive = false;
        StatusText.Text = "播放结束。";
        _ = SaveHistoryAsync(true);
    }

    private void HandlePlaybackStateChanged(MediaPlaybackState state)
    {
        LoadingRing.IsActive = state == MediaPlaybackState.Opening || state == MediaPlaybackState.Buffering;
    }

    private void OnTimerTick()
    {
        if (_player is null || !_hasMedia)
        {
            return;
        }

        try
        {
            var session = _player.PlaybackSession;
            var position = session.Position;
            var duration = session.NaturalDuration;
            _updatingSlider = true;
            if (duration.TotalSeconds > 0)
            {
                ProgressSlider.Maximum = duration.TotalSeconds;
                ProgressSlider.Value = Math.Clamp(position.TotalSeconds, 0, duration.TotalSeconds);
            }

            _updatingSlider = false;
            PositionText.Text = FormatTime(position);
            DurationText.Text = FormatTime(duration);

            if ((DateTime.UtcNow - _lastHistorySave).TotalSeconds >= 5)
            {
                _ = SaveHistoryAsync(false);
            }
        }
        catch
        {
            // 媒体会话更新失败时忽略，下一次 tick 重试。
        }
    }

    private async Task SaveHistoryAsync(bool finished)
    {
        if (_request is null || _library is null || _player is null || !_request.HasHistoryIdentity)
        {
            return;
        }

        var session = _player.PlaybackSession;
        var positionMs = (long)Math.Max(0, session.Position.TotalMilliseconds);
        var durationMs = (long)Math.Max(0, session.NaturalDuration.TotalMilliseconds);
        if (durationMs <= 0 && !finished)
        {
            return;
        }

        _lastHistorySave = DateTime.UtcNow;
        try
        {
            var record = CatalogMapping.ToHistory(
                _request,
                positionMs,
                durationMs,
                finished || (durationMs > 0 && positionMs >= durationMs - 1000));
            await _library.SaveHistoryAsync(record);
        }
        catch (Exception exception)
        {
            App.Runtime.Logger.Warn("保存观看历史失败：" + exception.Message);
        }
    }

    private static string FormatTime(TimeSpan time)
    {
        if (time < TimeSpan.Zero)
        {
            time = TimeSpan.Zero;
        }

        return time.TotalHours >= 1
            ? $"{(int)time.TotalHours}:{time.Minutes:00}:{time.Seconds:00}"
            : $"{time.Minutes:00}:{time.Seconds:00}";
    }

    private void OnRateChanged(object sender, SelectionChangedEventArgs e)
    {
        if (!_ready || _player is null)
        {
            return;
        }

        var index = RateCombo.SelectedIndex;
        if (index < 0 || index >= Rates.Length)
        {
            return;
        }

        try
        {
            _player.PlaybackSession.PlaybackRate = Rates[index];
        }
        catch
        {
            // 媒体未就绪时忽略。
        }
    }

    private void OnFullScreenClick(object sender, RoutedEventArgs e)
    {
        _isFullScreen = !_isFullScreen;
        App.CurrentWindow.SetPlayerFullScreen(_isFullScreen);
        FullScreenButton.Content = _isFullScreen ? "退出全屏" : "全屏";
    }

    private async void OnBackClick(object sender, RoutedEventArgs e)
    {
        try
        {
            await SaveHistoryAsync(false);
        }
        catch
        {
            // 忽略历史保存错误。
        }

        if (_isFullScreen)
        {
            _isFullScreen = false;
            App.CurrentWindow.SetPlayerFullScreen(false);
        }

        _timer?.Stop();
        App.CurrentWindow.GoBack();
    }
}
