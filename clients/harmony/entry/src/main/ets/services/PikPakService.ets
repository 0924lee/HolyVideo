// PikPak：登录、分享链接解析、响应 JSON 解析与目录文档生成。
import {
  PikPakFileDetail,
  PikPakFileList,
  PikPakNode,
  PikPakSession,
  PikPakShareInfo,
  PikPakShareLinkResult,
  PikPakSignInPayload
} from '../common/HvLogic';
import { HvCoreClient, HvCoreError } from './HvCoreClient';

interface TextPayload {
  text: string;
}

interface JsonPayload {
  json: string;
}

interface CatalogDocumentPayload {
  title: string;
  accountId: string;
  folderId: string;
  folderPath: string;
  videos: PikPakNode[];
}

interface SignInPayload {
  clientId: string;
  clientSecret: string;
  deviceId: string;
  username: string;
  password: string;
  captchaToken?: string;
  userBase?: string;
  driveBase?: string;
}

interface DocumentWrapper {
  json: string;
}

export class PikPakService {
  private client: HvCoreClient;

  constructor(client: HvCoreClient) {
    this.client = client;
  }

  async parseShareLink(text: string): Promise<PikPakShareLinkResult> {
    const payload: TextPayload = { text: text };
    const value = await this.client.callValue<PikPakShareLinkResult>('pikpak.parse_share_link', payload);
    if (value === null) {
      throw new HvCoreError('PIKPAK', '核心未返回分享链接解析结果。');
    }
    return value;
  }

  async parseFiles(json: string): Promise<PikPakFileList> {
    const payload: JsonPayload = { json: json };
    const value = await this.client.callValue<PikPakFileList>('pikpak.parse_files', payload);
    if (value === null) {
      throw new HvCoreError('PIKPAK', '核心未返回文件列表。');
    }
    return value;
  }

  async parseDetail(json: string): Promise<PikPakFileDetail> {
    const payload: JsonPayload = { json: json };
    const value = await this.client.callValue<PikPakFileDetail>('pikpak.parse_detail', payload);
    if (value === null) {
      throw new HvCoreError('PIKPAK', '核心未返回文件详情。');
    }
    return value;
  }

  async parseShareInfo(json: string): Promise<PikPakShareInfo> {
    const payload: JsonPayload = { json: json };
    const value = await this.client.callValue<PikPakShareInfo>('pikpak.parse_share_info', payload);
    if (value === null) {
      throw new HvCoreError('PIKPAK', '核心未返回分享信息。');
    }
    return value;
  }

  async buildCatalogDocument(
    title: string,
    accountId: string,
    folderId: string,
    folderPath: string,
    videos: PikPakNode[]
  ): Promise<string> {
    const payload: CatalogDocumentPayload = {
      title: title,
      accountId: accountId,
      folderId: folderId,
      folderPath: folderPath,
      videos: videos
    };
    const value = await this.client.callValue<DocumentWrapper>('pikpak.catalog_document', payload);
    if (value === null || value.json === undefined) {
      throw new HvCoreError('PIKPAK', '核心未返回 PikPak 目录文档。');
    }
    return value.json;
  }

  async signIn(input: PikPakSignInPayload): Promise<PikPakSession> {
    let payload: SignInPayload = {
      clientId: input.clientId,
      clientSecret: input.clientSecret,
      deviceId: input.deviceId,
      username: input.username,
      password: input.password
    };
    const captcha = input.captchaToken.trim();
    if (captcha.length > 0) {
      payload.captchaToken = captcha;
    }
    const userBase = input.userBase.trim();
    if (userBase.length > 0) {
      payload.userBase = userBase;
    }
    const driveBase = input.driveBase.trim();
    if (driveBase.length > 0) {
      payload.driveBase = driveBase;
    }
    const value = await this.client.callValue<PikPakSession>('pikpak.sign_in', payload);
    if (value === null) {
      throw new HvCoreError('PIKPAK', '核心未返回 PikPak 登录会话。');
    }
    return value;
  }
}
