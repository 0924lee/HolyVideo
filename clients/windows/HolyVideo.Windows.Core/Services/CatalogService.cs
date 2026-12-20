using System.Text;
using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.Services;

/// <summary>
/// 目录解析、导入、片段落库与导出的业务服务。未知字段通过 Rust core 往返保真。
/// </summary>
public sealed class CatalogService : ICatalogService
{
    private readonly IHvCoreClient _client;
    private readonly string _catalogDirectory;

    public CatalogService(IHvCoreClient client, string catalogDirectory)
    {
        _client = client;
        _catalogDirectory = catalogDirectory;
    }

    public async Task<CatalogParseResult> ParseAsync(string catalogJson, bool validate = true, CancellationToken cancellationToken = default)
    {
        var payload = new Dictionary<string, object?>
        {
            ["text"] = catalogJson,
            ["validate"] = validate,
        };
        var value = await _client.CallAsync("catalog.parse", payload, cancellationToken).ConfigureAwait(false);
        var result = JsonSupport.Deserialize<CatalogParseResult>(value);
        if (result is null)
        {
            throw new HvCoreException("PARSE", "核心返回了空的目录解析结果。");
        }

        return result;
    }

    public async Task<ClipBuild> BuildClipsAsync(string catalogJson, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("catalog.build_clips", new Dictionary<string, object?> { ["text"] = catalogJson }, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<ClipBuild>(value) ?? new ClipBuild();
    }

    public async Task<IReadOnlyList<CatalogRecord>> ListCatalogsAsync(CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("storage.catalogs", null, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<List<CatalogRecord>>(value) ?? new List<CatalogRecord>();
    }

    public async Task<CatalogRecord?> GetCatalogAsync(string catalogId, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("storage.catalog", new Dictionary<string, object?> { ["id"] = catalogId }, cancellationToken).ConfigureAwait(false);
        if (value is JsonObject wrapper && wrapper["catalog"] is JsonNode catalogNode)
        {
            return JsonSupport.Deserialize<CatalogRecord>(catalogNode);
        }

        return null;
    }

    public async Task<CatalogImportResult> ImportCatalogAsync(string catalogJson, string? fileName = null, CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(catalogJson))
        {
            throw new HvCoreException("INVALID_INPUT", "目录 JSON 内容为空。");
        }

        var parse = await ParseAsync(catalogJson, validate: true, cancellationToken).ConfigureAwait(false);
        var canonical = string.IsNullOrWhiteSpace(parse.CanonicalJson) ? catalogJson : parse.CanonicalJson;
        var id = CatalogMapping.ComputeCatalogId(canonical);

        Directory.CreateDirectory(_catalogDirectory);
        var storedPath = Path.Combine(_catalogDirectory, $"{id}.json");
        await File.WriteAllTextAsync(storedPath, canonical, new UTF8Encoding(false), cancellationToken).ConfigureAwait(false);

        var importedAt = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        var record = CatalogMapping.BuildRecord(parse, id, fileName ?? $"{id}.json", storedPath, importedAt);

        await _client.CallAsync(
            "storage.upsert_catalog",
            new Dictionary<string, object?> { ["catalog"] = record },
            cancellationToken).ConfigureAwait(false);

        var build = await BuildClipsAsync(canonical, cancellationToken).ConfigureAwait(false);
        var clipRecords = build.Clips.Select(clip => CatalogMapping.ToClipRecord(id, clip)).ToList();
        if (clipRecords.Count > 0)
        {
            await _client.CallAsync(
                "storage.upsert_clips",
                new Dictionary<string, object?> { ["clips"] = clipRecords },
                cancellationToken).ConfigureAwait(false);
        }

        return new CatalogImportResult
        {
            Record = record,
            Parse = parse,
            Clips = clipRecords,
        };
    }

    public async Task<IReadOnlyList<ClipRecord>> LoadClipsAsync(string catalogId, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync(
            "storage.clips_for_catalog",
            new Dictionary<string, object?> { ["catalogId"] = catalogId },
            cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<List<ClipRecord>>(value) ?? new List<ClipRecord>();
    }

    public async Task<string> ExportCatalogJsonAsync(string catalogId, CancellationToken cancellationToken = default)
    {
        var record = await GetCatalogAsync(catalogId, cancellationToken).ConfigureAwait(false);
        if (record is null)
        {
            throw new HvCoreException("NOT_FOUND", $"目录不存在：{catalogId}");
        }

        if (string.IsNullOrWhiteSpace(record.StoredPath) || !File.Exists(record.StoredPath))
        {
            throw new HvCoreException("NOT_FOUND", $"目录源文件不存在：{record.StoredPath}");
        }

        var text = await File.ReadAllTextAsync(record.StoredPath, cancellationToken).ConfigureAwait(false);
        var parse = await ParseAsync(text, validate: false, cancellationToken).ConfigureAwait(false);
        return string.IsNullOrWhiteSpace(parse.CanonicalJson) ? text : parse.CanonicalJson;
    }

    public async Task<bool> DeleteCatalogAsync(string catalogId, CancellationToken cancellationToken = default)
    {
        var record = await GetCatalogAsync(catalogId, cancellationToken).ConfigureAwait(false);
        var value = await _client.CallAsync(
            "storage.delete_catalog",
            new Dictionary<string, object?> { ["id"] = catalogId },
            cancellationToken).ConfigureAwait(false);
        var deleted = value is JsonObject obj && JsonSupport.TryReadBool(obj["deleted"], out var flag) && flag;

        if (deleted && record is not null && !string.IsNullOrWhiteSpace(record.StoredPath))
        {
            try
            {
                var storedFull = Path.GetFullPath(record.StoredPath);
                var catalogFull = Path.GetFullPath(_catalogDirectory);
                if (storedFull.StartsWith(catalogFull, StringComparison.OrdinalIgnoreCase) && File.Exists(storedFull))
                {
                    File.Delete(storedFull);
                }
            }
            catch
            {
                // 源文件清理失败不影响目录记录删除结果。
            }
        }

        return deleted;
    }
}
