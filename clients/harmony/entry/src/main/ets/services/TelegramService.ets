// Telegram：tdjson 状态检测、链接解析、授权阶段与目录文档生成。
import { TdJsonStatus, TelegramTarget, TelegramVideoMessage } from '../common/HvLogic';
import { HvCoreClient, HvCoreError } from './HvCoreClient';

interface TdJsonStatusPayload {
  configuredPath?: string;
}

interface InputPayload {
  input: string;
}

interface NamePayload {
  name: string;
}

interface CatalogPayload {
  title: string;
  username: string;
  chatId: number;
  videos: TelegramVideoMessage[];
}

interface DocumentWrapper {
  json: string;
}

export class TelegramService {
  private client: HvCoreClient;

  constructor(client: HvCoreClient) {
    this.client = client;
  }

  // HarmonyOS NEXT 禁止动态加载未签名 tdjson；core 在 OHOS 上直接返回明确状态说明。
  async tdjsonStatus(configuredPath?: string): Promise<TdJsonStatus> {
    let payload: TdJsonStatusPayload = {};
    const trimmed = (configuredPath ?? '').trim();
    if (trimmed.length > 0) {
      payload = { configuredPath: trimmed };
    }
    const value = await this.client.callValue<TdJsonStatus>('telegram.tdjson_status', payload);
    if (value === null) {
      throw new HvCoreError('TELEGRAM', '核心未返回 tdjson 状态。');
    }
    return value;
  }

  async links(input: string): Promise<TelegramTarget | null> {
    const payload: InputPayload = { input: input };
    return await this.client.callValue<TelegramTarget | null>('telegram.links', payload);
  }

  async authPhase(name: string): Promise<string | null> {
    const payload: NamePayload = { name: name };
    return await this.client.callValue<string | null>('telegram.auth_phase', payload);
  }

  async buildCatalogDocument(
    title: string,
    username: string,
    chatId: number,
    videos: TelegramVideoMessage[]
  ): Promise<string> {
    const payload: CatalogPayload = {
      title: title,
      username: username,
      chatId: chatId,
      videos: videos
    };
    const value = await this.client.callValue<DocumentWrapper>('telegram.catalog_document', payload);
    if (value === null || value.json === undefined) {
      throw new HvCoreError('TELEGRAM', '核心未返回 Telegram 目录文档。');
    }
    return value.json;
  }
}
