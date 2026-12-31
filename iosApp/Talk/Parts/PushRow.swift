import SharedLogic
import SwiftUI

/// The row under the line to write (docs/screens/conversation.md, "On iOS"): the options button at the far left,
/// Silence beside Push on its left, Push in the middle, the one Hang up on its right. Laid out left to right in both
/// languages, the two halves as wide as each other so Push stays in the middle.
struct PushRow: View {
    let chat: String
    let state: MessagingState
    @EnvironmentObject var model: TalkModel
    @State private var menuOpen = false
    @State private var optionsOpen = false
    /// The chats on Hang up now, asked of the shared list on a short clock (it holds a chat over a renewal's gap, so it
    /// must be asked again as time passes); not a TimelineView, which would rebuild the popovers under it.
    @State private var hangUps: [HangUp] = []
    private let tick = Timer.publish(every: 0.25, on: .main, in: .common).autoconnect()

    private var controller: MessagingController { model.ptt.messaging }

    private func refresh() {
        let next = IosViews.shared.hangUps(state: state, me: model.ptt.myUser, now: Dates.nowMillis)
        if next.map({ $0.chat }) != hangUps.map({ $0.chat }) { hangUps = next }
    }

    var body: some View {
        let me = model.ptt.myUser
        let push = IosViews.shared.push(state: state, chat: chat)
        let handsFree = IosViews.shared.handsFree(state: state, chat: chat)
        let silenced = IosViews.shared.silenced(state: state, chat: chat, me: me)
        // Held or hands-free: the options button and Silence step aside (Push's side target takes their place).
        let busy = handsFree || push == IosViews.shared.PUSH_LIVE || push == IosViews.shared.PUSH_CONNECTING
        Group {
            HStack(spacing: 0) {
                HStack(spacing: 0) {
                    OptionsButton(chat: chat, state: state, open: $optionsOpen).opacity(busy ? 0 : 1).allowsHitTesting(!busy)
                    Spacer(minLength: 0)
                    SilenceButton(on: silenced) { silenced ? controller.undismissTalk(chat: chat) : controller.dismissTalk(chat: chat) }
                        .opacity(busy && !handsFree ? 0 : 1)
                        .allowsHitTesting(!(busy && !handsFree))
                }
                .frame(maxWidth: .infinity)
                .padding(.trailing, 10)
                PushButton(
                    chat: chat,
                    push: push,
                    handsFree: handsFree,
                    cantHear: IosViews.shared.cantHear(state: state, chat: chat),
                    urgent: IosViews.shared.pushUrgent(state: state, chat: chat),
                    ring: IosViews.shared.pushRing(state: state, chat: chat),
                    silenced: silenced
                )
                HStack(spacing: 0) {
                    HangUpButton(chats: hangUps, state: state, menuOpen: $menuOpen) { chat in controller.endCall(chat: chat) }
                    Spacer(minLength: 0)
                }
                .frame(maxWidth: .infinity)
                .padding(.leading, 10)
            }
            .padding(.horizontal, 16)
        }
        .environment(\.layoutDirection, .leftToRight)
        .animation(.easeInOut(duration: 0.3), value: busy)
        .onAppear { refresh() }
        .onReceive(tick) { _ in refresh() }
    }
}

/// Push-sized grey disc buttons beside it (48 pt).
private let sideSize: CGFloat = 48

/// Silence (docs/screens/conversation.md): this chat's 5-minute mute; a crossed bell, grey, teal while on.
struct SilenceButton: View {
    let on: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: on ? "bell.slash.fill" : "bell.slash")
                .font(.system(size: 19, weight: .semibold))
                .foregroundStyle(on ? Color.white : Palette.onBackground)
                .frame(width: sideSize, height: sideSize)
                .background(Circle().fill(on ? Palette.accent : Palette.raised))
                .overlay(Circle().strokeBorder(Palette.line, lineWidth: on ? 0 : 1))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(L("talk_silence"))
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// The one Hang up (HangUpButton, shared): there while anyone is live to me; a tap ends the call, or with several opens
/// a menu with a row per chat and "Hang up all".
struct HangUpButton: View {
    let chats: [HangUp]
    let state: MessagingState
    @Binding var menuOpen: Bool
    let end: (String) -> Void

    var body: some View {
        let names = chats.map { $0.chat }
        ZStack(alignment: .topTrailing) {
            Button {
                switch IosViews.shared.hangUpTap(chats: names, menuOpen: menuOpen) {
                case IosViews.shared.HANG_UP_END: end(names[0])
                case IosViews.shared.HANG_UP_MENU: menuOpen = true
                case IosViews.shared.HANG_UP_CLOSE: menuOpen = false
                default: break
                }
            } label: {
                Image(systemName: "phone.down.fill")
                    .font(.system(size: 19, weight: .semibold))
                    .foregroundStyle(Palette.error)
                    .frame(width: sideSize, height: sideSize)
                    .background(Circle().fill(Palette.raised))
                    .overlay(Circle().strokeBorder(Palette.line, lineWidth: 1))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(chats.count > 1 ? L("talk_hang_up_menu", chats.count) : L("call_hang_up"))
            let badge = IosViews.shared.hangUpBadge(count: Int32(chats.count))
            if badge > 0 {
                Text("\(badge)").font(.system(size: 11, weight: .bold)).foregroundStyle(.white)
                    .frame(minWidth: 18, minHeight: 18).background(Circle().fill(Palette.error)).offset(x: 4, y: -4)
                    .accessibilityHidden(true)
            }
        }
        .opacity(chats.isEmpty ? 0 : 1)
        .scaleEffect(chats.isEmpty ? 0.6 : 1)
        .allowsHitTesting(!chats.isEmpty)
        .animation(.easeInOut(duration: 0.3), value: chats.isEmpty)
        .popover(isPresented: Binding(get: { menuOpen && !chats.isEmpty }, set: { menuOpen = $0 }), arrowEdge: .bottom) {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(chats, id: \.chat) { item in
                    Button {
                        end(item.chat)
                    } label: {
                        HStack(spacing: 10) {
                            Avatar(user: item.chat, name: title(item.chat), size: 28, group: IosViews.shared.isGroup(chat: item.chat))
                            Text(L("talk_hang_up_with", title(item.chat))).foregroundStyle(Palette.onBackground)
                            Spacer(minLength: 0)
                        }
                        .padding(.horizontal, 14).padding(.vertical, 10)
                    }
                    .buttonStyle(.plain)
                }
                Divider()
                Button {
                    chats.forEach { end($0.chat) }
                } label: {
                    Text(L("talk_hang_up_all")).foregroundStyle(Palette.error).padding(.horizontal, 14).padding(.vertical, 10)
                }
                .buttonStyle(.plain)
            }
            .frame(minWidth: 220)
            .presentationCompactAdaptation(.popover)
        }
    }

    private func title(_ chat: String) -> String {
        if IosViews.shared.isGroup(chat: chat), let group = IosViews.shared.group(state: state, chat: chat) { return Lines.groupName(group) }
        return IosViews.shared.nameOf(state: state, user: chat)
    }
}

/// The chat's options button (docs/screens/conversation.md, "Options button"): a gear with a card of switches, "This chat
/// only". Its look says what is on: a red bell while urgent, a crossed bell while quiet, a dot when another switch differs.
struct OptionsButton: View {
    let chat: String
    let state: MessagingState
    @Binding var open: Bool
    @EnvironmentObject var model: TalkModel

    private var controller: MessagingController { model.ptt.messaging }

    var body: some View {
        let view = IosViews.shared.chatOptions(state: state, chat: chat, now: Dates.nowMillis)
        Button { open = true } label: {
            ZStack(alignment: .topTrailing) {
                Image(systemName: icon(view.look))
                    .font(.system(size: 19, weight: .semibold))
                    .foregroundStyle(view.look == .bell ? Palette.error : Palette.onBackground)
                    .frame(width: sideSize, height: sideSize)
                    .background(Circle().fill(Palette.raised))
                    .overlay(Circle().strokeBorder(Palette.line, lineWidth: 1))
                if view.look == .dot { Circle().fill(Palette.accent).frame(width: 10, height: 10).offset(x: -4, y: 4) }
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(L("chat_options"))
        .popover(isPresented: $open, arrowEdge: .bottom) {
            card(view)
        }
    }

    private func icon(_ look: ChatTones.Look) -> String {
        switch look {
        case .bell: return "bell.fill"
        case .quiet: return "bell.slash"
        default: return "gearshape"
        }
    }

    private func card(_ view: ChatOptionsView) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(L("chat_options_title")).font(.small.weight(.semibold)).foregroundStyle(Palette.muted).padding(.bottom, 4)
            row(L("chat_option_live_typing"), view.liveTyping, .liveTyping)
            row(L("chat_option_quiet"), view.quiet, .quiet)
            row(L("chat_option_urgent"), view.urgent, .urgent)
            if view.quiet || view.urgent {
                Picker("", selection: Binding(
                    get: { view.length },
                    set: { controller.setToneLength(chat: chat, length: $0) }
                )) {
                    Text(L("chat_tone_next")).tag(ToneLength.shared.NEXT)
                    Text(L("chat_tone_hour")).tag(ToneLength.shared.HOUR)
                    Text(L("chat_tone_until_off")).tag(ToneLength.shared.UNTIL_OFF)
                }
                .pickerStyle(.menu)
                .tint(Palette.accent)
            }
            row(L("chat_option_show_read"), view.showRead, .showRead)
        }
        .padding(16)
        .frame(minWidth: 280)
        .presentationCompactAdaptation(.popover)
    }

    private func row(_ title: String, _ on: Bool, _ option: ChatOption) -> some View {
        Toggle(title, isOn: Binding(get: { on }, set: { controller.setChatOption(chat: chat, option: option, on: $0) }))
            .tint(Palette.accent)
    }
}
