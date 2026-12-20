import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildCatalogRecord,
  buildPlayRequest,
  buildXCollectSummary,
  catalogDisplayTitle,
  catalogSummary,
  clipDisplayTitle,
  clipResolutionLabel,
  collectAccounts,
  computeCatalogId,
  decodeUtf8,
  encodeUtf8,
  errText,
  filterAndGroupClips,
  findCoverUrl,
  formatByteSize,
  formatClock,
  formatMilliseconds,
  inferSourcePlatform,
  isClipPlayable,
  isLikelyMediaUrl,
  matchesFilter,
  matchesSearch,
  normalizeTheme,
  parseNonNegativeInt,
  parsePluginDetail,
  parsePluginPage,
  parseSignedInt,
  parseXCookie,
  pikPakMediaDisplayTitle,
  pikPakNodeDisplaySubtitle,
  pikPakNodeDisplayTitle,
  pluginDetailSummary,
  pluginManifestSummary,
  pluginVideoLabel,
  resolveStreamUrl,
  sha256Hex,
  telegramAuthStages,
  telegramPhaseDescribe,
  telegramTargetSummary,
  toClipRecord,
  toFavorite,
  toHistoryFromClip,
  toHistoryFromRequest
} from '../../entry/src/main/ets/common/HvLogic.ts';

function makeClip(id, account, mediaType, mp4Url, caption, createdAt) {
  return {
    catalogId: 'cat-1',
    itemKey: id,
    postId: id,
    mediaKey: `m-${id}`,
    account,
    postUrl: `https://x.com/${account}/status/${id}`,
    caption,
    createdAtShanghai: createdAt,
    createdAtEpochMs: 1,
    possiblySensitive: false,
    mediaType,
    durationMs: 10000,
    durationLabel: '0:10',
    width: 1280,
    height: 720,
    previewImageUrl: '',
    mp4Url,
    bitRate: 1200000,
    sortIndex: 0,
    variantsJson: '[]'
  };
}

test('X Cookie 解析：分号、多行、JSON、引号与错误路径', () => {
  const plain = parseXCookie('auth_token=abc123; ct0=csrf456');
  assert.equal(plain.success, true);
  assert.equal(plain.authToken, 'abc123');
  assert.equal(plain.ct0, 'csrf456');

  const multiline = parseXCookie('foo=bar\nAUTH_TOKEN="quoted-token"\r\nct0=csrf-xyz&other=1');
  assert.equal(multiline.success, true);
  assert.equal(multiline.authToken, 'quoted-token');
  assert.equal(multiline.ct0, 'csrf-xyz');

  const json = parseXCookie('{"auth_token":"json-token","ct0":"json-ct0","extra":"ignored"}');
  assert.equal(json.success, true);
  assert.equal(json.authToken, 'json-token');
  assert.equal(json.ct0, 'json-ct0');

  const camelJson = parseXCookie('{"authToken":"camel-token","ct0":"camel-ct0"}');
  assert.equal(camelJson.success, true);
  assert.equal(camelJson.authToken, 'camel-token');

  assert.equal(parseXCookie('').success, false);
  assert.equal(parseXCookie('auth_token=only').success, false);
  assert.equal(parseXCookie('{bad json').success, false);
  const injected = parseXCookie('{"auth_token":"abc","ct0":"bad\\nvalue"}');
  assert.equal(injected.success, false);
  assert.match(injected.error, /换行|分号/);
});

test('纯 TS SHA-256 与目录 ID 计算正确', () => {
  assert.equal(sha256Hex('abc'), 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad');
  assert.equal(sha256Hex(''), 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855');
  assert.equal(sha256Hex('中文目录🙂').length, 64);
  const id1 = computeCatalogId('{"meta":{},"posts":[]}');
  const id2 = computeCatalogId('{"meta":{},"posts":[]}');
  assert.equal(id1, id2);
  assert.equal(id1, 'cat-a7d0a8f5eede978e');
  assert.equal(id1.length, 20);
  assert.equal(decodeUtf8(encodeUtf8('HolyVideo 中文🙂')), 'HolyVideo 中文🙂');
});

test('目录片段筛选、搜索与分组', () => {
  const clips = [
    makeClip('1', 'Alice', 'video', 'https://cdn/1.mp4', 'Hello World', '2026-02-01 10:00:00'),
    makeClip('2', 'Bob', 'pikpak', '', 'Second clip', '2026-02-02 11:00:00'),
    makeClip('3', 'Alice', 'telegram', '', 'Third hello', '2026-02-02 12:00:00'),
    makeClip('4', 'Carol', 'video', '', 'No url', '2026-02-03 09:00:00')
  ];

  const all = filterAndGroupClips(clips, '', 'all', 'none');
  assert.equal(all.length, 1);
  assert.equal(all[0].items.length, 4);
  assert.equal(all[0].title, '全部片段');

  const searched = filterAndGroupClips(clips, 'hello', 'all', 'none');
  assert.equal(searched[0].items.length, 2);

  assert.equal(filterAndGroupClips(clips, '', 'playable', 'none')[0].items.length, 3);
  assert.equal(filterAndGroupClips(clips, '', 'video', 'none')[0].items.length, 2);
  const pikpak = filterAndGroupClips(clips, '', 'pikpak', 'none');
  assert.equal(pikpak[0].items.length, 1);
  assert.equal(pikpak[0].items[0].itemKey, '2');
  assert.equal(filterAndGroupClips(clips, '', 'telegram', 'none')[0].items.length, 1);

  const byAccount = filterAndGroupClips(clips, '', 'all', 'account');
  assert.equal(byAccount.length, 3);
  const alice = byAccount.find((g) => g.title === '@alice');
  assert.equal(alice.items.length, 2);

  const byType = filterAndGroupClips(clips, '', 'all', 'mediaType');
  assert.ok(byType.some((g) => g.title === 'PikPak'));
  assert.ok(byType.some((g) => g.title === 'Telegram'));
  assert.ok(byType.some((g) => g.title === '视频'));

  const byDate = filterAndGroupClips(clips, '', 'all', 'date');
  assert.equal(byDate.length, 3);
  assert.equal(byDate.find((g) => g.title === '2026-02-02').items.length, 2);

  assert.equal(matchesFilter(clips[1], 'pikpak'), true);
  assert.equal(matchesFilter(clips[0], 'pikpak'), false);
  assert.equal(matchesSearch(clips[0], 'alice'), true);
  assert.equal(matchesSearch(clips[0], 'nope'), false);
  assert.equal(isClipPlayable(clips[0]), true);
  assert.equal(isClipPlayable(clips[2]), true);
  assert.equal(isClipPlayable(clips[3]), false);
});

test('目录映射、记录转换与播放地址解析', () => {
  const document = {
    meta: {
      name: '演示目录',
      account: '@DemoUser',
      accounts: ['DemoUser', 'Other'],
      source: '',
      folder_id: '',
      folder_path: '',
      note: '',
      collected_at_shanghai: ''
    },
    posts: [
      {
        account: 'DemoUser',
        id: '100',
        url: 'https://x.com/DemoUser/status/100',
        caption: 'caption',
        created_at_shanghai: '2026-02-01 12:00:00',
        possibly_sensitive: false,
        videos: [
          {
            media_key: 'm1',
            media_type: 'video',
            duration_ms: 15000,
            duration: '0:15',
            width: 1280,
            height: 720,
            preview_image_url: 'https://pbs.twimg.com/a.jpg',
            best_mp4_url: 'https://video.twimg.com/a.mp4',
            best_mp4_bit_rate: 1200000,
            variants: [
              {
                url: 'https://video.twimg.com/a.mp4',
                width: 1280,
                height: 720,
                bitRate: 1200000,
                contentType: 'video/mp4',
                label: '720p',
                original: true
              }
            ]
          }
        ]
      }
    ]
  };
  const parse = {
    catalog: document,
    canonicalJson: '{"meta":{},"posts":[]}\n',
    warnings: [],
    postCount: 1,
    videoCount: 1,
    clipCount: 1,
    playableCount: 1
  };

  assert.equal(inferSourcePlatform(document), 'x');
  assert.equal(collectAccounts(document), 'DemoUser,Other');
  assert.equal(findCoverUrl(document), 'https://pbs.twimg.com/a.jpg');

  const record = buildCatalogRecord(parse, 'cat-abc', 'demo.json', '/tmp/cat-abc.json', 123);
  assert.equal(record.name, '演示目录');
  assert.equal(record.sourcePlatform, 'x');
  assert.equal(record.sourceAccounts, 'DemoUser,Other');
  assert.equal(record.clipCount, 1);
  assert.equal(record.coverUrl, 'https://pbs.twimg.com/a.jpg');
  assert.equal(catalogDisplayTitle(record), '演示目录');
  assert.equal(catalogSummary(record), 'x · 1 个片段 · demo.json');

  const clip = {
    itemKey: '100#m1',
    postId: '100',
    mediaKey: 'm1',
    account: 'DemoUser',
    postUrl: 'https://x.com/DemoUser/status/100',
    caption: 'caption',
    createdAtShanghai: '2026-02-01 12:00:00',
    createdAtEpochMs: 1,
    possiblySensitive: false,
    mediaType: 'video',
    durationMs: 15000,
    durationLabel: '0:15',
    width: 1280,
    height: 720,
    previewImageUrl: 'https://pbs.twimg.com/a.jpg',
    mp4Url: 'https://video.twimg.com/a.mp4',
    bitRate: 1200000,
    variants: [
      {
        url: 'https://video.twimg.com/a.mp4',
        width: 1280,
        height: 720,
        bitRate: 1200000,
        contentType: 'video/mp4',
        label: '720p',
        original: true
      }
    ],
    sortIndex: 0
  };
  const clipRecord = toClipRecord('cat-abc', clip);
  assert.equal(clipRecord.itemKey, '100#m1');
  assert.equal(clipRecord.variantsJson.includes('video.twimg.com'), true);
  const decoded = JSON.parse(clipRecord.variantsJson);
  assert.equal(decoded[0].url, 'https://video.twimg.com/a.mp4');
  assert.equal(clipDisplayTitle(clipRecord), 'caption');
  assert.equal(clipResolutionLabel(clipRecord), '1280×720');

  const favorite = toFavorite(clipRecord, 500);
  assert.equal(favorite.siteKey, 'cat-abc');
  assert.equal(favorite.dramaId, '100#m1');
  assert.equal(favorite.title, 'caption');
  assert.equal(favorite.createdAt, 500);

  const history = toHistoryFromClip(clipRecord, 1500, 60000, true, 600);
  assert.equal(history.positionMs, 1500);
  assert.equal(history.durationMs, 60000);
  assert.equal(history.finished, 1);
  assert.equal(history.lastWatchedAt, 600);
  assert.equal(history.episodeTitle, '0:15');

  const requestHistory = toHistoryFromRequest(
    {
      title: '片',
      subtitle: '',
      url: 'https://cdn/v.mp4',
      catalogId: 'cat-1',
      itemKey: 'k1',
      mediaType: 'video',
      startRate: 1.0
    },
    2000,
    8000,
    false,
    700
  );
  assert.equal(requestHistory.siteKey, 'cat-1');
  assert.equal(requestHistory.dramaId, 'k1');
  assert.equal(requestHistory.positionMs, 2000);

  const pikpakClip = makeClip('pk', 'user', 'pikpak', '', 'pk', '2026-02-01 00:00:00');
  pikpakClip.mediaKey = 'pp1.GCID.FILE-1.-.FOLDER-9';
  assert.equal(resolveStreamUrl(pikpakClip), 'holyvideo-pp://GCID/FILE-1/-');

  const variantClip = makeClip('pv', 'user', 'pikpak', '', 'pv', '2026-02-01 00:00:00');
  variantClip.variantsJson = '[{"url":"holyvideo-pp://A/B/C","width":1280,"height":720,"bitRate":0}]';
  assert.equal(resolveStreamUrl(variantClip), 'holyvideo-pp://A/B/C');

  const telegramClip = makeClip('tg', 'user', 'telegram', '', 'tg', '2026-02-01 00:00:00');
  telegramClip.catalogId = 'cat-abc';
  const playRequest = buildPlayRequest(telegramClip, record);
  assert.equal(playRequest.url, '');
  assert.equal(playRequest.mediaType, 'telegram');
  assert.equal(playRequest.catalogId, 'cat-abc');
  assert.equal(playRequest.itemKey, 'tg');
  assert.equal(playRequest.subtitle.includes('演示目录'), true);
});

test('插件结果解析、媒体嗅探与视频标题', () => {
  const page = parsePluginPage(
    {
      items: [
        { id: 'w1', title: '作品一', cover: 'https://img/1.jpg', description: 'd' },
        { slug: 'w2', name: '作品二' }
      ],
      page: 2,
      hasNext: true
    },
    1
  );
  assert.equal(page.page, 2);
  assert.equal(page.hasNext, true);
  assert.equal(page.items.length, 2);
  assert.equal(page.items[0].id, 'w1');
  assert.equal(page.items[0].title, '作品一');
  assert.equal(page.items[1].id, 'w2');
  assert.equal(page.items[1].title, '作品二');

  const arrayPage = parsePluginPage([{ id: 'a', title: 'A' }, { id: '', title: '' }], 3);
  assert.equal(arrayPage.items.length, 1);
  assert.equal(arrayPage.page, 3);
  assert.equal(arrayPage.hasNext, false);

  const detail = parsePluginDetail({
    id: 'w1',
    title: '作品一',
    cover: 'https://img/c.jpg',
    description: 'desc',
    tags: ['标签A', '标签B'],
    chapters: [{ id: '1', title: '第 1 集', url: 'https://site/w1/episode-1' }]
  });
  assert.equal(detail.id, 'w1');
  assert.equal(detail.title, '作品一');
  assert.equal(detail.tags.length, 2);
  assert.equal(detail.chapters.length, 1);
  assert.equal(detail.chapters[0].id, '1');
  assert.equal(pluginDetailSummary(detail).includes('章节数：1'), true);

  assert.equal(pluginManifestSummary({
    key: 'Leehaven',
    name: 'Leehaven',
    version: '1.0.0',
    type: 'park',
    category: '',
    description: '示例',
    homepage: 'https://example.com',
    feeds: [{ key: 'home', label: '首页' }],
    defaultFeed: 'home'
  }).includes('首页(首页)'), false);
  assert.equal(pluginManifestSummary({
    key: 'Leehaven',
    name: 'Leehaven',
    version: '1.0.0',
    type: 'park',
    category: '',
    description: '示例',
    homepage: 'https://example.com',
    feeds: [{ key: 'home', label: '首页' }],
    defaultFeed: 'home'
  }).includes('首页(home)'), true);

  assert.equal(pluginVideoLabel({ url: 'https://a/b.mp4', label: '', quality: 1080, format: 'mp4', preferred: true }), '1080P · mp4 · 推荐');
  assert.equal(pluginVideoLabel({ url: '', label: '高清', quality: null, format: '', preferred: false }), '高清');

  assert.equal(isLikelyMediaUrl('https://cdn.example/a.mp4'), true);
  assert.equal(isLikelyMediaUrl('https://cdn.example/live/index.m3u8?token=1'), true);
  assert.equal(isLikelyMediaUrl('https://cdn.example/stream', 'video/mp4'), true);
  assert.equal(isLikelyMediaUrl('https://cdn.example/stream', 'application/vnd.apple.mpegurl'), true);
  assert.equal(isLikelyMediaUrl('https://cdn.example/page.html', 'text/html'), false);
  assert.equal(isLikelyMediaUrl('not a url'), false);
  assert.equal(isLikelyMediaUrl('ftp://cdn.example/a.mp4'), false);
});

test('工具函数、X 摘要、PikPak 与 Telegram 展示', () => {
  assert.equal(normalizeTheme('LIGHT'), 'light');
  assert.equal(normalizeTheme('dark'), 'dark');
  assert.equal(normalizeTheme('nonsense'), 'default');
  assert.equal(formatClock(0), '00:00');
  assert.equal(formatClock(65.9), '01:05');
  assert.equal(formatClock(3661), '01:01:01');
  assert.equal(formatMilliseconds(65000), '01:05');
  assert.equal(parseNonNegativeInt('42'), 42);
  assert.equal(parseNonNegativeInt('-1'), -1);
  assert.equal(parseNonNegativeInt('abc'), -1);
  assert.equal(parseSignedInt('-100'), -100);
  assert.equal(Number.isNaN(parseSignedInt('x')), true);

  assert.equal(errText({ code: 'VALIDATION', message: 'bad', status: 400 }), '[VALIDATION] bad（HTTP 400）');
  assert.equal(errText(null), '未知错误');

  const summary = buildXCollectSummary({
    account: 'DemoUser',
    ownerId: '1',
    json: '{}',
    markdown: '',
    kept: 3,
    skippedRetweets: 1,
    skippedReplies: 2,
    skippedNoVideo: 3,
    skippedForeign: 4,
    skippedSafety: 5,
    safetyIds: ['10', '11'],
    warnings: ['限流提示'],
    complete: true
  });
  assert.equal(summary.includes('@DemoUser（3 条保留，完整=是）'), true);
  assert.equal(summary.includes('安全过滤帖子 id：10, 11'), true);
  assert.equal(summary.includes('提示：限流提示'), true);

  assert.equal(formatByteSize(512), '512 B');
  assert.equal(formatByteSize(2048), '2.0 KB');
  assert.equal(formatByteSize(5 * 1024 * 1024), '5.0 MB');
  const node = {
    id: 'f1',
    name: 'video.mp4',
    folder: false,
    mime: 'video/mp4',
    extension: 'mp4',
    size: 2048,
    hash: '',
    thumbnail: '',
    durationSec: 12,
    width: 1920,
    height: 1080,
    variants: []
  };
  assert.equal(pikPakNodeDisplayTitle(node), 'video.mp4');
  assert.equal(pikPakNodeDisplayTitle({ ...node, folder: true }), '[目录] video.mp4');
  assert.equal(pikPakNodeDisplaySubtitle(node), '1920×1080 · 12 秒 · 2.0 KB · mp4');
  assert.equal(pikPakMediaDisplayTitle({
    mediaId: 'm1',
    mediaName: 'original',
    resolutionName: '',
    isOrigin: true,
    isDefault: true,
    url: null,
    video: null
  }), 'original');

  assert.equal(telegramAuthStages().length, 13);
  assert.equal(telegramPhaseDescribe('Ready'), '已登录就绪');
  assert.equal(telegramPhaseDescribe('NeedCredentials'), '需要 API 凭据（api_id / api_hash）');
  assert.equal(telegramTargetSummary({ username: 'chan', invite: '', chatId: 0, needsExplicitJoin: false }), '频道/用户：@chan');
  assert.equal(telegramTargetSummary({ username: '', invite: 'abc', chatId: 0, needsExplicitJoin: true }).includes('需要显式加入'), true);
  assert.equal(telegramTargetSummary({ username: '', invite: '', chatId: -100, needsExplicitJoin: false }), 'chatId：-100');
});
