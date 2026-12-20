using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;
using HolyVideo.Windows.Platform;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace HolyVideo.Windows.Views;

public sealed partial class FavoritesPage : Page
{
    private bool _loaded;

    public FavoritesPage()
    {
        InitializeComponent();
        Loaded += async (_, _) => await RefreshAsync();
    }

    private async Task RefreshAsync()
    {
        if (_loaded)
        {
            return;
        }

        _loaded = true;
        await ReloadAsync();
        _loaded = false;
    }

    private async Task ReloadAsync()
    {
        var library = App.Runtime.Library;
        if (library is null)
        {
            ErrorText.Text = "核心未初始化：" + (App.Runtime.InitializationError ?? "未知错误");
            return;
        }

        ErrorText.Text = string.Empty;
        try
        {
            var items = await library.ListFavoritesAsync();
            ListPanel.Children.Clear();
            CountText.Text = $"共 {items.Count} 条收藏";
            if (items.Count == 0)
            {
                ListPanel.Children.Add(new TextBlock { Text = "还没有收藏。可以在主目录的视频行点击“收藏”。", Opacity = 0.7 });
                return;
            }

            foreach (var favorite in items)
            {
                ListPanel.Children.Add(BuildRow(favorite));
            }
        }
        catch (Exception exception)
        {
            ErrorText.Text = "加载收藏失败：" + ErrorDescriber.Describe(exception);
        }
    }

    private Border BuildRow(FavoriteRecord favorite)
    {
        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

        var left = new StackPanel { Spacing = 2 };
        left.Children.Add(new TextBlock { Text = favorite.Title, TextWrapping = TextWrapping.Wrap });
        left.Children.Add(new TextBlock
        {
            Text = $"{favorite.CategoryTag} · {favorite.SiteKey} · {FormatEpoch(favorite.CreatedAt)}",
            FontSize = 12,
            Opacity = 0.7,
            TextWrapping = TextWrapping.Wrap,
        });
        if (!string.IsNullOrWhiteSpace(favorite.Stream))
        {
            left.Children.Add(new TextBlock { Text = favorite.Stream, FontSize = 11, Opacity = 0.55, TextWrapping = TextWrapping.Wrap });
        }

        Grid.SetColumn(left, 0);
        grid.Children.Add(left);

        var buttons = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            VerticalAlignment = VerticalAlignment.Center,
        };
        var play = new Button { Content = "播放", IsEnabled = IsHttpStream(favorite.Stream) };
        play.Click += (_, _) => Play(favorite);
        var remove = new Button { Content = "移除" };
        remove.Click += async (_, _) => await RemoveAsync(favorite);
        buttons.Children.Add(play);
        buttons.Children.Add(remove);
        Grid.SetColumn(buttons, 1);
        grid.Children.Add(buttons);

        return new Border
        {
            Background = UiBrushes.Card,
            CornerRadius = new CornerRadius(6),
            Padding = new Thickness(10, 8, 10, 8),
            Child = grid,
        };
    }

    private static bool IsHttpStream(string? stream)
    {
        return !string.IsNullOrWhiteSpace(stream)
            && (stream!.StartsWith("http://", StringComparison.OrdinalIgnoreCase)
                || stream.StartsWith("https://", StringComparison.OrdinalIgnoreCase));
    }

    private void Play(FavoriteRecord favorite)
    {
        var request = new PlayRequest
        {
            Title = favorite.Title,
            Subtitle = string.IsNullOrWhiteSpace(favorite.CategoryTag) ? "收藏" : favorite.CategoryTag,
            Url = favorite.Stream,
            CatalogId = favorite.SiteKey,
            ItemKey = favorite.DramaId,
            PreviewImageUrl = favorite.CoverUrl,
            MediaType = favorite.CategoryTag,
        };
        App.CurrentWindow.NavigateTo(typeof(PlayerPage), request);
    }

    private async Task RemoveAsync(FavoriteRecord favorite)
    {
        var library = App.Runtime.Library;
        if (library is null)
        {
            return;
        }

        try
        {
            await library.RemoveFavoriteAsync(favorite.SiteKey, favorite.DramaId);
            StatusText.Text = $"已移除收藏：{favorite.Title}";
            await ReloadAsync();
        }
        catch (Exception exception)
        {
            ErrorText.Text = "移除收藏失败：" + ErrorDescriber.Describe(exception);
        }
    }

    private static string FormatEpoch(long epochSeconds)
    {
        if (epochSeconds <= 0)
        {
            return "未知时间";
        }

        try
        {
            return DateTimeOffset.FromUnixTimeSeconds(epochSeconds).LocalDateTime.ToString("yyyy-MM-dd HH:mm");
        }
        catch
        {
            return epochSeconds.ToString();
        }
    }

    private async void OnRefreshClick(object sender, RoutedEventArgs e)
    {
        await ReloadAsync();
    }
}
