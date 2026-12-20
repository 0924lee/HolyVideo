using HolyVideo.Windows.Core.Models;

namespace HolyVideo.Windows.Core.Services;

public sealed class CatalogImportResult
{
    public CatalogRecord Record { get; set; } = new();
    public CatalogParseResult Parse { get; set; } = new();
    public List<ClipRecord> Clips { get; set; } = new();
}

public interface ICatalogService
{
    Task<CatalogParseResult> ParseAsync(string catalogJson, bool validate = true, CancellationToken cancellationToken = default);
    Task<ClipBuild> BuildClipsAsync(string catalogJson, CancellationToken cancellationToken = default);
    Task<IReadOnlyList<CatalogRecord>> ListCatalogsAsync(CancellationToken cancellationToken = default);
    Task<CatalogRecord?> GetCatalogAsync(string catalogId, CancellationToken cancellationToken = default);
    Task<CatalogImportResult> ImportCatalogAsync(string catalogJson, string? fileName = null, CancellationToken cancellationToken = default);
    Task<IReadOnlyList<ClipRecord>> LoadClipsAsync(string catalogId, CancellationToken cancellationToken = default);
    Task<string> ExportCatalogJsonAsync(string catalogId, CancellationToken cancellationToken = default);
    Task<bool> DeleteCatalogAsync(string catalogId, CancellationToken cancellationToken = default);
}
