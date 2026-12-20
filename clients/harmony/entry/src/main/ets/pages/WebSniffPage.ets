// ArkWeb 网页辅助与视频候选地址嗅探页。
import { router } from '@kit.ArkUI';
import { webview } from '@kit.ArkWeb';
import {
  PlayRequest,
  isLikelyMediaUrl
} from '../common/HvLogic';
import { getRuntime } from '../services/AppRuntime';
import { describeError } from '../services/HvCoreClient';
import { MessageArea } from '../views/SharedViews';

interface SniffedMedia {
  url: string;
  contentType: string;
  pageUrl: string;
}

interface SniffedMediaRaw {
  url?: string;
  contentType?: string;
  pageUrl?: string;
}

interface PlayHeaders {
  Referer?: string;
  Cookie?: string;
}

const SNIFF_INJECT_SCRIPT: string =
  '(function(){' +
  'if(window.__hvSnifferInstalled){if(window.__hvScanner){window.__hvScanner();}return "installed";}' +
  'window.__hvSnifferInstalled=true;window.__hvSniffed=[];' +
  'window.__hvReport=function(url,type){try{if(!url||typeof url!=="string")return;if(url.indexOf("blob:")===0||url.indexOf("data:")===0)return;var abs=new URL(url,location.href).href;window.__hvSniffed.push({url:abs,contentType:type||"",pageUrl:location.href});if(window.__hvSniffed.length>200){window.__hvSniffed.shift();}}catch(e){}};' +
  'var of=window.fetch;if(of){window.fetch=function(input,init){try{var raw=typeof input==="string"?input:((input&&input.url)||"");if(raw)window.__hvReport(raw,"");}catch(e){}return of.apply(this,arguments);};}' +
  'var oo=XMLHttpRequest.prototype.open;XMLHttpRequest.prototype.open=function(method,url){try{if(url)window.__hvReport(String(url),"");}catch(e){}return oo.apply(this,arguments);};' +
  'window.__hvScanner=function(){try{var nodes=document.querySelectorAll("video, source, a");for(var i=0;i<nodes.length;i++){var el=nodes[i];var raw=el.currentSrc||el.src||el.href||"";if(raw)window.__hvReport(raw,el.tagName==="VIDEO"?"video/*":"");}if(window.performance&&performance.getEntriesByType){var entries=performance.getEntriesByType("resource");for(var j=0;j<entries.length;j++){var n=entries[j]&&entries[j].name;if(n)window.__hvReport(n,entries[j].initiatorType==="video"?"video/*":"");}}}catch(e){}};' +
  'window.__hvScanner();return "installed";})()';

const SNIFF_POLL_SCRIPT: string = 'JSON.stringify(window.__hvSniffed || [])';

@Entry
@Component
struct WebSniffPage {
  @State urlText: string = 'https://example.com/';
  @State currentUrl: string = '';
  @State isLoading: boolean = false;
  @State statusMessage: string = '在下方输入网页地址后点击“打开”；页面加载后会持续扫描候选媒体地址。';
  @State errorMessage: string = '';
  @State sniffed: SniffedMedia[] = [];

  private controller: webview.WebviewController = new webview.WebviewController();
  private timerId: number = -1;
  private disposed: boolean = false;

  aboutToDisappear(): void {
    this.disposed = true;
    this.stopTimer();
  }

  private stopTimer(): void {
    if (this.timerId >= 0) {
      clearInterval(this.timerId);
      this.timerId = -1;
    }
  }

  private normalizeUrl(input: string): string {
    let value = input.trim();
    if (value.length === 0) {
      return '';
    }
    const lower = value.toLowerCase();
    if (!lower.startsWith('http://') && !lower.startsWith('https://')) {
      value = `https://${value}`;
    }
    return value;
  }

  openPage(): void {
    const normalized = this.normalizeUrl(this.urlText);
    if (normalized.length === 0) {
      this.errorMessage = '请输入要打开的网页地址。';
      return;
    }
    this.errorMessage = '';
    this.statusMessage = '正在打开网页…';
    this.isLoading = true;
    this.currentUrl = normalized;
    try {
      this.controller.loadUrl(normalized);
    } catch (error) {
      this.isLoading = false;
      this.errorMessage = `加载网页失败：${describeError(error as Object)}`;
    }
  }

  async afterPageEnd(url: string): Promise<void> {
    this.isLoading = false;
    this.currentUrl = url;
    this.statusMessage = `网页已加载：${url}`;
    try {
      await this.controller.runJavaScript(SNIFF_INJECT_SCRIPT);
    } catch (error) {
      // 注入失败时仍启动轮询，页面本身继续可用。
    }
    this.startTimer();
    this.pollSniffed();
  }

  private startTimer(): void {
    this.stopTimer();
    this.timerId = setInterval(() => {
      this.pollSniffed();
    }, 1500);
  }

  async pollSniffed(): Promise<void> {
    if (this.disposed) {
      return;
    }
    try {
      const raw = await this.controller.runJavaScript(SNIFF_POLL_SCRIPT);
      if (raw.length === 0) {
        return;
      }
      const parsed = JSON.parse(raw) as SniffedMediaRaw[];
      if (!Array.isArray(parsed)) {
        return;
      }
      for (const item of parsed) {
        const url = item.url ?? '';
        const contentType = item.contentType ?? '';
        const pageUrl = item.pageUrl ?? this.currentUrl;
        if (isLikelyMediaUrl(url, contentType)) {
          this.appendSniffed(url, contentType, pageUrl);
        }
      }
    } catch (error) {
      // 页面尚未就绪或脚本返回非 JSON 时忽略本次轮询。
    }
  }

  private appendSniffed(url: string, contentType: string, pageUrl: string): void {
    for (const existing of this.sniffed) {
      if (existing.url === url) {
        return;
      }
    }
    if (this.sniffed.length >= 120) {
      return;
    }
    const media: SniffedMedia = { url: url, contentType: contentType, pageUrl: pageUrl };
    const next = this.sniffed.slice();
    next.push(media);
    this.sniffed = next;
    this.statusMessage = `已嗅探到 ${next.length} 个候选媒体地址。`;
  }

  async play(media: SniffedMedia): Promise<void> {
    let cookie = '';
    try {
      cookie = await webview.WebCookieManager.fetchCookie(media.url);
    } catch (error) {
      cookie = '';
    }
    let headers: PlayHeaders = {};
    if (media.pageUrl.length > 0) {
      headers.Referer = media.pageUrl;
    }
    if (cookie.length > 0) {
      headers.Cookie = cookie;
    }
    const hasHeaders = (headers.Referer !== undefined) || (headers.Cookie !== undefined);
    const title = media.pageUrl.length > 0 ? `网页嗅探 · ${media.pageUrl}` : '网页嗅探媒体';
    const request: PlayRequest = {
      title: title,
      subtitle: media.contentType.length === 0 ? '网页嗅探媒体' : media.contentType,
      url: media.url,
      mediaType: 'webview',
      startRate: 1.0
    };
    if (hasHeaders) {
      request.headers = headers;
    }
    getRuntime().pendingPlayRequest = request;
    router.pushUrl({ url: 'pages/PlayerPage' });
  }

  build() {
    Column({ space: 10 }) {
      Row({ space: 8 }) {
        Button('返回')
          .fontSize(12)
          .backgroundColor('#E5E7EB')
          .fontColor('#111827')
          .onClick(() => {
            router.back();
          })
        Text('网页嗅探（ArkWeb）')
          .fontSize(16)
          .fontWeight(FontWeight.Medium)
          .layoutWeight(1)
      }
      .width('100%')

      Row({ space: 8 }) {
        TextInput({ text: this.urlText, placeholder: 'https://...' })
          .onChange((value: string) => {
            this.urlText = value;
          })
          .layoutWeight(1)
        Button('打开')
          .fontSize(12)
          .onClick(() => {
            this.openPage();
          })
      }
      .width('100%')

      if (this.currentUrl.length > 0) {
        Text(`页面：${this.currentUrl}`)
          .fontSize(11)
          .fontColor('#6B7280')
          .maxLines(2)
          .width('100%')
      }
      MessageArea({ status: this.statusMessage, error: this.errorMessage })

      Web({ src: 'about:blank', controller: this.controller })
        .javaScriptAccess(true)
        .domStorageAccess(true)
        .onPageBegin((event: OnPageBeginEvent) => {
          this.isLoading = true;
          this.currentUrl = event.url;
        })
        .onPageEnd((event: OnPageEndEvent) => {
          this.afterPageEnd(event.url);
        })
        .width('100%')
        .height(320)
        .borderRadius(10)

      Text(`嗅探到的候选媒体（${this.sniffed.length}）`)
        .fontSize(14)
        .fontWeight(FontWeight.Medium)
        .width('100%')

      if (this.sniffed.length === 0) {
        Text('尚未发现候选媒体。仅能观察到页面脚本/DOM/资源计时暴露的地址，不保证捕获所有加密或分片流。')
          .fontSize(11)
          .fontColor('#6B7280')
          .width('100%')
      } else {
        Scroll() {
          Column({ space: 8 }) {
            ForEach(this.sniffed, (media: SniffedMedia) => {
              Column({ space: 4 }) {
                Text(media.url)
                  .fontSize(10)
                  .maxLines(3)
                  .width('100%')
                Text(media.contentType.length === 0 ? '未知 Content-Type' : media.contentType)
                  .fontSize(10)
                  .fontColor('#6B7280')
                  .width('100%')
                Button('播放')
                  .fontSize(11)
                  .onClick(() => {
                    this.play(media);
                  })
              }
              .padding(8)
              .backgroundColor('#F9FAFB')
              .borderRadius(8)
              .width('100%')
              .alignItems(HorizontalAlign.Start)
            }, (media: SniffedMedia) => media.url)
          }
          .width('100%')
        }
        .layoutWeight(1)
        .width('100%')
      }
    }
    .padding(12)
    .width('100%')
    .height('100%')
    .backgroundColor('#F3F4F6')
    .alignItems(HorizontalAlign.Start)
  }
}
