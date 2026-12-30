import AVFoundation
import SharedLogic
import SwiftUI
import UIKit

/// Video clips of shared media (a video's 1080p HEVC preview, an MP4): the shared code hands the opened bytes, kept
/// here as a file in Caches so AVPlayer can read them, and a layer that draws a player.
enum ClipFiles {
    private static var directory: URL = {
        let url = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("viewer-clips", isDirectory: true)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }()

    static func url(_ messageId: String, _ itemId: String) -> URL {
        directory.appendingPathComponent("\(messageId.replacingOccurrences(of: "/", with: "_"))-\(itemId).mp4")
    }

    /// The clip's file: kept already, else made from what the shared code opens (fetched from the server when needed).
    @MainActor
    static func file(_ ptt: IosPtt, _ item: IosMediaItem) async -> URL? {
        let url = url(item.messageId, item.id)
        if FileManager.default.fileExists(atPath: url.path) { return url }
        let data: Data? = await withCheckedContinuation { continuation in
            IosMediaViews.shared.clip(controller: ptt.messaging, messageId: item.messageId, itemId: item.id) { continuation.resume(returning: $0 as Data?) }
        }
        guard let data, (try? data.write(to: url, options: .atomic)) != nil else { return nil }
        return url
    }
}

/// Whether the chat's clips have their sound on (until the app closes), as Android's speaker button.
@MainActor
final class ClipSound: ObservableObject {
    @Published var on = false
}

/// An `AVPlayerLayer` as a view.
struct PlayerLayerView: UIViewRepresentable {
    let player: AVPlayer
    var gravity: AVLayerVideoGravity = .resizeAspectFill

    final class Layer: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
        var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
    }

    func makeUIView(context: Context) -> Layer {
        let view = Layer()
        view.playerLayer.player = player
        view.playerLayer.videoGravity = gravity
        view.backgroundColor = .clear
        return view
    }

    func updateUIView(_ view: Layer, context: Context) {
        view.playerLayer.player = player
        view.playerLayer.videoGravity = gravity
    }
}

/// A video in the chat: its first picture, played in place, muted, once from start to end, only while it is in the
/// chat's layout (docs/screens/conversation.md: "autoplay muted when on screen, no loop, unmute button"). Ended, the
/// first frame and ▶ show again.
struct ChatVideo: View {
    let item: IosMediaItem
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var sound: ClipSound
    @State private var player: AVPlayer?
    @State private var playing = false
    @State private var ended = false
    @State private var visible = false

    var body: some View {
        ZStack {
            MediaImage(item: item)
            if let player, playing {
                PlayerLayerView(player: player).aspectRatio(CGFloat(item.aspect), contentMode: .fit)
            }
            if !playing {
                Image(systemName: "play.fill").font(.system(size: 22)).foregroundStyle(.white)
                    .frame(width: 56, height: 56).background(.black.opacity(0.5), in: Circle())
            }
        }
        .overlay(alignment: .topTrailing) {
            if playing {
                Button { sound.on.toggle(); player?.isMuted = !sound.on } label: {
                    Image(systemName: sound.on ? "speaker.wave.2.fill" : "speaker.slash.fill")
                        .font(.system(size: 14)).foregroundStyle(.white)
                        .frame(width: 32, height: 32).background(.black.opacity(0.55), in: Circle())
                }.padding(8).accessibilityLabel(L("ios_clip_sound"))
            }
        }
        .onAppear { visible = true; Task { await start() } }
        .onDisappear { visible = false; stop() }
    }

    private func start() async {
        guard item.hasClip, !ended, player == nil, visible else { return }
        guard let url = await ClipFiles.file(model.ptt, item), visible else { return }
        let player = AVPlayer(url: url)
        player.isMuted = !sound.on
        player.actionAtItemEnd = .pause
        self.player = player
        NotificationCenter.default.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: player.currentItem, queue: .main) { _ in
            playing = false; ended = true
        }
        playing = true
        player.play()
    }

    private func stop() {
        player?.pause()
        player = nil
        playing = false
        ended = false
    }
}
