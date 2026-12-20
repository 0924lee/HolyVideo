import Foundation
import SwiftUI
import UIKit
import WebKit
import HvCoreKit

struct SniffedMedia: Identifiable, Equatable {
    let url: String
    let contentType: String
    let pageUrl: String

    var id: String { url }
}

private final class WebSniffDelegate: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
    weak var model: WebSniffModel?

    override init() {
        super.init()
    }

    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
        let target = model
        MainActor.assumeIsolated {
            if let target = target {
                target.handleDidStart()
            }
        }
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        let target = model
        MainActor.assumeIsolated {
            if let target = target {
                let url = webView.url?.absoluteString ?? ""
                let title = webView.title ?? ""
                target.handleDidFinish(url: url, title: title)
            }
        }
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        let target = model
        let cancelled = (error as NSError).code == NSURLErrorCancelled
        let message = error.localizedDescription
        MainActor.assumeIsolated {
            if let target = target {
                target.handleFailure(message: message, cancelled: cancelled)
            }
        }
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        let target = model
        let cancelled = (error as NSError).code == NSURLErrorCancelled
        let message = error.localizedDescription
        MainActor.assumeIsolated {
            if let target = target {
                target.handleFailure(message: message, cancelled: cancelled)
            }
        }
    }

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        let target = model
        MainActor.assumeIsolated {
            if let target = target {
                target.handleScriptMessage(message)
            }
        }
    }
}

/// WKWebView 封装与视频嗅探：注入脚本观察 DOM 媒体标签、fetch/XHR 与 performance resource entries。
@MainActor
final class WebSniffModel: ObservableObject {
    let webView: WKWebView
    private let contentController: WKUserContentController
    private let delegate: WebSniffDelegate

    @Published var isLoading = false
    @Published var currentURL = ""
    @Published var pageTitle = ""
    @Published var status = ""
    @Published var errorMessage = ""
    @Published var sniffed: [SniffedMedia] = []

    private static let injectedJS = #"""
    (function() {
      function report(url, contentType) {
        try {
          if (!url || typeof url !== 'string') return;
          if (url.indexOf('blob:') === 0 || url.indexOf('data:') === 0) return;
          window.webkit.messageHandlers.hvSniffer.postMessage({
            url: url,
            contentType: contentType || '',
            pageUrl: location.href
          });
        } catch (e) {}
      }
      try {
        var origFetch = window.fetch;
        if (origFetch) {
          window.fetch = function(input, init) {
            try {
              var raw = typeof input === 'string' ? input : (input && input.url) || '';
              if (raw) report(new URL(raw, location.href).href, '');
            } catch (e) {}
            return origFetch.apply(this, arguments);
          };
        }
        var origOpen = XMLHttpRequest.prototype.open;
        XMLHttpRequest.prototype.open = function(method, url) {
          try {
            if (url) report(new URL(String(url), location.href).href, '');
          } catch (e) {}
          return origOpen.apply(this, arguments);
        };
        function scan() {
          try {
            var nodes = document.querySelectorAll('video, source, a');
            for (var i = 0; i < nodes.length; i++) {
              var el = nodes[i];
              var raw = el.currentSrc || el.src || el.href || '';
              if (!raw) continue;
              if (/\.(mp4|m3u8|mpd|webm|mov|mkv|ts|flv)(\?|#|$)/i.test(raw)) {
                var type = el.tagName === 'VIDEO' ? 'video/*' : '';
                report(new URL(raw, location.href).href, type);
              }
            }
            if (window.performance && performance.getEntriesByType) {
              var entries = performance.getEntriesByType('resource');
              for (var j = 0; j < entries.length; j++) {
                var name = entries[j] && entries[j].name;
                if (!name) continue;
                if (/\.(mp4|m3u8|mpd|webm|mov|mkv|ts|flv)(\?|#|$)/i.test(name)) {
                  report(name, entries[j].initiatorType === 'video' ? 'video/*' : '');
                }
              }
            }
          } catch (e) {}
        }
        document.addEventListener('DOMContentLoaded', scan);
        window.addEventListener('load', scan);
        setInterval(scan, 1500);
      } catch (e) {}
    })();
    """#

    init() {
        let controller = WKUserContentController()
        let delegate = WebSniffDelegate()
        controller.addUserScript(WKUserScript(
            source: WebSniffModel.injectedJS,
            injectionTime: .atDocumentStart,
            forMainFrameOnly: false
        ))
        controller.add(delegate, name: "hvSniffer")
        let configuration = WKWebViewConfiguration()
        configuration.userContentController = controller
        configuration.allowsInlineMediaPlayback = true
        self.contentController = controller
        self.delegate = delegate
        self.webView = WKWebView(frame: .zero, configuration: configuration)
        delegate.model = self
        self.webView.navigationDelegate = delegate
        status = "在下方输入网页地址后点击“打开”；页面加载期间会持续观察候选媒体地址。"
    }

    func load(_ input: String) {
        let trimmed = input.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            errorMessage = "请输入要打开的网页地址。"
            return
        }
        var normalized = trimmed
        let lower = normalized.lowercased()
        if !lower.hasPrefix("http://") && !lower.hasPrefix("https://") {
            normalized = "https://" + normalized
        }
        guard let url = URL(string: normalized),
              let scheme = url.scheme?.lowercased(),
              scheme == "http" || scheme == "https",
              let host = url.host,
              !host.isEmpty else {
            errorMessage = "网页地址无效：\(input)"
            return
        }
        errorMessage = ""
        isLoading = true
        status = "正在打开网页…"
        webView.load(URLRequest(url: url))
    }

    func cookieHeader(for url: URL) async -> String? {
        let host = url.host?.lowercased() ?? ""
        return await withCheckedContinuation { (continuation: CheckedContinuation<String?, Never>) in
            webView.configuration.websiteDataStore.httpCookieStore.getAllCookies { cookies in
                var parts: [String] = []
                for cookie in cookies {
                    var domain = cookie.domain.lowercased()
                    if domain.hasPrefix(".") {
                        domain.removeFirst()
                    }
                    if host == domain || host.hasSuffix("." + domain) {
                        if !cookie.name.isEmpty {
                            parts.append("\(cookie.name)=\(cookie.value)")
                        }
                    }
                }
                continuation.resume(returning: parts.isEmpty ? nil : parts.joined(separator: "; "))
            }
        }
    }

    func handleDidStart() {
        isLoading = true
        status = "正在加载网页…"
    }

    func handleDidFinish(url: String, title: String) {
        isLoading = false
        currentURL = url
        pageTitle = title
        status = "网页已加载：\(currentURL)"
    }

    func handleFailure(message: String, cancelled: Bool) {
        isLoading = false
        if cancelled {
            return
        }
        errorMessage = "网页加载失败：\(message)"
    }

    func handleScriptMessage(_ message: WKScriptMessage) {
        guard let body = message.body as? [String: Any] else { return }
        let url = (body["url"] as? String) ?? ""
        let contentType = (body["contentType"] as? String) ?? ""
        let pageUrl = (body["pageUrl"] as? String) ?? ""
        guard MediaUrlSniffer.isLikelyMediaUrl(url, contentType: contentType) else { return }
        appendSniffed(url: url, contentType: contentType, pageUrl: pageUrl)
    }

    private func appendSniffed(url: String, contentType: String, pageUrl: String) {
        if sniffed.contains(where: { $0.url == url }) {
            return
        }
        if sniffed.count >= 120 {
            return
        }
        let resolvedPage = pageUrl.isEmpty ? currentURL : pageUrl
        sniffed.append(SniffedMedia(url: url, contentType: contentType, pageUrl: resolvedPage))
        status = "已嗅探到 \(sniffed.count) 个候选媒体地址。"
    }
}

@MainActor
struct SnifferWebView: UIViewRepresentable {
    typealias UIViewType = WKWebView
    let webView: WKWebView

    func makeUIView(context: Context) -> WKWebView {
        webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {}
}

@MainActor
struct WebSniffView: View {
    @EnvironmentObject private var runtime: AppRuntime
    @StateObject private var model = WebSniffModel()
    @State private var urlText = "https://example.com/"
    @State private var playing: PlaySession?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                SectionCard("打开网页") {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(spacing: 8) {
                            TextField("https://...", text: $urlText)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .keyboardType(.URL)
                                .textFieldStyle(.roundedBorder)
                            Button("打开") {
                                model.load(urlText)
                            }
                            .buttonStyle(.borderedProminent)
                        }
                        if model.isLoading {
                            ProgressView("正在加载…")
                        }
                        if !model.pageTitle.isEmpty {
                            Text("标题：\(model.pageTitle)").font(.caption).foregroundColor(.secondary)
                        }
                        if !model.currentURL.isEmpty {
                            Text("页面：\(model.currentURL)").font(.caption2).foregroundColor(.secondary).lineLimit(2)
                        }
                        MessageArea(status: model.status, error: model.errorMessage)
                    }
                }

                SnifferWebView(webView: model.webView)
                    .frame(height: 340)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                            .stroke(Color.secondary.opacity(0.25), lineWidth: 1)
                    )

                SectionCard("嗅探到的候选媒体（\(model.sniffed.count)）") {
                    if model.sniffed.isEmpty {
                        Text("尚未发现候选媒体。仅能观察到页面脚本/DOM/资源计时暴露的地址，不保证捕获所有加密或分片流。")
                            .font(.caption)
                            .foregroundColor(.secondary)
                    } else {
                        VStack(alignment: .leading, spacing: 8) {
                            ForEach(model.sniffed) { media in
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(media.url)
                                        .font(.caption2)
                                        .lineLimit(3)
                                    Text(media.contentType.isEmpty ? "未知 Content-Type" : media.contentType)
                                        .font(.caption2)
                                        .foregroundColor(.secondary)
                                    HStack {
                                        Button("播放") {
                                            _ = Task { await play(media) }
                                        }
                                        .buttonStyle(.borderedProminent)
                                        .controlSize(.small)
                                        Spacer()
                                    }
                                }
                                .padding(8)
                                .background(Color(uiColor: UIColor.tertiarySystemBackground))
                                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                            }
                        }
                    }
                }

                Text("说明：iOS WKWebView 不提供公开的网络响应拦截 API，本工具通过注入脚本观察 DOM 视频标签、fetch/XHR 与 performance resource entries；需要登录或复杂反爬的页面建议使用插件源获取精确播放地址。Cookie 仅用于本地回环代理请求，不写入日志。")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }
            .padding(16)
        }
        .navigationTitle("网页嗅探")
        .navigationBarTitleDisplayMode(.inline)
        .fullScreenCover(item: $playing) { session in
            PlayerView(request: session.request)
                .environmentObject(runtime)
        }
    }

    private func play(_ media: SniffedMedia) async {
        var headers: [String: String] = [:]
        if !media.pageUrl.isEmpty {
            headers["Referer"] = media.pageUrl
        }
        if let target = URL(string: media.url),
           let cookies = await model.cookieHeader(for: target),
           !cookies.isEmpty {
            headers["Cookie"] = cookies
        }
        let title = model.pageTitle.isEmpty ? "网页嗅探媒体" : model.pageTitle
        var parts: [String] = []
        if !media.contentType.isEmpty {
            parts.append(media.contentType)
        }
        if !media.pageUrl.isEmpty {
            parts.append("来源：\(media.pageUrl)")
        }
        let request = PlayRequest(
            title: title,
            subtitle: parts.joined(separator: " · "),
            url: media.url,
            headers: headers.isEmpty ? nil : headers,
            mediaType: "webview",
            startRate: 1.0
        )
        playing = PlaySession(request: request)
    }
}
