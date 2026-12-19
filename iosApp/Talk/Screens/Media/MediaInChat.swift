import SharedLogic
import SwiftUI

/// How far shared media's uploads, downloads and clip encodings are, and where each original stands, kept from the
/// shared code (`IosMediaViews`). One object for the app: the chat's rows read from it.
@MainActor
final class MediaProgress: ObservableObject {
    /// "up" (by message id), "down" and "encode" (by item id) to 0...1.
    @Published private(set) var fractions: [String: Double] = [:]
    /// Where each original asked for stands, by "message/item".
    @Published private(set) var originals: [String: IosOriginalPhase] = [:]
    private var handles: [ObservationHandle] = []

    init(ptt: IosPtt) {
        handles.append(IosMediaViews.shared.observeProgress(controller: ptt.messaging) { [weak self] list in
            MainActor.assumeIsolated {
                var next: [String: Double] = [:]
                for entry in list { next["\(entry.kind):\(entry.id)"] = entry.fraction }
                self?.fractions = next
            }
        })
        handles.append(IosMediaViews.shared.observeOriginals(controller: ptt.messaging) { [weak self] list in
            MainActor.assumeIsolated {
                var next: [String: IosOriginalPhase] = [:]
                for entry in list { next["\(entry.messageId)/\(entry.itemId)"] = entry }
                self?.originals = next
            }
        })
    }

    deinit { handles.forEach { $0.cancel() } }

    func up(_ messageId: String) -> Double? { fractions["up:\(messageId)"] }
    func down(_ itemId: String) -> Double? { fractions["down:\(itemId)"] }
    func encode(_ itemId: String) -> Double? { fractions["encode:\(itemId)"] }
}

/// A shared message's items, each as wide as the screen in its own shape, with the words above one, a small cloud
/// while its preview goes up or comes down, and a video's length (docs/screens/conversation.md, "On iOS").
struct MediaInChat: View {
    let message: TextMessage
    let items: [IosMediaItem]
    var open: (IosMediaItem) -> Void = { _ in }
    @EnvironmentObject var progress: MediaProgress

    var body: some View {
        VStack(spacing: 2) {
            ForEach(items, id: \.id) { item in
                VStack(alignment: .leading, spacing: 0) {
                    if !item.text.isEmpty {
                        Text(item.text)
                            .font(.system(size: 16))
                            .foregroundStyle(Palette.onBackground)
                            .padding(.horizontal, 12).padding(.vertical, 8)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(Palette.raised)
                    }
                    ItemView(item: item, transfer: transfer(item))
                        .contentShape(Rectangle())
                        .onTapGesture { open(item) }
                }
            }
        }
    }

    private func transfer(_ item: IosMediaItem) -> (up: Bool, fraction: Double)? {
        if let up = progress.up(message.id) { return (true, up) }
        if let down = progress.down(item.id) { return (false, down) }
        return nil
    }

    private struct ItemView: View {
        let item: IosMediaItem
        let transfer: (up: Bool, fraction: Double)?

        var body: some View {
            if item.kind == 3 {
                HStack(spacing: 12) {
                    Image(systemName: "doc").font(.system(size: 22)).foregroundStyle(Palette.muted)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.name).font(.system(size: 15)).lineLimit(1)
                        Text(ByteCountFormatter.string(fromByteCount: item.size, countStyle: .file)).font(.small).foregroundStyle(Palette.muted)
                    }
                    Spacer(minLength: 0)
                }
                .padding(14)
                .background(Palette.raised)
            } else {
                Group { if item.kind == 2 && item.hasClip { ChatVideo(item: item) } else { MediaImage(item: item) } }
                    .overlay(alignment: .bottomLeading) {
                        if item.kind == 2 {
                            Label(Lines.length(item.durationMs), systemImage: "play.fill")
                                .font(.tiny.weight(.semibold)).foregroundStyle(.white)
                                .padding(.horizontal, 8).padding(.vertical, 4)
                                .background(.black.opacity(0.55), in: Capsule())
                                .padding(8)
                        }
                    }
                    .overlay(alignment: .topTrailing) {
                        if let transfer { TransferCloud(up: transfer.up, fraction: transfer.fraction).padding(8) }
                    }
            }
        }
    }
}

/// A small cloud (the server) in a picture's end corner with an arrow up or down, filling from the bottom as the
/// preview moves (docs/screens/conversation.md: mock `transfer-icon.png`).
struct TransferCloud: View {
    let up: Bool
    let fraction: Double

    var body: some View {
        ZStack {
            Image(systemName: "icloud.fill").font(.system(size: 26)).foregroundStyle(.black.opacity(0.35))
            Image(systemName: "icloud.fill").font(.system(size: 26)).foregroundStyle(.white)
                .mask(alignment: .bottom) { Rectangle().frame(height: 26 * fraction) }
            Image(systemName: up ? "arrow.up" : "arrow.down").font(.system(size: 10, weight: .heavy)).foregroundStyle(.black.opacity(0.7)).offset(y: 2)
        }
        .frame(width: 30, height: 26)
        .accessibilityHidden(true)
    }
}
