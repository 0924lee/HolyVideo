using System.Text.Json;
using System.Text.Json.Serialization;

namespace HolyVideo.Windows.Core.Services;

/// <summary>非敏感的本地引导配置（不属于凭据）。</summary>
public sealed class BootstrapFileSettings
{
    [JsonPropertyName("dataDirectory")]
    public string? DataDirectory { get; set; }
}

/// <summary>
/// %LOCALAPPDATA%\HolyVideo\windows-settings.json 的读写。
/// 数据目录本身必须先于 SQLite 会话确定，因此单独保存在这里。
/// </summary>
public sealed class BootstrapConfigStore
{
    public string AppDataDirectory { get; }
    public string ConfigFilePath { get; }
    public string DefaultDataDirectory { get; }
    public string DefaultLogDirectory { get; }

    public BootstrapConfigStore(string? appDataDirectory = null)
    {
        AppDataDirectory = string.IsNullOrWhiteSpace(appDataDirectory)
            ? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "HolyVideo")
            : appDataDirectory!;
        ConfigFilePath = Path.Combine(AppDataDirectory, "windows-settings.json");
        DefaultDataDirectory = Path.Combine(AppDataDirectory, "data");
        DefaultLogDirectory = Path.Combine(AppDataDirectory, "logs");
    }

    public BootstrapFileSettings Load()
    {
        try
        {
            if (!File.Exists(ConfigFilePath))
            {
                return new BootstrapFileSettings();
            }

            var json = File.ReadAllText(ConfigFilePath);
            return JsonSerializer.Deserialize<BootstrapFileSettings>(json) ?? new BootstrapFileSettings();
        }
        catch
        {
            return new BootstrapFileSettings();
        }
    }

    public void Save(BootstrapFileSettings settings)
    {
        ArgumentNullException.ThrowIfNull(settings);
        Directory.CreateDirectory(AppDataDirectory);
        var json = JsonSerializer.Serialize(settings, new JsonSerializerOptions { WriteIndented = true });
        var temp = ConfigFilePath + ".tmp";
        File.WriteAllText(temp, json);
        File.Move(temp, ConfigFilePath, overwrite: true);
    }

    /// <summary>解析实际使用的数据目录；空白时回落到默认目录。</summary>
    public string ResolveDataDirectory(BootstrapFileSettings settings)
    {
        var configured = settings.DataDirectory;
        if (string.IsNullOrWhiteSpace(configured))
        {
            return DefaultDataDirectory;
        }

        var expanded = Environment.ExpandEnvironmentVariables(configured!.Trim());
        try
        {
            return Path.GetFullPath(expanded);
        }
        catch
        {
            return DefaultDataDirectory;
        }
    }

    public string ResolveDatabasePath(string dataDirectory) => Path.Combine(dataDirectory, "holyvideo.db");

    public string ResolveCatalogDirectory(string dataDirectory) => Path.Combine(dataDirectory, "catalogs");
}
