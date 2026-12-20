// Park 插件源服务：rquickjs 在 core 内真实执行 park_runtime.js 插件脚本。
import {
  PluginDetail,
  PluginManifest,
  PluginPageResult,
  PluginVideo,
  parsePluginDetail,
  parsePluginPage
} from '../common/HvLogic';
import { HvCoreClient, HvCoreError } from './HvCoreClient';

interface LoadPayload {
  key: string;
  script: string;
}

interface KeyPayload {
  key: string;
}

interface KeyIdPayload {
  key: string;
  id: string;
}

interface FeedRequest {
  page: number;
}

interface FeedPayload {
  key: string;
  feed: string;
  request: FeedRequest;
}

interface SearchRequest {
  keyword: string;
  page: number;
}

interface SearchPayload {
  key: string;
  request: SearchRequest;
}

interface VideosPayload {
  key: string;
  id: string;
  episodeId: string;
}

interface InvokePayload {
  key: string;
  path: string;
  args: Object[];
}

interface LoadWrapper {
  manifest: PluginManifest;
}

interface BoolWrapper {
  unloaded?: boolean;
}

export class PluginService {
  private client: HvCoreClient;

  constructor(client: HvCoreClient) {
    this.client = client;
  }

  async load(key: string, script: string): Promise<PluginManifest> {
    const payload: LoadPayload = { key: key, script: script };
    const value = await this.client.callValue<LoadWrapper>('plugin.load', payload);
    if (value === null || value.manifest === undefined) {
      throw new HvCoreError('PLUGIN', '核心返回了空的插件清单。');
    }
    return value.manifest;
  }

  async unload(key: string): Promise<boolean> {
    const payload: KeyPayload = { key: key };
    const value = await this.client.callValue<BoolWrapper>('plugin.unload', payload);
    return value !== null && value.unloaded === true;
  }

  async manifest(key: string): Promise<PluginManifest> {
    const payload: KeyPayload = { key: key };
    const value = await this.client.callValue<PluginManifest>('plugin.manifest', payload);
    if (value === null) {
      throw new HvCoreError('PLUGIN', '核心返回了空的插件清单。');
    }
    return value;
  }

  async feed(key: string, feed: string, page: number = 1): Promise<PluginPageResult> {
    const request: FeedRequest = { page: page };
    const payload: FeedPayload = { key: key, feed: feed, request: request };
    const value = await this.client.callValue<Object>('plugin.feed', payload);
    return parsePluginPage(value, page);
  }

  async search(key: string, keyword: string, page: number = 1): Promise<PluginPageResult> {
    const request: SearchRequest = { keyword: keyword, page: page };
    const payload: SearchPayload = { key: key, request: request };
    const value = await this.client.callValue<Object>('plugin.search', payload);
    return parsePluginPage(value, page);
  }

  async detail(key: string, id: string): Promise<PluginDetail> {
    const payload: KeyIdPayload = { key: key, id: id };
    const value = await this.client.callValue<Object>('plugin.detail', payload);
    return parsePluginDetail(value);
  }

  async videos(key: string, id: string, episodeId?: string): Promise<PluginVideo[]> {
    const trimmed = (episodeId ?? '').trim();
    const payload: VideosPayload = {
      key: key,
      id: id,
      episodeId: trimmed.length === 0 ? '_' : trimmed
    };
    const value = await this.client.callValue<PluginVideo[]>('plugin.videos', payload);
    return value === null ? [] : value;
  }

  async invoke(key: string, path: string, args: Object[] = []): Promise<Object | null> {
    const payload: InvokePayload = { key: key, path: path, args: args };
    return await this.client.callValue<Object>('plugin.invoke', payload);
  }
}
