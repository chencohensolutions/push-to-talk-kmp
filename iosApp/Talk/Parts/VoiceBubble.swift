import SharedLogic
import SwiftUI

/// A voice message, a kept push or a missed one inside a chat bubble (docs/screens/conversation.md, "A push written out").
/// Written out on this phone, it shows its words under a small Play line; while it plays the word being said is marked,
/// the words said are in ink and those to come muted. Not written out: Play, a bar and the length. A tap plays or stops it.
struct VoiceBubble: View {
    let message: TextMessage
    let ink: Color
    let muted: Color
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var chats: ChatStore

    private var playing: NowPlaying? {
        let now = chats.state.talk.playing
        return now?.clip == message.id ? now : (chats.state.talk.alsoPlaying.first { $0.clip == message.id })
    }

    var body: some View {
        guard let clip = message.clip else { return AnyView(EmptyView()) }
        let now = playing
        return AnyView(
            VStack(alignment: .leading, spacing: 4) {
                if let text = clip.text {
                    line(clip, now: now, small: true)
                    words(text, clip: clip, now: now)
                } else {
                    HStack(spacing: 10) {
                        playButton(now: now, size: 36)
                        VStack(alignment: .leading, spacing: 4) {
                            bar(clip, now: now)
                            line(clip, now: now, small: false, withButton: false)
                        }
                        .frame(width: 150)
                    }
                }
            }
            .contentShape(Rectangle())
            .onTapGesture {
                if now != nil { model.ptt.messaging.stopPlaying() } else { model.ptt.messaging.playClip(id: message.id) }
            }
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isButton)
            .accessibilityIdentifier("voice-\(message.id)")
        )
    }

    private func playButton(now: NowPlaying?, size: CGFloat) -> some View {
        ZStack {
            Circle().fill(ink.opacity(0.15))
            Image(systemName: now != nil ? "pause.fill" : "play.fill")
                .font(.system(size: size / 2.2))
                .foregroundStyle(ink)
        }
        .frame(width: size, height: size)
        .accessibilityLabel(L(now != nil ? "clip_stop" : "clip_play"))
    }

    private func bar(_ clip: Clip, now: NowPlaying?) -> some View {
        let total = clip.durationMs
        let fraction = (now != nil && total > 0) ? min(1, max(0, Double(now!.playedMs) / Double(total))) : 0
        return GeometryReader { box in
            ZStack(alignment: .leading) {
                Capsule().fill(muted.opacity(0.3))
                Capsule().fill(ink).frame(width: box.size.width * fraction)
            }
        }
        .frame(height: 4)
    }

    @ViewBuilder
    private func line(_ clip: Clip, now: NowPlaying?, small: Bool, withButton: Bool = true) -> some View {
        let total = clip.durationMs > 0 ? clip.durationMs : nil
        HStack(spacing: 0) {
            if small && withButton { playButton(now: now, size: 24).padding(.trailing, 8) }
            if let length = length(total: total, now: now) {
                Text(length).font(.tiny).foregroundStyle(muted)
            }
            if clip.kind == ClipKind.burst {
                Text(" · " + L("clip_burst")).font(.tiny).foregroundStyle(muted)
            }
            if !message.outgoing && !clip.heard && now == nil {
                Circle().fill(Palette.accent).frame(width: 6, height: 6).padding(.leading, 6)
            }
        }
    }

    private func length(total: Int64?, now: NowPlaying?) -> String? {
        if let now, let total { return Lines.length(now.playedMs) + " / " + Lines.length(total) }
        if let now { return Lines.length(now.playedMs) }
        return total.map { Lines.length($0) }
    }

    private func words(_ text: String, clip: Clip, now: NowPlaying?) -> some View {
        let parts = text.split(separator: " ", omittingEmptySubsequences: false).map(String.init)
        guard let now, clip.textStarts.count == parts.count else {
            return Text(text).font(.system(size: 16)).foregroundStyle(ink).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
        }
        let current = Int(SpokenWords.shared.at(starts: clip.textStarts, playedMs: now.playedMs))
        var marked = AttributedString()
        for (i, word) in parts.enumerated() {
            if i > 0 { marked.append(AttributedString(" ")) }
            var piece = AttributedString(word)
            piece.foregroundColor = i <= current ? ink : muted
            if i == current { piece.backgroundColor = ink.opacity(0.22) }
            marked.append(piece)
        }
        return Text(marked).font(.system(size: 16)).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
    }
}
