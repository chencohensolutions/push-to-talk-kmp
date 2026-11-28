import AVFoundation
import SharedLogic
import SwiftUI
import UIKit

/// [key] in [user]'s form (Android's Gendered): "_m" or "_f" when they said how they want to be referred to and the
/// language has that form, else the neutral one.
func LG(_ key: String, user: String, state: MessagingState, _ arguments: CVarArg...) -> String {
    let gender = IosViews.shared.contact(state: state, user: user)?.theirGender ?? Gender.shared.NOT_SET
    var chosen = key
    if let suffix = Gender.shared.suffix(gender: gender) {
        // A missing variant comes back as its own key: the neutral one is kept then.
        let variant = key + suffix
        if NSLocalizedString(variant, comment: "") != variant { chosen = variant }
    }
    let format = NSLocalizedString(chosen, comment: "")
    return String(format: format, locale: Locale.current, arguments: arguments)
}

/// The conversation's Push button (docs/screens/conversation.md, "Bottom buttons"; docs/ios.md): hold to talk live
/// to the chat, let go to stop. Coral is the talk action; teal only while my voice really goes out (IosViews.push
/// says live). Connecting is calm: still grey dashes round the button, no words, nothing turning.
///
/// The microphone permission is asked on the first press, not before: that press then only asks.
struct PushButton: View {
    let chat: String
    let push: Int32
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var messages: Messages
    /// The finger is down and the press went to the shared code (released with it).
    @State private var pressed = false
    /// The finger is down (the gesture's own state, so a press is told once).
    @State private var down = false

    private var controller: MessagingController { model.ptt.messaging }
    private var live: Bool { push == IosViews.shared.PUSH_LIVE }
    private var connecting: Bool { push == IosViews.shared.PUSH_CONNECTING }

    var body: some View {
        ZStack {
            Circle()
                .fill(live ? Palette.accent : Palette.inverse)
                .opacity(connecting ? 0.55 : 1)
            // The soft fill around white icons on a strong colour (style.md, "Soft fill").
            Image(systemName: "mic.fill")
                .font(.system(size: 26, weight: .semibold))
                .foregroundStyle(Palette.onInverse)
                .padding(10)
                .background(Color.white.opacity(0.14), in: Circle())
            Circle()
                .strokeBorder(
                    connecting ? Palette.muted : (live ? Palette.accent : Color.clear),
                    style: StrokeStyle(lineWidth: 2.5, dash: connecting ? [6, 5] : [])
                )
                .padding(-6)
        }
        .frame(width: 64, height: 64)
        .scaleEffect(down ? 1.08 : 1)
        .animation(.easeOut(duration: 0.3), value: push)
        .animation(.easeOut(duration: 0.15), value: down)
        .contentShape(Circle())
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { _ in
                    guard !down else { return }
                    down = true
                    press()
                }
                .onEnded { _ in
                    down = false
                    release()
                }
        )
        .accessibilityElement()
        .accessibilityLabel(L("talk_button"))
        .accessibilityValue(live ? L("talk_live") : "")
        .accessibilityAddTraits(.isButton)
        .onChange(of: push) { _, now in
            // The microphone was someone else's, or the room couldn't be reached: one short buzz, no words.
            if now == IosViews.shared.PUSH_REFUSED { UINotificationFeedbackGenerator().notificationOccurred(.error) }
        }
    }

    private func press() {
        switch AVAudioApplication.shared.recordPermission {
        case .granted:
            pressed = true
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
            controller.pressTalk(chat: chat)
        case .undetermined:
            // The system asks; the next press talks.
            AVAudioApplication.requestRecordPermission { _ in }
        default:
            messages.error(L("talk_mic_denied"))
        }
    }

    private func release() {
        guard pressed else { return }
        pressed = false
        controller.releaseTalk(send: true)
    }
}

/// The voice pills under the header (docs/screens/conversation.md, "Voice pills"): theirs while they talk ("Dana is
/// talking", a teal ring), mine while I push ("You · 0:03", a coral ring; grey dashes and no time while it
/// connects). They come down from under the header in one move and go back up the same way; the places are the same
/// in Hebrew and English, only the order follows the language.
struct TalkPills: View {
    let chat: String
    let push: Int32
    let talking: [String]
    let state: MessagingState
    /// When my voice really started going out (the time counts from there).
    @State private var liveSince: Date?

    private var mine: Bool { push == IosViews.shared.PUSH_LIVE || push == IosViews.shared.PUSH_CONNECTING }

    var body: some View {
        HStack(spacing: 8) {
            ForEach(talking, id: \.self) { user in
                pill(user: user, name: IosViews.shared.nameOf(state: state, user: user))
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
            if mine {
                ownPill.transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .padding(.top, 6)
        .frame(maxWidth: .infinity)
        .animation(.easeOut(duration: 0.25), value: talking)
        .animation(.easeOut(duration: 0.25), value: mine)
        .onAppear { if push == IosViews.shared.PUSH_LIVE { liveSince = Date() } }
        .onChange(of: push) { _, now in liveSince = now == IosViews.shared.PUSH_LIVE ? (liveSince ?? Date()) : nil }
    }

    private func pill(user: String, name: String) -> some View {
        HStack(spacing: 8) {
            Avatar(user: user, name: name, size: 26)
                .padding(2)
                .overlay(Circle().strokeBorder(Palette.accent, lineWidth: 2))
            Text(LG("talk_someone", user: user, state: state, name))
                .font(.small.weight(.semibold))
                .foregroundStyle(Palette.onBackground)
                .lineLimit(1)
        }
        .padding(.leading, 4)
        .padding(.trailing, 12)
        .padding(.vertical, 4)
        .background(Palette.raised, in: Capsule())
        .overlay(Capsule().strokeBorder(Palette.line, lineWidth: 1))
    }

    private var ownPill: some View {
        let live = push == IosViews.shared.PUSH_LIVE
        return HStack(spacing: 8) {
            Circle()
                .fill(live ? Palette.inverse : Palette.muted.opacity(0.35))
                .frame(width: 26, height: 26)
                .overlay(Image(systemName: "mic.fill").font(.system(size: 12, weight: .semibold)).foregroundStyle(.white))
                .padding(2)
                .overlay(Circle().strokeBorder(live ? Palette.inverse : Palette.muted, style: StrokeStyle(lineWidth: 2, dash: live ? [] : [3, 3])))
                .accessibilityHidden(true)
            TimelineView(.periodic(from: .now, by: 1)) { context in
                Text(ownLine(live: live, now: context.date))
                    .font(.small.weight(.semibold).monospacedDigit())
                    .foregroundStyle(live ? Palette.onBackground : Palette.muted)
                    .lineLimit(1)
            }
        }
        .padding(.leading, 4)
        .padding(.trailing, 12)
        .padding(.vertical, 4)
        .background(Palette.raised, in: Capsule())
        .overlay(Capsule().strokeBorder(live ? Palette.inverse : Palette.muted, style: StrokeStyle(lineWidth: 1.5, dash: live ? [] : [6, 5])))
        .animation(.easeInOut(duration: 0.3), value: live)
        .accessibilityElement(children: .combine)
        .accessibilityLabel(L("talk_you"))
    }

    private func ownLine(live: Bool, now: Date) -> String {
        guard live, let since = liveSince else { return L("talk_you") }
        let seconds = max(0, Int(now.timeIntervalSince(since)))
        return "\(L("talk_you")) · \(seconds / 60):\(String(format: "%02d", seconds % 60))"
    }
}
