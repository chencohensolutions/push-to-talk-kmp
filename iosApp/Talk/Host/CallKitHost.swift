import AVFoundation
import CallKit
import Foundation
import SharedLogic

/// The platform's part of a call (CallHost; docs/screens/calls.md, "Ringing outside the app"), through CallKit: the
/// system knows of the call (its ring, the lock screen, the Dynamic Island, another call coming in), and what the
/// user does there goes back to the shared code (MessagingController). The app's own call screen is drawn whatever
/// CallKit does, so a phone where CallKit refuses a call (a simulator) still rings and talks.
///
/// Ringing while the app is closed needs a VoIP push (PushKit), which needs the server to send through APNs: not yet.
final class CallKitHost: NSObject, CallHost, CXProviderDelegate, @unchecked Sendable {
    private let controller: () -> MessagingController
    private let nameOf: (String) -> String
    private let provider: CXProvider
    private let calls = CXCallController()
    private let lock = NSLock()
    /// The calls CallKit knows of now, by the shared code's call id.
    private var known: Set<String> = []
    /// Ended by the shared code: CallKit's own end action for it is only an echo.
    private var ending: Set<String> = []

    init(controller: @escaping () -> MessagingController, nameOf: @escaping (String) -> String) {
        self.controller = controller
        self.nameOf = nameOf
        let configuration = CXProviderConfiguration()
        configuration.supportsVideo = true
        configuration.maximumCallGroups = 1
        configuration.maximumCallsPerCallGroup = 1
        configuration.supportedHandleTypes = [.generic]
        configuration.includesCallsInRecents = false
        provider = CXProvider(configuration: configuration)
        super.init()
        provider.setDelegate(self, queue: nil)
    }

    private func locked<T>(_ block: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return block()
    }

    /// The call's id (32 hex digits, 16 random bytes) as CallKit's UUID.
    static func uuid(_ id: String) -> UUID? {
        guard id.count == 32 else { return nil }
        var bytes = [UInt8]()
        var index = id.startIndex
        while index < id.endIndex {
            let next = id.index(index, offsetBy: 2)
            guard let byte = UInt8(id[index ..< next], radix: 16) else { return nil }
            bytes.append(byte)
            index = next
        }
        guard bytes.count == 16 else { return nil }
        let b = bytes
        return UUID(uuid: (b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7], b[8], b[9], b[10], b[11], b[12], b[13], b[14], b[15]))
    }

    private func update(_ call: CallUi) -> CXCallUpdate {
        let update = CXCallUpdate()
        let name = nameOf(call.chat)
        update.remoteHandle = CXHandle(type: .generic, value: call.chat)
        update.localizedCallerName = name
        update.hasVideo = call.video
        update.supportsGrouping = false
        update.supportsUngrouping = false
        update.supportsHolding = false
        update.supportsDTMF = false
        return update
    }

    // MARK: - CallHost

    func ring(call: CallUi) {
        guard let uuid = Self.uuid(call.id) else { return }
        provider.reportNewIncomingCall(with: uuid, update: update(call)) { [weak self] error in
            if let error {
                // The app's own screen rings anyway.
                NSLog("Talk: CallKit didn't take the incoming call: %@", "\(error)")
                return
            }
            _ = self?.locked { self?.known.insert(call.id) }
        }
    }

    func ongoing(call: CallUi) {
        guard let uuid = Self.uuid(call.id) else { return }
        if call.incoming {
            // Answered in the app's own screen: CallKit is told, if it rang there.
            guard locked({ known.contains(call.id) }) else { return }
            calls.request(CXTransaction(action: CXAnswerCallAction(call: uuid))) { error in
                if let error { NSLog("Talk: CallKit didn't take the answer: %@", "\(error)") }
            }
            return
        }
        // Placed from the app: CallKit is told, so the system treats it as a call.
        let start = CXStartCallAction(call: uuid, handle: CXHandle(type: .generic, value: call.chat))
        start.isVideo = call.video
        start.contactIdentifier = nameOf(call.chat)
        calls.request(CXTransaction(action: start)) { [weak self] error in
            if let error {
                NSLog("Talk: CallKit didn't take the call: %@", "\(error)")
                return
            }
            _ = self?.locked { self?.known.insert(call.id) }
        }
    }

    func ended(call: CallUi) {
        guard let uuid = Self.uuid(call.id) else { return }
        let wasKnown = locked { () -> Bool in
            ending.insert(call.id)
            return known.remove(call.id) != nil
        }
        guard wasKnown else { return }
        let outcome = call.outcome
        let reason: CXCallEndedReason
        if outcome == CallOutcome.missed || outcome == CallOutcome.noAnswer {
            reason = .unanswered
        } else if outcome == CallOutcome.elsewhere {
            reason = .answeredElsewhere
        } else if outcome == CallOutcome.declined {
            reason = .declinedElsewhere
        } else if outcome == CallOutcome.failed {
            reason = .failed
        } else {
            reason = .remoteEnded
        }
        provider.reportCall(with: uuid, endedAt: Date(), reason: reason)
    }

    /// No notifications on iOS yet: the missed call is in its chat and the Calls tab.
    func missed(chat: String, caller: String, video: Bool) {}

    // MARK: - CXProviderDelegate: what the user does in the system's call UI

    func providerDidReset(_ provider: CXProvider) {
        locked { known.removeAll() }
        controller().hangUp()
    }

    func provider(_ provider: CXProvider, perform action: CXStartCallAction) {
        provider.reportOutgoingCall(with: action.callUUID, startedConnectingAt: Date())
        action.fulfill()
    }

    func provider(_ provider: CXProvider, perform action: CXAnswerCallAction) {
        // Answered on the lock screen or the system's banner (or our own screen's echo, which does nothing more).
        controller().acceptCall()
        action.fulfill()
    }

    func provider(_ provider: CXProvider, perform action: CXEndCallAction) {
        let id = action.callUUID.uuidString.replacingOccurrences(of: "-", with: "").lowercased()
        let echo = locked { () -> Bool in
            known.remove(id)
            return ending.remove(id) != nil
        }
        // Hung up or declined from the system's UI; the shared code knows which (hangUp declines a ringing call).
        if !echo { controller().hangUp() }
        action.fulfill()
    }

    func provider(_ provider: CXProvider, perform action: CXSetMutedCallAction) {
        controller().setCallMicrophone(on: !action.isMuted)
        action.fulfill()
    }

    func provider(_ provider: CXProvider, didActivate audioSession: AVAudioSession) {
        NSLog("Talk: CallKit gave the call its audio")
    }

    func provider(_ provider: CXProvider, didDeactivate audioSession: AVAudioSession) {}
}
