using System.Collections.ObjectModel;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.ViewModels;

/// <summary>主目录页 ViewModel：目录列表、片段加载、搜索/筛选/分组、导入与导出。</summary>
public sealed class CatalogViewModel : ViewModelBase
{
    private readonly ICatalogService _catalogService;
    private readonly List<ClipRecord> _allClips = new();

    private string _searchText = string.Empty;
    private string _groupBy = CatalogQuery.GroupNone;
    private string _filterMode = CatalogQuery.FilterAll;
    private CatalogRecord? _selectedCatalog;
    private string _statusMessage = string.Empty;
    private string _errorMessage = string.Empty;
    private bool _isBusy;
    private IReadOnlyList<ClipGroup> _groups = Array.Empty<ClipGroup>();

    public ObservableCollection<CatalogRecord> Catalogs { get; } = new();
    public ObservableCollection<ClipRecord> FilteredClips { get; } = new();
    public IReadOnlyList<ClipRecord> AllClips => _allClips;
    public IReadOnlyList<ClipGroup> Groups
    {
        get => _groups;
        private set
        {
            _groups = value;
            OnPropertyChanged();
        }
    }

    public string SearchText
    {
        get => _searchText;
        set
        {
            if (SetProperty(ref _searchText, value ?? string.Empty))
            {
                ApplyFilters();
            }
        }
    }

    public string GroupBy
    {
        get => _groupBy;
        set
        {
            if (SetProperty(ref _groupBy, string.IsNullOrWhiteSpace(value) ? CatalogQuery.GroupNone : value))
            {
                ApplyFilters();
            }
        }
    }

    public string FilterMode
    {
        get => _filterMode;
        set
        {
            if (SetProperty(ref _filterMode, string.IsNullOrWhiteSpace(value) ? CatalogQuery.FilterAll : value))
            {
                ApplyFilters();
            }
        }
    }

    public CatalogRecord? SelectedCatalog
    {
        get => _selectedCatalog;
        private set => SetProperty(ref _selectedCatalog, value);
    }

    public string StatusMessage
    {
        get => _statusMessage;
        private set => SetProperty(ref _statusMessage, value);
    }

    public string ErrorMessage
    {
        get => _errorMessage;
        private set => SetProperty(ref _errorMessage, value);
    }

    public bool IsBusy
    {
        get => _isBusy;
        private set => SetProperty(ref _isBusy, value);
    }

    public CatalogViewModel(ICatalogService catalogService)
    {
        _catalogService = catalogService;
    }

    public async Task LoadCatalogsAsync(CancellationToken cancellationToken = default)
    {
        IsBusy = true;
        ErrorMessage = string.Empty;
        try
        {
            var catalogs = await _catalogService.ListCatalogsAsync(cancellationToken);
            Catalogs.Clear();
            foreach (var catalog in catalogs)
            {
                Catalogs.Add(catalog);
            }

            if (SelectedCatalog is not null && Catalogs.All(c => c.Id != SelectedCatalog.Id))
            {
                SelectedCatalog = null;
                _allClips.Clear();
                ApplyFilters();
            }

            StatusMessage = $"共 {Catalogs.Count} 个目录。";
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
        }
        finally
        {
            IsBusy = false;
        }
    }

    public async Task SelectCatalogAsync(CatalogRecord? catalog, CancellationToken cancellationToken = default)
    {
        SelectedCatalog = catalog;
        ErrorMessage = string.Empty;
        if (catalog is null)
        {
            _allClips.Clear();
            ApplyFilters();
            StatusMessage = "未选择目录。";
            return;
        }

        IsBusy = true;
        try
        {
            var clips = await _catalogService.LoadClipsAsync(catalog.Id, cancellationToken);
            _allClips.Clear();
            _allClips.AddRange(clips);
            ApplyFilters();
            StatusMessage = $"{catalog.DisplayTitle}：{_allClips.Count} 个片段。";
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
        }
        finally
        {
            IsBusy = false;
        }
    }

    public async Task<CatalogImportResult?> ImportAsync(string json, string? fileName = null, CancellationToken cancellationToken = default)
    {
        IsBusy = true;
        ErrorMessage = string.Empty;
        try
        {
            var result = await _catalogService.ImportCatalogAsync(json, fileName, cancellationToken);
            var catalogs = await _catalogService.ListCatalogsAsync(cancellationToken);
            Catalogs.Clear();
            foreach (var catalog in catalogs)
            {
                Catalogs.Add(catalog);
            }

            var imported = Catalogs.FirstOrDefault(c => c.Id == result.Record.Id) ?? result.Record;
            SelectedCatalog = imported;
            var clips = await _catalogService.LoadClipsAsync(imported.Id, cancellationToken);
            _allClips.Clear();
            _allClips.AddRange(clips);
            ApplyFilters();
            StatusMessage = $"已导入目录：{imported.DisplayTitle}（{imported.ClipCount} 个片段）。";
            return result;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return null;
        }
        finally
        {
            IsBusy = false;
        }
    }

    public async Task<string?> ExportAsync(string catalogId, CancellationToken cancellationToken = default)
    {
        ErrorMessage = string.Empty;
        try
        {
            var json = await _catalogService.ExportCatalogJsonAsync(catalogId, cancellationToken);
            StatusMessage = "已生成可导出的 HolyVideo JSON。";
            return json;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return null;
        }
    }

    public async Task<bool> DeleteAsync(string catalogId, CancellationToken cancellationToken = default)
    {
        IsBusy = true;
        ErrorMessage = string.Empty;
        try
        {
            var deleted = await _catalogService.DeleteCatalogAsync(catalogId, cancellationToken);
            if (deleted)
            {
                var catalogs = await _catalogService.ListCatalogsAsync(cancellationToken);
                Catalogs.Clear();
                foreach (var catalog in catalogs)
                {
                    Catalogs.Add(catalog);
                }

                if (SelectedCatalog?.Id == catalogId)
                {
                    SelectedCatalog = null;
                    _allClips.Clear();
                    ApplyFilters();
                }

                StatusMessage = "已删除目录记录。";
            }
            else
            {
                StatusMessage = "目录不存在或已被删除。";
            }

            return deleted;
        }
        catch (Exception exception)
        {
            ErrorMessage = ErrorDescriber.Describe(exception);
            return false;
        }
        finally
        {
            IsBusy = false;
        }
    }

    public void ApplyFilters()
    {
        var groups = CatalogQuery.FilterAndGroup(_allClips, SearchText, FilterMode, GroupBy);
        Groups = groups;
        FilteredClips.Clear();
        foreach (var group in groups)
        {
            foreach (var clip in group.Items)
            {
                FilteredClips.Add(clip);
            }
        }
    }
}
