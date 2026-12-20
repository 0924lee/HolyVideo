using HolyVideo.Windows.Views;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace HolyVideo.Windows;

public sealed partial class MainWindow : Window
{
    private bool _isPlayerFullScreen;

    public MainWindow()
    {
        InitializeComponent();

        if (!App.Runtime.IsReady)
        {
            RuntimeErrorBar.Visibility = Visibility.Visible;
            RuntimeErrorText.Text = "核心初始化失败：" + (App.Runtime.InitializationError ?? "未知错误")
                + "\n请确认 hv_core.dll 位于应用目录，并检查数据目录权限。";
        }

        NavView.SelectedItem = NavCatalog;
        ContentFrame.Navigate(typeof(CatalogPage));
    }

    private void OnNavItemInvoked(NavigationView sender, NavigationViewItemInvokedEventArgs args)
    {
        if (args.InvokedItemContainer is not NavigationViewItem item || item.Tag is not string tag)
        {
            return;
        }

        if (_isPlayerFullScreen)
        {
            SetPlayerFullScreen(false);
        }

        var pageType = PageTypeForTag(tag);
        if (ContentFrame.CurrentSourcePageType != pageType)
        {
            ContentFrame.Navigate(pageType);
        }
    }

    public static Type PageTypeForTag(string tag)
    {
        return tag switch
        {
            "favorites" => typeof(FavoritesPage),
            "history" => typeof(HistoryPage),
            "xcollect" => typeof(XCollectPage),
            "pikpak" => typeof(PikPakPage),
            "telegram" => typeof(TelegramPage),
            "plugin" => typeof(PluginPage),
            "settings" => typeof(SettingsPage),
            "leepark" => typeof(LeeparkPage),
            "catalog" => typeof(CatalogPage),
            _ => typeof(CatalogPage),
        };
    }

    /// <summary>截图模式使用：切换导航选中项并跳转到对应页面，不依赖用户点击事件。</summary>
    public void NavigateForScreenshot(string tag)
    {
        if (_isPlayerFullScreen)
        {
            SetPlayerFullScreen(false);
        }

        foreach (var candidate in NavView.MenuItems.Concat(NavView.FooterMenuItems))
        {
            if (candidate is NavigationViewItem item && item.Tag is string itemTag && itemTag == tag)
            {
                NavView.SelectedItem = item;
                break;
            }
        }

        var pageType = PageTypeForTag(tag);
        if (ContentFrame.CurrentSourcePageType != pageType)
        {
            ContentFrame.Navigate(pageType);
        }
    }

    public void NavigateTo(Type pageType, object? parameter = null)
    {
        ContentFrame.Navigate(pageType, parameter);
    }

    public bool GoBack()
    {
        if (ContentFrame.CanGoBack)
        {
            ContentFrame.GoBack();
            return true;
        }

        ContentFrame.Navigate(typeof(CatalogPage));
        return false;
    }

    public void ShowNavigation(bool visible)
    {
        NavView.IsPaneVisible = visible;
    }

    public void SetPlayerFullScreen(bool fullScreen)
    {
        _isPlayerFullScreen = fullScreen;
        NavView.IsPaneVisible = !fullScreen;
        if (RuntimeErrorBar.Visibility == Visibility.Visible)
        {
            RuntimeErrorBar.Visibility = fullScreen ? Visibility.Collapsed : Visibility.Visible;
        }

        try
        {
            AppWindow.SetPresenter(fullScreen ? AppWindowPresenterKind.FullScreen : AppWindowPresenterKind.Default);
        }
        catch
        {
            // 窗口呈现器切换失败时至少保留内容区布局。
        }
    }
}
