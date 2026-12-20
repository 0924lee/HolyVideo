using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;
using HolyVideo.Windows.Core.ViewModels;
using HolyVideo.Windows.Platform;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace HolyVideo.Windows.Views;

public sealed partial class CatalogPage : Page
{
    private readonly CatalogViewModel? _vm;
    private readonly bool _ready;
    private readonly List<CatalogRecord> _catalogItems = new();
    private bool _suppressSelection;

    public CatalogPage()
    {
        InitializeComponent();

        GroupCombo.Items.Add(new ComboBoxItem { Content = "不分组", Tag = CatalogQuery.GroupNone });
        GroupCombo.Items.Add(new ComboBoxItem { Content = "按账号", Tag = CatalogQuery.GroupAccount });
        GroupCombo.Items.Add(new ComboBoxItem { Content = "按媒体类型", Tag = CatalogQuery.GroupMediaType });
        GroupCombo.Items.Add(new ComboBoxItem { Content = "按日期", Tag = CatalogQuery.GroupDate });
        FilterCombo.Items.Add(new ComboBoxItem { Content = "全部", Tag = CatalogQuery.FilterAll });
        FilterCombo.Items.Add(new ComboBoxItem { Content = "仅可播放", Tag = CatalogQuery.FilterPlayable });
        FilterCombo.Items.Add(new ComboBoxItem { Content = "仅视频", Tag = CatalogQuery.FilterVideo });
        FilterCombo.Items.Add(new ComboBoxItem { Content = "仅 PikPak", Tag = CatalogQuery.FilterPikPak });
        FilterCombo.Items.Add(new ComboBoxItem { Content = "仅 Telegram", Tag = CatalogQuery.FilterTelegram });
        GroupCombo.SelectedIndex = 0;
        FilterCombo.SelectedIndex = 0;
        GroupCombo.SelectionChanged += OnFilterChanged;
        FilterCombo.SelectionChanged += OnFilterChanged;

        var catalogs = App.Runtime.Catalogs;
        if (catalogs is null)
        {
            _ready = true;
            StatusText.Text = "核心未初始化：" + (App.Runtime.InitializationError ?? "未知错误");
            return;
        }

        _vm = new CatalogViewModel(catalogs);
        _ready = true;
        Loaded += OnPageLoaded;
    }

    private async void OnPageLoaded(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        await _vm.LoadCatalogsAsync();
        PopulateCatalogs();
        PopulateClips();
        UpdateMessages();
    }

    private static string SelectedTag(ComboBox combo, string fallback)
    {
        return (combo.SelectedItem as ComboBoxItem)?.Tag as string ?? fallback;
    }

    private void PopulateCatalogs()
    {
        if (_vm is null)
        {
            return;
        }

        _catalogItems.Clear();
        _catalogItems.AddRange(_vm.Catalogs);
        _suppressSelection = true;
        CatalogList.Items.Clear();
        foreach (var catalog in _catalogItems)
        {
            var panel = new StackPanel { Spacing = 2 };
            panel.Children.Add(new TextBlock { Text = catalog.DisplayTitle, FontSize = 15, TextWrapping = TextWrapping.Wrap });
            panel.Children.Add(new TextBlock { Text = catalog.Summary, FontSize = 12, Opacity = 0.7, TextWrapping = TextWrapping.Wrap });
            CatalogList.Items.Add(panel);
        }

        var selectedId = _vm.SelectedCatalog?.Id;
        var selectedIndex = selectedId is null ? -1 : _catalogItems.FindIndex(c => c.Id == selectedId);
        CatalogList.SelectedIndex = selectedIndex;
        _suppressSelection = false;
    }

    private void PopulateClips()
    {
        ClipsPanel.Children.Clear();
        if (_vm is null)
        {
            return;
        }

        var groups = _vm.Groups;
        var total = 0;
        foreach (var group in groups)
        {
            total += group.Items.Count;
        }

        ClipCountText.Text = $"{total} 个片段";
        var shown = 0;
        const int limit = 200;
        foreach (var group in groups)
        {
            if (group.Items.Count == 0)
            {
                continue;
            }

            ClipsPanel.Children.Add(new TextBlock
            {
                Text = $"{group.Title}（{group.Items.Count}）",
                FontSize = 14,
                Margin = new Thickness(0, 6, 0, 2),
            });
            foreach (var clip in group.Items)
            {
                if (shown >= limit)
                {
                    ClipsPanel.Children.Add(new TextBlock
                    {
                        Text = $"仅显示前 {limit} 条，可用搜索/筛选缩小范围。",
                        Opacity = 0.7,
                        TextWrapping = TextWrapping.Wrap,
                    });
                    return;
                }

                ClipsPanel.Children.Add(BuildClipRow(clip));
                shown++;
            }
        }

        if (total == 0)
        {
            ClipsPanel.Children.Add(new TextBlock { Text = "没有可显示的片段。", Opacity = 0.7 });
        }
    }

    private Border BuildClipRow(ClipRecord clip)
    {
        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

        var left = new StackPanel { Spacing = 2 };
        left.Children.Add(new TextBlock { Text = clip.DisplayTitle, TextWrapping = TextWrapping.Wrap });
        var meta = string.Join(" · ", new[]
        {
            clip.Account,
            clip.DurationLabel,
            clip.ResolutionLabel,
            clip.MediaType,
            clip.CreatedAtShanghai,
        }.Where(part => !string.IsNullOrWhiteSpace(part)));
        if (!string.IsNullOrWhiteSpace(meta))
        {
            left.Children.Add(new TextBlock { Text = meta, FontSize = 12, Opacity = 0.7, TextWrapping = TextWrapping.Wrap });
        }

        if (!string.IsNullOrWhiteSpace(clip.PostUrl))
        {
            left.Children.Add(new TextBlock { Text = clip.PostUrl, FontSize = 11, Opacity = 0.55, TextWrapping = TextWrapping.Wrap });
        }

        Grid.SetColumn(left, 0);
        grid.Children.Add(left);

        var buttons = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            VerticalAlignment = VerticalAlignment.Center,
        };
        var play = new Button { Content = "播放" };
        play.Click += (_, _) => PlayClip(clip);
        var favorite = new Button { Content = "收藏" };
        favorite.Click += async (_, _) => await FavoriteClipAsync(clip);
        var details = new Button { Content = "详情" };
        details.Click += (_, _) => ShowClipDetails(clip);
        buttons.Children.Add(play);
        buttons.Children.Add(favorite);
        buttons.Children.Add(details);
        Grid.SetColumn(buttons, 1);
        grid.Children.Add(buttons);

        return new Border
        {
            Background = UiBrushes.Card,
            CornerRadius = new CornerRadius(6),
            Padding = new Thickness(10, 8, 10, 8),
            Margin = new Thickness(0, 0, 0, 4),
            Child = grid,
        };
    }

    private void ShowClipDetails(ClipRecord clip)
    {
        var lines = new List<string>
        {
            $"详情：{clip.DisplayTitle}",
            $"账号：{clip.Account} · 类型：{clip.MediaType} · 分辨率：{clip.ResolutionLabel} · 时长：{clip.DurationLabel}",
            $"帖子：{clip.PostId} · mediaKey：{clip.MediaKey} · 时间：{clip.CreatedAtShanghai}",
        };
        if (!string.IsNullOrWhiteSpace(clip.PostUrl))
        {
            lines.Add($"原帖：{clip.PostUrl}");
        }

        if (!string.IsNullOrWhiteSpace(clip.Mp4Url))
        {
            lines.Add($"播放地址：{clip.Mp4Url}");
        }

        if (!string.IsNullOrWhiteSpace(clip.VariantsJson) && clip.VariantsJson != "[]")
        {
            try
            {
                var variants = System.Text.Json.JsonSerializer.Deserialize<List<SourceVariant>>(
                    clip.VariantsJson,
                    HolyVideo.Windows.Core.Interop.HvCoreClient.JsonOptions);
                if (variants is { Count: > 0 })
                {
                    lines.Add("变体：" + string.Join("；", variants.Select(v =>
                        string.IsNullOrWhiteSpace(v.Url)
                            ? $"{v.Label}({v.Width}×{v.Height})"
                            : $"{v.Label}({v.Width}×{v.Height}) {v.Url}")));
                }
            }
            catch (System.Text.Json.JsonException)
            {
                lines.Add("变体：variantsJson 无法解析");
            }
        }

        DetailsText.Text = string.Join("\n", lines);
    }

    private void PlayClip(ClipRecord clip)
    {
        if (_vm is null)
        {
            return;
        }

        var request = ClipPlayback.BuildRequest(clip, _vm.SelectedCatalog);
        App.CurrentWindow.NavigateTo(typeof(PlayerPage), request);
    }

    private async Task FavoriteClipAsync(ClipRecord clip)
    {
        var library = App.Runtime.Library;
        if (library is null)
        {
            ErrorText.Text = "核心未初始化，无法收藏。";
            return;
        }

        try
        {
            var favorite = CatalogMapping.ToFavorite(clip);
            await library.AddFavoriteAsync(favorite);
            StatusText.Text = $"已收藏到本地：{favorite.Title}";
            ErrorText.Text = string.Empty;
        }
        catch (Exception exception)
        {
            ErrorText.Text = "收藏失败：" + ErrorDescriber.Describe(exception);
        }
    }

    private async void OnRefreshClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        try
        {
            await _vm.LoadCatalogsAsync();
            PopulateCatalogs();
            PopulateClips();
            UpdateMessages();
        }
        catch (Exception exception)
        {
            ErrorText.Text = ErrorDescriber.Describe(exception);
        }
    }

    private async void OnImportClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        try
        {
            var file = await UiHelpers.PickOpenFileAsync(".json");
            if (file is null)
            {
                return;
            }

            var text = await UiHelpers.ReadTextAsync(file);
            var result = await _vm.ImportAsync(text, file.Name);
            PopulateCatalogs();
            PopulateClips();
            UpdateMessages();
            if (result is not null)
            {
                StatusText.Text = $"已导入：{result.Record.DisplayTitle}（{result.Record.ClipCount} 个片段）。";
            }
        }
        catch (Exception exception)
        {
            ErrorText.Text = "导入失败：" + ErrorDescriber.Describe(exception);
        }
    }

    private async void OnExportClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        var selected = _vm.SelectedCatalog;
        if (selected is null)
        {
            ErrorText.Text = "请先在左侧选择要导出的目录。";
            return;
        }

        try
        {
            var json = await _vm.ExportAsync(selected.Id);
            UpdateMessages();
            if (json is null)
            {
                return;
            }

            var file = await UiHelpers.PickSaveFileAsync(
                UiHelpers.SafeFileName(selected.DisplayTitle, "catalog"),
                "HolyVideo JSON",
                ".json");
            if (file is null)
            {
                return;
            }

            await UiHelpers.WriteTextAsync(file, json);
            StatusText.Text = $"已导出：{file.Name}";
            ErrorText.Text = string.Empty;
        }
        catch (Exception exception)
        {
            ErrorText.Text = "导出失败：" + ErrorDescriber.Describe(exception);
        }
    }

    private async void OnDeleteClick(object sender, RoutedEventArgs e)
    {
        if (_vm is null)
        {
            return;
        }

        var selected = _vm.SelectedCatalog;
        if (selected is null)
        {
            ErrorText.Text = "请先在左侧选择要删除的目录。";
            return;
        }

        try
        {
            await _vm.DeleteAsync(selected.Id);
            PopulateCatalogs();
            PopulateClips();
            UpdateMessages();
        }
        catch (Exception exception)
        {
            ErrorText.Text = "删除失败：" + ErrorDescriber.Describe(exception);
        }
    }

    private void OnSearchTextChanged(object sender, TextChangedEventArgs e)
    {
        if (!_ready || _vm is null)
        {
            return;
        }

        _vm.SearchText = SearchBox.Text ?? string.Empty;
        PopulateClips();
        UpdateMessages();
    }

    private void OnFilterChanged(object sender, SelectionChangedEventArgs e)
    {
        if (!_ready || _vm is null)
        {
            return;
        }

        _vm.GroupBy = SelectedTag(GroupCombo, CatalogQuery.GroupNone);
        _vm.FilterMode = SelectedTag(FilterCombo, CatalogQuery.FilterAll);
        PopulateClips();
        UpdateMessages();
    }

    private async void OnCatalogSelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (!_ready || _suppressSelection || _vm is null)
        {
            return;
        }

        var index = CatalogList.SelectedIndex;
        var catalog = index >= 0 && index < _catalogItems.Count ? _catalogItems[index] : null;
        await _vm.SelectCatalogAsync(catalog);
        PopulateClips();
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
        BusyText.Text = _vm.IsBusy ? "正在处理…" : string.Empty;
    }
}
