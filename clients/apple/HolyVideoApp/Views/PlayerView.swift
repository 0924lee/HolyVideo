import Foundation
import SwiftUI
import AVKit
import AVFoundation
import Combine
import HvCoreKit

@MainActor
final class PlayerModel: ObservableObject {
    static let rates: [Double] = [0.5, 0.75, 1.0, 1.25, 1.5, 2.0]

    let request: PlayRequest
    let player = AVPlayer()

    @Published var statusMessage = "正在准备播放地址…"
    @Published var errorMessage = ""
    @Published var isPreparing = true
    @Published var isReady = false
    @Published var currentTime: Double = 0
    @Published var duration: Double = 0
    @Published var rate: Double = 1.0
    @Published var isPlaying = false

    private var timeObserver: Any?
    private var endObserver: NSObjectProtocol?
    private var statusCancellable: AnyCancellable?
    private var library: LibraryService?
    private var lastHistorySave = Date.distantPast
    private var didStartPlayback = false
    private var prepared = false
    private var shutDown = false

    init(request: PlayRequest) {
        self.request = request
        self.rate = request.startRate > 0 ? request.startRate : 1.0
    }

    func prepare(runtime: AppRuntime) async {
        guard !prepared else { return }
        prepared = true
        errorMessage = ""
        statusMessage = "正在准备播放地址…"
        isPreparing = true
        library = runtime.library

        guard let playback = runtime.playback else {
            isPreparing = false
            statusMessage = runtime.unavailableMessage
            errorMessage = runtime.unavailableMessage
            return
        }

        let preparation = await playback.prepare(request)
        if shutDown || Task.isCancelled {
            return
        }
        statusMessage = preparation.message
        guard preparation.ready, let url = URL(string: preparation.sourceUrl) else {
            isPreparing = false
            errorMessage = preparation.message
            return
        }
        start(with: url)
    }

    func togglePlay() {
        guard isReady else { return }
        if player.timeControlStatus == .playing {
            player.pause()
            isPlaying = false
            return
        }
        if duration > 0 && currentTime >= duration - 0.25 {
            player.seek(to: .zero, toleranceBefore: .zero, toleranceAfter: .zero)
            currentTime = 0
        }
        player.playImmediately(atRate: Float(rate))
        isPlaying = true
    }

    func setRate(_ newRate: Double) {
        rate = newRate
        if player.timeControlStatus == .playing {
            player.rate = Float(newRate)
        }
    }

    func seek(to seconds: Double) {
        let upper = duration > 0 ? duration : seconds
        let target = max(0, min(seconds, upper))
        currentTime = target
        player.seek(
            to: CMTime(seconds: target, preferredTimescale: 600),
            toleranceBefore: .zero,
            toleranceAfter: .zero
        )
    }

    func shutdown() {
        guard !shutDown else { return }
        shutDown = true
        persistHistory(finished: false)
        statusCancellable?.cancel()
        statusCancellable = nil
        if let observer = timeObserver {
            player.removeTimeObserver(observer)
            timeObserver = nil
        }
        if let observer = endObserver {
            NotificationCenter.default.removeObserver(observer)
            endObserver = nil
        }
        player.pause()
        isPlaying = false
    }

    private func start(with url: URL) {
        let item = AVPlayerItem(url: url)
        statusCancellable = item.publisher(for: \.status)
            .receive(on: DispatchQueue.main)
            .sink { [weak self] status in
                let rawValue = status.rawValue
                _ = Task { @MainActor [weak self] in
                    if let self = self {
                        self.handleItemStatus(AVPlayerItem.Status(rawValue: rawValue) ?? .unknown)
                    }
                }
            }

        installTimeObserver()
        if let observer = endObserver {
            NotificationCenter.default.removeObserver(observer)
        }
        endObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: item,
            queue: .main
        ) { [weak self] _ in
            _ = Task { @MainActor [weak self] in
                if let self = self {
                    self.handleEnded()
                }
            }
        }
        player.replaceCurrentItem(with: item)
    }

    private func installTimeObserver() {
        guard timeObserver == nil else { return }
        let interval = CMTime(seconds: 0.5, preferredTimescale: 600)
        timeObserver = player.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak self] time in
            let seconds = CMTimeGetSeconds(time)
            _ = Task { @MainActor [weak self] in
                if let self = self {
                    self.handleTick(seconds: seconds)
                }
            }
        }
    }

    private func handleItemStatus(_ status: AVPlayerItem.Status) {
        guard !shutDown else { return }
        switch status {
        case .readyToPlay:
            isPreparing = false
            isReady = true
            if let item = player.currentItem {
                let total = CMTimeGetSeconds(item.duration)
                if total.isFinite && total > 0 {
                    duration = total
                }
            }
            let startMs = request.startPositionMs ?? 0
            if startMs > 0 {
                let target = Double(startMs) / 1000.0
                if duration <= 0 || target < duration {
                    player.seek(
                        to: CMTime(seconds: target, preferredTimescale: 600),
                        toleranceBefore: .zero,
                        toleranceAfter: .zero
                    ) { [weak self] _ in
                        _ = Task { @MainActor [weak self] in
                            if let self = self {
                                self.beginPlayback()
                            }
                        }
                    }
                    return
                }
            }
            beginPlayback()
        case .failed:
            isPreparing = false
            let reason = player.currentItem?.error?.localizedDescription ?? "未知错误"
            errorMessage = "播放失败：\(reason)"
            statusMessage = errorMessage
        default:
            break
        }
    }

    private func beginPlayback() {
        guard !shutDown, !didStartPlayback else { return }
        didStartPlayback = true
        isReady = true
        isPlaying = true
        statusMessage = "正在播放"
        player.playImmediately(atRate: Float(rate))
    }

    private func handleTick(seconds: Double) {
        guard !shutDown else { return }
        if seconds.isFinite {
            currentTime = max(0, seconds)
        }
        if let item = player.currentItem {
            let total = CMTimeGetSeconds(item.duration)
            if total.isFinite && total > 0 {
                duration = total
            }
        }
        isPlaying = player.timeControlStatus == .playing
        if isPlaying {
            let now = Date()
            if now.timeIntervalSince(lastHistorySave) >= 5.0 {
                lastHistorySave = now
                persistHistory(finished: false)
            }
        }
    }

    private func handleEnded() {
        isPlaying = false
        if duration > 0 {
            currentTime = duration
        }
        statusMessage = "播放结束。"
        persistHistory(finished: true)
    }

    private func persistHistory(finished: Bool) {
        guard request.hasHistoryIdentity, let library = library else { return }
        let posMs = Int64(max(0, currentTime) * 1000.0)
        let durMs = Int64(max(0, duration) * 1000.0)
        if durMs <= 0 && !finished {
            return
        }
        let record = CatalogMapping.toHistory(
            request: request,
            positionMs: posMs,
            durationMs: durMs,
            finished: finished || (durMs > 0 && posMs >= durMs - 1000)
        )
        _ = Task {
            do {
                try await library.saveHistory(record)
            } catch {
                // 观看历史保存失败不影响播放。
            }
        }
    }
}

@MainActor
struct PlayerView: View {
    let request: PlayRequest
    @EnvironmentObject private var runtime: AppRuntime
    @Environment(\.dismiss) private var dismiss
    @StateObject private var model: PlayerModel
    @State private var isScrubbing = false
    @State private var scrubValue: Double = 0

    init(request: PlayRequest) {
        self.request = request
        _model = StateObject(wrappedValue: PlayerModel(request: request))
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 12) {
                ZStack {
                    VideoPlayer(player: model.player)
                        .aspectRatio(CGFloat(16.0 / 9.0), contentMode: .fit)
                        .background(Color.black)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    if model.isPreparing {
                        ProgressView()
                            .tint(.white)
                            .padding(12)
                            .background(Color.black.opacity(0.6))
                            .clipShape(Circle())
                    }
                }

                VStack(spacing: 8) {
                    HStack(spacing: 8) {
                        Text(formatClock(isScrubbing ? scrubValue : model.currentTime))
                            .font(.caption.monospacedDigit())
                            .frame(width: 52, alignment: .leading)
                        Slider(
                            value: Binding(
                                get: { isScrubbing ? scrubValue : model.currentTime },
                                set: { newValue in
                                    scrubValue = newValue
                                    model.seek(to: newValue)
                                }
                            ),
                            in: 0...max(model.duration, 1),
                            onEditingChanged: { editing in
                                if editing {
                                    isScrubbing = true
                                    scrubValue = model.currentTime
                                } else {
                                    isScrubbing = false
                                    model.seek(to: scrubValue)
                                }
                            }
                        )
                        Text(formatClock(model.duration))
                            .font(.caption.monospacedDigit())
                            .frame(width: 52, alignment: .trailing)
                    }

                    HStack(spacing: 16) {
                        Button {
                            model.togglePlay()
                        } label: {
                            Image(systemName: model.isPlaying ? "pause.fill" : "play.fill")
                                .font(.title2)
                        }
                        .disabled(!model.isReady)

                        Menu {
                            ForEach(PlayerModel.rates, id: \.self) { rate in
                                Button {
                                    model.setRate(rate)
                                } label: {
                                    Text(rateTitle(rate) + (abs(model.rate - rate) < 0.001 ? " ✓" : ""))
                                }
                            }
                        } label: {
                            Label("倍速 \(rateTitle(model.rate))", systemImage: "speedometer")
                        }

                        Spacer()
                        Text(model.isReady ? "AVPlayer · 本地回环代理" : "准备中")
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }

                    MessageArea(status: model.statusMessage, error: model.errorMessage)
                }

                if !request.subtitle.isEmpty {
                    Text(request.subtitle)
                        .font(.caption)
                        .foregroundColor(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                Spacer(minLength: 0)
            }
            .padding(16)
            .navigationTitle(request.title.isEmpty ? "播放器" : request.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    Button("关闭") {
                        dismiss()
                    }
                }
            }
        }
        .task {
            await prepareModel()
        }
        .onDisappear {
            model.shutdown()
        }
    }

    private func prepareModel() async {
        await model.prepare(runtime: runtime)
    }

    private func rateTitle(_ rate: Double) -> String {
        if abs(rate - 0.5) < 0.001 { return "0.5×" }
        if abs(rate - 0.75) < 0.001 { return "0.75×" }
        if abs(rate - 1.0) < 0.001 { return "1.0×" }
        if abs(rate - 1.25) < 0.001 { return "1.25×" }
        if abs(rate - 1.5) < 0.001 { return "1.5×" }
        if abs(rate - 2.0) < 0.001 { return "2.0×" }
        return String(format: "%.2f×", rate)
    }
}
