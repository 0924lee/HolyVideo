// 本地收藏、观看历史与插件源记录（只保存在本机 SQLite，不回写外部站点）。
import { FavoriteRecord, HistoryRecord, PluginSourceRecord } from '../common/HvLogic';
import { HvCoreClient } from './HvCoreClient';

interface FavoritePayload {
  favorite: FavoriteRecord;
}

interface HistoryPayload {
  history: HistoryRecord;
}

interface PluginSourcePayload {
  source: PluginSourceRecord;
}

interface SiteDramaPayload {
  siteKey: string;
  dramaId: string;
}

interface DeletedWrapper {
  deleted: boolean;
}

interface PluginSourceDeletePayload {
  catalogId: string;
}

export class LibraryService {
  private client: HvCoreClient;

  constructor(client: HvCoreClient) {
    this.client = client;
  }

  async listFavorites(): Promise<FavoriteRecord[]> {
    const value = await this.client.callEmpty<FavoriteRecord[]>('storage.favorites');
    return value === null ? [] : value;
  }

  async addFavorite(favorite: FavoriteRecord): Promise<void> {
    const payload: FavoritePayload = { favorite: favorite };
    await this.client.callValue<boolean>('storage.upsert_favorite', payload);
  }

  async removeFavorite(siteKey: string, dramaId: string): Promise<boolean> {
    const payload: SiteDramaPayload = { siteKey: siteKey, dramaId: dramaId };
    const value = await this.client.callValue<DeletedWrapper>('storage.delete_favorite', payload);
    return value !== null && value.deleted === true;
  }

  async listHistory(): Promise<HistoryRecord[]> {
    const value = await this.client.callEmpty<HistoryRecord[]>('storage.history');
    return value === null ? [] : value;
  }

  async saveHistory(history: HistoryRecord): Promise<void> {
    const payload: HistoryPayload = { history: history };
    await this.client.callValue<boolean>('storage.upsert_history', payload);
  }

  async removeHistory(siteKey: string, dramaId: string): Promise<boolean> {
    const payload: SiteDramaPayload = { siteKey: siteKey, dramaId: dramaId };
    const value = await this.client.callValue<DeletedWrapper>('storage.delete_history', payload);
    return value !== null && value.deleted === true;
  }

  async listPluginSources(): Promise<PluginSourceRecord[]> {
    const value = await this.client.callEmpty<PluginSourceRecord[]>('storage.plugin_sources');
    return value === null ? [] : value;
  }

  async savePluginSource(source: PluginSourceRecord): Promise<void> {
    const payload: PluginSourcePayload = { source: source };
    await this.client.callValue<boolean>('storage.upsert_plugin_source', payload);
  }

  async deletePluginSource(catalogId: string): Promise<boolean> {
    const payload: PluginSourceDeletePayload = { catalogId: catalogId };
    const value = await this.client.callValue<DeletedWrapper>('storage.delete_plugin_source', payload);
    return value !== null && value.deleted === true;
  }
}
