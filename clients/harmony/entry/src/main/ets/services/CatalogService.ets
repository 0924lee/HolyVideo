// 目录解析、导入、片段落库与导出。
import {
  CatalogImportResult,
  CatalogParseResult,
  CatalogRecord,
  ClipBuild,
  ClipRecord,
  buildCatalogRecord,
  computeCatalogId,
  nowEpochMillis,
  toClipRecord
} from '../common/HvLogic';
import { HvCoreClient, HvCoreError } from './HvCoreClient';
import { AppLogger } from './AppLogger';
import { ensureDirectory, fileExists, readTextFile, removeFileQuietly, writeTextFile } from './FileService';

interface TextPayload {
  text: string;
  validate?: boolean;
}

interface IdPayload {
  id: string;
}

interface CatalogWrapper {
  catalog?: CatalogRecord | null;
}

interface DeletedWrapper {
  deleted: boolean;
}

interface UpsertCatalogPayload {
  catalog: CatalogRecord;
}

interface UpsertClipsPayload {
  clips: ClipRecord[];
}

export class CatalogService {
  private client: HvCoreClient;
  private logger: AppLogger;
  readonly catalogDirectory: string;

  constructor(client: HvCoreClient, catalogDirectory: string, logger: AppLogger) {
    this.client = client;
    this.catalogDirectory = catalogDirectory;
    this.logger = logger;
    ensureDirectory(catalogDirectory);
  }

  async parse(catalogJson: string, validate: boolean = true): Promise<CatalogParseResult> {
    const payload: TextPayload = { text: catalogJson, validate: validate };
    const value = await this.client.callValue<CatalogParseResult>('catalog.parse', payload);
    if (value === null) {
      throw new HvCoreError('JSON', '核心未返回目录解析结果。');
    }
    return value;
  }

  async validate(catalogJson: string): Promise<void> {
    const payload: TextPayload = { text: catalogJson };
    await this.client.callValue<Object>('catalog.validate', payload);
  }

  async buildClips(catalogJson: string): Promise<ClipBuild> {
    const payload: TextPayload = { text: catalogJson };
    const value = await this.client.callValue<ClipBuild>('catalog.build_clips', payload);
    if (value === null) {
      throw new HvCoreError('JSON', '核心未返回片段列表。');
    }
    return value;
  }

  async listCatalogs(): Promise<CatalogRecord[]> {
    const value = await this.client.callEmpty<CatalogRecord[]>('storage.catalogs');
    return value === null ? [] : value;
  }

  async getCatalog(catalogId: string): Promise<CatalogRecord | null> {
    const payload: IdPayload = { id: catalogId };
    const value = await this.client.callValue<CatalogWrapper>('storage.catalog', payload);
    if (value === null) {
      return null;
    }
    const record = value.catalog;
    return record === undefined || record === null ? null : record;
  }

  async importCatalog(catalogJson: string, fileName?: string): Promise<CatalogImportResult> {
    if (catalogJson.trim().length === 0) {
      throw new HvCoreError('INVALID_INPUT', '目录 JSON 内容为空。');
    }
    const parse = await this.parse(catalogJson, true);
    const canonical = parse.canonicalJson.trim().length === 0 ? catalogJson : parse.canonicalJson;
    const id = computeCatalogId(canonical);
    ensureDirectory(this.catalogDirectory);
    const storedPath = `${this.catalogDirectory}/${id}.json`;
    try {
      writeTextFile(storedPath, canonical);
    } catch (error) {
      throw new HvCoreError('STORAGE', `无法写入目录源文件：${describeLocalError(error as Object)}`);
    }
    const importedAt = nowEpochMillis();
    const trimmedFileName = (fileName ?? '').trim();
    const effectiveFileName = trimmedFileName.length === 0 ? `${id}.json` : trimmedFileName;
    const record = buildCatalogRecord(parse, id, effectiveFileName, storedPath, importedAt);
    const upsertPayload: UpsertCatalogPayload = { catalog: record };
    await this.client.callValue<boolean>('storage.upsert_catalog', upsertPayload);

    const build = await this.buildClips(canonical);
    const clips: ClipRecord[] = [];
    for (const clip of build.clips) {
      clips.push(toClipRecord(id, clip));
    }
    if (clips.length > 0) {
      const clipsPayload: UpsertClipsPayload = { clips: clips };
      await this.client.callValue<Object>('storage.upsert_clips', clipsPayload);
    }
    this.logger.info(`已导入目录 ${id}（${clips.length} 个片段）`);
    const result: CatalogImportResult = { record: record, parse: parse, clips: clips };
    return result;
  }

  async loadClips(catalogId: string): Promise<ClipRecord[]> {
    const payload: CatalogIdPayload = { catalogId: catalogId };
    const value = await this.client.callValue<ClipRecord[]>('storage.clips_for_catalog', payload);
    if (value === null) {
      return [];
    }
    const sorted = value.slice();
    sorted.sort((left: ClipRecord, right: ClipRecord) => left.sortIndex - right.sortIndex);
    return sorted;
  }

  async exportCatalogJson(catalogId: string): Promise<string> {
    const record = await this.getCatalog(catalogId);
    if (record === null) {
      throw new HvCoreError('NOT_FOUND', `目录不存在：${catalogId}`);
    }
    const path = record.storedPath;
    if (path.length === 0 || !fileExists(path)) {
      throw new HvCoreError('NOT_FOUND', `目录源文件不存在：${path}`);
    }
    const text = readTextFile(path);
    const parse = await this.parse(text, false);
    return parse.canonicalJson.trim().length === 0 ? text : parse.canonicalJson;
  }

  async deleteCatalog(catalogId: string): Promise<boolean> {
    let record: CatalogRecord | null = null;
    try {
      record = await this.getCatalog(catalogId);
    } catch (error) {
      record = null;
    }
    const payload: IdPayload = { id: catalogId };
    const value = await this.client.callValue<DeletedWrapper>('storage.delete_catalog', payload);
    const deleted = value !== null && value.deleted === true;
    if (deleted && record !== null && record.storedPath.length > 0) {
      const rootPrefix = this.catalogDirectory.endsWith('/') ? this.catalogDirectory : `${this.catalogDirectory}/`;
      if (record.storedPath.startsWith(rootPrefix)) {
        removeFileQuietly(record.storedPath);
      }
    }
    return deleted;
  }
}

interface CatalogIdPayload {
  catalogId: string;
}

function describeLocalError(error: Object): string {
  if (error instanceof Error) {
    return error.message;
  }
  return JSON.stringify(error);
}
