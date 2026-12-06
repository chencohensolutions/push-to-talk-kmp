import AVFoundation
import SharedLogic
import SwiftUI
import UIKit

/// [key] in [user]'s form (Android's Gendered): "_m" or "_f" when they said how they want to be referred to and the
/// language has that form (Gender.variantKey), else the neutral one, worded without a slash form.
func LG(_ key: String, user: String, state: MessagingState, _ arguments: CVarArg...) -> String {
    let gender = IosViews.shared.contact(state: state, user: user)?.theirGender ?? Gender.shared.NOT_SET
    // A missing variant comes back as its own key: the neutral one is kept then.
    let chosen = Gender.shared.variantKey(key: key, gender: gender) { KotlinBoolean(bool: NSLocalizedString($0, comment: "") != $0) }
    let format = NSLocalizedString(chosen, comment: "")
    return String(format: format, locale: Locale.current, arguments: arguments)
}

/// The conversation's Push button (docs/screens/conversation.md, "On iOS"; docs/ios.md): hold to talk live to the
/// chat, let go to stop. Coral is the talk action; teal only while my voice really goes out (IosViews.push says live).
/// Connecting is calm: still grey dashes round the button, no words, nothing turning.
///
/// The gesture is the shared one (IosPush over PushGesture, as Android's chat and floating bar; docs/design.md, "One
/// Push gesture"): a quick tap is nothing, and slid left onto the side target (72 pt) and let go the push goes on
/// hands-free until Stop sending: a microphone, "Hands-free", or the red bell, "Urgent", while someone can't hear now
/// (on it the push turns urgent). No slide up to video on iOS yet.
///
/// The microphone permission is asked on the first press, not before: that press then only asks.
struct PushButton: View {
    let chat: String
    let push: Int32
    /// My push here goes on hands-free: the button is Stop sending.
    let handsFree: Bool
    /// Someone here can't hear now: the side target is the bell.
    let cantHear: Bool
    /// My push is urgent (the button red with a bell).
    let urgent: Bool
    /// Push before it is pressed (PushRing, shared): grey dashes out of the room, the red grown over them in it, grey
    /// with a bell while someone can't hear.
    let ring: PushRing
    /// This chat is silenced (5 minutes): Push is grey with the crossed microphone, and a tap turns it off, sending nothing.
    var silenced = false
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var messages: Messages
    /// The shared gesture for this chat (made at the first touch).
    @State private var pusher: IosPush?
    /// The finger is down (the gesture's own state, so a press is told once).
    @State private var down = false
    /// What the gesture says, for drawing.
    @State private var held = false
    @State private var toSide: Float = 0
    @State private var bell = false
    @State private var urgentNow = false

    private var controller: MessagingController { model.ptt.messaging }
    private var live: Bool { push == IosViews.shared.PUSH_LIVE }
    private var connecting: Bool { push == IosViews.shared.PUSH_CONNECTING }
    private var now: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    var body: some View {
        ZStack {
            if silenced && !handsFree {
                silencedPush
            } else if handsFree {
                stop
            } else {
                button
                if held { sideTarget.offset(x: -(80 + 12 * CGFloat(toSide))) }
            }
        }
        .frame(width: size, height: size)
        .onChange(of: cantHear) { _, now in
            if pusher?.hearing(cantHear: now) == true { buzz() }
            look()
        }
        .onChange(of: push) { _, now in
            // The microphone was someone else's, or the room couldn't be reached: one short buzz, no words.
            if now == IosViews.shared.PUSH_REFUSED { UINotificationFeedbackGenerator().notificationOccurred(.error) }
        }
    }

    /// Push's one size on every surface, Android's too, and the Mute button's (Stop sending, in its place): the shared
    /// PushRing.SIZE_DP.
    private var size: CGFloat { CGFloat(PushRing.companion.SIZE_DP) }

    private var red: Bool { urgent || urgentNow }
    /// Someone can't hear, nothing pressed: Push grey with a bell (PushRing.cantHear).
    private var greyBell: Bool { ring == PushRing.cantHear && !down && !red }

    private var button: some View {
        ZStack {
            // The ring around Push: grey dashes Push's whole size, the button inside them out of the room, growing
            // outward over them as I come into the room until it is the whole of it, one continuous move (0.3 s);
            // leaving shrinks it back (the shared PushRing.redShare, as Android's). Never bigger than Stop sending.
            Circle()
                .strokeBorder(Palette.muted, style: StrokeStyle(lineWidth: CGFloat(PushRing.companion.RING_DP), dash: [7, 5]))
                // Gone under the button once it is whole (after its move), back at once when it shrinks.
                .opacity(ring.cover >= 1 ? 0 : 1)
                .animation(.linear(duration: 0.05).delay(ring.cover >= 1 ? 0.28 : 0), value: ring.cover)
            ZStack {
                Circle()
                    .fill(greyBell ? Palette.muted : (red ? Palette.error : (live ? Palette.accent : Palette.inverse)))
                    .opacity(connecting ? 0.55 : 1)
                // The soft fill around white icons on a strong colour (style.md, "Soft fill").
                Image(systemName: red || greyBell ? "bell.fill" : "mic.fill")
                    .font(.system(size: 26, weight: .semibold))
                    .foregroundStyle(Palette.onInverse)
                    .padding(10)
                    .background(Color.white.opacity(0.14), in: Circle())
            }
            .scaleEffect(CGFloat(PushRing.companion.redShare(cover: ring.cover)))
            .animation(.easeInOut(duration: 0.3), value: ring.cover)
            // While it is pressed only: dashes while it connects, the accent ring while my voice is live.
            Circle()
                .strokeBorder(
                    connecting ? Palette.muted : (live ? Palette.accent : Color.clear),
                    style: StrokeStyle(lineWidth: 2.5, dash: connecting ? [6, 5] : [])
                )
                .padding(-6)
        }
        .scaleEffect(down ? 1.08 : 1)
        .animation(.easeOut(duration: 0.3), value: push)
        .animation(.easeOut(duration: 0.15), value: down)
        .contentShape(Circle())
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { value in
                    if !down {
                        down = true
                        press()
                    }
                    if pusher?.move(dx: Float(value.translation.width), dy: Float(value.translation.height), at: now) == true { buzz() }
                    look()
                }
                .onEnded { _ in
                    down = false
                    _ = pusher?.up(at: now)
                    look()
                }
        )
        .accessibilityElement()
        .accessibilityLabel(L("talk_button"))
        .accessibilityValue(live ? L("talk_live") : "")
        .accessibilityAddTraits(.isButton)
    }

    /// Silenced: grey with the crossed microphone, the size of Push; a tap ends the mute.
    private var silencedPush: some View {
        Button {
            controller.undismissTalk(chat: chat)
        } label: {
            ZStack {
                Circle().fill(Palette.muted)
                Image(systemName: "mic.slash.fill")
                    .font(.system(size: 24, weight: .semibold))
                    .foregroundStyle(Color.white)
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(L("talk_silence"))
    }

    /// Hands-free: a calm grey round button with the crossed microphone (Android's Stop sending); a tap stops.
    private var stop: some View {
        Button {
            controller.stopTalk(chat: chat)
        } label: {
            ZStack {
                Circle().fill(Palette.muted)
                Image(systemName: "mic.slash.fill")
                    .font(.system(size: 24, weight: .semibold))
                    .foregroundStyle(Color.white)
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(L("talk_stop_sending"))
    }

    /// The side target left of Push while it is held, filling as the thumb nears it: the microphone, or the bell.
    private var sideTarget: some View {
        let near = Double(toSide)
        let fill = bell ? Palette.error : Palette.accent
        return VStack(spacing: 2) {
            Image(systemName: bell ? "bell.fill" : "mic.fill").font(.system(size: 15, weight: .semibold))
            Text(L(bell ? "talk_urgent" : "talk_hands_free")).font(.system(size: 10, weight: .medium)).lineLimit(1)
        }
        .foregroundStyle(near > 0.5 ? Color.white : (bell ? Palette.error : Palette.onBackground))
        .frame(width: 72, height: 44)
        .background(Capsule().fill(fill.opacity(0.12 + 0.88 * near)))
        .shadow(radius: 3)
        .allowsHitTesting(false)
        .accessibilityLabel(L(bell ? "talk_urgent" : "talk_hands_free"))
    }

    private func press() {
        switch AVAudioApplication.shared.recordPermission {
        case .granted:
            let pusher = self.pusher ?? IosPush(controller: controller, chat: chat)
            self.pusher = pusher
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
            _ = pusher.down(at: now, cantHear: cantHear)
        case .undetermined:
            // The system asks; the next press talks.
            AVAudioApplication.requestRecordPermission { _ in }
        default:
            messages.error(L("talk_mic_denied"))
        }
    }

    private func buzz() {
        UIImpactFeedbackGenerator(style: .heavy).impactOccurred()
    }

    private func look() {
        held = pusher?.held ?? false
        toSide = pusher?.toSide ?? 0
        bell = pusher?.bell ?? cantHear
        urgentNow = pusher?.urgent ?? false
    }
}

/// The voice pills under the header (docs/screens/conversation.md, "Voice pills"): theirs while they talk ("Dana is
/// talking", a teal ring, a small red battery on their face while theirs is low), mine while I push (my own face alone,
/// "You · 0:03": its ring grey dashes until the other end plays my voice, then solid coral with one buzz; no one else's
/// face beside it), and, when they hang up on me while I was live, my call-ended pill: a crossed microphone where the
/// clock was, for 2 s or until a tap, then up and away. They come down from under the header in one move and go back
/// up the same way.
struct TalkPills: View {
    let chat: String
    let push: Int32
    let talking: [String]
    let state: MessagingState
    @EnvironmentObject var model: TalkModel
    /// The call end whose pill was tapped away.
    @State private var tapped: Int64 = 0
    @State private var buzzed: String?

    private var mine: Bool { push == IosViews.shared.PUSH_LIVE || push == IosViews.shared.PUSH_CONNECTING }

    var body: some View {
        TimelineView(.periodic(from: .now, by: 0.25)) { context in
            let now = Int64(context.date.timeIntervalSince1970 * 1000)
            let ended = IosViews.shared.callEnded(state: state, chat: chat, me: model.ptt.myUser, now: now, tapped: tapped)
            HStack(spacing: 8) {
                ForEach(talking, id: \.self) { user in
                    pill(user: user, name: IosViews.shared.nameOf(state: state, user: user), low: IosViews.shared.lowBattery(state: state, user: user, now: now) != nil)
                        .transition(.move(edge: .top).combined(with: .opacity))
                }
                if mine || ended != nil {
                    ownPill(ended: ended != nil)
                        .onTapGesture { if let ended { tapped = ended.at } }
                        .transition(.move(edge: .top).combined(with: .opacity))
                }
            }
            .padding(.top, 6)
            .frame(maxWidth: .infinity)
            .animation(.easeOut(duration: 0.25), value: talking)
            .animation(.easeOut(duration: 0.25), value: mine || ended != nil)
        }
        .onChange(of: IosViews.shared.heardBuzz(state: state, chat: chat, me: model.ptt.myUser)) { _, burst in
            // One short buzz under the finger, once per burst, when the other end plays my voice.
            if let burst, burst != buzzed { UIImpactFeedbackGenerator(style: .rigid).impactOccurred() }
            buzzed = burst
        }
    }

    private func pill(user: String, name: String, low: Bool) -> some View {
        HStack(spacing: 8) {
            Avatar(user: user, name: name, size: 26)
                .overlay(alignment: .bottom) { if low { BatteryBadge(size: 12).offset(y: 6) } }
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

    private func ownPill(ended: Bool) -> some View {
        let live = push == IosViews.shared.PUSH_LIVE
        let heard = IosViews.shared.heardFace(state: state, chat: chat, me: model.ptt.myUser)
        // Grey dashes from the press until every listener plays it (or while it connects); hands-free has no wait.
        let waiting = !ended && (!live || heard == IosViews.shared.HEARD_WAITING)
        let me = model.ptt.myUser
        return HStack(spacing: 8) {
            Avatar(user: me, name: IosViews.shared.nameOf(state: state, user: me), size: 26)
                .opacity(waiting ? 0.7 : 1)
                .padding(2)
                .overlay(Circle().strokeBorder(waiting ? Palette.muted : Palette.inverse.opacity(ended ? 0.5 : 1), style: StrokeStyle(lineWidth: 2, dash: waiting ? [3, 3] : [])))
                .animation(.easeInOut(duration: 0.3), value: waiting)
                .accessibilityHidden(true)
            if ended {
                Image(systemName: "mic.slash.fill")
                    .font(.system(size: 9, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(width: 16, height: 16)
                    .background(Circle().fill(Palette.inverse))
                    .accessibilityLabel(L("call_ended"))
            } else {
                TimelineView(.periodic(from: .now, by: 1)) { context in
                    Text(ownLine(live: live, now: context.date))
                        .font(.small.weight(.semibold).monospacedDigit())
                        .foregroundStyle(live ? Palette.onBackground : Palette.muted)
                        .lineLimit(1)
                }
            }
        }
        .padding(.leading, 4)
        .padding(.trailing, 12)
        .padding(.vertical, 4)
        .background(Palette.raised, in: Capsule())
        .overlay(Capsule().strokeBorder(waiting ? Palette.muted : Palette.inverse, style: StrokeStyle(lineWidth: 1.5, dash: waiting ? [6, 5] : [])))
        .animation(.easeInOut(duration: 0.3), value: waiting)
        .accessibilityElement(children: .combine)
        .accessibilityLabel(L("talk_you"))
    }

    /// "You · 0:03": the time since my push went live, from the shared run (IosViews.pushSince) and the one clock
    /// helper, so it reads what Android reads (refactor step 7).
    private func ownLine(live: Bool, now: Date) -> String {
        guard live, let since = IosViews.shared.pushSince(state: state, chat: chat) else { return L("talk_you") }
        let nowMs = Int64(now.timeIntervalSince1970 * 1000)
        return "\(L("talk_you")) · \(IosViews.shared.clockSince(since: since.int64Value, now: nowMs))"
    }
}
