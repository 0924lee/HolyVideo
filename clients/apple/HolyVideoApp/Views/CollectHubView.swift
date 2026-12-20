import Foundation
import SwiftUI
import UIKit
import HvCoreKit

@MainActor
struct CollectHubView: View {
    @State private var selection = 0

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Picker("采集来源", selection: $selection) {
                    Text("X 采集").tag(0)
                    Text("PikPak").tag(1)
                    Text("Telegram").tag(2)
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, 16)
                .padding(.top, 8)
                .padding(.bottom, 4)

                switch selection {
                case 0:
                    XCollectView()
                case 1:
                    PikPakView()
                default:
                    TelegramView()
                }
            }
            .navigationTitle("采集")
        }
    }
}

@MainActor
struct XCollectView: View {
    @EnvironmentObject private var runtime: AppRuntime

    @State private var handle = ""
    @State private var pastedCookie = ""
    @State private var authToken = ""
    @State private var ct0 = ""
    @State private var includeRetweets = false
    @State private var skipReplies = false
    @State private var keepForeignVideos = false
    @State private var limitText = "0"
    @State private var taskState = ""
    @State private var isBusy = false
    @State private var statusMessage = ""
    @State private var errorMessage = ""
    @State private var result: XCollectResult?
    @State private var collectTask: Task<Void, Never>?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                SectionCard {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("X 采集").font(.headline)
                        Text("使用 auth_token / ct0 通过 core 的 x.collect 异步任务采集公开博主媒体。Cookie 只保存到 iOS Keychain，不写入日志或目录。")
                            .font(.footnote)
                            .foregroundColor(.secondary)
                    }
                }

                SectionCard("账号与 Cookie") {
                    VStack(alignment: .leading, spacing: 8) {
                        FieldRow("博主用户名（不带 @ 也可以）") {
                            TextField("例如 DemoUser", text: $handle)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        FieldRow("粘贴 Cookie（支持 auth_token=...; ct0=... 或 JSON）") {
                            TextEditor(text: $pastedCookie)
                                .font(.system(.caption, design: .monospaced))
                                .frame(height: 70)
                                .overlay(
                                    RoundedRectangle(cornerRadius: 6, style: .continuous)
                                        .stroke(Color.secondary.opacity(0.3), lineWidth: 1)
                                )
                        }
                        Button("从粘贴解析 Cookie") {
                            applyPastedCookie()
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)

                        FieldRow("auth_token") {
                            SecureField("auth_token", text: $authToken)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        FieldRow("ct0") {
                            SecureField("ct0", text: $ct0)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        HStack(spacing: 8) {
                            Button("读取已保存 Cookie") {
                                _ = Task { await loadSavedCookie() }
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)

                            Button("保存到 Keychain") {
                                _ = Task { await saveCookie() }
                            }
                            .buttonStyle(.borderedProminent)
                            .controlSize(.small)
                        }
                    }
                }

                SectionCard("采集选项") {
                    VStack(alignment: .leading, spacing: 6) {
                        Toggle("包含转帖", isOn: $includeRetweets)
                        Toggle("跳过回复", isOn: $skipReplies)
                        Toggle("保留他人来源视频", isOn: $keepForeignVideos)
                        FieldRow("数量上限（0 表示不限制）") {
                            TextField("0", text: $limitText)
                                .keyboardType(.numberPad)
                                .textFieldStyle(.roundedBorder)
                                .frame(width: 110)
                        }
                    }
                }

                SectionCard("执行") {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(spacing: 10) {
                            Button("开始采集") {
                                startCollect()
                            }
                            .buttonStyle(.borderedProminent)
                            .disabled(isBusy)

                            Button("取消采集") {
                                collectTask?.cancel()
                            }
                            .buttonStyle(.bordered)
                            .disabled(!isBusy)

                            if isBusy {
                                ProgressView()
                            }
                        }
                        if !taskState.isEmpty {
                            Text("任务状态：\(taskState)")
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                    }
                }

                if let result = result {
                    SectionCard("采集结果") {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(result.buildSummary())
                                .font(.caption)
                                .foregroundColor(.secondary)
                            ScrollView {
                                Text(result.json)
                                    .font(.system(.caption2, design: .monospaced))
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .textSelection(.enabled)
                            }
                            .frame(height: 170)
                            .padding(8)
                            .background(Color(uiColor: UIColor.tertiarySystemBackground))
                            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

                            Button("导入结果到片库") {
                                _ = Task { await importResult(result) }
                            }
                            .buttonStyle(.borderedProminent)
                            .disabled(result.json.isEmpty || isBusy)
                        }
                    }
                }

                MessageArea(status: statusMessage, error: errorMessage)
            }
            .padding(16)
        }
        .task {
            await loadSavedCookie()
        }
    }

    private func parseSavedCookieJSON(_ text: String) -> (String, String)? {
        guard let data = text.data(using: .utf8),
              let object = try? JSONSerialization.jsonObject(with: data),
              let dict = object as? [String: Any] else {
            return nil
        }
        let token = (dict["authToken"] as? String) ?? (dict["auth_token"] as? String) ?? ""
        let csrf = (dict["ct0"] as? String) ?? ""
        if token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || csrf.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return nil
        }
        return (token, csrf)
    }

    private func loadSavedCookie() async {
        errorMessage = ""
        do {
            let saved = try await runtime.secrets.getSecret(
                service: SecretServices.xCookies,
                account: SecretServices.defaultAccount
            )
            guard let saved = saved, !saved.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
                statusMessage = "尚未保存 X Cookie。"
                return
            }
            if let parsed = parseSavedCookieJSON(saved) {
                authToken = parsed.0
                ct0 = parsed.1
                statusMessage = "已从 iOS Keychain 读取 X Cookie。"
                return
            }
            let parsedText = XCookieParser.parse(saved)
            if parsedText.success {
                authToken = parsedText.authToken
                ct0 = parsedText.ct0
                statusMessage = "已从 iOS Keychain 读取 X Cookie。"
            } else {
                errorMessage = parsedText.error ?? "保存的 Cookie 无法解析。"
            }
        } catch {
            errorMessage = "读取 Keychain 失败：\(ErrorDescriber.describe(error))"
        }
    }

    private func applyPastedCookie() {
        errorMessage = ""
        let parsed = XCookieParser.parse(pastedCookie)
        if parsed.success {
            authToken = parsed.authToken
            ct0 = parsed.ct0
            statusMessage = "已从粘贴内容解析 auth_token 和 ct0。"
        } else {
            errorMessage = parsed.error ?? "Cookie 解析失败。"
        }
    }

    private func saveCookie() async {
        errorMessage = ""
        guard XCookieParser.isValidHeaderValue(authToken), XCookieParser.isValidHeaderValue(ct0) else {
            errorMessage = "auth_token 和 ct0 都必须填写，且不能包含换行或分号。"
            return
        }
        do {
            let payload: [String: String] = [
                "authToken": authToken.trimmingCharacters(in: .whitespacesAndNewlines),
                "ct0": ct0.trimmingCharacters(in: .whitespacesAndNewlines)
            ]
            let data = try JSONSerialization.data(withJSONObject: payload, options: [])
            let text = String(decoding: data, as: UTF8.self)
            try await runtime.secrets.setSecret(
                text,
                service: SecretServices.xCookies,
                account: SecretServices.defaultAccount
            )
            statusMessage = "已保存到 iOS Keychain。"
            runtime.logger.info("已更新 X Cookie 凭据")
        } catch {
            errorMessage = "保存凭据失败：\(ErrorDescriber.describe(error))"
        }
    }

    private func startCollect() {
        errorMessage = ""
        result = nil
        let trimmedHandle = handle.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmedHandle.isEmpty {
            errorMessage = "请填写要采集的 X 博主用户名。"
            return
        }
        if !XCookieParser.isValidHeaderValue(authToken) || !XCookieParser.isValidHeaderValue(ct0) {
            errorMessage = "请填写有效的 auth_token 和 ct0（不会写入日志或目录）。"
            return
        }
        guard let limit = Int(limitText.trimmingCharacters(in: .whitespacesAndNewlines)), limit >= 0 else {
            errorMessage = "数量上限必须是非负整数（0 表示不限制）。"
            return
        }
        guard let service = runtime.xcollect else {
            errorMessage = runtime.unavailableMessage
            return
        }
        let request = XCollectRequestModel(
            handle: trimmedHandle,
            authToken: authToken.trimmingCharacters(in: .whitespacesAndNewlines),
            ct0: ct0.trimmingCharacters(in: .whitespacesAndNewlines),
            includeRetweets: includeRetweets,
            skipReplies: skipReplies,
            keepForeignVideos: keepForeignVideos,
            limit: limit
        )
        isBusy = true
        taskState = "pending"
        collectTask = Task {
            do {
                let collected = try await service.collect(
                    request: request,
                    pollInterval: 0.25,
                    onState: { state in
                        _ = Task { @MainActor in
                            self.taskState = state
                        }
                    }
                )
                if Task.isCancelled {
                    throw CancellationError()
                }
                result = collected
                statusMessage = "采集完成：保留 \(collected.kept) 条。"
                errorMessage = ""
                runtime.logger.info("X 采集完成：@\(collected.account)，保留 \(collected.kept) 条，完整=\(collected.complete)")
            } catch is CancellationError {
                statusMessage = "已取消采集。"
                runtime.logger.info("X 采集已取消")
            } catch {
                errorMessage = ErrorDescriber.describe(error)
                runtime.logger.warn("X 采集失败：\(errorMessage)")
            }
            isBusy = false
            taskState = ""
            collectTask = nil
        }
    }

    private func importResult(_ collected: XCollectResult) async {
        guard !collected.json.isEmpty else {
            errorMessage = "采集结果没有目录 JSON。"
            return
        }
        guard let catalogs = runtime.catalogs else {
            errorMessage = runtime.unavailableMessage
            return
        }
        isBusy = true
        errorMessage = ""
        do {
            let accountPart = collected.account.isEmpty ? "collect" : collected.account
            let imported = try await catalogs.importCatalog(catalogJson: collected.json, fileName: "x-\(accountPart).json")
            statusMessage = "已导入片库：\(imported.record.displayTitle)（\(imported.record.clipCount) 个片段）。"
        } catch {
            errorMessage = "导入失败：\(ErrorDescriber.describe(error))"
        }
        isBusy = false
    }
}

@MainActor
struct PikPakView: View {
    @EnvironmentObject private var runtime: AppRuntime

    @State private var clientId = ""
    @State private var clientSecret = ""
    @State private var deviceId = ""
    @State private var username = ""
    @State private var password = ""
    @State private var captchaToken = ""
    @State private var signedInSummary = ""

    @State private var shareInput = ""
    @State private var shareResult: PikPakShareLinkResult?

    @State private var parseKind = "share"
    @State private var jsonInput = ""
    @State private var shareInfo: PikPakShareInfo?
    @State private var fileDetail: PikPakFileDetail?
    @State private var loadedFiles: [PikPakNode] = []
    @State private var listSummary = ""

    @State private var catalogTitle = ""
    @State private var catalogAccount = ""
    @State private var catalogFolderId = ""
    @State private var catalogFolderPath = ""
    @State private var generatedDocument = ""

    @State private var statusMessage = ""
    @State private var errorMessage = ""
    @State private var isBusy = false
    @State private var playing: PlaySession?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                SectionCard {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("PikPak").font(.headline)
                        Text("登录、分享链接解析、分享/文件 JSON 解析、生成目录与直链播放。登录密码不会保存；会话令牌写入 iOS Keychain。v1 FFI 未暴露在线分享/文件列表接口，因此目录浏览通过解析分享/文件响应 JSON 完成。")
                            .font(.footnote)
                            .foregroundColor(.secondary)
                    }
                }

                SectionCard("登录（凭据保存到 Keychain）") {
                    VStack(alignment: .leading, spacing: 8) {
                        FieldRow("clientId") {
                            TextField("clientId", text: $clientId)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        FieldRow("clientSecret") {
                            SecureField("clientSecret", text: $clientSecret)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        FieldRow("deviceId（可选）") {
                            TextField("deviceId", text: $deviceId)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        FieldRow("账号（邮箱 / 手机号）") {
                            TextField("账号", text: $username)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        FieldRow("密码") {
                            SecureField("密码（不保存）", text: $password)
                                .textFieldStyle(.roundedBorder)
                        }
                        FieldRow("captchaToken（需要验证码时填写）") {
                            TextField("captchaToken", text: $captchaToken)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        HStack(spacing: 8) {
                            Button("读取已保存配置") {
                                _ = Task { await loadSaved() }
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                            Button("登录") {
                                _ = Task { await signIn() }
                            }
                            .buttonStyle(.borderedProminent)
                            .controlSize(.small)
                            if isBusy {
                                ProgressView()
                            }
                        }
                        if !signedInSummary.isEmpty {
                            Text(signedInSummary)
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                    }
                }

                SectionCard("分享链接解析") {
                    VStack(alignment: .leading, spacing: 8) {
                        TextField("https://mypikpak.com/s/...", text: $shareInput)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .keyboardType(.URL)
                            .textFieldStyle(.roundedBorder)
                        Button("解析分享链接") {
                            _ = Task { await parseShareLink() }
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                        if let share = shareResult {
                            Text("shareId：\(share.shareId) · 提取码：\(share.passCode.isEmpty ? "（无）" : share.passCode)")
                                .font(.caption)
                            Text(share.canonicalUrl)
                                .font(.caption2)
                                .foregroundColor(.secondary)
                                .lineLimit(2)
                        }
                    }
                }

                SectionCard("目录浏览（解析分享 / 文件 JSON）") {
                    VStack(alignment: .leading, spacing: 8) {
                        Picker("解析类型", selection: $parseKind) {
                            Text("分享信息").tag("share")
                            Text("文件列表").tag("files")
                            Text("文件详情").tag("detail")
                        }
                        .pickerStyle(.segmented)

                        TextEditor(text: $jsonInput)
                            .font(.system(.caption2, design: .monospaced))
                            .frame(height: 110)
                            .overlay(
                                RoundedRectangle(cornerRadius: 6, style: .continuous)
                                    .stroke(Color.secondary.opacity(0.3), lineWidth: 1)
                            )
                        Button("解析 JSON") {
                            _ = Task { await parseJSON() }
                        }
                        .buttonStyle(.borderedProminent)
                        .controlSize(.small)

                        if !listSummary.isEmpty {
                            Text(listSummary)
                                .font(.caption)
                                .fontWeight(.medium)
                        }
                        if !loadedFiles.isEmpty {
                            VStack(alignment: .leading, spacing: 0) {
                                ForEach(loadedFiles.indices, id: \.self) { index in
                                    let node = loadedFiles[index]
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(node.displayTitle).font(.subheadline)
                                        if !node.displaySubtitle.isEmpty {
                                            Text(node.displaySubtitle).font(.caption).foregroundColor(.secondary)
                                        }
                                    }
                                    .padding(.vertical, 5)
                                    if index < loadedFiles.count - 1 {
                                        Divider()
                                    }
                                }
                            }
                        }
                        if let detail = fileDetail {
                            if let download = detail.downloadUrl, !download.isEmpty {
                                directURLRow(title: "原始下载直链", url: download)
                            }
                            ForEach(detail.medias.indices, id: \.self) { index in
                                let media = detail.medias[index]
                                if let url = media.url, !url.isEmpty {
                                    directURLRow(title: media.displayTitle, url: url)
                                }
                            }
                        } else {
                            Text("分享/文件列表响应不含 CDN 直链；解析“文件详情” JSON 后可在此播放直链。")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                    }
                }

                SectionCard("生成 PikPak 目录并导入片库") {
                    VStack(alignment: .leading, spacing: 8) {
                        FieldRow("目录标题") {
                            TextField("例如：片单名称", text: $catalogTitle).textFieldStyle(.roundedBorder)
                        }
                        FieldRow("账号 / 文件夹 id（ownerId / account）") {
                            TextField("ownerId / 账号", text: $catalogAccount)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        FieldRow("folderId") {
                            TextField("folderId", text: $catalogFolderId)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        FieldRow("folderPath") {
                            TextField("folderPath", text: $catalogFolderPath).textFieldStyle(.roundedBorder)
                        }
                        Button("用当前解析结果生成目录并导入片库") {
                            _ = Task { await buildAndImportCatalog() }
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(isBusy)

                        if !generatedDocument.isEmpty {
                            ScrollView {
                                Text(generatedDocument)
                                    .font(.system(.caption2, design: .monospaced))
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .textSelection(.enabled)
                            }
                            .frame(height: 120)
                            .padding(8)
                            .background(Color(uiColor: UIColor.tertiarySystemBackground))
                            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                        }
                    }
                }

                MessageArea(status: statusMessage, error: errorMessage)
            }
            .padding(16)
        }
        .task {
            await loadSaved()
        }
        .fullScreenCover(item: $playing) { session in
            PlayerView(request: session.request)
                .environmentObject(runtime)
        }
    }

    private func directURLRow(title: String, url: String) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title).font(.subheadline).fontWeight(.medium)
            Text(url).font(.caption2).foregroundColor(.secondary).lineLimit(2)
            Button("播放直链") {
                playURL(url, title: title)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.small)
        }
        .padding(8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(uiColor: UIColor.tertiarySystemBackground))
        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
    }

    private func playURL(_ url: String, title: String) {
        let request = PlayRequest(
            title: title.isEmpty ? "PikPak 视频" : title,
            subtitle: "PikPak 直链",
            url: url,
            mediaType: "pikpak",
            startRate: 1.0
        )
        playing = PlaySession(request: request)
    }

    private func loadSaved() async {
        errorMessage = ""
        do {
            if let configText = try await runtime.secrets.getSecret(
                service: SecretServices.pikPakConfig,
                account: SecretServices.defaultAccount
            ),
               let data = configText.data(using: .utf8),
               let raw = try? JSONSerialization.jsonObject(with: data),
               let object = raw as? [String: Any] {
                if let value = object["clientId"] as? String { clientId = value }
                if let value = object["clientSecret"] as? String { clientSecret = value }
                if let value = object["deviceId"] as? String { deviceId = value }
            }
            if let sessionText = try await runtime.secrets.getSecret(
                service: SecretServices.pikPakSession,
                account: SecretServices.defaultAccount
            ),
               let data = sessionText.data(using: .utf8),
               let session = try? JSONDecoder().decode(PikPakSession.self, from: data) {
                let sub = session.sub.isEmpty ? "（未返回账号 id）" : session.sub
                signedInSummary = "已保存登录会话：\(sub)（令牌保存在 iOS Keychain）"
            }
            statusMessage = "已读取本地保存的 PikPak 配置。"
        } catch {
            errorMessage = "读取凭据失败：\(ErrorDescriber.describe(error))"
        }
    }

    private func signIn() async {
        errorMessage = ""
        statusMessage = ""
        if clientId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || clientSecret.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || username.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || password.isEmpty {
            errorMessage = "请填写 clientId、clientSecret、账号和密码。"
            return
        }
        guard let service = runtime.pikpak else {
            errorMessage = runtime.unavailableMessage
            return
        }
        isBusy = true
        do {
            let payload = PikPakSignInPayload(
                clientId: clientId.trimmingCharacters(in: .whitespacesAndNewlines),
                clientSecret: clientSecret.trimmingCharacters(in: .whitespacesAndNewlines),
                deviceId: deviceId.trimmingCharacters(in: .whitespacesAndNewlines),
                username: username.trimmingCharacters(in: .whitespacesAndNewlines),
                password: password,
                captchaToken: captchaToken.trimmingCharacters(in: .whitespacesAndNewlines)
            )
            let session = try await service.signIn(payload)
            let sessionData = try JSONEncoder().encode(session)
            let sessionText = String(decoding: sessionData, as: UTF8.self)
            try await runtime.secrets.setSecret(
                sessionText,
                service: SecretServices.pikPakSession,
                account: SecretServices.defaultAccount
            )
            let configObject: [String: String] = [
                "clientId": payload.clientId,
                "clientSecret": payload.clientSecret,
                "deviceId": payload.deviceId
            ]
            let configData = try JSONSerialization.data(withJSONObject: configObject, options: [])
            let configText = String(decoding: configData, as: UTF8.self)
            try await runtime.secrets.setSecret(
                configText,
                service: SecretServices.pikPakConfig,
                account: SecretServices.defaultAccount
            )
            password = ""
            captchaToken = ""
            let sub = session.sub.isEmpty ? "（未返回账号 id）" : session.sub
            signedInSummary = "登录成功：\(sub)（令牌已保存到 iOS Keychain）"
            statusMessage = "PikPak 登录成功。"
            runtime.logger.info("PikPak 登录成功")
        } catch {
            errorMessage = ErrorDescriber.describe(error)
            runtime.logger.warn("PikPak 登录失败：\(errorMessage)")
        }
        isBusy = false
    }

    private func parseShareLink() async {
        guard let service = runtime.pikpak else {
            errorMessage = runtime.unavailableMessage
            return
        }
        let text = shareInput.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.isEmpty {
            errorMessage = "请粘贴 PikPak 分享链接。"
            return
        }
        isBusy = true
        errorMessage = ""
        do {
            let parsed = try await service.parseShareLink(text: text)
            shareResult = parsed
            statusMessage = "分享 id：\(parsed.shareId)，提取码：\(parsed.passCode.isEmpty ? "（无）" : parsed.passCode)"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isBusy = false
    }

    private func parseJSON() async {
        guard let service = runtime.pikpak else {
            errorMessage = runtime.unavailableMessage
            return
        }
        if jsonInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            errorMessage = "请粘贴 PikPak 分享/文件列表/文件详情响应 JSON。"
            return
        }
        isBusy = true
        errorMessage = ""
        do {
            switch parseKind {
            case "share":
                let info = try await service.parseShareInfo(json: jsonInput)
                shareInfo = info
                fileDetail = nil
                loadedFiles = info.files
                listSummary = "分享「\(info.title)」：\(info.files.count) 个条目，状态 \(info.shareStatus)"
                statusMessage = listSummary
            case "detail":
                let detail = try await service.parseDetail(json: jsonInput)
                fileDetail = detail
                shareInfo = nil
                loadedFiles = [detail.node]
                listSummary = "\(detail.node.displayTitle)：\(detail.medias.count) 个清晰度，共 \(detail.links.count) 个链接"
                statusMessage = listSummary
            default:
                let list = try await service.parseFiles(json: jsonInput)
                shareInfo = nil
                fileDetail = nil
                loadedFiles = list.files
                listSummary = "文件列表：\(list.files.count) 个条目" + (list.nextPageToken.isEmpty ? "（没有下一页）" : "（有下一页）")
                statusMessage = listSummary
            }
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isBusy = false
    }

    private func buildAndImportCatalog() async {
        guard let service = runtime.pikpak else {
            errorMessage = runtime.unavailableMessage
            return
        }
        let videos = loadedFiles.filter { !$0.folder && !$0.id.isEmpty }
        if videos.isEmpty {
            errorMessage = "当前解析结果里没有视频条目，无法生成目录。"
            return
        }
        guard let catalogs = runtime.catalogs else {
            errorMessage = runtime.unavailableMessage
            return
        }
        isBusy = true
        errorMessage = ""
        do {
            let document = try await service.buildCatalogDocument(
                title: catalogTitle,
                accountId: catalogAccount,
                folderId: catalogFolderId,
                folderPath: catalogFolderPath,
                videos: videos
            )
            generatedDocument = document
            let filePart = catalogFolderId.isEmpty ? "catalog" : catalogFolderId
            let imported = try await catalogs.importCatalog(catalogJson: document, fileName: "pikpak-\(filePart).json")
            statusMessage = "已生成并导入片库：\(imported.record.displayTitle)（\(videos.count) 个视频）。"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isBusy = false
    }
}

@MainActor
struct TelegramView: View {
    @EnvironmentObject private var runtime: AppRuntime

    @State private var tdJsonPath = ""
    @State private var tdJsonSummary = ""
    @State private var authSelection = "authorizationStateWaitPhoneNumber"
    @State private var authPhaseSummary = ""
    @State private var linkInput = ""
    @State private var linkSummary = ""

    @State private var catalogTitle = ""
    @State private var catalogUsername = ""
    @State private var catalogChatIdText = ""
    @State private var videosJson = ""
    @State private var catalogDocument = ""

    @State private var statusMessage = ""
    @State private var errorMessage = ""
    @State private var isBusy = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                SectionCard {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("Telegram").font(.headline)
                        Text("配置 tdjson 路径、查看 tdjson 状态与登录授权阶段机、解析 t.me 链接并生成频道媒体目录。v1 core 只提供 TDLib 动态加载抽象与状态机，真实登录/拉流需要平台壳接入 TDLib 会话。")
                            .font(.footnote)
                            .foregroundColor(.secondary)
                    }
                }

                SectionCard("TDLib / tdjson 状态") {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("iOS 沙盒禁止应用动态加载未签名的 tdjson/libtdjson.dylib。core 在 iOS 上会返回明确的状态说明而不是崩溃；真实 Telegram 会话需要在宿主 Xcode 工程中静态集成 TDLib 并由平台壳持有 TdClientSession。")
                            .font(.caption)
                            .foregroundColor(.secondary)
                        FieldRow("tdjson 路径（保存在设置中，留空则尝试默认搜索）") {
                            TextField("例如 /path/libtdjson.dylib", text: $tdJsonPath)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        HStack(spacing: 8) {
                            Button("保存路径") {
                                _ = Task { await saveTdJsonPath() }
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                            Button("检测 tdjson 状态") {
                                _ = Task { await detectTdJson() }
                            }
                            .buttonStyle(.borderedProminent)
                            .controlSize(.small)
                            if isBusy {
                                ProgressView()
                            }
                        }
                        if !tdJsonSummary.isEmpty {
                            Text(tdJsonSummary)
                                .font(.caption)
                                .foregroundColor(.secondary)
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                    }
                }

                SectionCard("登录状态机（telegram.auth_phase）") {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("选择 TDLib authorizationState update 名称，查看 core 映射的阶段与中文说明。")
                            .font(.caption)
                            .foregroundColor(.secondary)
                        HStack(spacing: 8) {
                            Picker("阶段", selection: $authSelection) {
                                ForEach(TelegramAuthPhases.stages, id: \.updateName) { stage in
                                    Text(stage.updateName).tag(stage.updateName)
                                }
                            }
                            .pickerStyle(.menu)
                            Spacer()
                            Button("转换阶段") {
                                _ = Task { await checkAuthPhase() }
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        }
                        if !authPhaseSummary.isEmpty {
                            Text(authPhaseSummary)
                                .font(.caption)
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        VStack(alignment: .leading, spacing: 3) {
                            ForEach(TelegramAuthPhases.stages, id: \.updateName) { stage in
                                Text("\(stage.updateName) → \(stage.phase)：\(stage.description)")
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                            }
                        }
                        .padding(8)
                        .background(Color(uiColor: UIColor.tertiarySystemBackground))
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                    }
                }

                SectionCard("链接解析（telegram.links）") {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(spacing: 8) {
                            TextField("https://t.me/频道/123、@username 或 chatId", text: $linkInput)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .keyboardType(.URL)
                                .textFieldStyle(.roundedBorder)
                            Button("解析链接") {
                                _ = Task { await parseLink() }
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        }
                        if !linkSummary.isEmpty {
                            Text(linkSummary)
                                .font(.caption)
                                .foregroundColor(.secondary)
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                    }
                }

                SectionCard("频道媒体目录（telegram.catalog_document）") {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("粘贴频道视频消息 JSON（数组）生成可导入片库的 Telegram 目录。目录只保存 chat_id / message_id 引用，不含文件与登录信息；播放这些条目需要接入真实 TDLib 会话，当前会给出明确提示。")
                            .font(.caption)
                            .foregroundColor(.secondary)
                        FieldRow("频道标题") {
                            TextField("频道名", text: $catalogTitle).textFieldStyle(.roundedBorder)
                        }
                        FieldRow("username") {
                            TextField("demochan", text: $catalogUsername)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        FieldRow("chatId") {
                            TextField("-1001234567890", text: $catalogChatIdText)
                                .keyboardType(.numbersAndPunctuation)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .textFieldStyle(.roundedBorder)
                        }
                        TextEditor(text: $videosJson)
                            .font(.system(.caption2, design: .monospaced))
                            .frame(height: 140)
                            .overlay(
                                RoundedRectangle(cornerRadius: 6, style: .continuous)
                                    .stroke(Color.secondary.opacity(0.3), lineWidth: 1)
                            )
                        HStack(spacing: 8) {
                            Button("填充示例 JSON") {
                                fillSample()
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                            Button("生成目录") {
                                _ = Task { await buildCatalog() }
                            }
                            .buttonStyle(.borderedProminent)
                            .controlSize(.small)
                            Button("导入片库") {
                                _ = Task { await importCatalog() }
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                            .disabled(catalogDocument.isEmpty || isBusy)
                        }
                        if !catalogDocument.isEmpty {
                            ScrollView {
                                Text(catalogDocument)
                                    .font(.system(.caption2, design: .monospaced))
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .textSelection(.enabled)
                            }
                            .frame(height: 120)
                            .padding(8)
                            .background(Color(uiColor: UIColor.tertiarySystemBackground))
                            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                        }
                    }
                }

                MessageArea(status: statusMessage, error: errorMessage)
            }
            .padding(16)
        }
        .task {
            await loadSettings()
        }
    }

    private func loadSettings() async {
        guard let settings = runtime.settings else { return }
        if let stored = try? await settings.get(SettingKeys.tdJsonPath) {
            tdJsonPath = stored
        }
    }

    private func saveTdJsonPath() async {
        errorMessage = ""
        guard let settings = runtime.settings else {
            errorMessage = runtime.unavailableMessage
            return
        }
        do {
            try await settings.set(SettingKeys.tdJsonPath, value: tdJsonPath.trimmingCharacters(in: .whitespacesAndNewlines))
            statusMessage = "已保存 tdjson 路径设置。"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
    }

    private func detectTdJson() async {
        guard let service = runtime.telegram else {
            errorMessage = runtime.unavailableMessage
            return
        }
        isBusy = true
        errorMessage = ""
        do {
            let status = try await service.tdjsonStatus(configuredPath: tdJsonPath)
            if status.loaded {
                tdJsonSummary = "已检测到 tdjson：\(status.path ?? "")"
            } else {
                let detail = (status.error ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                let detailLine = detail.isEmpty ? "" : "\n详情：\(detail)"
                tdJsonSummary = "未检测到可用的 tdjson 动态库。\(detailLine)\n说明：iOS 不允许应用动态加载未签名的 tdjson 动态库；真实 Telegram 登录与拉流需要在宿主 Xcode 工程中静态集成 TDLib 并由平台壳接入，v1 core 仅提供状态检测、授权状态机与目录模型。"
            }
            statusMessage = "已检测 tdjson 状态。"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isBusy = false
    }

    private func checkAuthPhase() async {
        guard let service = runtime.telegram else {
            errorMessage = runtime.unavailableMessage
            return
        }
        errorMessage = ""
        let name = authSelection.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            let phase = try await service.authPhase(name: name)
            if let phase = phase {
                authPhaseSummary = "\(name) → \(phase)：\(TelegramAuthPhases.describe(phase))"
            } else {
                authPhaseSummary = "未知的 update 名称：\(name)（core 返回 null）。"
            }
            statusMessage = "已解析登录授权阶段。"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
    }

    private func parseLink() async {
        guard let service = runtime.telegram else {
            errorMessage = runtime.unavailableMessage
            return
        }
        let input = linkInput.trimmingCharacters(in: .whitespacesAndNewlines)
        if input.isEmpty {
            errorMessage = "请输入 t.me 链接、@用户名 或 chatId。"
            return
        }
        errorMessage = ""
        do {
            let target = try await service.links(input: input)
            linkSummary = target?.displaySummary() ?? "无法识别为 Telegram 链接或 @用户名。"
            statusMessage = "已解析 Telegram 链接。"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
    }

    private func fillSample() {
        let sample = """
        [{"chatId":-100,"messageId":5,"dateUnix":1769918400,"caption":"hi","width":1920,"height":1080,"durationSec":12,"mime":"video/mp4","albumId":0,"protectedContent":false,"username":"demochan"}]
        """
        videosJson = sample
        if catalogTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { catalogTitle = "示例频道" }
        if catalogUsername.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { catalogUsername = "demochan" }
        if catalogChatIdText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { catalogChatIdText = "-100" }
    }

    private func buildCatalog() async {
        guard let service = runtime.telegram else {
            errorMessage = runtime.unavailableMessage
            return
        }
        errorMessage = ""
        guard let chatId = Int64(catalogChatIdText.trimmingCharacters(in: .whitespacesAndNewlines)) else {
            errorMessage = "chatId 必须是整数（例如 -1001234567890）。"
            return
        }
        guard let data = videosJson.data(using: .utf8) else {
            errorMessage = "视频 JSON 无效：无法编码为 UTF-8。"
            return
        }
        var videos: [TelegramVideoMessage] = []
        do {
            videos = try JSONDecoder().decode([TelegramVideoMessage].self, from: data)
        } catch {
            errorMessage = "视频 JSON 无效：\(error.localizedDescription)"
            return
        }
        isBusy = true
        do {
            let document = try await service.buildCatalogDocument(
                title: catalogTitle,
                username: catalogUsername,
                chatId: chatId,
                videos: videos
            )
            catalogDocument = document
            statusMessage = "已生成 Telegram 目录 JSON（\(videos.count) 条媒体）。"
        } catch {
            errorMessage = ErrorDescriber.describe(error)
        }
        isBusy = false
    }

    private func importCatalog() async {
        guard let catalogs = runtime.catalogs else {
            errorMessage = runtime.unavailableMessage
            return
        }
        if catalogDocument.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            errorMessage = "请先生成 Telegram 目录 JSON。"
            return
        }
        isBusy = true
        errorMessage = ""
        do {
            let namePart = catalogUsername.isEmpty ? "catalog" : catalogUsername
            let imported = try await catalogs.importCatalog(catalogJson: catalogDocument, fileName: "telegram-\(namePart).json")
            statusMessage = "已导入片库：\(imported.record.displayTitle)（\(imported.record.clipCount) 个片段）。"
        } catch {
            errorMessage = "导入失败：\(ErrorDescriber.describe(error))"
        }
        isBusy = false
    }
}
