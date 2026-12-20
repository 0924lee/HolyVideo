/* HolyVideo cross-platform Park runtime polyfills (clean-room implementation).
 * Provides URL/URLSearchParams, DOMParser + minimal DOM/CSS selectors,
 * btoa/atob, timers, and the Park.__native host bridge for rquickjs.
 */
(function (global) {
  'use strict';

  function __hvEnvelope(op, payload) {
    var raw;
    try {
      raw = global.__hvHost(String(op), JSON.stringify(payload === undefined ? {} : payload));
    } catch (error) {
      throw { code: 'NETWORK', message: String((error && error.message) || error) };
    }
    var env;
    try {
      env = JSON.parse(String(raw));
    } catch (_) {
      throw { code: 'PARSE', message: '宿主返回内容无法解析' };
    }
    if (!env || env.ok !== true) {
      var err = (env && env.error) || {};
      var thrown = {
        code: String(err.code || 'APP_ERROR'),
        message: String(err.message || err.userFacing || '宿主调用失败'),
        status: err.status,
        url: err.url,
        diagnostics: err.diagnostics || {},
        params: err.params || {}
      };
      throw thrown;
    }
    return env.value;
  }

  function __hvCall(op, payload) {
    return __hvEnvelope(op, payload);
  }

  function __hvPromise(op, payload) {
    return new Promise(function (resolve, reject) {
      try {
        resolve(__hvCall(op, payload));
      } catch (error) {
        reject(error);
      }
    });
  }

  // ── Base64 ─────────────────────────────────────────────
  var B64 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
  function btoa(input) {
    var text = String(input);
    var out = '';
    for (var i = 0; i < text.length; i += 3) {
      var c1 = text.charCodeAt(i) & 0xff;
      var c2 = i + 1 < text.length ? text.charCodeAt(i + 1) & 0xff : NaN;
      var c3 = i + 2 < text.length ? text.charCodeAt(i + 2) & 0xff : NaN;
      out += B64.charAt(c1 >> 2);
      out += B64.charAt(((c1 & 3) << 4) | (isNaN(c2) ? 0 : c2 >> 4));
      out += isNaN(c2) ? '=' : B64.charAt(((c2 & 15) << 2) | (isNaN(c3) ? 0 : c3 >> 6));
      out += isNaN(c3) ? '=' : B64.charAt(c3 & 63);
    }
    return out;
  }
  function atob(input) {
    var text = String(input).replace(/[^A-Za-z0-9+/=]/g, '');
    var out = '';
    var buffer = 0;
    var bits = 0;
    for (var i = 0; i < text.length; i++) {
      var ch = text.charAt(i);
      if (ch === '=') break;
      var value = B64.indexOf(ch);
      if (value < 0) continue;
      buffer = (buffer << 6) | value;
      bits += 6;
      if (bits >= 8) {
        bits -= 8;
        out += String.fromCharCode((buffer >> bits) & 0xff);
      }
    }
    return out;
  }
  if (typeof global.btoa !== 'function') global.btoa = btoa;
  if (typeof global.atob !== 'function') global.atob = atob;

  if (typeof global.unescape !== 'function') {
    global.unescape = function (value) {
      var text = String(value);
      return text.replace(/%u([0-9a-fA-F]{4})|%([0-9a-fA-F]{2})/g, function (_, u, b) {
        return String.fromCharCode(parseInt(u || b, 16));
      });
    };
  }
  if (typeof global.escape !== 'function') {
    global.escape = function (value) {
      var text = String(value);
      var out = '';
      for (var i = 0; i < text.length; i++) {
        var code = text.charCodeAt(i);
        if (/[A-Za-z0-9@*_+\-./]/.test(text.charAt(i))) out += text.charAt(i);
        else if (code < 256) out += '%' + (code < 16 ? '0' : '') + code.toString(16).toUpperCase();
        else out += '%u' + code.toString(16).toUpperCase().padStart(4, '0');
      }
      return out;
    };
  }

  // ── Timers / console ───────────────────────────────────
  if (typeof global.setTimeout !== 'function') {
    var timerSeq = 1;
    global.setTimeout = function (fn) {
      var id = timerSeq++;
      Promise.resolve().then(function () {
        if (typeof fn === 'function') {
          try { fn(); } catch (_) {}
        }
      });
      return id;
    };
    global.clearTimeout = function () {};
    global.setInterval = function (fn) {
      var id = timerSeq++;
      Promise.resolve().then(function () {
        if (typeof fn === 'function') {
          try { fn(); } catch (_) {}
        }
      });
      return id;
    };
    global.clearInterval = function () {};
  }
  if (typeof global.queueMicrotask !== 'function') {
    global.queueMicrotask = function (fn) {
      Promise.resolve().then(fn);
    };
  }
  if (typeof global.console !== 'object' || global.console === null) {
    global.console = {
      log: function () {},
      warn: function () {},
      error: function () {},
      info: function () {},
      debug: function () {}
    };
  }

  // ── URL / URLSearchParams ──────────────────────────────
  function URLSearchParams(init) {
    this._pairs = [];
    if (typeof init === 'string') {
      var text = init.charAt(0) === '?' ? init.slice(1) : init;
      if (text) {
        var parts = text.split('&');
        for (var i = 0; i < parts.length; i++) {
          if (!parts[i]) continue;
          var eq = parts[i].indexOf('=');
          var rawName = eq < 0 ? parts[i] : parts[i].slice(0, eq);
          var rawValue = eq < 0 ? '' : parts[i].slice(eq + 1);
          this._pairs.push([safeDecode(rawName), safeDecode(rawValue)]);
        }
      }
    } else if (init && typeof init === 'object') {
      if (Array.isArray(init)) {
        for (var j = 0; j < init.length; j++) this.append(init[j][0], init[j][1]);
      } else {
        var keys = Object.keys(init);
        for (var k = 0; k < keys.length; k++) this.append(keys[k], init[keys[k]]);
      }
    }
  }
  function safeDecode(text) {
    try { return decodeURIComponent(String(text).replace(/\+/g, ' ')); }
    catch (_) { return String(text).replace(/\+/g, ' '); }
  }
  URLSearchParams.prototype = {
    get: function (name) {
      name = String(name);
      for (var i = 0; i < this._pairs.length; i++) if (this._pairs[i][0] === name) return this._pairs[i][1];
      return null;
    },
    getAll: function (name) {
      name = String(name);
      var out = [];
      for (var i = 0; i < this._pairs.length; i++) if (this._pairs[i][0] === name) out.push(this._pairs[i][1]);
      return out;
    },
    has: function (name) {
      return this.get(name) !== null;
    },
    set: function (name, value) {
      name = String(name); value = String(value);
      var found = false;
      var next = [];
      for (var i = 0; i < this._pairs.length; i++) {
        if (this._pairs[i][0] === name) {
          if (!found) next.push([name, value]);
          found = true;
        } else next.push(this._pairs[i]);
      }
      if (!found) next.push([name, value]);
      this._pairs = next;
    },
    append: function (name, value) {
      this._pairs.push([String(name), String(value)]);
    },
    delete: function (name) {
      name = String(name);
      this._pairs = this._pairs.filter(function (pair) { return pair[0] !== name; });
    },
    forEach: function (fn, thisArg) {
      for (var i = 0; i < this._pairs.length; i++) fn.call(thisArg, this._pairs[i][1], this._pairs[i][0], this);
    },
    entries: function () { return this._pairs.slice(); },
    keys: function () { return this._pairs.map(function (pair) { return pair[0]; }); },
    values: function () { return this._pairs.map(function (pair) { return pair[1]; }); },
    toString: function () {
      return this._pairs.map(function (pair) {
        return encodeURIComponent(pair[0]) + '=' + encodeURIComponent(pair[1]);
      }).join('&');
    },
    [Symbol.iterator]: function () { return this._pairs[Symbol.iterator](); }
  };

  function URL(input, base) {
    if (!(this instanceof URL)) throw new TypeError('Constructor URL requires new');
    var result = __hvCall('url.resolve', {
      input: String(input),
      base: base === undefined || base === null ? '' : String(base)
    });
    this.protocol = result.protocol || '';
    this.username = result.username || '';
    this.password = result.password || '';
    this.hostname = result.hostname || '';
    this.port = result.port || '';
    this.pathname = result.pathname || '/';
    this.search = result.search || '';
    this.hash = result.hash || '';
    this.host = this.hostname + (this.port ? ':' + this.port : '');
    this.origin = result.origin || '';
    this.href = result.href || '';
    this.searchParams = new URLSearchParams(this.search);
  }
  URL.prototype.toString = function () { return this.href; };
  URL.prototype.toJSON = function () { return this.href; };
  global.URL = URL;
  global.URLSearchParams = URLSearchParams;

  // ── HTML entity decoding ───────────────────────────────
  var NAMED_ENTITIES = {
    amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ', copy: '\u00a9',
    reg: '\u00ae', hellip: '\u2026', mdash: '\u2014', ndash: '\u2013',
    lsquo: '\u2018', rsquo: '\u2019', ldquo: '\u201c', rdquo: '\u201d',
    middot: '\u00b7', bull: '\u2022', trade: '\u2122', times: '\u00d7'
  };
  function decodeEntities(value) {
    return String(value).replace(/&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z][a-zA-Z0-9]+);/g, function (match, entity) {
      if (entity.charAt(0) === '#') {
        var code = entity.charAt(1).toLowerCase() === 'x'
          ? parseInt(entity.slice(2), 16)
          : parseInt(entity.slice(1), 10);
        if (isFinite(code) && code > 0 && code <= 0x10ffff) {
          try { return String.fromCodePoint(code); } catch (_) { return match; }
        }
        return match;
      }
      var low = entity.toLowerCase();
      if (Object.prototype.hasOwnProperty.call(NAMED_ENTITIES, low)) return NAMED_ENTITIES[low];
      return match;
    });
  }

  // ── Minimal DOM ────────────────────────────────────────
  function Node(nodeType, nodeName) {
    this.nodeType = nodeType;
    this.nodeName = nodeName;
    this.childNodes = [];
    this.parentNode = null;
  }
  Object.defineProperty(Node.prototype, 'children', {
    get: function () { return this.childNodes.filter(function (n) { return n.nodeType === 1; }); }
  });
  Object.defineProperty(Node.prototype, 'firstChild', { get: function () { return this.childNodes[0] || null; } });
  Object.defineProperty(Node.prototype, 'lastChild', { get: function () { return this.childNodes[this.childNodes.length - 1] || null; } });
  Object.defineProperty(Node.prototype, 'textContent', {
    get: function () {
      if (this.nodeType === 3) return this._text || '';
      var out = '';
      for (var i = 0; i < this.childNodes.length; i++) out += this.childNodes[i].textContent;
      return out;
    },
    set: function (value) {
      if (this.nodeType === 3) { this._text = String(value); return; }
      this.childNodes = [];
      if (value !== undefined && value !== null && String(value) !== '') {
        var text = new Node(3, '#text');
        text._text = String(value);
        this.appendChild(text);
      }
    }
  });
  Node.prototype.appendChild = function (child) {
    if (child.parentNode) child.parentNode.removeChild(child);
    child.parentNode = this;
    this.childNodes.push(child);
    return child;
  };
  Node.prototype.insertBefore = function (child, reference) {
    if (!reference) return this.appendChild(child);
    var index = this.childNodes.indexOf(reference);
    if (index < 0) return this.appendChild(child);
    if (child.parentNode) child.parentNode.removeChild(child);
    child.parentNode = this;
    this.childNodes.splice(index, 0, child);
    return child;
  };
  Node.prototype.removeChild = function (child) {
    var index = this.childNodes.indexOf(child);
    if (index >= 0) {
      this.childNodes.splice(index, 1);
      child.parentNode = null;
    }
    return child;
  };
  Node.prototype.remove = function () {
    if (this.parentNode) this.parentNode.removeChild(this);
  };
  Node.prototype.cloneNode = function (deep) {
    var copy;
    if (this.nodeType === 3) {
      copy = new Node(3, '#text');
      copy._text = this._text;
      return copy;
    }
    if (this.nodeType === 1) {
      var attrs = {};
      for (var key in this._attrs) if (Object.prototype.hasOwnProperty.call(this._attrs, key)) attrs[key] = this._attrs[key];
      copy = new Element(this._tagLower, attrs);
    } else {
      copy = new Document();
    }
    if (deep) {
      for (var i = 0; i < this.childNodes.length; i++) copy.appendChild(this.childNodes[i].cloneNode(true));
    }
    return copy;
  };
  Node.prototype.contains = function (other) {
    var node = other;
    while (node) {
      if (node === this) return true;
      node = node.parentNode;
    }
    return false;
  };

  function Element(tagLower, attrs) {
    Node.call(this, 1, tagLower.toUpperCase());
    this._tagLower = tagLower.toLowerCase();
    this.tagName = this.nodeName;
    this._attrs = attrs || {};
  }
  Element.prototype = Object.create(Node.prototype);
  Element.prototype.constructor = Element;
  Element.prototype.getAttribute = function (name) {
    var key = String(name).toLowerCase();
    return Object.prototype.hasOwnProperty.call(this._attrs, key) ? this._attrs[key] : null;
  };
  Element.prototype.setAttribute = function (name, value) {
    this._attrs[String(name).toLowerCase()] = String(value);
  };
  Element.prototype.hasAttribute = function (name) {
    return Object.prototype.hasOwnProperty.call(this._attrs, String(name).toLowerCase());
  };
  Element.prototype.removeAttribute = function (name) {
    delete this._attrs[String(name).toLowerCase()];
  };
  Object.defineProperty(Element.prototype, 'attributes', {
    get: function () {
      var out = [];
      for (var key in this._attrs) if (Object.prototype.hasOwnProperty.call(this._attrs, key)) out.push({ name: key, value: this._attrs[key] });
      return out;
    }
  });
  Object.defineProperty(Element.prototype, 'id', { get: function () { return this.getAttribute('id') || ''; } });
  Object.defineProperty(Element.prototype, 'className', { get: function () { return this.getAttribute('class') || ''; } });
  Object.defineProperty(Element.prototype, 'classList', {
    get: function () {
      var el = this;
      return {
        contains: function (name) {
          return (el.getAttribute('class') || '').split(/\s+/).indexOf(String(name)) >= 0;
        },
        add: function (name) {
          var list = (el.getAttribute('class') || '').split(/\s+/).filter(Boolean);
          if (list.indexOf(String(name)) < 0) list.push(String(name));
          el.setAttribute('class', list.join(' '));
        },
        remove: function (name) {
          var list = (el.getAttribute('class') || '').split(/\s+/).filter(function (part) { return part && part !== String(name); });
          el.setAttribute('class', list.join(' '));
        }
      };
    }
  });
  ['href', 'src', 'title', 'alt', 'name', 'content', 'property', 'datetime', 'type'].forEach(function (attr) {
    Object.defineProperty(Element.prototype, attr, {
      get: function () { return this.getAttribute(attr) || ''; }
    });
  });
  Element.prototype.querySelectorAll = function (selector) { return queryAll(this, selector, false); };
  Element.prototype.querySelector = function (selector) { return queryAll(this, selector, true)[0] || null; };
  Element.prototype.matches = function (selector) { return matchesSelector(this, selector); };
  Element.prototype.closest = function (selector) {
    var node = this;
    while (node && node.nodeType === 1) {
      if (matchesSelector(node, selector)) return node;
      node = node.parentNode;
    }
    return null;
  };
  Object.defineProperty(Element.prototype, 'innerHTML', {
    get: function () {
      var out = '';
      for (var i = 0; i < this.childNodes.length; i++) out += serializeNode(this.childNodes[i]);
      return out;
    }
  });
  Object.defineProperty(Element.prototype, 'outerHTML', {
    get: function () { return serializeNode(this); }
  });

  function serializeNode(node) {
    if (node.nodeType === 3) return node._text || '';
    if (node.nodeType !== 1) return '';
    var attrs = '';
    for (var key in node._attrs) if (Object.prototype.hasOwnProperty.call(node._attrs, key)) {
      attrs += ' ' + key + '="' + String(node._attrs[key]).replace(/"/g, '&quot;') + '"';
    }
    var inner = '';
    for (var i = 0; i < node.childNodes.length; i++) inner += serializeNode(node.childNodes[i]);
    return '<' + node._tagLower + attrs + '>' + inner + '</' + node._tagLower + '>';
  }

  function Document() {
    Node.call(this, 9, '#document');
    this._html = null;
    this._head = null;
    this._body = null;
  }
  Document.prototype = Object.create(Node.prototype);
  Document.prototype.constructor = Document;
  Object.defineProperty(Document.prototype, 'documentElement', { get: function () { return this._html; } });
  Object.defineProperty(Document.prototype, 'head', { get: function () { return this._head; } });
  Object.defineProperty(Document.prototype, 'body', { get: function () { return this._body; } });
  Document.prototype.querySelectorAll = function (selector) { return queryAll(this, selector, false); };
  Document.prototype.querySelector = function (selector) { return queryAll(this, selector, true)[0] || null; };
  Document.prototype.getElementById = function (id) { return this.querySelector('#' + String(id)); };
  Document.prototype.getElementsByTagName = function (tag) { return this.querySelectorAll(String(tag)); };
  Document.prototype.getElementsByClassName = function (cls) {
    return this.querySelectorAll(String(cls).split(/\s+/).filter(Boolean).map(function (c) { return '.' + c; }).join(''));
  };

  var VOID_TAGS = {
    area: 1, base: 1, br: 1, col: 1, embed: 1, hr: 1, img: 1, input: 1,
    link: 1, meta: 1, param: 1, source: 1, track: 1, wbr: 1
  };

  function appendTextRaw(parent, text, decode) {
    if (!text) return;
    var last = parent.childNodes[parent.childNodes.length - 1];
    var value = decode ? decodeEntities(text) : text;
    if (last && last.nodeType === 3) {
      last._text += value;
      return;
    }
    var node = new Node(3, '#text');
    node._text = value;
    parent.appendChild(node);
  }

  function parseHtmlToDocument(input) {
    var html = String(input === undefined || input === null ? '' : input);
    var doc = new Document();
    var stack = [doc];
    var i = 0;
    var n = html.length;
    while (i < n) {
      if (html.charCodeAt(i) !== 60) { // '<'
        var next = html.indexOf('<', i);
        if (next < 0) next = n;
        appendTextRaw(stack[stack.length - 1], html.slice(i, next), true);
        i = next;
        continue;
      }
      if (html.slice(i, i + 4) === '<!--') {
        var commentEnd = html.indexOf('-->', i + 4);
        i = commentEnd < 0 ? n : commentEnd + 3;
        continue;
      }
      if (html.slice(i, i + 9) === '<![CDATA[') {
        var cdataEnd = html.indexOf(']]>', i + 9);
        appendTextRaw(stack[stack.length - 1], html.slice(i + 9, cdataEnd < 0 ? n : cdataEnd), false);
        i = cdataEnd < 0 ? n : cdataEnd + 3;
        continue;
      }
      if (html.charAt(i + 1) === '!' || html.charAt(i + 1) === '?') {
        var declEnd = html.indexOf('>', i + 2);
        i = declEnd < 0 ? n : declEnd + 1;
        continue;
      }
      if (html.charAt(i + 1) === '/') {
        var closeEnd = html.indexOf('>', i + 2);
        var closeName = html.slice(i + 2, closeEnd < 0 ? n : closeEnd).trim().toLowerCase().split(/\s+/)[0];
        i = closeEnd < 0 ? n : closeEnd + 1;
        for (var s = stack.length - 1; s > 0; s--) {
          if (stack[s]._tagLower === closeName) { stack.length = s; break; }
        }
        continue;
      }
      var j = i + 1;
      var name = '';
      while (j < n && /[A-Za-z0-9:_-]/.test(html.charAt(j))) { name += html.charAt(j); j++; }
      if (!name) {
        appendTextRaw(stack[stack.length - 1], '<', false);
        i++;
        continue;
      }
      var attrs = {};
      var selfClosing = false;
      while (j < n) {
        while (j < n && /\s/.test(html.charAt(j))) j++;
        if (j >= n) break;
        if (html.charAt(j) === '>') { j++; break; }
        if (html.charAt(j) === '/' && html.charAt(j + 1) === '>') { selfClosing = true; j += 2; break; }
        var attrName = '';
        while (j < n && !/[\s=/>]/.test(html.charAt(j))) { attrName += html.charAt(j); j++; }
        if (!attrName) { j++; continue; }
        while (j < n && /\s/.test(html.charAt(j))) j++;
        var attrValue = '';
        if (html.charAt(j) === '=') {
          j++;
          while (j < n && /\s/.test(html.charAt(j))) j++;
          var quote = html.charAt(j);
          if (quote === '"' || quote === "'") {
            j++;
            var qEnd = html.indexOf(quote, j);
            if (qEnd < 0) { attrValue = html.slice(j); j = n; }
            else { attrValue = html.slice(j, qEnd); j = qEnd + 1; }
          } else {
            var vStart = j;
            while (j < n && !/[\s>]/.test(html.charAt(j))) j++;
            attrValue = html.slice(vStart, j);
          }
        }
        var lowerName = attrName.toLowerCase();
        if (!Object.prototype.hasOwnProperty.call(attrs, lowerName)) attrs[lowerName] = decodeEntities(attrValue);
      }
      var tagLower = name.toLowerCase();
      var el = new Element(tagLower, attrs);
      stack[stack.length - 1].appendChild(el);
      i = j;
      if (tagLower === 'script' || tagLower === 'style') {
        var closeRegex = new RegExp('</' + tagLower + '\\s*>', 'i');
        var rest = html.slice(i);
        var match = closeRegex.exec(rest);
        if (match) {
          appendTextRaw(el, rest.slice(0, match.index), false);
          i += match.index + match[0].length;
        } else {
          appendTextRaw(el, rest, false);
          i = n;
        }
        continue;
      }
      if (!selfClosing && !Object.prototype.hasOwnProperty.call(VOID_TAGS, tagLower)) stack.push(el);
    }

    var htmlEl = null;
    for (var h = 0; h < doc.childNodes.length; h++) {
      if (doc.childNodes[h].nodeType === 1 && doc.childNodes[h]._tagLower === 'html') {
        htmlEl = doc.childNodes[h];
        break;
      }
    }
    if (!htmlEl) {
      htmlEl = new Element('html', {});
      var existing = doc.childNodes.slice();
      doc.childNodes = [];
      htmlEl.parentNode = doc;
      doc.childNodes.push(htmlEl);
      for (var e = 0; e < existing.length; e++) htmlEl.appendChild(existing[e]);
    }
    var headEl = null;
    var bodyEl = null;
    for (var c = 0; c < htmlEl.childNodes.length; c++) {
      var child = htmlEl.childNodes[c];
      if (child.nodeType !== 1) continue;
      if (!headEl && child._tagLower === 'head') headEl = child;
      if (!bodyEl && child._tagLower === 'body') bodyEl = child;
    }
    if (!headEl) {
      headEl = new Element('head', {});
      htmlEl.insertBefore(headEl, htmlEl.childNodes[0] || null);
    }
    if (!bodyEl) {
      bodyEl = new Element('body', {});
      var movable = htmlEl.childNodes.filter(function (node) { return node !== headEl && node !== bodyEl; });
      for (var m = 0; m < movable.length; m++) bodyEl.appendChild(movable[m]);
      htmlEl.appendChild(bodyEl);
    }
    doc._html = htmlEl;
    doc._head = headEl;
    doc._body = bodyEl;
    return doc;
  }

  function DOMParser() {}
  DOMParser.prototype.parseFromString = function (text) {
    return parseHtmlToDocument(text);
  };
  global.DOMParser = DOMParser;

  // ── CSS selector engine ────────────────────────────────
  var selectorCache = {};

  function parseSelectorList(selector) {
    var key = String(selector);
    if (Object.prototype.hasOwnProperty.call(selectorCache, key)) return selectorCache[key];
    var groups = splitTopLevel(key, ',');
    var parsed = [];
    for (var i = 0; i < groups.length; i++) {
      var tokens = parseComplex(groups[i].trim());
      if (tokens.length) parsed.push(tokens);
    }
    selectorCache[key] = parsed;
    return parsed;
  }

  function splitTopLevel(text, delimiter) {
    var out = [];
    var depth = 0;
    var quote = '';
    var start = 0;
    for (var i = 0; i < text.length; i++) {
      var ch = text.charAt(i);
      if (quote) {
        if (ch === quote && text.charAt(i - 1) !== '\\') quote = '';
        continue;
      }
      if (ch === '"' || ch === "'") { quote = ch; continue; }
      if (ch === '(' || ch === '[') depth++;
      else if (ch === ')' || ch === ']') depth = Math.max(0, depth - 1);
      else if (ch === delimiter && depth === 0) {
        out.push(text.slice(start, i));
        start = i + 1;
      }
    }
    out.push(text.slice(start));
    return out;
  }

  function readIdent(text, pos) {
    var out = '';
    while (pos < text.length) {
      var ch = text.charAt(pos);
      if (/[A-Za-z0-9_-]/.test(ch)) { out += ch; pos++; }
      else if (ch === '\\' && pos + 1 < text.length) { out += text.charAt(pos + 1); pos += 2; }
      else break;
    }
    return { value: out, pos: pos };
  }

  function parseCompound(text, startPos) {
    var pos = startPos;
    var compound = { tag: null, id: null, classes: [], attrs: [], pseudos: [] };
    var any = false;
    while (pos < text.length) {
      var ch = text.charAt(pos);
      if (/[\s>+~,]/.test(ch)) break;
      if (ch === '*') { compound.tag = '*'; pos++; any = true; continue; }
      if (ch === '#') {
        pos++;
        var id = readIdent(text, pos);
        if (id.value) { compound.id = id.value; pos = id.pos; any = true; }
        continue;
      }
      if (ch === '.') {
        pos++;
        var cls = readIdent(text, pos);
        if (cls.value) { compound.classes.push(cls.value); pos = cls.pos; any = true; }
        continue;
      }
      if (ch === '[') {
        pos++;
        var end = findClosing(text, pos, '[', ']');
        var inner = text.slice(pos, end < 0 ? text.length : end);
        var attr = parseAttrSelector(inner);
        if (attr) { compound.attrs.push(attr); any = true; }
        pos = end < 0 ? text.length : end + 1;
        continue;
      }
      if (ch === ':') {
        pos++;
        if (text.charAt(pos) === ':') pos++;
        var pseudoName = readIdent(text, pos);
        pos = pseudoName.pos;
        var pseudoArg = null;
        if (text.charAt(pos) === '(') {
          var pEnd = findClosing(text, pos + 1, '(', ')');
          pseudoArg = text.slice(pos + 1, pEnd < 0 ? text.length : pEnd);
          pos = pEnd < 0 ? text.length : pEnd + 1;
        }
        compound.pseudos.push({ name: pseudoName.value.toLowerCase(), arg: pseudoArg });
        any = true;
        continue;
      }
      var tag = readIdent(text, pos);
      if (tag.value) {
        compound.tag = tag.value.toLowerCase();
        pos = tag.pos;
        any = true;
      } else {
        pos++;
      }
    }
    return { compound: any ? compound : null, pos: pos };
  }

  function findClosing(text, start, open, close) {
    var depth = 0;
    var quote = '';
    for (var i = start; i < text.length; i++) {
      var ch = text.charAt(i);
      if (quote) {
        if (ch === quote && text.charAt(i - 1) !== '\\') quote = '';
        continue;
      }
      if (ch === '"' || ch === "'") { quote = ch; continue; }
      if (ch === '[' && open !== '[') depth++;
      else if (ch === '(' && open !== '(') continue;
      if (open === '[') {
        if (ch === close && text.charAt(i - 1) !== '\\') return i;
      } else if (open === '(') {
        if (ch === '(') depth++;
        else if (ch === ')') { depth--; if (depth === 0) return i; }
      }
    }
    return -1;
  }

  function parseAttrSelector(inner) {
    var text = inner.trim();
    if (!text) return null;
    var i = 0;
    var name = '';
    while (i < text.length && /[^\s~|^$*=]/.test(text.charAt(i))) { name += text.charAt(i); i++; }
    if (!name) return null;
    name = name.toLowerCase();
    while (i < text.length && /\s/.test(text.charAt(i))) i++;
    if (i >= text.length) return { name: name, op: null, value: null, ci: false };
    var op = '';
    if (text.charAt(i) === '=') { op = '='; i++; }
    else if ('~|^$*'.indexOf(text.charAt(i)) >= 0 && text.charAt(i + 1) === '=') {
      op = text.charAt(i) + '='; i += 2;
    } else return null;
    while (i < text.length && /\s/.test(text.charAt(i))) i++;
    var value = '';
    var quote = text.charAt(i);
    if (quote === '"' || quote === "'") {
      i++;
      var end = i;
      while (end < text.length && !(text.charAt(end) === quote && text.charAt(end - 1) !== '\\')) end++;
      value = text.slice(i, end);
      i = end + 1;
    } else {
      var start = i;
      while (i < text.length && !/\s/.test(text.charAt(i))) i++;
      value = text.slice(start, i);
    }
    while (i < text.length && /\s/.test(text.charAt(i))) i++;
    var flag = text.slice(i).trim().toLowerCase();
    return { name: name, op: op, value: decodeEntities(value), ci: flag === 'i' };
  }

  function parseComplex(text) {
    var tokens = [];
    var pos = 0;
    var len = text.length;
    while (pos < len) {
      var sawSpace = false;
      while (pos < len && /\s/.test(text.charAt(pos))) { sawSpace = true; pos++; }
      if (pos >= len) break;
      var combinator = null;
      if (tokens.length > 0) combinator = ' ';
      var ch = text.charAt(pos);
      if (ch === '>' || ch === '+' || ch === '~') {
        combinator = ch;
        pos++;
        while (pos < len && /\s/.test(text.charAt(pos))) pos++;
      } else if (!sawSpace && tokens.length > 0) {
        // Should not happen for valid selectors; treat as descendant.
        combinator = ' ';
      }
      var parsed = parseCompound(text, pos);
      if (!parsed.compound) { pos++; continue; }
      tokens.push({ combinator: tokens.length === 0 ? null : combinator, compound: parsed.compound });
      pos = parsed.pos;
    }
    return tokens;
  }

  function attrMatches(el, attr) {
    var actual = el.getAttribute(attr.name);
    if (actual === null) return false;
    if (attr.op === null) return true;
    var expected = attr.value;
    if (attr.ci) { actual = actual.toLowerCase(); expected = expected.toLowerCase(); }
    switch (attr.op) {
      case '=': return actual === expected;
      case '~=': return actual.split(/\s+/).indexOf(expected) >= 0;
      case '|=': return actual === expected || actual.indexOf(expected + '-') === 0;
      case '^=': return expected !== '' && actual.indexOf(expected) === 0;
      case '$=': return expected !== '' && actual.slice(-expected.length) === expected;
      case '*=': return expected !== '' && actual.indexOf(expected) >= 0;
      default: return false;
    }
  }

  function elementSiblings(el) {
    var parent = el.parentNode;
    if (!parent) return [el];
    return parent.childNodes.filter(function (n) { return n.nodeType === 1; });
  }

  function matchesCompound(el, compound) {
    if (!el || el.nodeType !== 1) return false;
    if (compound.tag && compound.tag !== '*' && el._tagLower !== compound.tag) return false;
    if (compound.id && el.getAttribute('id') !== compound.id) return false;
    for (var i = 0; i < compound.classes.length; i++) {
      if (!el.classList.contains(compound.classes[i])) return false;
    }
    for (var a = 0; a < compound.attrs.length; a++) {
      if (!attrMatches(el, compound.attrs[a])) return false;
    }
    for (var p = 0; p < compound.pseudos.length; p++) {
      var pseudo = compound.pseudos[p];
      if (pseudo.name === 'first-child') {
        if (elementSiblings(el)[0] !== el) return false;
      } else if (pseudo.name === 'last-child') {
        var sibs = elementSiblings(el);
        if (sibs[sibs.length - 1] !== el) return false;
      } else if (pseudo.name === 'nth-child') {
        var index = elementSiblings(el).indexOf(el) + 1;
        var arg = String(pseudo.arg || '').trim().toLowerCase();
        if (arg === 'odd') { if (index % 2 === 0) return false; }
        else if (arg === 'even') { if (index % 2 !== 0) return false; }
        else { var wanted = parseInt(arg, 10); if (!isFinite(wanted) || index !== wanted) return false; }
      } else if (pseudo.name === 'not') {
        if (matchesSelector(el, pseudo.arg || '')) return false;
      } else if (pseudo.name === 'empty') {
        if (el.childNodes.length > 0) return false;
      }
    }
    return true;
  }

  function prevElementSibling(el) {
    if (!el.parentNode) return null;
    var list = el.parentNode.childNodes.filter(function (n) { return n.nodeType === 1; });
    var index = list.indexOf(el);
    return index > 0 ? list[index - 1] : null;
  }

  function matchComplex(el, tokens, index) {
    if (!el || el.nodeType !== 1) return false;
    if (!matchesCompound(el, tokens[index].compound)) return false;
    if (index === 0) return true;
    var combinator = tokens[index].combinator;
    if (combinator === '>') return matchComplex(el.parentNode, tokens, index - 1);
    if (combinator === ' ') {
      var parent = el.parentNode;
      while (parent && parent.nodeType === 1) {
        if (matchComplex(parent, tokens, index - 1)) return true;
        parent = parent.parentNode;
      }
      return false;
    }
    if (combinator === '+') return matchComplex(prevElementSibling(el), tokens, index - 1);
    if (combinator === '~') {
      var sibling = prevElementSibling(el);
      while (sibling) {
        if (matchComplex(sibling, tokens, index - 1)) return true;
        sibling = prevElementSibling(sibling);
      }
      return false;
    }
    return false;
  }

  function matchesSelector(el, selector) {
    var groups = parseSelectorList(selector);
    for (var i = 0; i < groups.length; i++) {
      var tokens = groups[i];
      if (tokens.length && matchComplex(el, tokens, tokens.length - 1)) return true;
    }
    return false;
  }

  function queryAll(root, selector, firstOnly) {
    var groups = parseSelectorList(selector);
    if (!groups.length) return [];
    var out = [];
    function walk(node) {
      var children = node.childNodes || [];
      for (var i = 0; i < children.length; i++) {
        var child = children[i];
        if (child.nodeType === 1) {
          for (var g = 0; g < groups.length; g++) {
            var tokens = groups[g];
            if (tokens.length && matchComplex(child, tokens, tokens.length - 1)) {
              out.push(child);
              break;
            }
          }
          if (firstOnly && out.length) return true;
          if (walk(child)) return true;
        }
      }
      return false;
    }
    walk(root);
    return out;
  }

  // ── Host native bridge ─────────────────────────────────
  function nativeRequest(opts) {
    var args = {};
    var source = opts || {};
    var keys = Object.keys(source);
    for (var i = 0; i < keys.length; i++) {
      var key = keys[i];
      if (key === 'json' || key === 'form' || key === 'params' || key === 'multipart') continue;
      args[key] = source[key];
    }
    if (source.json !== undefined) {
      args.body = JSON.stringify(source.json);
      if (!args.headers) args.headers = {};
    }
    return __hvPromise('request', args);
  }

  var __native = {
    request: nativeRequest,
    crypto: function (op, args) { return __hvPromise('crypto', { op: op, args: args || {} }); },
    cookies: function (op, args) { return __hvPromise('cookies', { op: op, args: args || {} }); },
    persist: function (key, data, flush) {
      return __hvPromise('persist', { key: key, data: data, flush: !!flush });
    },
    log: function (key, level, message) {
      try { __hvCall('log', { key: key, level: level, message: message }); } catch (_) {}
      return Promise.resolve(null);
    },
    chatRequest: function () {
      return Promise.reject({ code: 'UNSUPPORTED', message: '直播聊天还没接入' });
    }
  };

  global.Park = global.Park || {};
  global.Park.__native = __native;

  global.__hvParkParseHtml = function (html) {
    return parseHtmlToDocument(html);
  };
})(typeof globalThis !== 'undefined' ? globalThis : this);
