import SharedLogic
import SwiftUI
import UIKit

/// The app's one object: the shared logic (IosPtt) with its host, and each controller's state for the screens.
/// The screens render state and call controller methods; nothing is decided here.
@MainActor
final class TalkModel: ObservableObject {
    let ptt: IosPtt
    let connection: ConnectionStore
    let enrollment: EnrollmentStore
    let chats: ChatStore
    let pairing: PairingStore
    let settings: SettingsStore
    let messages = Messages()
    let pictures: Pictures
    /// Live talk's room: Full screen draws its video tracks.
    let liveRoom: LiveRoom
    /// The call's room: the call screen draws its video tracks.
    let callRoom: CallRoom
    private let callHost: CallKitHost

    /// Home's tab: Chats or Calls.
    @Published var tab: HomeTab = .chats

    /// A contact's Voice call or Video call waits for its chat to be on screen (ContactTalk): the conversation starts it
    /// once it shows, so the room is being joined for it, as on Android where the chat opens first.
    var talkOnOpen: (chat: String, video: Bool)?

    /// The enrollment wizard is on screen: a phone without an identity, or Register again.
    @Published var showWizard: Bool

    /// Pages over home, pushed by a link or a notification (HomeScreen follows it).
    @Published var opened: Route?

    private var inFront = false

    init() {
        let screen = UIScreen.main.nativeBounds.size
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
        let ptt = IosPtt(
            host: TalkHost(),
            deviceName: UIDevice.current.name,
            appVersion: version,
            screenWidthPx: Int32(screen.width),
            screenHeightPx: Int32(screen.height)
        )
        self.ptt = ptt
        // Live talk's room (LiveKit): from now on a chat on screen joins its room. Its pipe to /rtc reads how the
        // server is known anew for each connection.
        let liveRoom = LiveRoom(serverCheck: { [weak ptt] in ptt?.serverCheck() })
        self.liveRoom = liveRoom
        ptt.setTalkRoom(room: liveRoom)
        // Calls (LiveKit, and CallKit for the system's part): from now on calls are placed and answered here.
        let callRoom = CallRoom(serverCheck: { [weak ptt] in ptt?.serverCheck() })
        self.callRoom = callRoom
        callHost = CallKitHost(
            controller: { ptt.messaging },
            nameOf: { chat in ChatNames.shared.chat(state: ptt.messaging.currentState, chat: chat, unnamed: L("group_unnamed")) }
        )
        ptt.setCalls(room: callRoom, host: callHost)
        connection = Store(ptt.connection.currentState) { ptt.connection.observe(onChange: $0) }
        enrollment = Store(ptt.enrollment.currentState) { ptt.enrollment.observe(onChange: $0) }
        chats = Store(ptt.messaging.currentState) { ptt.messaging.observe(onChange: $0) }
        pairing = Store(ptt.pairing.currentState) { ptt.pairing.observe(onChange: $0) }
        settings = Store(ptt.settingsController.currentState) { ptt.settingsController.observe(onChange: $0) }
        pictures = Pictures(ptt: ptt)
        showWizard = !ptt.connection.currentState.enrolled
        // In its last 30 days the certificate is renewed; offline, it is tried again at the next start.
        ptt.renewal.renewIfDue(onDone: { result in
            if let failed = result as? RenewalResultFailed { NSLog("Talk: renewing the certificate: %@", failed.message) }
        })
    }

    var enrolled: Bool { connection.state.enrolled }

    /// The app came to the front: the connection check, keys and /ws.
    func cameToFront() {
        inFront = true
        guard ptt.connection.currentState.enrolled, !showWizard else { return }
        ptt.connection.connect()
        ptt.messaging.start()
    }

    /// The app left the screen: /ws closes (a push wakes the phone, once notifications are built).
    func leftFront() {
        inFront = false
        ptt.messaging.stop()
        ptt.connection.stop()
    }

    /// The wizard's last button: on to Chats.
    func openApp() {
        showWizard = false
        ptt.enrollment.reset()
        if inFront {
            ptt.connection.connect()
            ptt.messaging.start()
        }
    }

    /// Settings › Register again, and home's card when the server refuses this phone.
    func registerAgain() {
        ptt.enrollment.reset()
        showWizard = true
    }

    /// A `ptt://` link opened from the camera, a mail or a chat: an enrollment link, an invite, an Add contact code or a
    /// Link a phone code.
    func open(url: URL) {
        // A link from a mail or a chat is the web form of a ptt:// link (AppLinks).
        let text = AppLinks.shared.toApp(text: url.absoluteString)
        // Where it goes is shared (AppLinks.route, Android's rules): an invite of this server or an Add contact code
        // opens Add contact on it, any other invite enrolls with it; a Link a phone code or an enrollment link only
        // while not enrolled; a contact code before enrolling says what it is for.
        switch ptt.pairing.route(link: text, enrolled: ptt.connection.currentState.enrolled) {
        case is LinkRoutePair:
            if ptt.pairing.openInvite(text: text) { opened = .addContact }
        case let route as LinkRouteContact:
            ptt.pairing.scanned(text: route.link)
            opened = .addContact
        case is LinkRouteContactBeforeEnrolling:
            ptt.enrollment.openContactCode()
            showWizard = true
        case let route as LinkRouteEnrollWithInvite:
            ptt.enrollment.openInvite(link: route.invite)
            showWizard = true
        case let route as LinkRouteLinkPhone:
            ptt.enrollment.openLinkCode(code: route.code)
            showWizard = true
        case let route as LinkRouteApprove:
            // A contact's approval link: approved when its key is the one the server announced, then their chat opens.
            let user = route.link.user
            ptt.messaging.approveByLink(link: route.link) { [weak self] result in
                guard let self else { return }
                switch result {
                case .approved: self.messages.show(L("approve_done", user))
                case .already: self.messages.show(L("approve_already", user))
                case .mismatch: self.messages.error(L("approve_mismatch", user))
                default: self.messages.error(L("approve_unknown"))
                }
                if result != .unknown { self.opened = .conversation(user) }
            }
        case let route as LinkRouteEnroll:
            ptt.enrollment.openLink(link: route.link)
            showWizard = true
        default:
            break
        }
    }
}

/// Contacts' and groups' pictures, read once from the shared store and kept while the app runs.
@MainActor
final class Pictures: ObservableObject {
    private let ptt: IosPtt
    private var images: [String: UIImage] = [:]
    private var asked: Set<String> = []
    @Published private var version = 0

    init(ptt: IosPtt) { self.ptt = ptt }

    /// The picture of `user` whose id is `id` (it changes when the picture does); nil until read, or when none.
    func image(user: String, id: String?) -> UIImage? {
        guard let id else { return nil }
        let key = user + "/" + id
        if let image = images[key] { return image }
        if asked.insert(key).inserted {
            ptt.pictureOf(user: user) { [weak self] data in
                guard let data, let image = UIImage(data: data) else { return }
                MainActor.assumeIsolated {
                    self?.images[key] = image
                    self?.version += 1
                }
            }
        }
        return nil
    }
}

/// Home's tabs.
enum HomeTab: Hashable {
    case chats
    case calls
}

/// The pages over home.
enum Route: Hashable {
    case conversation(String)
    case contact(String)
    case safety(String)
    case newChat
    case addContact
    case invite
    case newGroup
    case group(String)
    case settings
    case devices
    case linkPhone
}
