import AVFoundation
import LiveKit
import SharedLogic
import SwiftUI

/// Placing a call from a screen (a contact's page, a call's row, a call bubble): the microphone is asked for first,
/// and the camera for a video call (without it the call goes on as a voice call); then the shared code calls.
@MainActor
enum CallStart {
    static func call(_ chat: String, video: Bool, model: TalkModel, messages: Messages) {
        microphone(messages: messages) {
            if video {
                AVCaptureDevice.requestAccess(for: .video) { allowed in
                    DispatchQueue.main.async { model.ptt.messaging.startCall(chat: chat, video: allowed) }
                }
            } else {
                model.ptt.messaging.startCall(chat: chat, video: false)
            }
        }
    }

    /// Answers the ringing call, asking for the microphone first if needed.
    static func answer(model: TalkModel, messages: Messages) {
        microphone(messages: messages) { model.ptt.messaging.acceptCall() }
    }

    private static func microphone(messages: Messages, then: @escaping @MainActor () -> Void) {
        switch AVAudioApplication.shared.recordPermission {
        case .granted:
            then()
        case .undetermined:
            AVAudioApplication.requestRecordPermission { allowed in
                DispatchQueue.main.async {
                    if allowed { then() } else { messages.error(L("call_mic_denied")) }
                }
            }
        default:
            messages.error(L("call_mic_denied"))
        }
    }
}

/// Where a call screen's pictures come from: a call's room, or live talk's room for Full screen.
protocol CallVideos: ObservableObject {
    /// The others' cameras now, by user.
    var videos: [String: VideoTrack] { get }
    /// This phone's own camera while it is on.
    var ownVideo: VideoTrack? { get }
    /// Counts the times the camera couldn't be opened: the screen turns it off again.
    var cameraFailures: Int { get }
}

extension CallRoom: CallVideos {}
extension LiveRoom: CallVideos {}

/// What the call screen's buttons do: a call's (MessagingController's call methods) or Full screen's (its media).
struct CallActions {
    var microphone: (Bool) -> Void
    var camera: (Bool) -> Void
    var flip: () -> Void
    var hangUp: () -> Void
    var decline: () -> Void = {}
    var answer: () -> Void = {}
    /// Full screen's way back to the chat (nil: a call has none, it ends with Hang up).
    var back: (() -> Void)?
    /// The call is over and its two seconds of words are done.
    var dismissEnded: () -> Void = {}
}

/// The call screen (docs/screens/calls.md, "The call screen"), over everything while a call is on, dark whatever the
/// theme: ringing with Decline and Answer; Calling… and Connecting…; in the call, the others' cameras (or the chat's
/// circle and name), the length, my own camera in a corner, and Mute, Camera, Flip and Hang up.
struct CallScreen<Room: CallVideos>: View {
    let call: CallUi
    let actions: CallActions
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var chats: ChatStore
    @EnvironmentObject var messages: Messages
    @ObservedObject var room: Room

    private var name: String { ChatNames.shared.chat(state: chats.state, chat: call.chat, unnamed: L("group_unnamed")) }

    var body: some View {
        ZStack {
            Color(UIColor(rgb: 0x0F1413)).ignoresSafeArea()
            videos
            if hasVideo {
                // Their picture can be bright: the words and buttons stay readable over it.
                VStack {
                    LinearGradient(colors: [.black.opacity(0.55), .clear], startPoint: .top, endPoint: .bottom).frame(height: 180)
                    Spacer()
                    LinearGradient(colors: [.clear, .black.opacity(0.6)], startPoint: .top, endPoint: .bottom).frame(height: 240)
                }
                .ignoresSafeArea()
                .allowsHitTesting(false)
            }
            if let back = actions.back {
                // Full screen goes back to the chat (its hands-free run ends there, FullScreen.keepsRun).
                Button(action: back) {
                    Image(systemName: "chevron.down")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(width: 44, height: 44)
                        .background(Color.black.opacity(0.35), in: Circle())
                }
                .accessibilityLabel(L("talk_close"))
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                .padding(.top, 8)
                .padding(.leading, 16)
            }
            VStack(spacing: 0) {
                header
                Spacer()
                buttons
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 32)
            if let own = room.ownVideo, call.camera, call.phase != CallPhase.ended {
                SwiftUIVideoView(own, layoutMode: .fill, mirrorMode: .mirror)
                    .frame(width: 108, height: 144)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(Color.white.opacity(0.25), lineWidth: 1))
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
                    .padding(.top, 120)
                    .padding(.trailing, 16)
                    .environment(\.layoutDirection, .leftToRight)
            }
        }
        .environment(\.colorScheme, .dark)
        // No camera on this phone (or not allowed): the call goes on with voice, its Camera button off again.
        .onChange(of: room.cameraFailures) { _, _ in actions.camera(false) }
        .onChange(of: call.phase) { _, now in
            if now == CallPhase.ended {
                // "Call ended" for two seconds, then the screen goes (the shared code keeps the call's entry).
                let id = call.id
                Task {
                    try? await Task.sleep(nanoseconds: 2_000_000_000)
                    if chats.state.call?.id == id { actions.dismissEnded() }
                }
            }
        }
    }

    @ViewBuilder
    private var videos: some View {
        let tracks = call.phase == CallPhase.active ? room.videos.sorted { $0.key < $1.key }.map(\.value) : []
        if !tracks.isEmpty {
            VStack(spacing: 2) {
                ForEach(Array(tracks.enumerated()), id: \.offset) { _, track in
                    SwiftUIVideoView(track, layoutMode: .fill)
                }
            }
            .ignoresSafeArea()
        }
    }

    private var hasVideo: Bool { call.phase == CallPhase.active && !room.videos.isEmpty }

    /// A button that isn't on: light on the dark page, dark over their picture (which can be bright).
    private var plain: Color { hasVideo ? Color.black.opacity(0.45) : Color.white.opacity(0.16) }

    private var header: some View {
        VStack(spacing: 12) {
            if !hasVideo {
                Avatar(user: call.chat, name: name, size: 96, group: IosViews.shared.isGroup(chat: call.chat))
                    .padding(.top, 48)
            }
            Text(name).font(.pageTitle).foregroundStyle(.white).lineLimit(1)
            TimelineView(.periodic(from: .now, by: 1)) { context in
                Text(status(now: context.date)).font(.bodyText.monospacedDigit()).foregroundStyle(Color.white.opacity(0.8))
            }
        }
        .padding(.vertical, hasVideo ? 8 : 0)
        .padding(.horizontal, hasVideo ? 16 : 0)
        .background(hasVideo ? Color.black.opacity(0.35) : .clear, in: Capsule())
    }

    private func status(now: Date) -> String {
        switch call.phase {
        case .ringing: return L(call.video ? "call_ringing_video" : "call_ringing_voice")
        case .calling: return L("call_calling")
        case .connecting: return L("call_connecting")
        case .active:
            guard call.connectedAt > 0 else { return L("call_connecting") }
            return Lines.length(max(0, Int64(now.timeIntervalSince1970 * 1000) - call.connectedAt))
        default: return ended
        }
    }

    private var ended: String {
        let outcome = call.outcome
        if outcome == CallOutcome.busy { return L("call_ended_busy") }
        if outcome == CallOutcome.declined { return L("call_ended_declined") }
        if outcome == CallOutcome.noAnswer { return L("call_ended_no_answer") }
        if outcome == CallOutcome.failed { return L("call_ended_failed") }
        if outcome == CallOutcome.elsewhere { return L("call_ended_elsewhere") }
        return L("call_ended")
    }

    @ViewBuilder
    private var buttons: some View {
        switch call.phase {
        case .ringing:
            HStack {
                RoundButton(icon: "xmark", label: L("call_decline"), fill: Palette.error) { actions.decline() }
                Spacer()
                RoundButton(icon: call.video ? "video.fill" : "phone.fill", label: L("call_answer"), fill: Palette.accent) {
                    actions.answer()
                }
            }
            .padding(.horizontal, 24)
        case .ended:
            EmptyView()
        default:
            HStack(spacing: 18) {
                RoundButton(
                    icon: call.microphone ? "mic.fill" : "mic.slash.fill",
                    label: L(call.microphone ? "call_mute" : "call_unmute"),
                    fill: call.microphone ? plain : Palette.accent
                ) { actions.microphone(!call.microphone) }
                RoundButton(
                    icon: call.camera ? "video.fill" : "video.slash.fill",
                    label: L(call.camera ? "call_camera_off" : "call_camera_on"),
                    fill: call.camera ? Palette.accent : plain
                ) { actions.camera(!call.camera) }
                if call.camera {
                    RoundButton(icon: "arrow.triangle.2.circlepath.camera", label: L("call_flip"), fill: plain) {
                        actions.flip()
                    }
                }
                RoundButton(icon: "phone.down.fill", label: L("call_hang_up"), fill: Palette.error) { actions.hangUp() }
            }
            // The same order in Hebrew and English, as Android's.
            .environment(\.layoutDirection, .leftToRight)
        }
    }
}

/// A round call button: white icon on a strong fill, its words under it.
private struct RoundButton: View {
    let icon: String
    let label: String
    let fill: Color
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.system(size: 22, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(width: 64, height: 64)
                    .background(fill, in: Circle())
                Text(label).font(.small).foregroundStyle(Color.white.opacity(0.85)).lineLimit(1)
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

/// The Calls tab (docs/screens/calls.md, "In the chat and the Calls tab"): every call, newest first. A tap on the row
/// opens the chat; the button at the end calls back the same way.
struct CallsTab: View {
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var chats: ChatStore
    @EnvironmentObject var messages: Messages

    var body: some View {
        let state = chats.state
        let calls = ChatList.shared.calls(state: state)
        NavigationStack {
            ScrollView {
                LazyVStack(spacing: 0) {
                    if calls.isEmpty {
                        EmptyState(icon: "phone", text: L("calls_empty")).padding(.top, 96)
                    } else {
                        ForEach(calls, id: \.id) { message in
                            row(message, state: state)
                        }
                    }
                }
            }
            .background(Palette.background.ignoresSafeArea())
            .navigationTitle(L("calls_title"))
            .navigationBarTitleDisplayMode(.large)
            .toolbarBackground(Palette.background, for: .navigationBar)
        }
    }

    private func row(_ message: TextMessage, state: MessagingState) -> some View {
        let chat = message.user
        let name = ChatNames.shared.chat(state: state, chat: chat, unnamed: L("group_unnamed"))
        let missed = message.call?.outcome == CallOutcome.missed
        let video = message.call?.video == true
        return HStack(spacing: 12) {
            Button {
                model.tab = .chats
                model.opened = .conversation(chat)
            } label: {
                HStack(spacing: 12) {
                    Avatar(user: chat, name: name, size: 44, group: IosViews.shared.isGroup(chat: chat))
                    VStack(alignment: .leading, spacing: 2) {
                        Text(name).font(.rowTitle).foregroundStyle(missed ? Palette.error : Palette.onBackground).lineLimit(1)
                        Text("\(L(message.outgoing ? "call_outgoing" : "call_incoming")) · \(Lines.call(message))")
                            .font(.caption13).foregroundStyle(Palette.muted).lineLimit(1)
                        Text(Dates.full(message.at)).font(.small).foregroundStyle(Palette.muted)
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            Button {
                CallStart.call(chat, video: video, model: model, messages: messages)
            } label: {
                Image(systemName: video ? "video" : "phone")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(Palette.inverse)
                    .frame(width: 44, height: 44)
            }
            .accessibilityLabel(L(video ? "call_video" : "call_voice"))
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
    }
}
