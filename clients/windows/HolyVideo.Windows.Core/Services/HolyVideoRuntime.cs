using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Logging;

namespace HolyVideo.Windows.Core.Services;

/// <summary>
/// 应用级运行时容器：组装引导配置、日志、Credential Locker 与 hv_core 会话/服务。
/// 初始化失败不会抛出，而是记录 InitializationError，让界面仍可显示说明。
/// </summary>
public sealed class HolyVideoRuntime : IDisposable
{
    public BootstrapConfigStore Bootstrap { get; }
    public IAppLogger Logger { get; }
    public ISecretStore Secrets { get; }
    public IHvCoreClient? Client { get; }
    public ICatalogService? Catalogs { get; }
    public IProxyService? Proxy { get; }
    public IXCollectService? XCollect { get; }
    public IPikPakService? PikPak { get; }
    public ITelegramService? Telegram { get; }
    public IPluginService? Plugins { get; }
    public ISettingsService? Settings { get; }
    public ILibraryService? Library { get; }
    public ILeeparkLauncher Leepark { get; }
    public string DataDirectory { get; }
    public string DatabasePath { get; }
    public string CatalogDirectory { get; }
    public string? InitializationError { get; }
    public bool IsReady => Client is not null;

    private HolyVideoRuntime(
        BootstrapConfigStore bootstrap,
        IAppLogger logger,
        ISecretStore secrets,
        IHvCoreClient? client,
        string? initializationError,
        string dataDirectory,
        string databasePath,
        string catalogDirectory,
        ILeeparkLauncher leepark)
    {
        Bootstrap = bootstrap;
        Logger = logger;
        Secrets = secrets;
        Client = client;
        InitializationError = initializationError;
        DataDirectory = dataDirectory;
        DatabasePath = databasePath;
        CatalogDirectory = catalogDirectory;
        Leepark = leepark;

        if (client is not null)
        {
            Catalogs = new CatalogService(client, catalogDirectory);
            Proxy = new ProxyService(client);
            XCollect = new XCollectService(client);
            PikPak = new PikPakService(client);
            Telegram = new TelegramService(client);
            Plugins = new PluginService(client);
            Settings = new SettingsService(client);
            Library = new LibraryService(client);
        }
    }

    public static HolyVideoRuntime Initialize(
        string? appDataDirectory = null,
        ISecretStore? secrets = null,
        IAppLogger? logger = null,
        string? databasePathOverride = null,
        ILeeparkLauncher? leeparkLauncher = null)
    {
        var bootstrap = new BootstrapConfigStore(appDataDirectory);
        var resolvedLogger = logger ?? new FileLogger(bootstrap.DefaultLogDirectory);
        var resolvedSecrets = secrets ?? new CredentialLockerSecretStore();
        var leepark = leeparkLauncher ?? new LeeparkLauncher();
        var fileSettings = bootstrap.Load();
        var dataDirectory = bootstrap.ResolveDataDirectory(fileSettings);
        var databasePath = string.IsNullOrWhiteSpace(databasePathOverride)
            ? bootstrap.ResolveDatabasePath(dataDirectory)
            : databasePathOverride!;
        var catalogDirectory = bootstrap.ResolveCatalogDirectory(dataDirectory);

        IHvCoreClient? client = null;
        string? error = null;
        try
        {
            Directory.CreateDirectory(dataDirectory);
            Directory.CreateDirectory(catalogDirectory);
            client = HvCoreClient.Open(databasePath);
            resolvedLogger.Info($"已打开核心会话：数据库 {databasePath}");
        }
        catch (Exception exception)
        {
            error = exception.Message;
            resolvedLogger.Error("初始化 hv_core 会话失败", exception);
        }

        return new HolyVideoRuntime(
            bootstrap,
            resolvedLogger,
            resolvedSecrets,
            client,
            error,
            dataDirectory,
            databasePath,
            catalogDirectory,
            leepark);
    }

    public void Dispose()
    {
        Client?.Dispose();
    }
}
