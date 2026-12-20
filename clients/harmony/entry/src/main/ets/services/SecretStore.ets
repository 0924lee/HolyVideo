// 基于 Asset Store Kit 的凭据存储（X Cookie、PikPak 会话与配置）。
// 凭据不写入日志或目录 JSON；Asset Store 由系统托管密钥加密。
import asset from '@ohos.security.asset';
import { decodeUtf8, encodeUtf8 } from '../common/HvLogic';

function aliasFor(service: string, account: string): string {
  return `holyvideo:${service}:${account}`;
}

export class AssetSecretStore {
  async setSecret(secret: string, service: string, account: string): Promise<void> {
    const alias = encodeUtf8(aliasFor(service, account));
    const query = new Map<asset.Tag, asset.Value>();
    query.set(asset.Tag.ALIAS, alias);
    try {
      await asset.remove(query);
    } catch (error) {
      // 首次写入时不存在旧条目，忽略。
    }
    const attributes = new Map<asset.Tag, asset.Value>();
    attributes.set(asset.Tag.ALIAS, alias);
    attributes.set(asset.Tag.SECRET, encodeUtf8(secret));
    attributes.set(asset.Tag.ACCESSIBILITY, asset.Accessibility.DEVICE_FIRST_UNLOCKED);
    attributes.set(asset.Tag.DATA_LABEL_NORMAL_1, encodeUtf8(service));
    await asset.add(attributes);
  }

  async getSecret(service: string, account: string): Promise<string | undefined> {
    const query = new Map<asset.Tag, asset.Value>();
    query.set(asset.Tag.ALIAS, encodeUtf8(aliasFor(service, account)));
    query.set(asset.Tag.RETURN_TYPE, asset.ReturnType.ALL);
    try {
      const results = await asset.query(query);
      if (results.length === 0) {
        return undefined;
      }
      const secret = results[0].get(asset.Tag.SECRET);
      if (secret instanceof Uint8Array) {
        return decodeUtf8(secret);
      }
      return undefined;
    } catch (error) {
      return undefined;
    }
  }

  async deleteSecret(service: string, account: string): Promise<boolean> {
    const query = new Map<asset.Tag, asset.Value>();
    query.set(asset.Tag.ALIAS, encodeUtf8(aliasFor(service, account)));
    try {
      await asset.remove(query);
      return true;
    } catch (error) {
      return false;
    }
  }
}
