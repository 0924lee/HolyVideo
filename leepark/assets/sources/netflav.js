/* Netflav：解析页面 __NEXT_DATA__ 与 api98（jsonpack）结果；播放走原站网页。 */
Park.register({
  i18n: {
    "zh-Hant": {
      "JAV 聚合站，支持热门、分类、搜索与原站网页播放": "JAV 聚合站，支援熱門、分類、搜尋與原站網頁播放",
      "有码": "有碼",
      "无码": "無碼",
      "中文字幕": "中文字幕",
      "Netflav 返回 HTTP {value0}": "Netflav 傳回 HTTP {value0}",
      "此影片暂无可用播放页": "此影片暫無可用播放頁",
    },
    "ja": {
      "JAV 聚合站，支持热门、分类、搜索与原站网页播放": "JAV アグリゲーター。人気・カテゴリ・検索と公式ウェブ再生に対応",
      "有码": "有修正",
      "无码": "無修正",
      "中文字幕": "中国語字幕",
      "Netflav 返回 HTTP {value0}": "Netflav が HTTP {value0} を返しました",
      "此影片暂无可用播放页": "この動画には利用可能な再生ページがありません",
    },
    "ko": {
      "JAV 聚合站，支持热门、分类、搜索与原站网页播放": "JAV 모음 사이트. 인기·분류·검색 및 원사이트 웹 재생 지원",
      "有码": "유수정",
      "无码": "무수정",
      "中文字幕": "중국어 자막",
      "Netflav 返回 HTTP {value0}": "Netflav가 HTTP {value0}을 반환했습니다",
      "此影片暂无可用播放页": "이 동영상에는 사용할 수 있는 재생 페이지가 없습니다",
    },
    "en": {
      "JAV 聚合站，支持热门、分类、搜索与原站网页播放": "JAV aggregator with popular feeds, categories, search and site web playback",
      "有码": "Censored",
      "无码": "Uncensored",
      "中文字幕": "Chinese subtitles",
      "Netflav 返回 HTTP {value0}": "Netflav returned HTTP {value0}",
      "此影片暂无可用播放页": "This video has no playable page",
    },
    "es": {
      "JAV 聚合站，支持热门、分类、搜索与原站网页播放": "Agregador JAV con populares, categorías, búsqueda y reproducción web del sitio",
      "有码": "Con censura",
      "无码": "Sin censura",
      "中文字幕": "Subtítulos en chino",
      "Netflav 返回 HTTP {value0}": "Netflav devolvió HTTP {value0}",
      "此影片暂无可用播放页": "Este video no tiene una página reproducible",
    },
    "ru": {
      "JAV 聚合站，支持热门、分类、搜索与原站网页播放": "JAV-агрегатор: популярное, категории, поиск и веб-плеер сайта",
      "有码": "С цензурой",
      "无码": "Без цензуры",
      "中文字幕": "Китайские субтитры",
      "Netflav 返回 HTTP {value0}": "Netflav вернул HTTP {value0}",
      "此影片暂无可用播放页": "У этого видео нет доступной страницы воспроизведения",
    },
    "ar": {
      "JAV 聚合站，支持热门、分类、搜索与原站网页播放": "مجمّع JAV مع القوائم الشائعة والتصنيفات والبحث وتشغيل ويب للموقع",
      "有码": "مع رقابة",
      "无码": "بدون رقابة",
      "中文字幕": "ترجمة صينية",
      "Netflav 返回 HTTP {value0}": "أعاد Netflav حالة HTTP {value0}",
      "此影片暂无可用播放页": "لا توجد صفحة تشغيل متاحة لهذا الفيديو",
    },
  },
  key: 'netflav',
  name: 'Netflav',
  version: '0.0.1',
  minAppVersion: '0.13.6',
  type: 'video',
  category: 'jav',
  color: '#6366F1',
  description: 'JAV 聚合站，支持热门、分类、搜索与原站网页播放',
  homepage: 'https://netflav.com',
  domains: ['netflav.com'],
  language: 'zh-Hant',
  network: {mode: 'browser', origin: 'https://netflav.com', vpnHint: true},
  imageHeaders: {Referer: 'https://netflav.com/'},
  linkPatterns: ['(?:www\\.)?netflav(?:\\d+)?\\.com/video\\?id=([A-Za-z0-9]{6,16})(?:[&#]|$)'],
  idPattern: '^[A-Za-z0-9]{6,16}$',
  idExample: 'BaEzl6WLHi',
  rankings: [
    {key: 'trending', label: '热门', category: 'jav', section: 'site', metric: '站内热门', feed: 'trending'},
  ],
  defaultFeed: 'trending',
  feeds: [
    {key: 'trending', label: '热门'},
    {key: 'censored', label: '有码'},
    {key: 'uncensored', label: '无码'},
    {key: 'chinese', label: '中文字幕'},
  ],
  searchHint: '搜索番号、作品名或演员',
  BASE: 'https://netflav.com',
  API: 'https://netflav.com/api98',

  validId(id) {
    const value = String(id || '');
    if (!/^[A-Za-z0-9]{6,16}$/.test(value)) throw Park.error('NOT_FOUND', '影片编号无效');
    return value;
  },

  identity(code, category = '') {
    const raw = String(code || '').trim();
    const match = /^(FC2[- ]?PPV[- ]?\d{2,12}|\d{0,4}[A-Za-z]{2,12}-\d{2,8}[A-Za-z]?)/i.exec(raw);
    const workCode = match
      ? match[1].replace(/^FC2[- ]?PPV[- ]?/i, 'FC2-PPV-').toUpperCase()
      : '';
    const editions = [];
    const text = `${raw} ${category}`;
    if (/無碼|无码|uncensored/i.test(text)) editions.push('无码');
    else if (/有碼|有码|censored/i.test(text)) editions.push('有码');
    if (/中文字幕|chinese/i.test(text)) editions.push('中文字幕');
    return {workCode, editions};
  },

  decodePacked(value) {
    if (typeof value !== 'string') return value;
    const packed = value.replace('$', '|');
    const parts = packed.split('^');
    if (parts.length < 4) throw Park.error('PARSE', '影片数据解码失败');
    const decodeStr = (s) => String(s).replace(/\+|%2B|%7C|%5E|%25/g, (ch) => ({
      '+': ' ', '%2B': '+', '%7C': '|', '%5E': '^', '%25': '%',
    })[ch]);
    const dict = [];
    if (parts[0]) for (const item of parts[0].split('|')) dict.push(decodeStr(item));
    if (parts[1]) for (const item of parts[1].split('|')) dict.push(parseInt(item, 36));
    if (parts[2]) for (const item of parts[2].split('|')) dict.push(parseFloat(item));
    const tokens = [];
    let buf = '';
    for (let i = 0; i < parts[3].length; i++) {
      const ch = parts[3].charAt(i);
      if (ch === '|' || ch === '$' || ch === '@' || ch === ']') {
        if (buf) { tokens.push(parseInt(buf, 36)); buf = ''; }
        if (ch !== '|') tokens.push(ch);
      } else buf += ch;
    }
    let pos = 0;
    const read = () => {
      const type = tokens[pos++];
      if (type === '@') {
        const arr = [];
        for (; pos < tokens.length; pos++) {
          const token = tokens[pos];
          if (token === ']') return arr;
          if (token === '@' || token === '$') arr.push(read());
          else if (token === -1) arr.push(true);
          else if (token === -2) arr.push(false);
          else if (token === -3) arr.push(null);
          else if (token === -5) arr.push(undefined);
          else if (token === -4) arr.push('');
          else arr.push(dict[token]);
        }
        return arr;
      }
      if (type === '$') {
        const obj = {};
        for (; pos < tokens.length; pos++) {
          let key = tokens[pos];
          if (key === ']') return obj;
          key = key === -4 ? '' : dict[key];
          const token = tokens[++pos];
          if (token === '@' || token === '$') obj[key] = read();
          else if (token === -1) obj[key] = true;
          else if (token === -2) obj[key] = false;
          else if (token === -3) obj[key] = null;
          else if (token === -5) obj[key] = undefined;
          else if (token === -4) obj[key] = '';
          else obj[key] = dict[token];
        }
        return obj;
      }
      throw Park.error('PARSE', '影片数据解码失败');
    };
    return read();
  },

  async api(path, params = {}) {
    const response = await this.http.get(this.API + path, {
      params,
      headers: {client: 'client', Accept: 'application/json, text/plain, */*', Referer: this.BASE + '/'},
    });
    if (response.status === 404) throw Park.error('NOT_FOUND', '影片不存在');
    if (!response.ok) {
      throw Park.error('HTTP', 'Netflav 返回 HTTP {value0}', {params: {value0: response.status}, status: response.status});
    }
    if (response.body.length > 4 * 1024 * 1024) throw Park.error('PARSE', '影片页面过大');
    let data;
    try { data = JSON.parse(response.body); } catch (_) {
      throw Park.error('PARSE', '影片数据解析失败');
    }
    if (typeof data?.result === 'string') data.result = this.decodePacked(data.result);
    return data;
  },

  async getPage(path, params = {}) {
    const response = await this.http.get(this.BASE + path, {
      params,
      headers: {Accept: 'text/html,application/xhtml+xml', Referer: this.BASE + '/'},
    });
    if (response.status === 404) throw Park.error('NOT_FOUND', '影片不存在');
    if (!response.ok) {
      throw Park.error('HTTP', 'Netflav 返回 HTTP {value0}', {params: {value0: response.status}, status: response.status});
    }
    if (!response.body || response.body.length < 64) throw Park.error('PARSE', '影片页面无效');
    if (response.body.length > 4 * 1024 * 1024) throw Park.error('PARSE', '影片页面过大');
    const match = /<script id="__NEXT_DATA__" type="application\/json">([\s\S]*?)<\/script>/.exec(response.body);
    if (!match) throw Park.error('PARSE', '影片页面解析失败');
    let data;
    try { data = JSON.parse(match[1]); } catch (_) {
      throw Park.error('PARSE', '影片页面解析失败');
    }
    return {html: response.body, data, state: data?.props?.initialState || {}};
  },

  coverOf(row) {
    for (const key of ['preview', 'preview_hp']) {
      const value = String(row?.[key] || '');
      if (/^https:\/\//i.test(value) && !value.startsWith('data:')) return value;
    }
    const template = String(row?.previewImagesUrl || '');
    const m = /^(https:\/\/.+?)~~(\d+)~~(\.jpg)$/i.exec(template);
    if (m) return m[1] + '1' + m[3];
    return '';
  },

  titleOf(row) {
    return String(row?.title || row?.title_zh || row?.title_en || row?.code || '').trim();
  },

  itemFrom(row) {
    const video = row?.video && typeof row.video === 'object' ? row.video : row;
    const id = String(video?.videoId || '');
    const title = this.titleOf(video);
    const cover = this.coverOf(video);
    if (!/^[A-Za-z0-9]{6,16}$/.test(id) || !title || !cover) return null;
    const category = String(video?.category || '');
    return {
      id,
      title,
      cover,
      coverAspect: 16 / 9,
      duration: String(video?.duration || ''),
      url: this.BASE + '/video?id=' + id,
      ...this.identity(video?.code || video?.uCode || title, category),
    };
  },

  pageResult(docs, page, pages) {
    const items = [];
    const seen = new Set();
    for (const row of docs || []) {
      const item = this.itemFrom(row);
      if (!item || seen.has(item.id)) continue;
      seen.add(item.id);
      items.push(item);
    }
    const totalPages = Math.max(1, Math.floor(Number(pages) || 1));
    const current = Math.max(1, Math.floor(Number(page) || 1));
    return {items, page: current, totalPages, hasNext: current < totalPages};
  },

  feedStateKey(key) {
    return ({trending: 'trending', censored: 'censored', uncensored: 'uncensored', chinese: 'chinese'})[key];
  },

  feedPath(key) {
    return ({trending: '/trending', censored: '/censored', uncensored: '/uncensored', chinese: '/chinese-sub'})[key];
  },

  async feed(key, req) {
    const path = this.feedPath(key);
    const stateKey = this.feedStateKey(key);
    if (!path || !stateKey) throw Park.error('CONFIG', '未知视频列表');
    const page = Math.max(1, Math.floor(Number(req.page) || 1));
    const {state} = await this.getPage(path, page > 1 ? {page} : {});
    const block = state[stateKey] || {};
    if (!Array.isArray(block.docs)) throw Park.error('PARSE', '视频列表解析失败');
    return this.pageResult(block.docs, block.page || page, block.pages || 1);
  },

  async search(req) {
    const keyword = String(req.keyword || '').trim();
    if (!keyword) return {items: [], page: 1, totalPages: 1, hasNext: false};
    if (keyword.length > 120) throw Park.error('CONFIG', '搜索关键词过长');
    const page = Math.max(1, Math.floor(Number(req.page) || 1));
    const data = await this.api('/video/advanceSearchVideo', {type: 'title', page, keyword});
    const result = data?.result || {};
    if (!Array.isArray(result.docs)) throw Park.error('PARSE', '搜索结果解析失败');
    return this.pageResult(result.docs, result.page || page, result.pages || 1);
  },

  localizedNames(values, prefix) {
    const names = [];
    const seen = new Set();
    for (const value of values || []) {
      const text = String(value || '');
      if (!text.startsWith(prefix)) continue;
      const name = text.slice(prefix.length).trim();
      if (!name || name.length > 80 || seen.has(name)) continue;
      seen.add(name);
      names.push(name);
    }
    if (names.length) return names;
    for (const value of values || []) {
      const name = String(value || '').trim();
      if (!name || name.includes(':') || name.length > 80 || seen.has(name)) continue;
      seen.add(name);
      names.push(name);
    }
    return names;
  },

  async retrieve(id) {
    id = this.validId(id);
    const data = await this.api('/video/v3/retrieveVideo/' + id);
    const video = data?.result;
    if (!video || typeof video !== 'object' || String(video.videoId || '') !== id) {
      throw Park.error('NOT_FOUND', '影片不存在');
    }
    return video;
  },

  async detail(id) {
    const video = await this.retrieve(id);
    const item = this.itemFrom(video);
    if (!item) throw Park.error('PARSE', '影片详情解析失败');
    const authors = this.localizedNames(video.actors, 'zh:');
    const tagNames = this.localizedNames(video.tags, 'zh:');
    const related = [];
    const seen = new Set([item.id]);
    for (const row of [...(video.related1 || []), ...(video.related2 || [])]) {
      const relatedItem = this.itemFrom(row);
      if (!relatedItem || seen.has(relatedItem.id)) continue;
      seen.add(relatedItem.id);
      related.push(relatedItem);
    }
    return {
      ...item,
      description: String(video.description || '').trim(),
      authors,
      tags: [
        ...(authors.length ? [{namespace: 'actor', label: '演员', tags: authors.map((name) => ({name, keyword: name}))}] : []),
        ...(tagNames.length ? [{namespace: 'tag', label: '标签', tags: tagNames.map((name) => ({name, keyword: name}))}] : []),
      ],
      related,
    };
  },

  async webVideo(id) {
    id = this.validId(id);
    let frameDomains = [];
    try {
      const video = await this.retrieve(id);
      const hosts = new Set();
      for (const value of [...(video.srcs || []), ...(video.otherSrcs || []), video.src, ...(video.uSrc || [])]) {
        if (typeof value !== 'string' || !/^https:\/\//i.test(value)) continue;
        try {
          const host = new URL(value).hostname.toLowerCase();
          if (host && host !== 'netflav.com' && !host.endsWith('.netflav.com')) hosts.add(host);
        } catch (_) {}
      }
      frameDomains = [...hosts].slice(0, 32);
    } catch (error) {
      if (error?.code && error.code !== 'PARSE' && error.code !== 'HTTP' && error.code !== 'NETWORK') throw error;
      this.log({code: error?.code || 'PARSE', host: 'netflav.com', transport: 'browser', reason: 'EMPTY_RESULT'});
    }
    return {
      url: this.BASE + '/video?id=' + id,
      navigationDomains: ['netflav.com'],
      frameDomains,
    };
  },
});
