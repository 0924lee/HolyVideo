// 本地回环流媒体代理与播放地址准备。
import {
  PlayRequest,
  PlaybackPreparation,
  ProxyInfo,
  ProxyRoute,
  ProxyStatus
} from '../common/HvLogic';
import { HvCoreClient, HvCoreError } from './HvCoreClient';

interface StartPayload {
  port: number;
}

interface RoutePayload {
  url: string;
  headers?: Object;
}

interface StoppedWrapper {
  stopped: boolean;
}

export class ProxyService {
  private client: HvCoreClient;

  constructor(client: HvCoreClient) {
    this.client = client;
  }

  async start(port: number = 0): Promise<ProxyInfo> {
    const payload: StartPayload = { port: port };
    const value = await this.client.callValue<ProxyInfo>('proxy.start', payload);
    if (value === null) {
      throw new HvCoreError('PROXY', '代理未返回启动信息。');
    }
    return value;
  }

  async addRoute(url: string, headers?: Object | null): Promise<string> {
    let payload: RoutePayload;
    if (headers !== undefined && headers !== null) {
      payload = { url: url, headers: headers };
    } else {
      payload = { url: url };
    }
    const value = await this.client.callValue<ProxyRoute>('proxy.add_route', payload);
    if (value === null || value.localUrl === undefined || value.localUrl.length === 0) {
      throw new HvCoreError('PROXY', '代理未返回本地回环地址。');
    }
    return value.localUrl;
  }

  async status(): Promise<ProxyStatus> {
    const value = await this.client.callEmpty<ProxyStatus>('proxy.status');
    if (value === null) {
      throw new HvCoreError('PROXY', '代理未返回状态。');
    }
    return value;
  }

  async stop(): Promise<boolean> {
    const value = await this.client.callEmpty<StoppedWrapper>('proxy.stop');
    return value !== null && value.stopped === true;
  }
}

export class PlaybackService {
  private proxy: ProxyService;

  constructor(proxy: ProxyService) {
    this.proxy = proxy;
  }

  async prepare(request: PlayRequest): Promise<PlaybackPreparation> {
    const url = (request.url ?? '').trim();
    const mediaType = (request.mediaType ?? '').toLowerCase();

    if (url.length === 0) {
      if (mediaType === 'telegram') {
        const telegram: PlaybackPreparation = {
          ready: false,
          sourceUrl: '',
          proxied: false,
          message: '该条目是 Telegram 媒体引用。真实拉流需要平台壳持有 TDLib 会话并提供本地分块缓冲；v1 FFI 暂未暴露该能力。',
          requiresTdlib: true,
          requiresPikPakResolve: false
        };
        return telegram;
      }
      if (mediaType === 'pikpak') {
        const pikpak: PlaybackPreparation = {
          ready: false,
          sourceUrl: '',
          proxied: false,
          message: '该条目是 PikPak 引用，目录中不包含 CDN 签名地址。请在 PikPak 页解析文件详情直链后播放。',
          requiresTdlib: false,
          requiresPikPakResolve: true
        };
        return pikpak;
      }
      const empty: PlaybackPreparation = {
        ready: false,
        sourceUrl: '',
        proxied: false,
        message: '没有可播放的地址。',
        requiresTdlib: false,
        requiresPikPakResolve: false
      };
      return empty;
    }

    const lower = url.toLowerCase();
    if (lower.startsWith('http://') || lower.startsWith('https://')) {
      try {
        await this.proxy.start(0);
        const localUrl = await this.proxy.addRoute(url, request.headers);
        const ok: PlaybackPreparation = {
          ready: true,
          sourceUrl: localUrl,
          proxied: true,
          message: `已通过本地回环代理播放：${localUrl}`,
          requiresTdlib: false,
          requiresPikPakResolve: false
        };
        return ok;
      } catch (error) {
        let detail = '未知错误';
        if (error instanceof Error) {
          detail = error.message;
        }
        const failed: PlaybackPreparation = {
          ready: false,
          sourceUrl: '',
          proxied: false,
          message: `无法建立本地代理：${detail}`,
          requiresTdlib: false,
          requiresPikPakResolve: false
        };
        return failed;
      }
    }

    if (lower.startsWith('holyvideo-pp://')) {
      const ref: PlaybackPreparation = {
        ready: false,
        sourceUrl: '',
        proxied: false,
        message: '该条目是 PikPak 引用（holyvideo-pp://），不包含会过期的 CDN 签名。请在 PikPak 页解析文件详情直链后播放，或导入含直链的目录。',
        requiresTdlib: false,
        requiresPikPakResolve: true
      };
      return ref;
    }

    if (lower.startsWith('holyvideo-tg://')) {
      const ref: PlaybackPreparation = {
        ready: false,
        sourceUrl: '',
        proxied: false,
        message: '该条目是 Telegram 媒体引用（holyvideo-tg://）。真实拉流依赖平台壳接入 TDLib 会话，v1 暂不支持直接播放。',
        requiresTdlib: true,
        requiresPikPakResolve: false
      };
      return ref;
    }

    if (lower.startsWith('file://')) {
      const local: PlaybackPreparation = {
        ready: true,
        sourceUrl: url,
        proxied: false,
        message: '本地文件直接播放。',
        requiresTdlib: false,
        requiresPikPakResolve: false
      };
      return local;
    }

    if (url.startsWith('/')) {
      const local: PlaybackPreparation = {
        ready: true,
        sourceUrl: `file://${url}`,
        proxied: false,
        message: '本地文件直接播放。',
        requiresTdlib: false,
        requiresPikPakResolve: false
      };
      return local;
    }

    const unsupported: PlaybackPreparation = {
      ready: false,
      sourceUrl: '',
      proxied: false,
      message: `不支持的播放地址协议：${url}`,
      requiresTdlib: false,
      requiresPikPakResolve: false
    };
    return unsupported;
  }
}
