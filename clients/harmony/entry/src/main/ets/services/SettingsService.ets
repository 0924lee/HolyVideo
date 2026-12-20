// 基于 core SQLite settings 表的非敏感设置服务。
import { HvCoreClient } from './HvCoreClient';

interface KeyPayload {
  key: string;
}

interface KeyValuePayload {
  key: string;
  value: string;
}

interface SettingWrapper {
  value?: string | null;
}

interface DeletedWrapper {
  deleted: boolean;
}

export class SettingsService {
  private client: HvCoreClient;

  constructor(client: HvCoreClient) {
    this.client = client;
  }

  async get(key: string): Promise<string | undefined> {
    const payload: KeyPayload = { key: key };
    const value = await this.client.callValue<SettingWrapper>('storage.get_setting', payload);
    if (value === null || value.value === undefined || value.value === null) {
      return undefined;
    }
    return value.value;
  }

  async set(key: string, value: string): Promise<void> {
    const payload: KeyValuePayload = { key: key, value: value };
    await this.client.callValue<boolean>('storage.set_setting', payload);
  }

  async delete(key: string): Promise<boolean> {
    const payload: KeyPayload = { key: key };
    const value = await this.client.callValue<DeletedWrapper>('storage.delete_setting', payload);
    return value !== null && value.deleted === true;
  }
}
