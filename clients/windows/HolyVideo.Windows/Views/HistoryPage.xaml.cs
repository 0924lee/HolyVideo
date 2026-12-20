using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;
using HolyVideo.Windows.Platform;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace HolyVideo.Windows.Views;

public sealed partial class HistoryPage : Page
{
    private bool _busy;

    public HistoryPage()
    {
        InitializeComponent();
        Loaded += async (_, _) => await ReloadAsync();
    }

    private async Task ReloadAsync()
    {
        if (_busy)
        {
            return;
        }

        _busy = true;
        try
        {
            var library = App.Runtime.Library;
            if (library is null)
            {
                ErrorText.Text = "核心未初始化：" + (App.Runtime.InitializationError ?? "未知错误");
                return;
            }

            ErrorText.Text = string.Empty;
            var items = await library.ListHistoryAsync();
            ListPanel.Children.Clear();
            CountText.Text = $"共 {items.Count} 条历史";
            if (items.Count == 0)
            {
                ListPanel.Children.Add(new TextBlock { Text = "还没有观看历史。播放任意目录视频后会自动记录进度。", Opacity = 0.7 });
                return;
            }

            foreach (var history in items)
            {
                ListPanel.Children.Add(BuildRow(history));
            }
        }
        catch (Exception exception)
        {
            ErrorText.Text = "加载历史失败：" + ErrorDescriber.Describe(exception);
        }
        finally
        {
            _busy = false;
        }
    }

    private Border BuildRow(HistoryRecord history)
    {
        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

        var left = new StackPanel { Spacing = 2 };
        left.Children.Add(new TextBlock { Text = history.Title, TextWrapping = TextWrapping.Wrap });
        var progress = FormatPosition(history.PositionMs, history.DurationMs);
        left.Children.Add(new TextBlock
        {
            Text = $"{progress} · {history.CategoryTag} · {FormatEpoch(history.LastWatchedAt)}",
            FontSize = 12,
            Opacity = 0.7,
            TextWrapping = TextWrapping.Wrap,
        });
        if (!string.IsNullOrWhiteSpace(history.Stream))
        {
            left.Children.Add(new TextBlock { Text = history.Stream, FontSize = 11, Opacity = 0.55, TextWrapping = TextWrapping.Wrap });
        }

        Grid.SetColumn(left, 0);
        grid.Children.Add(left);

        var buttons = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            VerticalAlignment = VerticalAlignment.Center,
        };
        var play = new Button { Content = "继续播放", IsEnabled = IsHttpStream(history.Stream) };
        play.Click += (_, _) => Play(history);
        var remove = new Button { Content = "删除" };
        remove.Click += async (_, _) => await RemoveAsync(history);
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

    private void Play(HistoryRecord history)
    {
        var request = new PlayRequest
        {
            Title = history.Title,
            Subtitle = history.EpisodeTitle,
            Url = history.Stream,
            CatalogId = history.SiteKey,
            ItemKey = history.DramaId,
            PreviewImageUrl = history.CoverUrl,
            MediaType = history.CategoryTag,
            StartPositionMs = history.PositionMs > 0 ? history.PositionMs : null,
        };
        App.CurrentWindow.NavigateTo(typeof(PlayerPage), request);
    }

    private async Task RemoveAsync(HistoryRecord history)
    {
        var library = App.Runtime.Library;
        if (library is null)
        {
            return;
        }

        try
        {
            await library.RemoveHistoryAsync(history.SiteKey, history.DramaId);
            StatusText.Text = $"已删除历史：{history.Title}";
            await ReloadAsync();
        }
        catch (Exception exception)
        {
            ErrorText.Text = "删除历史失败：" + ErrorDescriber.Describe(exception);
        }
    }

    private static string FormatPosition(long positionMs, long durationMs)
    {
        static string Format(long ms)
        {
            var span = TimeSpan.FromMilliseconds(Math.Max(0, ms));
            return span.TotalHours >= 1
                ? $"{(int)span.TotalHours}:{span.Minutes:00}:{span.Seconds:00}"
                : $"{span.Minutes:00}:{span.Seconds:00}";
        }

        return durationMs > 0 ? $"{Format(positionMs)} / {Format(durationMs)}" : Format(positionMs);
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
