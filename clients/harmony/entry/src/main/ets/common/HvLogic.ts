// HolyVideo HarmonyOS 纯逻辑与数据模型（GPL-3.0-only）。
// 本文件不依赖任何平台 API，可被 ArkTS 页面/服务导入，也可由宿主机 Node 24 直接运行测试。

export const SETTING_KEYS_THEME = 'ui.theme';
export const SETTING_KEYS_TDJSON_PATH = 'telegram.tdjsonPath';
export const SETTING_KEYS_X_LAST_HANDLE = 'x.lastHandle';
export const SETTING_KEYS_X_INCLUDE_RETWEETS = 'x.includeRetweets';
export const SETTING_KEYS_X_SKIP_REPLIES = 'x.skipReplies';
export const SETTING_KEYS_X_KEEP_FOREIGN_VIDEOS = 'x.keepForeignVideos';
export const SETTING_KEYS_PLUGIN_LAST_KEY = 'plugin.lastKey';

export const SECRET_SERVICE_X_COOKIES = 'holyvideo.x.cookies';
export const SECRET_SERVICE_PIKPAK_CONFIG = 'holyvideo.pikpak.config';
export const SECRET_SERVICE_PIKPAK_SESSION = 'holyvideo.pikpak.session';
export const SECRET_DEFAULT_ACCOUNT = 'default';

export const FILTER_ALL = 'all';
export const FILTER_PLAYABLE = 'playable';
export const FILTER_VIDEO = 'video';
export const FILTER_PIKPAK = 'pikpak';
export const FILTER_TELEGRAM = 'telegram';

export const GROUP_NONE = 'none';
export const GROUP_ACCOUNT = 'account';
export const GROUP_MEDIA_TYPE = 'mediaType';
export const GROUP_DATE = 'date';

// ── 核心版本与错误 ──────────────────────────────────────

export interface CoreVersionInfo {
  apiVersion: number;
  coreVersion: string;
  crates: string[];
}

export interface HvErrorInfo {
  code: string;
  message: string;
  status?: number;
}

// ── 目录模型（与 core hv-model / Android 目录 JSON 兼容） ──────

export interface CatalogMeta {
  name: string;
  account: string;
  accounts?: string[];
  post_count?: number;
  source: string;
  folder_id: string;
  folder_path: string;
  note: string;
  collected_at_shanghai: string;
}

export interface SourceVariant {
  url: string;
  width: number;
  height: number;
  bitRate: number;
  contentType: string;
  label: string;
  mediaId?: string;
  original: boolean;
}

export interface VideoAsset {
  media_key: string;
  media_type: string;
  duration_ms: number;
  duration: string;
  width: number;
  height: number;
  preview_image_url: string;
  best_mp4_url: string;
  best_mp4_bit_rate: number;
  variants?: SourceVariant[];
}

export interface CatalogPost {
  account: string;
  id: string;
  url: string;
  caption: string;
  created_at_shanghai: string;
  possibly_sensitive: boolean;
  videos: VideoAsset[];
}

export interface CatalogDocument {
  meta: CatalogMeta;
  posts: CatalogPost[];
}

export interface CatalogParseResult {
  catalog: CatalogDocument;
  canonicalJson: string;
  warnings: string[];
  postCount: number;
  videoCount: number;
  clipCount: number;
  playableCount: number;
}

export interface FeedClip {
  itemKey: string;
  postId: string;
  mediaKey: string;
  account: string;
  postUrl: string;
  caption: string;
  createdAtShanghai: string;
  createdAtEpochMs: number;
  possiblySensitive: boolean;
  mediaType: string;
  durationMs: number;
  durationLabel: string;
  width: number;
  height: number;
  previewImageUrl: string;
  mp4Url: string;
  bitRate: number;
  variants?: SourceVariant[];
  sortIndex: number;
}

export interface ClipBuild {
  clips: FeedClip[];
  duplicatesSkipped: number;
}

export interface CatalogRecord {
  id: string;
  name: string;
  sourceKind: string;
  fileName: string;
  storedPath: string;
  importedAt: number;
  clipCount: number;
  playableCount: number;
  customName: string;
  sourcePlatform: string;
  sourceAccounts: string;
  refreshedAt: number;
  coverUrl: string;
  listOrder: number;
}

export interface ClipRecord {
  catalogId: string;
  itemKey: string;
  postId: string;
  mediaKey: string;
  account: string;
  postUrl: string;
  caption: string;
  createdAtShanghai: string;
  createdAtEpochMs: number;
  possiblySensitive: boolean;
  mediaType: string;
  durationMs: number;
  durationLabel: string;
  width: number;
  height: number;
  previewImageUrl: string;
  mp4Url: string;
  bitRate: number;
  sortIndex: number;
  variantsJson: string;
}

export interface FavoriteRecord {
  siteKey: string;
  dramaId: string;
  title: string;
  coverUrl: string;
  rating: string;
  categoryTag: string;
  totalEpisodes: number;
  finished: number;
  stream: string;
  createdAt: number;
}

export interface HistoryRecord {
  siteKey: string;
  dramaId: string;
  title: string;
  coverUrl: string;
  episodeIndex: number;
  episodeTitle: string;
  lineIndex: number;
  lineName: string;
  totalEpisodes: number;
  positionMs: number;
  durationMs: number;
  lastWatchedAt: number;
  stream: string;
  score: string;
  categoryTag: string;
  finished: number;
}

export interface PluginSourceRecord {
  catalogId: string;
  manifestId: string;
  version: string;
  apiVersion: string;
  capabilities: string;
  origins: string;
  mediaOrigins: string;
  publishOrigins: string;
  updateUrls: string;
  installedAt: number;
  sourceUrl: string;
  previousVersion: string;
  activeOrigin: string;
  coverAlgorithm: string;
  coverKey: string;
  coverIv: string;
}

export interface CatalogImportResult {
  record: CatalogRecord;
  parse: CatalogParseResult;
  clips: ClipRecord[];
}

export interface ClipGroup {
  key: string;
  title: string;
  items: ClipRecord[];
}

// ── X 模型 ──────────────────────────────────────────────

export interface XUserProfile {
  id: string;
  screenName: string;
  protected: boolean;
}

export interface XRawVideo {
  mediaType: string;
  mediaKey: string;
  durationMs: number;
  width: number;
  height: number;
  preview: string;
  sourceUserId: string;
  variants: SourceVariant[];
}

export interface XRawPost {
  id: string;
  caption: string;
  createdAt: string;
  isRetweet: boolean;
  isReply: boolean;
  possiblySensitive: boolean;
  hashtags: string[];
  externalUrls: string[];
  videos: XRawVideo[];
}

export interface XTimelinePage {
  cursor?: string | null;
  posts: XRawPost[];
}

export interface XCollectRequestModel {
  handle: string;
  userId: string;
  authToken: string;
  ct0: string;
  includeRetweets: boolean;
  skipReplies: boolean;
  keepForeignVideos: boolean;
  limit: number;
}

export interface XCollectResult {
  account: string;
  ownerId: string;
  json: string;
  markdown: string;
  kept: number;
  skippedRetweets: number;
  skippedReplies: number;
  skippedNoVideo: number;
  skippedForeign: number;
  skippedSafety: number;
  safetyIds: string[];
  warnings: string[];
  complete: boolean;
}

// ── PikPak 模型 ─────────────────────────────────────────

export interface PikPakShareLinkResult {
  shareId: string;
  passCode: string;
  canonicalUrl: string;
}

export interface PikPakVariant {
  mediaId: string;
  label: string;
  width: number;
  height: number;
  bitRate: number;
  original: boolean;
}

export interface PikPakNode {
  id: string;
  name: string;
  folder: boolean;
  mime: string;
  extension: string;
  size: number;
  hash: string;
  thumbnail: string;
  durationSec: number;
  width: number;
  height: number;
  variants: PikPakVariant[];
}

export interface PikPakFileList {
  files: PikPakNode[];
  nextPageToken: string;
  syncTime: string;
  version: string;
  versionOutdated: boolean;
}

export interface PikPakDownloadLink {
  url: string;
  token: string;
  expire: string;
}

export interface PikPakVideoInfo {
  width: number;
  height: number;
  duration: number;
  bitRate: number;
  frameRate: number;
  videoCodec: string;
  audioCodec: string;
}

export interface PikPakMediaDetail {
  mediaId: string;
  mediaName: string;
  resolutionName: string;
  isOrigin: boolean;
  isDefault: boolean;
  url?: string | null;
  video?: PikPakVideoInfo | null;
}

export interface PikPakFileDetail {
  node: PikPakNode;
  webContentLink: string;
  downloadUrl?: string | null;
  links?: Object | null;
  medias: PikPakMediaDetail[];
}

export interface PikPakShareInfo {
  shareStatus: string;
  shareStatusText: string;
  passCodeToken: string;
  title: string;
  fileNum: string;
  expirationAt: string;
  ownerId: string;
  files: PikPakNode[];
  nextPageToken: string;
  forbidFollow: boolean;
}

export interface PikPakSession {
  accessToken: string;
  refreshToken: string;
  sub: string;
  expiresAtMillis: number;
  profileId: string;
  deviceId: string;
  scope: string;
}

export interface PikPakSignInPayload {
  clientId: string;
  clientSecret: string;
  deviceId: string;
  username: string;
  password: string;
  captchaToken: string;
  userBase: string;
  driveBase: string;
}

// ── Telegram 模型 ───────────────────────────────────────

export interface TdJsonStatus {
  loaded: boolean;
  path?: string | null;
  error?: string | null;
}

export interface TelegramTarget {
  username: string;
  invite: string;
  chatId: number;
  needsExplicitJoin: boolean;
}

export interface TelegramVideoMessage {
  chatId: number;
  messageId: number;
  dateUnix: number;
  caption: string;
  width: number;
  height: number;
  durationSec: number;
  mime: string;
  albumId: number;
  protectedContent: boolean;
  username: string;
}

export interface TelegramPhaseStage {
  updateName: string;
  phase: string;
  description: string;
}

// ── 代理与播放模型 ──────────────────────────────────────

export interface ProxyInfo {
  address: string;
  port: number;
  baseUrl: string;
}

export interface ProxyRoute {
  localUrl: string;
}

export interface ProxyStatus {
  running: boolean;
  address?: string | null;
  routes: number;
}

export interface PlayRequest {
  title: string;
  subtitle: string;
  url: string;
  headers?: Object | null;
  catalogId?: string;
  itemKey?: string;
  postId?: string;
  account?: string;
  previewImageUrl?: string;
  postUrl?: string;
  mediaType?: string;
  startPositionMs?: number;
  startRate: number;
}

export interface PlaybackPreparation {
  ready: boolean;
  sourceUrl: string;
  proxied: boolean;
  message: string;
  requiresTdlib: boolean;
  requiresPikPakResolve: boolean;
}

export interface CatalogRouteParams {
  catalogId: string;
}

// ── 插件模型 ────────────────────────────────────────────

export interface PluginFeedInfo {
  key: string;
  label: string;
}

export interface PluginManifest {
  apiVersion?: Object | null;
  key: string;
  name: string;
  version: string;
  type: string;
  category: string;
  description: string;
  homepage: string;
  domains?: string[];
  feeds?: PluginFeedInfo[];
  defaultFeed: string;
  capabilities?: Object | null;
}

export interface PluginItem {
  id: string;
  title: string;
  cover: string;
  description: string;
  url: string;
}

export interface PluginPageResult {
  items: PluginItem[];
  page: number;
  hasNext: boolean;
}

export interface PluginChapter {
  id: string;
  title: string;
  url: string;
}

export interface PluginDetail {
  id: string;
  title: string;
  cover: string;
  description: string;
  tags: string[];
  chapters: PluginChapter[];
}

export interface PluginVideo {
  url: string;
  label: string;
  quality?: number | null;
  format: string;
  preferred: boolean;
  headers?: Object | null;
}

interface PluginItemRaw {
  id?: string;
  slug?: string;
  title?: string;
  name?: string;
  cover?: string;
  image?: string;
  thumbnail?: string;
  description?: string;
  desc?: string;
  url?: string;
}

interface PluginPageObject {
  items?: PluginItemRaw[];
  list?: PluginItemRaw[];
  data?: PluginItemRaw[];
  page?: number;
  hasNext?: boolean;
}

interface PluginChapterRaw {
  id?: string;
  title?: string;
  url?: string;
}

interface PluginDetailRaw {
  id?: string;
  title?: string;
  name?: string;
  cover?: string;
  description?: string;
  summary?: string;
  tags?: string[];
  chapters?: PluginChapterRaw[];
}

// ── 基础工具 ────────────────────────────────────────────

export function normalizeTheme(raw?: string | null): string {
  const value = (raw ?? '').trim().toLowerCase();
  if (value === 'light' || value === 'dark') {
    return value;
  }
  return 'default';
}

export function formatClock(seconds: number): string {
  const safe = Math.max(0, Number.isFinite(seconds) ? seconds : 0);
  const total = Math.floor(safe);
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const secs = total % 60;
  const mm = minutes < 10 ? `0${minutes}` : `${minutes}`;
  const ss = secs < 10 ? `0${secs}` : `${secs}`;
  if (hours > 0) {
    const hh = hours < 10 ? `0${hours}` : `${hours}`;
    return `${hh}:${mm}:${ss}`;
  }
  return `${mm}:${ss}`;
}

export function formatMilliseconds(ms: number): string {
  return formatClock(Math.max(0, ms) / 1000);
}

export function formatEpochSeconds(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds <= 0) {
    return '—';
  }
  const date = new Date(seconds * 1000);
  const year = date.getFullYear();
  const month = pad2(date.getMonth() + 1);
  const day = pad2(date.getDate());
  const hour = pad2(date.getHours());
  const minute = pad2(date.getMinutes());
  return `${year}-${month}-${day} ${hour}:${minute}`;
}

function pad2(value: number): string {
  return value < 10 ? `0${value}` : `${value}`;
}

export function nowEpochSeconds(): number {
  return Math.floor(Date.now() / 1000);
}

export function nowEpochMillis(): number {
  return Date.now();
}

export function parseNonNegativeInt(raw: string): number {
  const text = raw.trim();
  if (text.length === 0) {
    return -1;
  }
  for (let i = 0; i < text.length; i++) {
    const code = text.charCodeAt(i);
    if (code < 48 || code > 57) {
      return -1;
    }
  }
  const value = Number.parseInt(text, 10);
  if (!Number.isFinite(value) || value < 0) {
    return -1;
  }
  return value;
}

export function parseSignedInt(raw: string): number {
  const text = raw.trim();
  if (text.length === 0) {
    return Number.NaN;
  }
  let index = 0;
  if (text.charAt(0) === '-') {
    index = 1;
  }
  if (index >= text.length) {
    return Number.NaN;
  }
  for (let i = index; i < text.length; i++) {
    const code = text.charCodeAt(i);
    if (code < 48 || code > 57) {
      return Number.NaN;
    }
  }
  return Number.parseInt(text, 10);
}

export function errText(error: Object | null | undefined): string {
  if (error === null || error === undefined) {
    return '未知错误';
  }
  const err = error as HvErrorInfo;
  const code = (err.code ?? '').trim();
  const message = (err.message ?? '').trim();
  if (code.length > 0 && message.length > 0) {
    let text = `[${code}] ${message}`;
    if (err.status !== undefined && err.status !== null) {
      text += `（HTTP ${err.status}）`;
    }
    return text;
  }
  if (message.length > 0) {
    return message;
  }
  return code.length > 0 ? `[${code}]` : '未知错误';
}

// ── 目录映射与查询 ──────────────────────────────────────

export function catalogDisplayTitle(record: CatalogRecord): string {
  const custom = (record.customName ?? '').trim();
  return custom.length > 0 ? custom : record.name;
}

export function catalogSummary(record: CatalogRecord): string {
  return `${record.sourcePlatform} · ${record.clipCount} 个片段 · ${record.fileName}`;
}

export function clipDisplayTitle(clip: ClipRecord): string {
  if ((clip.caption ?? '').trim().length > 0) {
    return clip.caption;
  }
  if ((clip.mediaKey ?? '').length > 0) {
    return clip.mediaKey;
  }
  return clip.itemKey;
}

export function clipResolutionLabel(clip: ClipRecord): string {
  if (clip.width > 0 && clip.height > 0) {
    return `${clip.width}×${clip.height}`;
  }
  return '';
}

export function isClipPlayable(clip: ClipRecord): boolean {
  const lower = (clip.mp4Url ?? '').toLowerCase();
  const type = (clip.mediaType ?? '').toLowerCase();
  return lower.startsWith('http://') || lower.startsWith('https://') || type === 'telegram' || type === 'pikpak';
}

export function inferSourcePlatform(document: CatalogDocument): string {
  const declared = (document.meta.source ?? '').trim();
  if (declared.length > 0) {
    return declared;
  }
  let hasTelegram = false;
  let hasPikPak = false;
  let isX = false;
  for (const post of document.posts) {
    if ((post.url ?? '').toLowerCase().includes('x.com/') || (post.url ?? '').toLowerCase().includes('twitter.com/')) {
      isX = true;
    }
    for (const video of post.videos) {
      const mediaType = (video.media_type ?? '').toLowerCase();
      if (mediaType === 'telegram') {
        hasTelegram = true;
      }
      if (mediaType === 'pikpak') {
        hasPikPak = true;
      }
      const mp4 = (video.best_mp4_url ?? '').toLowerCase();
      if (mp4.includes('x.com/') || mp4.includes('twitter.com/')) {
        isX = true;
      }
    }
  }
  if (hasTelegram) {
    return 'telegram';
  }
  if (hasPikPak) {
    return 'pikpak';
  }
  return isX ? 'x' : 'imported';
}

export function collectAccounts(document: CatalogDocument): string {
  const accounts: string[] = [];
  const seen = new Set<string>();
  const addRaw = (raw: string): void => {
    const name = (raw ?? '').trim();
    if (name.length === 0) {
      return;
    }
    const parts = name.split(/[,; \n\r，]+/);
    for (const part of parts) {
      let cleaned = part.trim();
      while (cleaned.startsWith('@')) {
        cleaned = cleaned.substring(1).trim();
      }
      if (cleaned.length === 0) {
        continue;
      }
      const key = cleaned.toLowerCase();
      if (!seen.has(key)) {
        seen.add(key);
        accounts.push(cleaned);
      }
    }
  };
  addRaw(document.meta.account ?? '');
  if (document.meta.accounts !== undefined && document.meta.accounts !== null) {
    for (const account of document.meta.accounts) {
      addRaw(account);
    }
  }
  for (const post of document.posts) {
    addRaw(post.account ?? '');
  }
  return accounts.slice(0, 64).join(',');
}

export function findCoverUrl(document: CatalogDocument): string {
  for (const post of document.posts) {
    for (const video of post.videos) {
      const preview = (video.preview_image_url ?? '').trim();
      if (preview.length > 0) {
        return preview;
      }
    }
  }
  return '';
}

export function buildCatalogRecord(
  parse: CatalogParseResult,
  id: string,
  fileName: string,
  storedPath: string,
  importedAt: number
): CatalogRecord {
  const document = parse.catalog;
  const metaName = (document.meta.name ?? '').trim();
  const trimmedFileName = fileName.trim();
  let name = '';
  if (metaName.length > 0) {
    name = metaName;
  } else if (trimmedFileName.length === 0) {
    name = '未命名目录';
  } else {
    const dot = trimmedFileName.lastIndexOf('.');
    name = dot > 0 ? trimmedFileName.substring(0, dot) : trimmedFileName;
  }
  const record: CatalogRecord = {
    id: id,
    name: name,
    sourceKind: 'imported',
    fileName: trimmedFileName.length === 0 ? `${id}.json` : fileName,
    storedPath: storedPath,
    importedAt: importedAt,
    clipCount: parse.clipCount,
    playableCount: parse.playableCount,
    customName: '',
    sourcePlatform: inferSourcePlatform(document),
    sourceAccounts: collectAccounts(document),
    refreshedAt: 0,
    coverUrl: findCoverUrl(document),
    listOrder: 0
  };
  return record;
}

export function toClipRecord(catalogId: string, clip: FeedClip): ClipRecord {
  const variants = clip.variants !== undefined && clip.variants !== null ? clip.variants : [];
  let variantsJson = '[]';
  if (variants.length > 0) {
    variantsJson = JSON.stringify(variants);
  }
  const record: ClipRecord = {
    catalogId: catalogId,
    itemKey: clip.itemKey ?? '',
    postId: clip.postId ?? '',
    mediaKey: clip.mediaKey ?? '',
    account: clip.account ?? '',
    postUrl: clip.postUrl ?? '',
    caption: clip.caption ?? '',
    createdAtShanghai: clip.createdAtShanghai ?? '',
    createdAtEpochMs: clip.createdAtEpochMs ?? 0,
    possiblySensitive: clip.possiblySensitive ?? false,
    mediaType: clip.mediaType ?? '',
    durationMs: clip.durationMs ?? 0,
    durationLabel: clip.durationLabel ?? '',
    width: clip.width ?? 0,
    height: clip.height ?? 0,
    previewImageUrl: clip.previewImageUrl ?? '',
    mp4Url: clip.mp4Url ?? '',
    bitRate: clip.bitRate ?? 0,
    sortIndex: clip.sortIndex ?? 0,
    variantsJson: variantsJson
  };
  return record;
}

export function toFavorite(clip: ClipRecord, createdAtEpochSeconds?: number): FavoriteRecord {
  const siteKey = (clip.catalogId ?? '').trim().length === 0 ? 'local' : clip.catalogId;
  const dramaId = (clip.itemKey ?? '').trim().length === 0 ? clip.mediaKey : clip.itemKey;
  const record: FavoriteRecord = {
    siteKey: siteKey,
    dramaId: dramaId,
    title: clipDisplayTitle(clip),
    coverUrl: clip.previewImageUrl ?? '',
    rating: '',
    categoryTag: clip.mediaType ?? '',
    totalEpisodes: 1,
    finished: 0,
    stream: clip.mp4Url ?? '',
    createdAt: createdAtEpochSeconds !== undefined ? createdAtEpochSeconds : nowEpochSeconds()
  };
  return record;
}

export function toHistoryFromClip(
  clip: ClipRecord,
  positionMs: number,
  durationMs: number,
  finished: boolean,
  watchedAtEpochSeconds?: number
): HistoryRecord {
  const siteKey = (clip.catalogId ?? '').trim().length === 0 ? 'local' : clip.catalogId;
  const dramaId = (clip.itemKey ?? '').trim().length === 0 ? clip.mediaKey : clip.itemKey;
  const record: HistoryRecord = {
    siteKey: siteKey,
    dramaId: dramaId,
    title: clipDisplayTitle(clip),
    coverUrl: clip.previewImageUrl ?? '',
    episodeIndex: 0,
    episodeTitle: clip.durationLabel ?? '',
    lineIndex: 0,
    lineName: '',
    totalEpisodes: 1,
    positionMs: Math.max(0, positionMs),
    durationMs: Math.max(0, durationMs),
    lastWatchedAt: watchedAtEpochSeconds !== undefined ? watchedAtEpochSeconds : nowEpochSeconds(),
    stream: clip.mp4Url ?? '',
    score: '',
    categoryTag: clip.mediaType ?? '',
    finished: finished ? 1 : 0
  };
  return record;
}

export function toHistoryFromRequest(
  request: PlayRequest,
  positionMs: number,
  durationMs: number,
  finished: boolean,
  watchedAtEpochSeconds?: number
): HistoryRecord {
  const catalogId = (request.catalogId ?? '').trim();
  const siteKey = catalogId.length === 0 ? 'local' : catalogId;
  const itemKey = request.itemKey ?? request.url;
  const dramaId = itemKey.length === 0 ? request.url : itemKey;
  let title = (request.title ?? '').trim();
  if (title.length === 0) {
    title = (request.itemKey ?? '').length === 0 ? '未命名视频' : (request.itemKey ?? '未命名视频');
  }
  const record: HistoryRecord = {
    siteKey: siteKey,
    dramaId: dramaId,
    title: title,
    coverUrl: request.previewImageUrl ?? '',
    episodeIndex: 0,
    episodeTitle: request.subtitle ?? '',
    lineIndex: 0,
    lineName: '',
    totalEpisodes: 1,
    positionMs: Math.max(0, positionMs),
    durationMs: Math.max(0, durationMs),
    lastWatchedAt: watchedAtEpochSeconds !== undefined ? watchedAtEpochSeconds : nowEpochSeconds(),
    stream: request.url ?? '',
    score: '',
    categoryTag: request.mediaType ?? '',
    finished: finished ? 1 : 0
  };
  return record;
}

function catalogContains(value: string | undefined, search: string): boolean {
  if (value === undefined || value.length === 0) {
    return false;
  }
  return value.toLowerCase().includes(search.toLowerCase());
}

export function matchesFilter(clip: ClipRecord, mode: string): boolean {
  if (mode === FILTER_PLAYABLE) {
    return isClipPlayable(clip);
  }
  if (mode === FILTER_VIDEO) {
    const lower = (clip.mp4Url ?? '').toLowerCase();
    return (clip.mediaType ?? '').toLowerCase() === 'video' || lower.startsWith('http://') || lower.startsWith('https://');
  }
  if (mode === FILTER_PIKPAK) {
    return (clip.mediaType ?? '').toLowerCase() === 'pikpak';
  }
  if (mode === FILTER_TELEGRAM) {
    return (clip.mediaType ?? '').toLowerCase() === 'telegram';
  }
  return true;
}

export function matchesSearch(clip: ClipRecord, search: string): boolean {
  return catalogContains(clip.caption, search)
    || catalogContains(clip.account, search)
    || catalogContains(clip.postId, search)
    || catalogContains(clip.mediaKey, search)
    || catalogContains(clip.createdAtShanghai, search);
}

export function filterClips(clips: ClipRecord[], searchText: string, filterMode: string): ClipRecord[] {
  const search = (searchText ?? '').trim();
  const mode = (filterMode ?? '').trim().length === 0 ? FILTER_ALL : filterMode;
  const result: ClipRecord[] = [];
  for (const clip of clips) {
    if (!matchesFilter(clip, mode)) {
      continue;
    }
    if (search.length > 0 && !matchesSearch(clip, search)) {
      continue;
    }
    result.push(clip);
  }
  return result;
}

export function filterAndGroupClips(
  clips: ClipRecord[],
  searchText: string,
  filterMode: string,
  groupBy: string
): ClipGroup[] {
  const filtered = filterClips(clips, searchText, filterMode);
  const rawMode = (groupBy ?? '').trim();
  const mode = rawMode.length === 0 ? GROUP_NONE : rawMode;
  const keyOf = (clip: ClipRecord): string => {
    if (mode === GROUP_ACCOUNT) {
      let account = (clip.account ?? '').trim();
      while (account.startsWith('@')) {
        account = account.substring(1);
      }
      return account.toLowerCase();
    }
    if (mode === GROUP_MEDIA_TYPE) {
      const value = (clip.mediaType ?? '').trim();
      return value.length === 0 ? 'unknown' : value.toLowerCase();
    }
    if (mode === GROUP_DATE) {
      const text = (clip.createdAtShanghai ?? '').trim();
      return text.length >= 10 ? text.substring(0, 10) : text;
    }
    return 'all';
  };
  const titleOf = (key: string): string => {
    if (mode === GROUP_ACCOUNT) {
      return key.length === 0 ? '未知账号' : `@${key}`;
    }
    if (mode === GROUP_MEDIA_TYPE) {
      if (key === 'video') {
        return '视频';
      }
      if (key === 'pikpak') {
        return 'PikPak';
      }
      if (key === 'telegram') {
        return 'Telegram';
      }
      if (key === 'unknown') {
        return '未知类型';
      }
      return key;
    }
    if (mode === GROUP_DATE) {
      return key.length === 0 ? '未知日期' : key;
    }
    return '全部片段';
  };
  const groups: ClipGroup[] = [];
  const index = new Map<string, number>();
  for (const clip of filtered) {
    const key = keyOf(clip);
    const existing = index.get(key);
    if (existing !== undefined) {
      groups[existing].items.push(clip);
    } else {
      index.set(key, groups.length);
      const group: ClipGroup = { key: key, title: titleOf(key), items: [clip] };
      groups.push(group);
    }
  }
  return groups;
}

// ── 纯 TS SHA-256（目录 ID 与宿主机测试共用） ─────────────

const SHA256_K: number[] = [
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
];

function utf8Bytes(text: string): number[] {
  const bytes: number[] = [];
  for (let i = 0; i < text.length; i++) {
    let code = text.charCodeAt(i);
    if (code >= 0xd800 && code <= 0xdbff && i + 1 < text.length) {
      const next = text.charCodeAt(i + 1);
      if (next >= 0xdc00 && next <= 0xdfff) {
        code = 0x10000 + ((code - 0xd800) << 10) + (next - 0xdc00);
        i++;
      }
    }
    if (code < 0x80) {
      bytes.push(code);
    } else if (code < 0x800) {
      bytes.push(0xc0 | (code >> 6));
      bytes.push(0x80 | (code & 0x3f));
    } else if (code < 0x10000) {
      bytes.push(0xe0 | (code >> 12));
      bytes.push(0x80 | ((code >> 6) & 0x3f));
      bytes.push(0x80 | (code & 0x3f));
    } else {
      bytes.push(0xf0 | (code >> 18));
      bytes.push(0x80 | ((code >> 12) & 0x3f));
      bytes.push(0x80 | ((code >> 6) & 0x3f));
      bytes.push(0x80 | (code & 0x3f));
    }
  }
  return bytes;
}

export function encodeUtf8(text: string): Uint8Array {
  const raw = utf8Bytes(text);
  const out = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) {
    out[i] = raw[i];
  }
  return out;
}

export function decodeUtf8(bytes: Uint8Array): string {
  let out = '';
  let index = 0;
  while (index < bytes.length) {
    const first = bytes[index];
    if (first < 0x80) {
      out += String.fromCharCode(first);
      index += 1;
    } else if ((first & 0xe0) === 0xc0 && index + 1 < bytes.length) {
      const second = bytes[index + 1];
      const code = ((first & 0x1f) << 6) | (second & 0x3f);
      out += String.fromCharCode(code);
      index += 2;
    } else if ((first & 0xf0) === 0xe0 && index + 2 < bytes.length) {
      const second = bytes[index + 1];
      const third = bytes[index + 2];
      const code = ((first & 0x0f) << 12) | ((second & 0x3f) << 6) | (third & 0x3f);
      out += String.fromCharCode(code);
      index += 3;
    } else if ((first & 0xf8) === 0xf0 && index + 3 < bytes.length) {
      const second = bytes[index + 1];
      const third = bytes[index + 2];
      const fourth = bytes[index + 3];
      const code = ((first & 0x07) << 18) | ((second & 0x3f) << 12) | ((third & 0x3f) << 6) | (fourth & 0x3f);
      const adjusted = code - 0x10000;
      out += String.fromCharCode(0xd800 + (adjusted >> 10), 0xdc00 + (adjusted & 0x3ff));
      index += 4;
    } else {
      out += '\ufffd';
      index += 1;
    }
  }
  return out;
}

function rotr(value: number, bits: number): number {
  return ((value >>> bits) | (value << (32 - bits))) >>> 0;
}

export function sha256Hex(text: string): string {
  const data = utf8Bytes(text);
  const bitLength = data.length * 8;
  const padded: number[] = [];
  for (const byte of data) {
    padded.push(byte);
  }
  padded.push(0x80);
  while (padded.length % 64 !== 56) {
    padded.push(0);
  }
  const high = Math.floor(bitLength / 0x100000000) >>> 0;
  const low = bitLength >>> 0;
  padded.push((high >>> 24) & 0xff, (high >>> 16) & 0xff, (high >>> 8) & 0xff, high & 0xff);
  padded.push((low >>> 24) & 0xff, (low >>> 16) & 0xff, (low >>> 8) & 0xff, low & 0xff);

  let h0 = 0x6a09e667;
  let h1 = 0xbb67ae85;
  let h2 = 0x3c6ef372;
  let h3 = 0xa54ff53a;
  let h4 = 0x510e527f;
  let h5 = 0x9b05688c;
  let h6 = 0x1f83d9ab;
  let h7 = 0x5be0cd19;

  for (let offset = 0; offset < padded.length; offset += 64) {
    const w: number[] = [];
    for (let i = 0; i < 16; i++) {
      const base = offset + i * 4;
      w.push(((padded[base] << 24) | (padded[base + 1] << 16) | (padded[base + 2] << 8) | padded[base + 3]) >>> 0);
    }
    for (let i = 16; i < 64; i++) {
      const s0 = (rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >>> 3)) >>> 0;
      const s1 = (rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >>> 10)) >>> 0;
      w.push((w[i - 16] + s0 + w[i - 7] + s1) >>> 0);
    }
    let a = h0;
    let b = h1;
    let c = h2;
    let d = h3;
    let e = h4;
    let f = h5;
    let g = h6;
    let h = h7;
    for (let i = 0; i < 64; i++) {
      const s1 = (rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)) >>> 0;
      const ch = ((e & f) ^ ((~e) & g)) >>> 0;
      const temp1 = (h + s1 + ch + SHA256_K[i] + w[i]) >>> 0;
      const s0 = (rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)) >>> 0;
      const maj = ((a & b) ^ (a & c) ^ (b & c)) >>> 0;
      const temp2 = (s0 + maj) >>> 0;
      h = g;
      g = f;
      f = e;
      e = (d + temp1) >>> 0;
      d = c;
      c = b;
      b = a;
      a = (temp1 + temp2) >>> 0;
    }
    h0 = (h0 + a) >>> 0;
    h1 = (h1 + b) >>> 0;
    h2 = (h2 + c) >>> 0;
    h3 = (h3 + d) >>> 0;
    h4 = (h4 + e) >>> 0;
    h5 = (h5 + f) >>> 0;
    h6 = (h6 + g) >>> 0;
    h7 = (h7 + h) >>> 0;
  }

  const parts: number[] = [h0, h1, h2, h3, h4, h5, h6, h7];
  let hex = '';
  for (const part of parts) {
    let chunk = (part >>> 0).toString(16);
    while (chunk.length < 8) {
      chunk = `0${chunk}`;
    }
    hex += chunk;
  }
  return hex;
}

export function computeCatalogId(canonicalJson: string): string {
  return `cat-${sha256Hex(canonicalJson).substring(0, 16)}`;
}

// ── X Cookie / 采集结果摘要 ─────────────────────────────

export interface XCookieParseResult {
  success: boolean;
  authToken: string;
  ct0: string;
  error?: string;
}

interface CookieJsonShape {
  auth_token?: string;
  authToken?: string;
  ct0?: string;
}

export function isValidHeaderValue(value?: string | null): boolean {
  if (value === undefined || value === null) {
    return false;
  }
  const trimmed = value.trim();
  if (trimmed.length === 0) {
    return false;
  }
  return !trimmed.includes('\r') && !trimmed.includes('\n') && !trimmed.includes(';');
}

export function parseXCookie(pasted?: string | null): XCookieParseResult {
  const raw = (pasted ?? '').trim();
  if (raw.length === 0) {
    const empty: XCookieParseResult = {
      success: false,
      authToken: '',
      ct0: '',
      error: '请粘贴包含 auth_token 和 ct0 的 Cookie。'
    };
    return empty;
  }
  let authToken = '';
  let ct0 = '';
  if (raw.startsWith('{')) {
    try {
      const parsed = JSON.parse(raw) as CookieJsonShape;
      authToken = (parsed.auth_token ?? parsed.authToken ?? '').trim();
      ct0 = (parsed.ct0 ?? '').trim();
    } catch (error) {
      const invalid: XCookieParseResult = {
        success: false,
        authToken: '',
        ct0: '',
        error: 'JSON 格式的 Cookie 无法解析。'
      };
      return invalid;
    }
  } else {
    const segments = raw.split(/[;\n\r&]+/);
    for (const segmentRaw of segments) {
      const segment = segmentRaw.trim();
      if (segment.length === 0) {
        continue;
      }
      const equalsIndex = segment.indexOf('=');
      if (equalsIndex <= 0 || equalsIndex >= segment.length - 1) {
        continue;
      }
      const keyRaw = segment.substring(0, equalsIndex).trim().toLowerCase();
      let value = segment.substring(equalsIndex + 1).trim();
      while (value.startsWith('"') || value.endsWith('"')) {
        if (value.startsWith('"')) {
          value = value.substring(1);
        }
        if (value.endsWith('"')) {
          value = value.substring(0, value.length - 1);
        }
      }
      value = value.trim();
      if (value.length === 0) {
        continue;
      }
      if (keyRaw === 'auth_token' || keyRaw === 'authtoken') {
        authToken = value;
      } else if (keyRaw === 'ct0') {
        ct0 = value;
      }
    }
  }
  if (authToken.length === 0 || ct0.length === 0) {
    const missing: XCookieParseResult = {
      success: false,
      authToken: authToken,
      ct0: ct0,
      error: 'Cookie 里缺少 auth_token 或 ct0。'
    };
    return missing;
  }
  if (!isValidHeaderValue(authToken) || !isValidHeaderValue(ct0)) {
    const invalidHeader: XCookieParseResult = {
      success: false,
      authToken: '',
      ct0: '',
      error: 'Cookie 值里不能包含换行或分号。'
    };
    return invalidHeader;
  }
  const ok: XCookieParseResult = { success: true, authToken: authToken, ct0: ct0 };
  return ok;
}

export function buildXCollectSummary(result: XCollectResult): string {
  const lines: string[] = [];
  lines.push(`账号：@${result.account}（${result.kept} 条保留，完整=${result.complete ? '是' : '否'}）`);
  lines.push(`跳过：转帖 ${result.skippedRetweets}，回复 ${result.skippedReplies}，无视频 ${result.skippedNoVideo}，非原创 ${result.skippedForeign}，安全过滤 ${result.skippedSafety}`);
  if (result.safetyIds.length > 0) {
    lines.push(`安全过滤帖子 id：${result.safetyIds.slice(0, 20).join(', ')}`);
  }
  for (const warning of result.warnings) {
    lines.push(`提示：${warning}`);
  }
  return lines.join('\n');
}

// ── 媒体地址嗅探 ────────────────────────────────────────

const MEDIA_EXTENSIONS: string[] = ['.mp4', '.m3u8', '.mpd', '.webm', '.mov', '.mkv', '.ts', '.flv'];

export function isLikelyMediaUrl(url?: string | null, contentType?: string | null): boolean {
  const type = (contentType ?? '').trim().toLowerCase();
  if (type.length > 0) {
    if (type.includes('video/') || type.includes('mpegurl') || type.includes('dash+xml') || type.includes('octet-stream')) {
      return true;
    }
  }
  const raw = (url ?? '').trim();
  if (raw.length === 0) {
    return false;
  }
  let lower = raw.toLowerCase();
  const hashIndex = lower.indexOf('#');
  if (hashIndex >= 0) {
    lower = lower.substring(0, hashIndex);
  }
  const queryIndex = lower.indexOf('?');
  if (queryIndex >= 0) {
    lower = lower.substring(0, queryIndex);
  }
  if (!lower.startsWith('http://') && !lower.startsWith('https://')) {
    return false;
  }
  for (const ext of MEDIA_EXTENSIONS) {
    if (lower.endsWith(ext)) {
      return true;
    }
  }
  return false;
}

// ── 插件结果解析 ────────────────────────────────────────

export function parsePluginPage(value: Object | null | undefined, fallbackPage: number): PluginPageResult {
  let page = fallbackPage;
  let hasNext = false;
  let rawItems: PluginItemRaw[] | undefined = undefined;
  if (value !== null && value !== undefined) {
    if (Array.isArray(value)) {
      rawItems = value as PluginItemRaw[];
    } else {
      const object = value as PluginPageObject;
      if (object.items !== undefined && object.items !== null) {
        rawItems = object.items;
      } else if (object.list !== undefined && object.list !== null) {
        rawItems = object.list;
      } else if (object.data !== undefined && object.data !== null) {
        rawItems = object.data;
      }
      if (typeof object.page === 'number') {
        page = object.page;
      }
      if (typeof object.hasNext === 'boolean') {
        hasNext = object.hasNext;
      }
    }
  }
  const items: PluginItem[] = [];
  if (rawItems !== undefined) {
    for (const raw of rawItems) {
      const id = raw.id ?? raw.slug ?? '';
      const title = raw.title ?? raw.name ?? '';
      const cover = raw.cover ?? raw.image ?? raw.thumbnail ?? '';
      const description = raw.description ?? raw.desc ?? '';
      const url = raw.url ?? '';
      if (id.trim().length === 0 && title.trim().length === 0) {
        continue;
      }
      const item: PluginItem = {
        id: id,
        title: title,
        cover: cover,
        description: description,
        url: url
      };
      items.push(item);
    }
  }
  const result: PluginPageResult = { items: items, page: page, hasNext: hasNext };
  return result;
}

export function parsePluginDetail(value: Object | null | undefined): PluginDetail {
  if (value === null || value === undefined || Array.isArray(value)) {
    const empty: PluginDetail = { id: '', title: '', cover: '', description: '', tags: [], chapters: [] };
    return empty;
  }
  const raw = value as PluginDetailRaw;
  const tags: string[] = [];
  if (raw.tags !== undefined && raw.tags !== null) {
    for (const tag of raw.tags) {
      if (typeof tag === 'string' && tag.trim().length > 0) {
        tags.push(tag);
      }
    }
  }
  const chapters: PluginChapter[] = [];
  if (raw.chapters !== undefined && raw.chapters !== null) {
    for (const chapter of raw.chapters) {
      const item: PluginChapter = {
        id: chapter.id ?? '',
        title: chapter.title ?? '',
        url: chapter.url ?? ''
      };
      chapters.push(item);
    }
  }
  const detail: PluginDetail = {
    id: raw.id ?? '',
    title: raw.title ?? raw.name ?? '',
    cover: raw.cover ?? '',
    description: raw.description ?? raw.summary ?? '',
    tags: tags,
    chapters: chapters
  };
  return detail;
}

export function pluginManifestSummary(manifest: PluginManifest): string {
  let feedText = '无';
  if (manifest.feeds !== undefined && manifest.feeds !== null && manifest.feeds.length > 0) {
    const labels: string[] = [];
    for (const feed of manifest.feeds) {
      const label = (feed.label ?? '').trim();
      labels.push(label.length === 0 ? feed.key : `${feed.label}(${feed.key})`);
    }
    feedText = labels.join('、');
  }
  return `${manifest.name} v${manifest.version}（key=${manifest.key}，类型=${manifest.type}）\n${manifest.description}\n首页：${manifest.homepage}\n列表：${feedText}`;
}

export function pluginDetailSummary(detail: PluginDetail): string {
  const tagText = detail.tags.length === 0 ? '无' : detail.tags.join('、');
  return `标题：${detail.title}\n编号：${detail.id}\n简介：${detail.description}\n标签：${tagText}\n章节数：${detail.chapters.length}`;
}

export function pluginVideoLabel(video: PluginVideo): string {
  const trimmedLabel = (video.label ?? '').trim();
  let base = '视频';
  if (trimmedLabel.length > 0) {
    base = trimmedLabel;
  } else if (video.quality !== undefined && video.quality !== null) {
    base = `${video.quality}P`;
  }
  const formatPart = (video.format ?? '').trim().length === 0 ? '' : ` · ${video.format}`;
  const preferredPart = video.preferred ? ' · 推荐' : '';
  return `${base}${formatPart}${preferredPart}`;
}

// ── 播放地址解析 ────────────────────────────────────────

export function resolveStreamUrl(clip: ClipRecord): string {
  const raw = clip.mp4Url ?? '';
  const lower = raw.toLowerCase();
  if (lower.startsWith('http://') || lower.startsWith('https://') || lower.startsWith('holyvideo-pp://')
    || lower.startsWith('holyvideo-tg://') || lower.startsWith('file://')) {
    return raw;
  }
  const variantsText = (clip.variantsJson ?? '').trim();
  if (variantsText.length > 0) {
    try {
      const variants = JSON.parse(variantsText) as SourceVariant[];
      for (const variant of variants) {
        const value = (variant.url ?? '').toLowerCase();
        if ((value.startsWith('http://') || value.startsWith('https://') || value.startsWith('holyvideo-pp://'))
          && (variant.url ?? '').length > 0) {
          return variant.url;
        }
      }
    } catch (error) {
      // variantsJson 非法时继续走 mediaKey 兜底。
    }
  }
  if ((clip.mediaType ?? '').toLowerCase() === 'pikpak' && (clip.mediaKey ?? '').startsWith('pp1.')) {
    const parts = clip.mediaKey.split('.');
    if (parts.length === 5) {
      const media = parts[3];
      return `holyvideo-pp://${parts[1]}/${parts[2]}/${media}`;
    }
  }
  return '';
}

export function buildPlayRequest(
  clip: ClipRecord,
  catalog?: CatalogRecord | null,
  startPositionMs?: number
): PlayRequest {
  const parts: string[] = [];
  if (catalog !== undefined && catalog !== null) {
    const title = catalogDisplayTitle(catalog).trim();
    if (title.length > 0) {
      parts.push(title);
    }
  }
  if ((clip.account ?? '').length > 0) {
    parts.push(clip.account);
  }
  if ((clip.durationLabel ?? '').length > 0) {
    parts.push(clip.durationLabel);
  }
  const resolution = clipResolutionLabel(clip);
  if (resolution.length > 0) {
    parts.push(resolution);
  }
  const request: PlayRequest = {
    title: clipDisplayTitle(clip),
    subtitle: parts.join(' · '),
    url: resolveStreamUrl(clip),
    catalogId: clip.catalogId,
    itemKey: clip.itemKey,
    postId: clip.postId,
    account: clip.account,
    previewImageUrl: clip.previewImageUrl,
    postUrl: clip.postUrl,
    mediaType: clip.mediaType,
    startPositionMs: startPositionMs,
    startRate: 1.0
  };
  return request;
}

export function playRequestHasHistoryIdentity(request: PlayRequest): boolean {
  return (request.itemKey ?? '').trim().length > 0;
}

// ── PikPak 展示工具 ─────────────────────────────────────

export function formatByteSize(bytes: number): string {
  if (bytes < 1024) {
    return `${bytes} B`;
  }
  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`;
  }
  if (bytes < 1024 * 1024 * 1024) {
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  }
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}

export function pikPakNodeDisplayTitle(node: PikPakNode): string {
  return node.folder ? `[目录] ${node.name}` : node.name;
}

export function pikPakNodeDisplaySubtitle(node: PikPakNode): string {
  const parts: string[] = [];
  if (node.width > 0 && node.height > 0) {
    parts.push(`${node.width}×${node.height}`);
  }
  if (node.durationSec > 0) {
    parts.push(`${node.durationSec} 秒`);
  }
  if (node.size > 0) {
    parts.push(formatByteSize(node.size));
  }
  if ((node.extension ?? '').length > 0) {
    parts.push(node.extension);
  }
  return parts.join(' · ');
}

export function pikPakMediaDisplayTitle(media: PikPakMediaDetail): string {
  if ((media.resolutionName ?? '').trim().length > 0) {
    return media.resolutionName;
  }
  return (media.mediaName ?? '').trim().length === 0 ? media.mediaId : media.mediaName;
}

// ── Telegram 展示工具 ───────────────────────────────────

export function telegramAuthStages(): TelegramPhaseStage[] {
  return [
    { updateName: 'authorizationStateWaitTdlibParameters', phase: 'Connecting', description: '等待 TDLib 参数（连接中）' },
    { updateName: 'authorizationStateWaitPhoneNumber', phase: 'NeedPhone', description: '需要输入手机号' },
    { updateName: 'authorizationStateWaitCode', phase: 'NeedCode', description: '需要输入登录验证码' },
    { updateName: 'authorizationStateWaitEmailAddress', phase: 'NeedEmail', description: '需要输入邮箱地址' },
    { updateName: 'authorizationStateWaitEmailCode', phase: 'NeedEmailCode', description: '需要输入邮箱验证码' },
    { updateName: 'authorizationStateWaitPassword', phase: 'NeedPassword', description: '需要输入两步验证密码' },
    { updateName: 'authorizationStateWaitOtherDeviceConfirmation', phase: 'NeedOtherDevice', description: '需要其他设备确认登录' },
    { updateName: 'authorizationStateWaitRegistration', phase: 'NeedRegistration', description: '需要注册 Telegram 账号' },
    { updateName: 'authorizationStateWaitPremiumPurchase', phase: 'NeedPremium', description: '需要 Premium 订阅' },
    { updateName: 'authorizationStateReady', phase: 'Ready', description: '已登录就绪' },
    { updateName: 'authorizationStateLoggingOut', phase: 'LoggingOut', description: '正在退出登录' },
    { updateName: 'authorizationStateClosing', phase: 'LoggingOut', description: '正在关闭' },
    { updateName: 'authorizationStateClosed', phase: 'Closed', description: '已关闭' }
  ];
}

export function telegramPhaseDescribe(phase?: string | null): string {
  const value = (phase ?? '').trim();
  if (value.length === 0) {
    return '未知阶段';
  }
  const lower = value.toLowerCase();
  for (const stage of telegramAuthStages()) {
    if (stage.phase.toLowerCase() === lower) {
      return stage.description;
    }
  }
  if (value === 'NeedCredentials') {
    return '需要 API 凭据（api_id / api_hash）';
  }
  if (value === 'ParametersFailed') {
    return 'TDLib 参数初始化失败';
  }
  if (value === 'Unsupported') {
    return '不支持的状态';
  }
  return value;
}

export function telegramTargetSummary(target: TelegramTarget): string {
  if ((target.username ?? '').length > 0) {
    return `频道/用户：@${target.username}`;
  }
  if ((target.invite ?? '').length > 0) {
    return `邀请链接：${target.invite}（需要显式加入）`;
  }
  return `chatId：${target.chatId}`;
}

export function createDefaultPlayRequest(url: string, title: string, mediaType: string): PlayRequest {
  const request: PlayRequest = {
    title: title,
    subtitle: '',
    url: url,
    mediaType: mediaType,
    startRate: 1.0
  };
  return request;
}
