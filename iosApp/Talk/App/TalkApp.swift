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
            // A call is over everything while it is on (docs/screens/calls.md).
            if let call = chats.state.call, !model.showWizard {
                CallScreen(call: call, room: model.callRoom)
                    .transition(.opacity)
            }
            MessageBar()
        }
        .animation(.easeInOut(duration: 0.2), value: model.showWizard)
        .animation(.easeInOut(duration: 0.2), value: chats.state.call == nil)
        .background(Palette.background.ignoresSafeArea())
    }
}
