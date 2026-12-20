import Foundation
import SwiftUI
import UIKit
import UniformTypeIdentifiers
import HvCoreKit

@MainActor
struct LibraryHomeView: View {
    @EnvironmentObject private var runtime: AppRuntime
    @State private var catalogs: [CatalogRecord] = []
    @State private var statusMessage = ""
    @State private var errorMessage = ""
    @State private var isLoading = false
    @State private var showImporter = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    SectionCard {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("本地片库").font(.headline)
                            Text("导入/导出 HolyVideo JSON，浏览本机目录与片段，搜索、筛选、分组与收藏；收藏和历史只保存在本机 SQLite，不回写外部站点。")
                                .font(.footnote)
                                .foregroundColor(.secondary)
                            HStack(spacing: 10) {
                                Button {
                                    showImporter = true
                                } label: {
                                    Label("导入 JSON", systemImage: "square.and.arrow.down")
                                }
                                .buttonStyle(.borderedProminent)
                                .disabled(runtime.client == nil)

                                Button {
                                    _ = Task { await reload() }
                                } label: {
                                    Label("刷新", systemImage: "arrow.clockwise")
                                }
                                .buttonStyle(.bordered)

                                if isLoading {
                                    ProgressView()
                                }
                            }
                        }
                    }

                    SectionCard("快捷入口") {
                        VStack(spacing: 0) {
                            NavigationLink(destination: FavoritesView()) {
                                HStack {
                                    Label("收藏", systemImage: "heart")
                                    Spacer()
                                    Image(systemName: "chevron.right").foregroundColor(.secondary)
                                }
                                .padding(.vertical, 8)
                            }
                            .buttonStyle(.plain)
                            Divider()
                            NavigationLink(destination: HistoryView()) {
                                HStack {
                                    Label("观看历史", systemImage: "clock.arrow.circlepath")
                                    Spacer()
                                    Image(systemName: "chevron.right").foregroundColor(.secondary)
                                }
                                .padding(.vertical, 8)
                            }
                            .buttonStyle(.plain)
                        }
                    }

                    SectionCard("目录（\(catalogs.count)）") {
                        if catalogs.isEmpty {
                            Text(isLoading ? "正在加载…" : "还没有导入目录。点击“导入 JSON”选择 HolyVideo 目录文件，或在“采集”页生成并导入目录。")
                                .font(.footnote)
                                .foregroundColor(.secondary)
                        } else {
                            VStack(spacing: 0) {
                                ForEach(catalogs) { catalog in
                                    NavigationLink(destination: CatalogDetailView(catalog: catalog)) {
                                        HStack(alignment: .top, spacing: 8) {
                                            VStack(alignment: .leading, spacing: 3) {
                                                Text(catalog.displayTitle)
                                                    .font(.body)
                                                    .fontWeight(.medium)
                                                    .foregroundColor(.primary)
                                                Text(catalog.summary)
                                                    .font(.caption)
                                                    .foregroundColor(.secondary)
                                                if !catalog.sourceAccounts.isEmpty {
                                                    Text("@\(catalog.sourceAccounts)")
                                                        .font(.caption2)
                                                        .foregroundColor(.secondary)
                                                }
                                            }
                                            Spacer()
                                            Image(systemName: "chevron.right")
                                                .foregroundColor(.secondary)
                                                .padding(.top, 4)
                                        }
                                        .padding(.vertical, 8)
                                    }
                                    .buttonStyle(.plain)
                                    if catalog.id != catalogs.last?.id {
                                        Divider()
                                    }
                                }
                            }
                        }
                    }

                    MessageArea(status: statusMessage, error: errorMessage)
                }
                .padding(16)
            }
            .navigationTitle("片库")
            .fileImporter(
                isPresented: $showImporter,
                allowedContentTypes: [.json, .plainText]
            ) { result in
                _ = Task { await handleImport(result) }
            }
            .task {
                await reload()
            }
        }
    }

    private func reload() async {
        guard let service = runtime.catalogs else {
            return
        }
        isLoading = true
        errorMessage = ""
        do {
            catalogs = try await service.listCatalogs()
            statusMessage = "共 \(catalogs.count) 个目录。"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isLoading = false
    }

    private func handleImport(_ result: Result<URL, Error>) async {
        switch result {
        case .failure(let error):
            errorMessage = "选择文件失败：\(error.localizedDescription)"
        case .success(let url):
            guard let service = runtime.catalogs else {
                errorMessage = runtime.unavailableMessage
                return
            }
            let accessing = url.startAccessingSecurityScopedResource()
            defer {
                if accessing {
                    url.stopAccessingSecurityScopedResource()
                }
            }
            isLoading = true
            errorMessage = ""
            do {
                let data = try Data(contentsOf: url)
                let text = String(data: data, encoding: .utf8) ?? String(decoding: data, as: UTF8.self)
                let imported = try await service.importCatalog(catalogJson: text, fileName: url.lastPathComponent)
                statusMessage = "已导入目录：\(imported.record.displayTitle)（\(imported.record.clipCount) 个片段）。"
                catalogs = try await service.listCatalogs()
            } catch {
                errorMessage = "导入失败：\(ErrorDescriber.describe(error))"
            }
            isLoading = false
        }
    }
}

@MainActor
struct CatalogDetailView: View {
    let catalog: CatalogRecord
    @EnvironmentObject private var runtime: AppRuntime
    @Environment(\.dismiss) private var dismiss

    @State private var clips: [ClipRecord] = []
    @State private var searchText = ""
    @State private var filterMode = CatalogQuery.filterAll
    @State private var groupBy = CatalogQuery.groupNone
    @State private var favoriteKeys: Set<String> = []
    @State private var historyPositions: [String: Int64] = [:]
    @State private var statusMessage = ""
    @State private var errorMessage = ""
    @State private var isLoading = false
    @State private var showExporter = false
    @State private var exportDocument: TextFileDocument?
    @State private var exportFileName = "catalog.json"
    @State private var playing: PlaySession?

    private var groups: [ClipGroup] {
        CatalogQuery.filterAndGroup(clips: clips, searchText: searchText, filterMode: filterMode, groupBy: groupBy)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                SectionCard {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(catalog.displayTitle).font(.headline)
                        Text(catalog.summary).font(.caption).foregroundColor(.secondary)
                        if !catalog.sourceAccounts.isEmpty {
                            Text("账号：@\(catalog.sourceAccounts)").font(.caption2).foregroundColor(.secondary)
                        }
                    }
                }

                SectionCard("搜索、筛选与分组") {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(spacing: 6) {
                            Image(systemName: "magnifyingglass").foregroundColor(.secondary)
                            TextField("搜索标题 / 账号 / 帖子 id", text: $searchText)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                            if !searchText.isEmpty {
                                Button {
                                    searchText = ""
                                } label: {
                                    Image(systemName: "xmark.circle.fill").foregroundColor(.secondary)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(8)
                        .background(Color(uiColor: UIColor.tertiarySystemBackground))
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

                        HStack(spacing: 12) {
                            Picker("筛选", selection: $filterMode) {
                                Text("全部").tag(CatalogQuery.filterAll)
                                Text("可播放").tag(CatalogQuery.filterPlayable)
                                Text("视频").tag(CatalogQuery.filterVideo)
                                Text("PikPak").tag(CatalogQuery.filterPikPak)
                                Text("Telegram").tag(CatalogQuery.filterTelegram)
                            }
                            .pickerStyle(.menu)
                            Spacer()
                            Picker("分组", selection: $groupBy) {
                                Text("不分组").tag(CatalogQuery.groupNone)
                                Text("按账号").tag(CatalogQuery.groupAccount)
                                Text("按类型").tag(CatalogQuery.groupMediaType)
                                Text("按日期").tag(CatalogQuery.groupDate)
                            }
                            .pickerStyle(.menu)
                            if isLoading {
                                ProgressView()
                            }
                        }
                    }
                }

                if groups.isEmpty {
                    SectionCard {
                        Text(isLoading ? "正在加载片段…" : "没有匹配的片段。")
                            .font(.footnote)
                            .foregroundColor(.secondary)
                    }
                } else {
                    ForEach(groups) { group in
                        SectionCard(groupBy == CatalogQuery.groupNone ? "片段（\(group.items.count)）" : "\(group.title)（\(group.items.count)）") {
                            VStack(alignment: .leading, spacing: 8) {
                                ForEach(group.items, id: \.itemKey) { clip in
                                    clipRow(clip)
                                }
                            }
                        }
                    }
                }

                MessageArea(status: statusMessage, error: errorMessage)
            }
            .padding(16)
        }
        .navigationTitle(catalog.displayTitle)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Menu {
                    Button {
                        _ = Task { await exportCatalog() }
                    } label: {
                        Label("导出 JSON", systemImage: "square.and.arrow.up")
                    }
                    Button(role: .destructive) {
                        _ = Task { await deleteCatalog() }
                    } label: {
                        Label("删除目录", systemImage: "trash")
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                }
            }
        }
        .task {
            await loadClips()
        }
        .fileExporter(
            isPresented: $showExporter,
            document: exportDocument,
            contentType: .json,
            defaultFilename: exportFileName
        ) { result in
            _ = Task { await handleExportResult(result) }
        }
        .fullScreenCover(item: $playing) { session in
            PlayerView(request: session.request)
                .environmentObject(runtime)
        }
    }

    private func clipRow(_ clip: ClipRecord) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .top, spacing: 8) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(clip.displayTitle)
                        .font(.subheadline)
                        .fontWeight(.medium)
                        .lineLimit(2)
                    Text(metaLine(clip))
                        .font(.caption)
                        .foregroundColor(.secondary)
                        .lineLimit(2)
                    HStack(spacing: 4) {
                        if !clip.mediaType.isEmpty { TagChip(text: clip.mediaType) }
                        if clip.possiblySensitive { TagChip(text: "敏感") }
                        if !clip.durationLabel.isEmpty { TagChip(text: clip.durationLabel) }
                        if !clip.resolutionLabel.isEmpty { TagChip(text: clip.resolutionLabel) }
                    }
                }
                Spacer()
                Button {
                    _ = Task { await toggleFavorite(clip) }
                } label: {
                    Image(systemName: favoriteKeys.contains(clip.itemKey) ? "heart.fill" : "heart")
                        .foregroundColor(.red)
                }
                .buttonStyle(.borderless)
            }
            HStack(spacing: 10) {
                Button {
                    play(clip)
                } label: {
                    Label("播放", systemImage: "play.fill")
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.small)

                if let position = historyPositions[clip.itemKey], position > 0 {
                    Text("上次进度 \(formatMilliseconds(position))")
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
                Spacer()
            }
        }
        .padding(10)
        .background(Color(uiColor: UIColor.tertiarySystemBackground))
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    private func metaLine(_ clip: ClipRecord) -> String {
        var parts: [String] = []
        if !clip.account.isEmpty { parts.append("@\(clip.account)") }
        if !clip.postId.isEmpty { parts.append("帖子 \(clip.postId)") }
        if !clip.createdAtShanghai.isEmpty { parts.append(clip.createdAtShanghai) }
        return parts.joined(separator: " · ")
    }

    private func play(_ clip: ClipRecord) {
        let position = historyPositions[clip.itemKey]
        let request = ClipPlayback.buildRequest(clip: clip, catalog: catalog, startPositionMs: position)
        playing = PlaySession(request: request)
    }

    private func loadClips() async {
        guard let service = runtime.catalogs else {
            errorMessage = runtime.unavailableMessage
            return
        }
        isLoading = true
        errorMessage = ""
        do {
            let loaded = try await service.loadClips(catalogId: catalog.id)
            clips = loaded.sorted { $0.sortIndex < $1.sortIndex }
            statusMessage = "\(catalog.displayTitle)：\(clips.count) 个片段。"
            await loadLibraryState()
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isLoading = false
    }

    private func loadLibraryState() async {
        guard let library = runtime.library else { return }
        if let favorites = try? await library.listFavorites() {
            favoriteKeys = Set(favorites.filter { $0.siteKey == catalog.id }.map(\.dramaId))
        }
        if let history = try? await library.listHistory() {
            var positions: [String: Int64] = [:]
            for record in history where record.siteKey == catalog.id {
                positions[record.dramaId] = record.positionMs
            }
            historyPositions = positions
        }
    }

    private func toggleFavorite(_ clip: ClipRecord) async {
        guard let library = runtime.library else {
            errorMessage = runtime.unavailableMessage
            return
        }
        do {
            if favoriteKeys.contains(clip.itemKey) {
                let removed = try await library.removeFavorite(siteKey: catalog.id, dramaId: clip.itemKey)
                if removed {
                    favoriteKeys.remove(clip.itemKey)
                    statusMessage = "已取消收藏。"
                }
            } else {
                let favorite = CatalogMapping.toFavorite(clip)
                try await library.addFavorite(favorite)
                favoriteKeys.insert(clip.itemKey)
                statusMessage = "已收藏：\(clip.displayTitle)"
            }
            errorMessage = ""
        } catch {
            errorMessage = "收藏操作失败：\(ErrorDescriber.describe(error))"
        }
    }

    private func handleExportResult(_ result: Result<URL, Error>) async {
        switch result {
        case .success:
            statusMessage = "已导出目录 JSON。"
        case .failure(let error):
            if (error as NSError).code != NSUserCancelledError {
                errorMessage = "导出失败：\(error.localizedDescription)"
            }
        }
    }

    private func exportCatalog() async {
        guard let service = runtime.catalogs else {
            errorMessage = runtime.unavailableMessage
            return
        }
        errorMessage = ""
        do {
            let json = try await service.exportCatalogJson(catalogId: catalog.id)
            exportDocument = TextFileDocument(text: json)
            exportFileName = "\(catalog.id).json"
            showExporter = true
        } catch {
            errorMessage = "导出失败：\(ErrorDescriber.describe(error))"
        }
    }

    private func deleteCatalog() async {
        guard let service = runtime.catalogs else {
            errorMessage = runtime.unavailableMessage
            return
        }
        errorMessage = ""
        do {
            let deleted = try await service.deleteCatalog(catalog.id)
            if deleted {
                statusMessage = "已删除目录记录。"
                dismiss()
            } else {
                statusMessage = "目录不存在或已被删除。"
            }
        } catch {
            errorMessage = "删除失败：\(ErrorDescriber.describe(error))"
        }
    }
}

@MainActor
struct FavoritesView: View {
    @EnvironmentObject private var runtime: AppRuntime
    @State private var favorites: [FavoriteRecord] = []
    @State private var statusMessage = ""
    @State private var errorMessage = ""
    @State private var isLoading = false
    @State private var playing: PlaySession?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                SectionCard {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("收藏只保存在本机 SQLite，不会回写到任何外部站点。")
                            .font(.footnote)
                            .foregroundColor(.secondary)
                        Button {
                            _ = Task { await reload() }
                        } label: {
                            Label("刷新", systemImage: "arrow.clockwise")
                        }
                        .buttonStyle(.bordered)
                    }
                }

                if favorites.isEmpty {
                    SectionCard {
                        Text(isLoading ? "正在加载…" : "还没有收藏。在目录片段行点击心形按钮即可收藏。")
                            .font(.footnote)
                            .foregroundColor(.secondary)
                    }
                } else {
                    ForEach(favorites, id: \.dramaId) { favorite in
                        SectionCard {
                            VStack(alignment: .leading, spacing: 6) {
                                Text(favorite.title.isEmpty ? favorite.dramaId : favorite.title)
                                    .font(.subheadline)
                                    .fontWeight(.medium)
                                Text("\(favorite.siteKey) · \(favorite.categoryTag.isEmpty ? "未分类" : favorite.categoryTag)")
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                                if !favorite.stream.isEmpty {
                                    Text(favorite.stream).font(.caption2).foregroundColor(.secondary).lineLimit(2)
                                }
                                HStack(spacing: 10) {
                                    Button {
                                        play(favorite)
                                    } label: {
                                        Label("播放", systemImage: "play.fill")
                                    }
                                    .buttonStyle(.borderedProminent)
                                    .controlSize(.small)
                                    Button(role: .destructive) {
                                        _ = Task { await remove(favorite) }
                                    } label: {
                                        Label("删除", systemImage: "trash")
                                    }
                                    .buttonStyle(.bordered)
                                    .controlSize(.small)
                                }
                            }
                        }
                    }
                }

                MessageArea(status: statusMessage, error: errorMessage)
            }
            .padding(16)
        }
        .navigationTitle("收藏")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            await reload()
        }
        .fullScreenCover(item: $playing) { session in
            PlayerView(request: session.request)
                .environmentObject(runtime)
        }
    }

    private func reload() async {
        guard let library = runtime.library else {
            errorMessage = runtime.unavailableMessage
            return
        }
        isLoading = true
        errorMessage = ""
        do {
            favorites = try await library.listFavorites()
            statusMessage = "共 \(favorites.count) 条收藏。"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isLoading = false
    }

    private func play(_ favorite: FavoriteRecord) {
        let request = PlayRequest(
            title: favorite.title.isEmpty ? favorite.dramaId : favorite.title,
            subtitle: favorite.categoryTag,
            url: favorite.stream,
            catalogId: favorite.siteKey,
            itemKey: favorite.dramaId,
            mediaType: favorite.categoryTag.isEmpty ? nil : favorite.categoryTag,
            startRate: 1.0
        )
        playing = PlaySession(request: request)
    }

    private func remove(_ favorite: FavoriteRecord) async {
        guard let library = runtime.library else {
            errorMessage = runtime.unavailableMessage
            return
        }
        do {
            let removed = try await library.removeFavorite(siteKey: favorite.siteKey, dramaId: favorite.dramaId)
            if removed {
                statusMessage = "已删除收藏。"
                await reload()
            } else {
                statusMessage = "收藏不存在或已删除。"
            }
        } catch {
            errorMessage = "删除失败：\(ErrorDescriber.describe(error))"
        }
    }
}

@MainActor
struct HistoryView: View {
    @EnvironmentObject private var runtime: AppRuntime
    @State private var history: [HistoryRecord] = []
    @State private var statusMessage = ""
    @State private var errorMessage = ""
    @State private var isLoading = false
    @State private var playing: PlaySession?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                SectionCard {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("播放器会定期保存本机观看进度（SQLite），历史记录不会回写外部站点。")
                            .font(.footnote)
                            .foregroundColor(.secondary)
                        Button {
                            _ = Task { await reload() }
                        } label: {
                            Label("刷新", systemImage: "arrow.clockwise")
                        }
                        .buttonStyle(.bordered)
                    }
                }

                if history.isEmpty {
                    SectionCard {
                        Text(isLoading ? "正在加载…" : "还没有观看历史。播放目录片段后会在这里记录进度。")
                            .font(.footnote)
                            .foregroundColor(.secondary)
                    }
                } else {
                    ForEach(history, id: \.dramaId) { record in
                        SectionCard {
                            VStack(alignment: .leading, spacing: 6) {
                                Text(record.title.isEmpty ? record.dramaId : record.title)
                                    .font(.subheadline)
                                    .fontWeight(.medium)
                                Text(progressLine(record))
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                                Text("最近观看：\(formatEpoch(record.lastWatchedAt))")
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                                HStack(spacing: 10) {
                                    Button {
                                        play(record)
                                    } label: {
                                        Label("继续播放", systemImage: "play.fill")
                                    }
                                    .buttonStyle(.borderedProminent)
                                    .controlSize(.small)
                                    Button(role: .destructive) {
                                        _ = Task { await remove(record) }
                                    } label: {
                                        Label("删除", systemImage: "trash")
                                    }
                                    .buttonStyle(.bordered)
                                    .controlSize(.small)
                                }
                            }
                        }
                    }
                }

                MessageArea(status: statusMessage, error: errorMessage)
            }
            .padding(16)
        }
        .navigationTitle("观看历史")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            await reload()
        }
        .fullScreenCover(item: $playing) { session in
            PlayerView(request: session.request)
                .environmentObject(runtime)
        }
    }

    private func progressLine(_ record: HistoryRecord) -> String {
        let progress = formatMilliseconds(record.positionMs)
        let total = record.durationMs > 0 ? formatMilliseconds(record.durationMs) : "--:--"
        let tag = record.categoryTag.isEmpty ? "未分类" : record.categoryTag
        return "\(progress) / \(total) · \(tag) · 站点 \(record.siteKey)"
    }

    private func reload() async {
        guard let library = runtime.library else {
            errorMessage = runtime.unavailableMessage
            return
        }
        isLoading = true
        errorMessage = ""
        do {
            history = try await library.listHistory()
            statusMessage = "共 \(history.count) 条历史。"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isLoading = false
    }

    private func play(_ record: HistoryRecord) {
        let request = PlayRequest(
            title: record.title.isEmpty ? record.dramaId : record.title,
            subtitle: record.episodeTitle,
            url: record.stream,
            catalogId: record.siteKey,
            itemKey: record.dramaId,
            account: nil,
            previewImageUrl: record.coverUrl.isEmpty ? nil : record.coverUrl,
            mediaType: record.categoryTag.isEmpty ? nil : record.categoryTag,
            startPositionMs: record.positionMs > 0 ? record.positionMs : nil,
            startRate: 1.0
        )
        playing = PlaySession(request: request)
    }

    private func remove(_ record: HistoryRecord) async {
        guard let library = runtime.library else {
            errorMessage = runtime.unavailableMessage
            return
        }
        do {
            let removed = try await library.removeHistory(siteKey: record.siteKey, dramaId: record.dramaId)
            if removed {
                statusMessage = "已删除历史记录。"
                await reload()
            } else {
                statusMessage = "历史记录不存在或已删除。"
            }
        } catch {
            errorMessage = "删除失败：\(ErrorDescriber.describe(error))"
        }
    }
}
