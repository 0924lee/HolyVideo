// 应用级运行时：沙箱目录、hv_core 会话、业务服务、Asset Store 与日志。
import { common } from '@kit.AbilityKit';
import {
  CoreVersionInfo,
  PlayRequest,
  SETTING_KEYS_THEME,
  normalizeTheme
} from '../common/HvLogic';
import { HvCoreClient, describeError } from './HvCoreClient';
import { AppLogger } from './AppLogger';
import { AssetSecretStore } from './SecretStore';
import { ensureDirectory } from './FileService';
import { CatalogService } from './CatalogService';
import { LibraryService } from './LibraryService';
import { SettingsService } from './SettingsService';
import { PlaybackService, ProxyService } from './ProxyService';
import { XCollectService } from './XCollectService';
import { PikPakService } from './PikPakService';
import { TelegramService } from './TelegramService';
import { PluginService } from './PluginService';

export class AppRuntime {
  readonly context: common.UIAbilityContext;
  readonly dataRootDirectory: string;
  readonly dataDirectory: string;
  readonly databasePath: string;
  readonly catalogDirectory: string;
  readonly logDirectory: string;
  readonly secrets: AssetSecretStore;
  readonly logger: AppLogger;
  readonly versionJson: string;

  client: HvCoreClient | undefined = undefined;
  settings: SettingsService | undefined = undefined;
  catalogs: CatalogService | undefined = undefined;
  library: LibraryService | undefined = undefined;
  proxy: ProxyService | undefined = undefined;
  playback: PlaybackService | undefined = undefined;
  xcollect: XCollectService | undefined = undefined;
  pikpak: PikPakService | undefined = undefined;
  telegram: TelegramService | undefined = undefined;
  plugins: PluginService | undefined = undefined;

  initializationError: string = '';
  coreVersion: CoreVersionInfo | undefined = undefined;
  theme: string = 'default';
  pendingPlayRequest: PlayRequest | undefined = undefined;
  private bootstrapped: boolean = false;

  constructor(context: common.UIAbilityContext) {
    this.context = context;
    const filesDir = context.filesDir;
    const root = `${filesDir}/HolyVideo`;
    const dataDir = `${root}/data`;
    const catalogDir = `${dataDir}/catalogs`;
    const logDir = `${root}/logs`;
    const dbPath = `${dataDir}/holyvideo.db`;
    ensureDirectory(catalogDir);
    ensureDirectory(logDir);

    this.dataRootDirectory = root;
    this.dataDirectory = dataDir;
    this.databasePath = dbPath;
    this.catalogDirectory = catalogDir;
    this.logDirectory = logDir;
    this.logger = new AppLogger(logDir);
    this.secrets = new AssetSecretStore();

    let versionJson = '';
    try {
      versionJson = HvCoreClient.versionJson();
    } catch (error) {
      versionJson = `读取版本失败：${describeError(error as Object)}`;
    }
    this.versionJson = versionJson;

    try {
      const opened = HvCoreClient.open(dbPath);
      this.client = opened;
      try {
        this.coreVersion = opened.sessionInfoSync();
      } catch (error) {
        this.coreVersion = undefined;
      }
      const proxyService = new ProxyService(opened);
      this.proxy = proxyService;
      this.playback = new PlaybackService(proxyService);
      this.settings = new SettingsService(opened);
      this.catalogs = new CatalogService(opened, catalogDir, this.logger);
      this.library = new LibraryService(opened);
      this.xcollect = new XCollectService(opened);
      this.pikpak = new PikPakService(opened);
      this.telegram = new TelegramService(opened);
      this.plugins = new PluginService(opened);
      this.logger.info(`已打开核心会话：${dbPath}`);
    } catch (error) {
      const described = describeError(error as Object);
      this.initializationError = described;
      this.logger.error(`初始化 hv_core 会话失败：${described}`);
    }
  }

  unavailableMessage(): string {
    const reason = this.initializationError.length > 0 ? this.initializationError : '未知错误';
    return `核心未初始化：${reason}`;
  }

  async bootstrap(): Promise<void> {
    if (this.bootstrapped) {
      return;
    }
    this.bootstrapped = true;
    if (this.settings !== undefined) {
      try {
        const stored = await this.settings.get(SETTING_KEYS_THEME);
        this.theme = normalizeTheme(stored);
      } catch (error) {
        this.logger.warn(`读取主题设置失败：${describeError(error as Object)}`);
      }
    }
  }

  async setTheme(raw: string): Promise<void> {
    const normalized = normalizeTheme(raw);
    this.theme = normalized;
    if (this.settings === undefined) {
      return;
    }
    try {
      await this.settings.set(SETTING_KEYS_THEME, normalized);
    } catch (error) {
      this.logger.warn(`保存主题设置失败：${describeError(error as Object)}`);
    }
  }

  async collectDiagnostics(): Promise<string> {
    const lines: string[] = [];
    let apiVersion: number = -1;
    try {
      apiVersion = HvCoreClient.apiVersion();
    } catch (error) {
      apiVersion = -1;
    }
    lines.push(`核心库：${HvCoreClient.libraryName}`);
    lines.push(`hv_api_version：${apiVersion}（期望 ${HvCoreClient.expectedApiVersion}）`);
    lines.push(`versionJson：${this.versionJson}`);
    if (this.client !== undefined) {
      try {
        const info = await this.client.sessionInfoAsync();
        lines.push(`会话：核心 ${info.coreVersion}，apiVersion ${info.apiVersion}，crates=${info.crates.join(',')}`);
      } catch (error) {
        lines.push(`会话信息读取失败：${describeError(error as Object)}`);
      }
    } else if (this.initializationError.length > 0) {
      lines.push(`初始化错误：${this.initializationError}`);
    }
    if (this.proxy !== undefined) {
      try {
        const status = await this.proxy.status();
        if (status.running) {
          const address = status.address === undefined || status.address === null ? '127.0.0.1' : status.address;
          lines.push(`回环代理：运行中 ${address}，路由 ${status.routes} 条`);
        } else {
          lines.push('回环代理：未运行');
        }
      } catch (error) {
        lines.push(`回环代理：读取状态失败（${describeError(error as Object)}）`);
      }
    } else {
      lines.push('回环代理：不可用');
    }
    if (this.catalogs !== undefined) {
      try {
        const list = await this.catalogs.listCatalogs();
        lines.push(`本地目录数：${list.length}`);
      } catch (error) {
        lines.push(`本地目录数：读取失败（${describeError(error as Object)}）`);
      }
    }
    lines.push(`数据目录：${this.dataDirectory}`);
    lines.push(`数据库：${this.databasePath}`);
    lines.push(`目录 JSON：${this.catalogDirectory}`);
    lines.push(`日志文件：${this.logger.logFilePath}`);
    lines.push('— 日志末尾 —');
    const tail = this.logger.readLogTail();
    lines.push(tail.length === 0 ? '（日志为空）' : tail);
    return lines.join('\n');
  }

  shutdown(): void {
    if (this.client !== undefined) {
      this.client.close();
      this.client = undefined;
    }
  }
}

export class RuntimeHolder {
  private static instance: AppRuntime | null = null;

  static init(context: common.UIAbilityContext): AppRuntime {
    if (RuntimeHolder.instance === null) {
      RuntimeHolder.instance = new AppRuntime(context);
    }
    return RuntimeHolder.instance;
  }

  static get(): AppRuntime {
    if (RuntimeHolder.instance === null) {
      throw new Error('AppRuntime 尚未初始化。');
    }
    return RuntimeHolder.instance;
  }

  static shutdown(): void {
    if (RuntimeHolder.instance !== null) {
      RuntimeHolder.instance.shutdown();
      RuntimeHolder.instance = null;
    }
  }
}

export function initRuntime(context: common.UIAbilityContext): AppRuntime {
  return RuntimeHolder.init(context);
}

export function getRuntime(): AppRuntime {
  return RuntimeHolder.get();
}

export function shutdownRuntime(): void {
  RuntimeHolder.shutdown();
}
