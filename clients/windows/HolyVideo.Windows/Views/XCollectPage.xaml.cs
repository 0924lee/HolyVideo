using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;
using HolyVideo.Windows.Core.ViewModels;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace HolyVideo.Windows.Views;

public sealed partial class XCollectPage : Page
{
    private readonly XCollectViewModel? _vm;
    private readonly DispatcherQueue _dispatcher;
    private CancellationTokenSource? _cts;

    public XCollectPage()
    {
        InitializeComponent();
        _dispatcher = DispatcherQueue;
        var service = App.Runtime.XCollect;
        if (service is null)
        {
            StatusText.Text = "核心未初始化：" + (App.Runtime.InitializationError ?? "未知错误");
            CollectButton.IsEnabled = false;
            return;
        }

        _vm = new XCollectViewModel(service, App.Runtime.Secrets, App.Runtime.Logger);
        _vm.PropertyChanged += (sender, args) =>
        {
            if (args.PropertyName == nameof(XCollectViewModel.TaskState)
                || args.PropertyName == nameof(XCollectViewModel.IsBusy)
                || args.PropertyName == nameof(XCollectViewModel.StatusMessage))
            {
                _dispatcher.TryEnqueue(UpdateMessages);
            }
        };
        Loaded += async (_, _) => await LoadInitialAsync();
    }

    private async Task LoadInitialAsync()
    {
        if (_vm is null)
        {
            return;
        }

        try
        {
            var settings = App.Runtime.Settings;
            if (settings is not null)
            {
                var savedHandle = await settings.GetAsync(SettingKeys.XLastHandle);
                if (!string.IsNullOrWhiteSpace(savedHandle))
                {
                    HandleBox.Text = savedHandle;
                }
            }

            await _vm.LoadSavedCookieAsync();
            AuthTokenBox.Password = _vm.AuthToken;
            Ct0Box.Password = _vm.Ct0;
        }
        catch (Exception exception)
        {
            ErrorText.Text = ErrorDescriber.Describe(exception);
        }

        UpdateMessages();
    }

    private void SyncInputs()
    {
        if (_vm is null)
        {
            return;
        }

        _vm.Handle = HandleBox.Text ?? string.Empty;
        _vm.AuthToken = AuthTokenBox.Password ?? string.Empty;
        _vm.Ct0 = Ct0Box.Password ?? string.Empty;
        _vm.IncludeRetweets = IncludeRetweetsCheck.IsChecked == true;
        _vm.SkipReplies = SkipRepliesCheck.IsChecked == true;
        _vm.KeepForeignVideos = KeepForeignVideosCheck.IsChecked == true;
        _vm.LimitText = string.IsNullOrWhiteSpace(LimitBox.Text) ? "0" : LimitBox.Text;
    }

    private void UpdateMessages()
    {
        if (_vm is null)
        {
            return;
        }

        StatusText.Text = _vm.StatusMessage;
        ErrorText.Text = _vm.ErrorMessage;
        TaskStateText.Text = string.IsNullOrEmpty(_vm.TaskState) ? string.Empty : $"任务状态：{_vm.TaskState}";
        BusyRing.IsActive = _vm.IsBusy;
        CollectButton.IsEnabled = !_vm.IsBusy;
        CancelButton.IsEnabled = _vm.IsBusy;
        SaveCookieButton.IsEnabled = !_vm.IsBusy;
        ImportButton.IsEnabled = !_vm.IsBusy && _vm.Result is not null;
    }

    private void OnParseCookieClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        if (_vm.ApplyPastedCookie(CookiePasteBox.Text ?? string.Empty))
        {
            AuthTokenBox.Password = _vm.AuthToken;
            Ct0Box.Password = _vm.Ct0;
            CookiePasteBox.Text = string.Empty;
        }

        UpdateMessages();
    }

    private async void OnLoadSavedClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        await _vm.LoadSavedCookieAsync();
        AuthTokenBox.Password = _vm.AuthToken;
        Ct0Box.Password = _vm.Ct0;
        UpdateMessages();
    }

    private async void OnSaveCookieClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        SyncInputs();
        await _vm.SaveCookieAsync();
        UpdateMessages();
    }

    private async void OnCollectClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        SyncInputs();
        ErrorText.Text = string.Empty;
        ResultTextBox.Text = string.Empty;
        ImportButton.IsEnabled = false;
        _cts?.Dispose();
        _cts = new CancellationTokenSource();
        try
        {
            var result = await _vm.CollectAsync(_cts.Token);
            if (result is not null)
            {
                ResultTextBox.Text = result.Json ?? string.Empty;
                ImportButton.IsEnabled = true;
                var settings = App.Runtime.Settings;
                if (settings is not null && !string.IsNullOrWhiteSpace(_vm.Handle))
                {
                    try
                    {
                        await settings.SetAsync(SettingKeys.XLastHandle, _vm.Handle.Trim());
                    }
                    catch
                    {
                        // 保存上次用户名失败不影响采集结果。
                    }
                }
            }
        }
        finally
        {
            _cts?.Dispose();
            _cts = null;
            UpdateMessages();
        }
    }

    private void OnCancelClick(object sender, RoutedEventArgs e)
    {
        _cts?.Cancel();
    }

    private async void OnImportResultClick(object sender, RoutedEventArgs e)
    {
        if (_vm?.Result is null)
        {
            ErrorText.Text = "还没有可导入的采集结果。";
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
            var account = string.IsNullOrWhiteSpace(_vm.Result.Account) ? "x" : _vm.Result.Account;
            var fileName = $"x-{account}-{DateTime.Now:yyyyMMdd-HHmmss}.json";
            var imported = await catalogs.ImportCatalogAsync(_vm.Result.Json, fileName);
            StatusText.Text = $"已导入到主目录：{imported.Record.DisplayTitle}（{imported.Record.ClipCount} 个片段）。";
            ErrorText.Text = string.Empty;
        }
        catch (Exception exception)
        {
            ErrorText.Text = "导入失败：" + ErrorDescriber.Describe(exception);
        }
    }
}
