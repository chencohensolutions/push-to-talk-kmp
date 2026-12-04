import SharedLogic
import SwiftUI

/// Talk on iOS: SwiftUI screens over the shared Kotlin logic (docs/ios.md). Everything the app knows and does is in
/// `sharedLogic`; these screens draw its state and pass on what the user does.
@main
struct TalkApp: App {
    @StateObject private var model = TalkModel()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .environmentObject(model.connection)
                .environmentObject(model.enrollment)
                .environmentObject(model.chats)
                .environmentObject(model.pairing)
                .environmentObject(model.settings)
                .environmentObject(model.messages)
                .environmentObject(model.pictures)
                .environmentObject(model.liveRoom)
                .tint(Palette.inverse)
                .onOpenURL { model.open(url: $0) }
                .onChange(of: phase, initial: true) { _, now in
                    switch now {
                    case .active: model.cameToFront()
                    case .background: model.leftFront()
                    default: break
                    }
                }
        }
    }
}

/// The wizard for a phone that isn't registered, else home; the message bar over both.
struct RootView: View {
    @EnvironmentObject private var model: TalkModel
    @EnvironmentObject private var chats: ChatStore
    @EnvironmentObject private var messages: Messages
    @EnvironmentObject private var liveRoom: LiveRoom

    private var controller: MessagingController { model.ptt.messaging }

    /// A call's buttons.
    private var callActions: CallActions {
        CallActions(
            microphone: { controller.setCallMicrophone(on: $0) },
            camera: { controller.setCallCamera(on: $0) },
            flip: { controller.switchCallCamera() },
            hangUp: { controller.hangUp() },
            decline: { controller.declineCall() },
            answer: { CallStart.answer(model: model, messages: messages) },
            back: nil,
            dismissEnded: { controller.dismissEndedCall() }
        )
    }

    /// Full screen's buttons (FullScreen.media): the microphone on is my hands-free run, off stops it; the camera
    /// switches it between voice and video; Hang up is the floating bar's End call; the chevron goes back to the chat.
    private var fullScreenActions: CallActions {
        let current = { IosViews.shared.fullScreen(state: chats.state, me: model.ptt.myUser, theirs: []) }
        return CallActions(
            microphone: { on in controller.fullScreenMedia(microphone: on, camera: on && (current()?.camera ?? false)) },
            camera: { on in controller.fullScreenMedia(microphone: true, camera: on) },
            flip: { liveRoom.switchCamera() },
            hangUp: { controller.hangUpFullScreen() },
            back: { controller.closeFullScreen(keepRun: false) }
        )
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            if model.showWizard {
                EnrollmentWizard()
                    .transition(.opacity)
            } else {
                TabView(selection: $model.tab) {
                    HomeScreen()
                        .tabItem { Label(L("chats_title"), systemImage: "bubble.left.and.bubble.right") }
                        .tag(HomeTab.chats)
                    CallsTab()
                        .tabItem { Label(L("calls_title"), systemImage: "phone") }
                        .tag(HomeTab.calls)
                }
                .transition(.opacity)
            }
            // A call is over everything while it is on (docs/screens/calls.md); else live talk's Full screen, drawn as
            // a call of my hands-free run (FullScreen.view).
            if let call = chats.state.call, !model.showWizard {
                CallScreen(call: call, actions: callActions, room: model.callRoom)
                    .transition(.opacity)
            } else if !model.showWizard,
                      let full = IosViews.shared.fullScreen(state: chats.state, me: model.ptt.myUser, theirs: Array(liveRoom.videos.keys)) {
                CallScreen(call: full, actions: fullScreenActions, room: model.liveRoom)
                    .transition(.opacity)
            }
            MessageBar()
        }
        .animation(.easeInOut(duration: 0.2), value: model.showWizard)
        .animation(.easeInOut(duration: 0.2), value: chats.state.call == nil)
        .background(Palette.background.ignoresSafeArea())
    }
}
