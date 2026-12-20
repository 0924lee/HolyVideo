import Foundation
import SwiftUI
import UniformTypeIdentifiers
import UIKit
import HvCoreKit

@MainActor
struct PluginView: View {
    @EnvironmentObject private var runtime: AppRuntime

    @State private var key = "Leehaven"
    @State private var script = ""
    @State private var loadedKey: String?
    @State private var manifest: PluginManifest?
    @State private var feedKey = "home"
    @State private var pageText = "1"
    @State private var searchKeyword = ""
    @State private var items: [PluginItem] = []
    @State private var detail: PluginDetail?
    @State private var episodes: [PluginChapter] = []
    @State private var selectedEpisode = "_"
    @State private var videos: [PluginVideo] = []
    @State private var statusMessage = ""
    @State private var errorMessage = ""
    @State private var isBusy = false
    @State private var showScriptImporter = false
    @State private var playing: PlaySession?

    private var scriptContentType: UTType {
        UTType(filenameExtension: "js") ?? .plainText
    }

    private var feedOptions: [String] {
        let keys = (manifest?.feeds ?? []).map(\.key).filter { !$0.isEmpty }
        if !keys.isEmpty {
            return keys
        }
        return feedKey.isEmpty ? ["home"] : [feedKey]
    }

    private var resourceSummary: String {
        let runtimeURL = Bundle.main.url(forResource: "park_runtime", withExtension: "js")
        let sampleURL = Bundle.main.url(forResource: "leehaven", withExtension: "js")
        let runtimeText = runtimeURL == nil ? "park_runtime.js 缺失" : "park_runtime.js 已随包"
        let sampleText = sampleURL == nil ? "leehaven.js 缺失" : "leehaven.js 已随包"
        return "内置资源：\(runtimeText) · \(sampleText)（运行时由 core 内嵌 rquickjs 执行）"
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    SectionCard {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("插件源（Park 脚本）").font(.headline)
                            Text("由 core 内嵌 rquickjs 执行 park_runtime.js 与 Park 插件脚本，支持加载、首页、搜索、详情、分集与播放地址提取。")
                                .font(.footnote)
                                .foregroundColor(.secondary)
                            Text(resourceSummary)
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                    }

                    SectionCard("加载插件脚本") {
                        VStack(alignment: .leading, spacing: 8) {
                            TextField("插件 key（例如 Leehaven）", text: $key)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                            TextEditor(text: $script)
                                .font(.system(.caption, design: .monospaced))
                                .frame(minHeight: 120, maxHeight: 170)
                                .overlay(
                                    RoundedRectangle(cornerRadius: 6, style: .continuous)
                                        .stroke(Color.secondary.opacity(0.3), lineWidth: 1)
                                )
                            HStack(spacing: 8) {
                                Button("载入内置 Leehaven") {
                                    loadSample()
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)

                                Button("选择 .js 文件") {
                                    showScriptImporter = true
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                                Spacer()
                            }
                            HStack(spacing: 8) {
                                Button("加载插件") {
                                    _ = Task { await loadPlugin() }
                                }
                                .buttonStyle(.borderedProminent)

                                Button("卸载插件") {
                                    _ = Task { await unloadPlugin() }
                                }
                                .buttonStyle(.bordered)

                                if isBusy {
                                    ProgressView()
                                }
                            }
                            if let manifest = manifest {
                                Text(manifest.displaySummary())
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                                    .textSelection(.enabled)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                            }
                        }
                    }

                    if manifest != nil {
                        SectionCard("首页 / 搜索") {
                            VStack(alignment: .leading, spacing: 8) {
                                HStack(spacing: 8) {
                                    Text("首页列表").font(.subheadline)
                                    Picker("首页列表", selection: $feedKey) {
                                        ForEach(feedOptions, id: \.self) { value in
                                            Text(value).tag(value)
                                        }
                                    }
                                    .pickerStyle(.menu)
                                    Spacer()
                                }
                                HStack(spacing: 8) {
                                    FieldRow("页码") {
                                        TextField("1", text: $pageText)
                                            .keyboardType(.numberPad)
                                            .textFieldStyle(.roundedBorder)
                                            .frame(width: 72)
                                    }
                                    Button("拉取首页") {
                                        _ = Task { await loadFeed() }
                                    }
                                    .buttonStyle(.bordered)
                                    Spacer()
                                }
                                HStack(spacing: 8) {
                                    TextField("搜索关键词", text: $searchKeyword)
                                        .textInputAutocapitalization(.never)
                                        .autocorrectionDisabled()
                                        .textFieldStyle(.roundedBorder)
                                    Button("搜索") {
                                        _ = Task { await searchPlugins() }
                                    }
                                    .buttonStyle(.bordered)
                                }

                                if items.isEmpty {
                                    Text("没有条目。列表只展示当前页结果。")
                                        .font(.caption)
                                        .foregroundColor(.secondary)
                                } else {
                                    VStack(alignment: .leading, spacing: 0) {
                                        ForEach(items.indices, id: \.self) { index in
                                            let item = items[index]
                                            HStack(alignment: .top, spacing: 8) {
                                                VStack(alignment: .leading, spacing: 2) {
                                                    Text(item.title.isEmpty ? item.id : item.title)
                                                        .font(.subheadline)
                                                        .fontWeight(.medium)
                                                    Text(item.description.isEmpty ? "id：\(item.id)" : "id：\(item.id) · \(item.description)")
                                                        .font(.caption)
                                                        .foregroundColor(.secondary)
                                                        .lineLimit(2)
                                                }
                                                Spacer()
                                                Button("详情") {
                                                    _ = Task { await loadDetail(item) }
                                                }
                                                .buttonStyle(.bordered)
                                                .controlSize(.small)
                                            }
                                            .padding(.vertical, 6)
                                            if index < items.count - 1 {
                                                Divider()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if let detail = detail {
                        SectionCard("作品详情与播放地址") {
                            VStack(alignment: .leading, spacing: 8) {
                                Text(detail.displaySummary())
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                                    .textSelection(.enabled)
                                if !detail.tags.isEmpty {
                                    HStack(spacing: 4) {
                                        ForEach(detail.tags, id: \.self) { tag in
                                            TagChip(text: tag)
                                        }
                                    }
                                }
                                HStack(spacing: 8) {
                                    Text("分集").font(.subheadline)
                                    Picker("分集", selection: $selectedEpisode) {
                                        if episodes.isEmpty {
                                            Text("默认（_）").tag("_")
                                        } else {
                                            ForEach(episodes, id: \.id) { chapter in
                                                Text(chapter.title.isEmpty ? chapter.id : "\(chapter.title)（\(chapter.id)）")
                                                    .tag(chapter.id)
                                            }
                                        }
                                    }
                                    .pickerStyle(.menu)
                                    Spacer()
                                    Button("提取播放地址") {
                                        _ = Task { await loadVideos() }
                                    }
                                    .buttonStyle(.borderedProminent)
                                    .controlSize(.small)
                                }
                                if videos.isEmpty {
                                    Text("尚未提取播放地址。点击“提取播放地址”调用 plugin.videos。")
                                        .font(.caption)
                                        .foregroundColor(.secondary)
                                } else {
                                    VStack(alignment: .leading, spacing: 8) {
                                        ForEach(videos.indices, id: \.self) { index in
                                            let video = videos[index]
                                            HStack(alignment: .top, spacing: 8) {
                                                VStack(alignment: .leading, spacing: 2) {
                                                    Text(video.displayLabel())
                                                        .font(.subheadline)
                                                        .fontWeight(.medium)
                                                    Text(video.url)
                                                        .font(.caption2)
                                                        .foregroundColor(.secondary)
                                                        .lineLimit(3)
                                                    if let headers = video.headers, !headers.isEmpty {
                                                        let summary = headers.map { "\($0.key)=\($0.value)" }.joined(separator: ", ")
                                                        Text("请求头：\(summary)")
                                                            .font(.caption2)
                                                            .foregroundColor(.secondary)
                                                            .lineLimit(2)
                                                    }
                                                }
                                                Spacer()
                                                Button("播放") {
                                                    playVideo(video)
                                                }
                                                .buttonStyle(.borderedProminent)
                                                .controlSize(.small)
                                            }
                                            .padding(8)
                                            .background(Color(uiColor: UIColor.tertiarySystemBackground))
                                            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SectionCard("WKWebView 网页辅助与视频嗅探") {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("在真实 WKWebView 中打开需要网页验证的站点，通过注入脚本观察 DOM 媒体标签、fetch/XHR 与资源计时中的候选视频地址；点击播放时附带来源页面 Referer 与 WebView Cookie 经本地回环代理转发。")
                                .font(.footnote)
                                .foregroundColor(.secondary)
                            NavigationLink(destination: WebSniffView()) {
                                Label("打开网页嗅探工具", systemImage: "safari")
                            }
                            .buttonStyle(.bordered)
                        }
                    }

                    MessageArea(status: statusMessage, error: errorMessage)
                }
                .padding(16)
            }
            .navigationTitle("插件")
            .fileImporter(
                isPresented: $showScriptImporter,
                allowedContentTypes: [scriptContentType]
            ) { result in
                _ = Task { await handleScriptImport(result) }
            }
            .task {
                await loadSampleIfNeeded()
            }
            .fullScreenCover(item: $playing) { session in
                PlayerView(request: session.request)
                    .environmentObject(runtime)
            }
        }
    }

    private func loadSampleIfNeeded() async {
        if script.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            loadSample()
        }
    }

    private func loadSample() {
        guard let url = Bundle.main.url(forResource: "leehaven", withExtension: "js") else {
            errorMessage = "应用包内缺少 leehaven.js。"
            return
        }
        do {
            script = try String(contentsOf: url, encoding: .utf8)
            if key.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                key = "Leehaven"
            }
            statusMessage = "已载入内置 Leehaven.js 脚本。"
            errorMessage = ""
        } catch {
            errorMessage = "读取内置脚本失败：\(error.localizedDescription)"
        }
    }

    private func handleScriptImport(_ result: Result<URL, Error>) async {
        switch result {
        case .failure(let error):
            errorMessage = "选择脚本失败：\(error.localizedDescription)"
        case .success(let url):
            let accessing = url.startAccessingSecurityScopedResource()
            defer {
                if accessing {
                    url.stopAccessingSecurityScopedResource()
                }
            }
            do {
                let text = try String(contentsOf: url, encoding: .utf8)
                script = text
                if key.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    key = url.deletingPathExtension().lastPathComponent
                }
                statusMessage = "已读取脚本文件：\(url.lastPathComponent)"
                errorMessage = ""
            } catch {
                errorMessage = "读取脚本失败：\(ErrorDescriber.describe(error))"
            }
        }
    }

    private func loadPlugin() async {
        guard let plugins = runtime.plugins else {
            errorMessage = runtime.unavailableMessage
            return
        }
        let normalizedKey = key.trimmingCharacters(in: .whitespacesAndNewlines)
        if normalizedKey.isEmpty {
            errorMessage = "请填写插件 key（文件名去掉 .js 即可）。"
            return
        }
        if script.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            errorMessage = "请选择或粘贴 Park 插件脚本（.js）。"
            return
        }
        isBusy = true
        errorMessage = ""
        do {
            let loaded = try await plugins.load(key: normalizedKey, script: script)
            loadedKey = normalizedKey
            manifest = loaded
            let feeds = loaded.feeds ?? []
            if let preferred = feeds.first(where: { $0.key.caseInsensitiveCompare(loaded.defaultFeed) == .orderedSame })?.key {
                feedKey = preferred
            } else if let first = feeds.first?.key {
                feedKey = first
            } else {
                feedKey = loaded.defaultFeed.isEmpty ? "home" : loaded.defaultFeed
            }
            items = []
            detail = nil
            videos = []
            episodes = []
            selectedEpisode = "_"
            statusMessage = "插件已加载：\(loaded.name) v\(loaded.version)"
            runtime.logger.info("插件已加载：\(normalizedKey) \(loaded.name) v\(loaded.version)")
        } catch {
            errorMessage = ErrorDescriber.describe(error)
            runtime.logger.warn("插件加载失败：\(ErrorDescriber.describe(error))")
        }
        isBusy = false
    }

    private func unloadPlugin() async {
        guard let plugins = runtime.plugins else {
            errorMessage = runtime.unavailableMessage
            return
        }
        guard let currentKey = loadedKey else {
            statusMessage = "当前没有已加载的插件。"
            return
        }
        errorMessage = ""
        do {
            let unloaded = try await plugins.unload(key: currentKey)
            if unloaded {
                loadedKey = nil
                manifest = nil
                items = []
                videos = []
                detail = nil
                episodes = []
                selectedEpisode = "_"
                statusMessage = "插件已卸载。"
            } else {
                statusMessage = "插件未加载或已卸载。"
            }
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
    }

    private func loadFeed() async {
        guard let plugins = runtime.plugins else {
            errorMessage = runtime.unavailableMessage
            return
        }
        guard let currentKey = loadedKey else {
            errorMessage = "请先加载插件。"
            return
        }
        let feedValue = feedKey.trimmingCharacters(in: .whitespacesAndNewlines)
        if feedValue.isEmpty {
            errorMessage = "请选择首页列表 key。"
            return
        }
        guard let page = Int(pageText.trimmingCharacters(in: .whitespacesAndNewlines)), page >= 1 else {
            errorMessage = "页码必须是大于 0 的整数。"
            return
        }
        isBusy = true
        errorMessage = ""
        do {
            let result = try await plugins.feed(key: currentKey, feed: feedValue, page: page)
            items = result.items
            statusMessage = "首页 \(feedValue) 第 \(result.page) 页：\(result.items.count) 条" + (result.hasNext ? "（有下一页）" : "")
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isBusy = false
    }

    private func searchPlugins() async {
        guard let plugins = runtime.plugins else {
            errorMessage = runtime.unavailableMessage
            return
        }
        guard let currentKey = loadedKey else {
            errorMessage = "请先加载插件。"
            return
        }
        let keyword = searchKeyword.trimmingCharacters(in: .whitespacesAndNewlines)
        if keyword.isEmpty {
            errorMessage = "请输入搜索关键词。"
            return
        }
        guard let page = Int(pageText.trimmingCharacters(in: .whitespacesAndNewlines)), page >= 1 else {
            errorMessage = "页码必须是大于 0 的整数。"
            return
        }
        isBusy = true
        errorMessage = ""
        do {
            let result = try await plugins.search(key: currentKey, keyword: keyword, page: page)
            items = result.items
            statusMessage = "搜索“\(keyword)”第 \(result.page) 页：\(result.items.count) 条" + (result.hasNext ? "（有下一页）" : "")
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isBusy = false
    }

    private func loadDetail(_ item: PluginItem) async {
        guard let plugins = runtime.plugins else {
            errorMessage = runtime.unavailableMessage
            return
        }
        guard let currentKey = loadedKey else {
            errorMessage = "请先加载插件。"
            return
        }
        let id = item.id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? item.title : item.id
        if id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            errorMessage = "条目缺少 id。"
            return
        }
        isBusy = true
        errorMessage = ""
        do {
            let loadedDetail = try await plugins.detail(key: currentKey, id: id)
            detail = loadedDetail
            episodes = loadedDetail.chapters
            selectedEpisode = loadedDetail.chapters.first?.id ?? "_"
            videos = []
            statusMessage = "详情：\(loadedDetail.title.isEmpty ? id : loadedDetail.title)"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isBusy = false
    }

    private func loadVideos() async {
        guard let plugins = runtime.plugins else {
            errorMessage = runtime.unavailableMessage
            return
        }
        guard let currentKey = loadedKey, let loadedDetail = detail else {
            errorMessage = "请先加载插件并打开作品详情。"
            return
        }
        let id = loadedDetail.id.isEmpty ? loadedDetail.title : loadedDetail.id
        if id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            errorMessage = "作品详情缺少 id。"
            return
        }
        isBusy = true
        errorMessage = ""
        do {
            let list = try await plugins.videos(key: currentKey, id: id, episodeId: selectedEpisode)
            videos = list
            statusMessage = "获取到 \(list.count) 个播放地址。"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isBusy = false
    }

    private func playVideo(_ video: PluginVideo) {
        if video.url.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            errorMessage = "该播放地址为空。"
            return
        }
        let title = (detail?.title ?? "").isEmpty ? "插件视频" : (detail?.title ?? "插件视频")
        let request = PlayRequest(
            title: title,
            subtitle: video.displayLabel(),
            url: video.url,
            headers: video.headers,
            mediaType: "plugin",
            startRate: 1.0
        )
        playing = PlaySession(request: request)
    }
}
