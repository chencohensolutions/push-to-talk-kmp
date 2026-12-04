import AVFoundation
import Foundation
import LiveKit
import SharedLogic

/// A call's room on iOS (IosCallRoom; docs/ios.md, "Calls"): LiveKit's Swift SDK through the same loopback pipe to the
/// server's `/rtc` as live talk (RtcPipe), every frame encrypted with the call's one shared key, as Android's
/// LiveKitCallTransport. When to join, mute or leave is the shared code's (Calls); this only does it, and keeps the
/// video tracks for the call screen to draw.
///
/// The microphone and the camera open after the join has been told, so a phone whose audio or camera is slow (or, on
/// a simulator, missing) still shows the call as joined.
final class CallRoom: NSObject, ObservableObject, IosCallRoom, RoomDelegate, @unchecked Sendable {
    var events: IosCallRoomEvents?

    /// The others' cameras, by user ("user" of "user.device"), for the call screen.
    @Published private(set) var videos: [String: VideoTrack] = [:]
    /// This phone's own camera while it is on.
    @Published private(set) var ownVideo: VideoTrack?
    /// Counts the times the camera couldn't be opened (no camera, not allowed): the call screen turns it off again.
    @Published private(set) var cameraFailures = 0

    private let serverCheck: () -> IosServerCheck?
    private let lock = NSLock()
    private var room: Room?
    private var pipe: RtcPipe?

    init(serverCheck: @escaping () -> IosServerCheck?) {
        self.serverCheck = serverCheck
        super.init()
        TalkAudioSession.install()
    }

    private func locked<T>(_ block: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return block()
    }

    private func current(_ room: Room) -> Bool { locked { self.room === room } }

    // MARK: - IosCallRoom

    func join(url: String, token: String, key: String, video: Bool, done: @escaping (KotlinBoolean) -> Void) {
        leave()
        guard let pipe = RtcPipe(url: url, serverCheck: serverCheck) else {
            NSLog("Talk: the call's address can't be read")
            return done(false)
        }
        // The call's one key, shared by everyone in it (as Android's BaseKeyProvider with a shared key).
        let keys = BaseKeyProvider(options: KeyProviderOptions(sharedKey: true, discardFrameWhenCryptorNotReady: true))
        keys.setKey(key: key, participantId: nil, index: 0)
        let room = Room(
            delegate: self,
            connectOptions: ConnectOptions(),
            roomOptions: RoomOptions(
                // The camera's own 4:3 picture, uncropped, as Android sends it: the phone that shows it fits or fills.
                defaultCameraCaptureOptions: CameraCaptureOptions(position: .front, dimensions: .h720_43, fps: 30),
                defaultAudioCaptureOptions: AudioCaptureOptions(
                    echoCancellation: true, autoGainControl: true, noiseSuppression: true, highpassFilter: true, typingNoiseDetection: false
                ),
                adaptiveStream: false,
                dynacast: true,
                e2eeOptions: E2EEOptions(keyProvider: keys)
            )
        )
        locked {
            self.room = room
            self.pipe = pipe
        }
        TalkAudioSession.call = video
        pipe.start { [weak self] port in
            guard let self, let port else {
                NSLog("Talk: the call's /rtc pipe couldn't listen")
                self?.leave()
                return done(false)
            }
            Task {
                do {
                    try await room.connect(url: "ws://127.0.0.1:\(port)", token: token)
                    guard self.current(room) else { return done(false) }
                    self.tellOthers(room)
                    self.events?.metadata(json: room.metadata)
                    NSLog("Talk: in the call's room")
                    done(true)
                    // Then the microphone (and the camera): the call is joined whatever they take.
                    do {
                        try await room.localParticipant.setMicrophone(enabled: true)
                    } catch {
                        NSLog("Talk: the call's microphone didn't open: %@", "\(error)")
                    }
                    if video { await self.camera(room, on: true) }
                } catch {
                    NSLog("Talk: the call's room didn't open: %@", "\(error)")
                    if self.current(room) { self.leave() }
                    done(false)
                }
            }
        }
    }

    func leave() {
        let (room, pipe) = locked { () -> (Room?, RtcPipe?) in
            let taken = (self.room, self.pipe)
            self.room = nil
            self.pipe = nil
            return taken
        }
        TalkAudioSession.call = nil
        publish(videos: [:], own: nil)
        guard room != nil || pipe != nil else { return }
        Task {
            await room?.disconnect()
            pipe?.stop()
        }
    }

    func setMicrophone(on: Bool, done: @escaping () -> Void) {
        guard let room = locked({ self.room }) else { return done() }
        Task {
            do {
                try await room.localParticipant.setMicrophone(enabled: on)
            } catch {
                NSLog("Talk: the call's microphone didn't change: %@", "\(error)")
            }
            done()
        }
    }

    func setCamera(on: Bool, done: @escaping () -> Void) {
        guard let room = locked({ self.room }) else { return done() }
        Task {
            await camera(room, on: on)
            done()
        }
    }

    func switchCamera() {
        guard let track = ownVideo as? LocalVideoTrack, let capturer = track.capturer as? CameraCapturer else { return }
        Task { _ = try? await capturer.switchCameraPosition() }
    }

    private func camera(_ room: Room, on: Bool) async {
        do {
            let publication = try await room.localParticipant.setCamera(enabled: on)
            guard current(room) else { return }
            let track = on ? publication?.track as? VideoTrack : nil
            publish(videos: nil, own: .some(track))
        } catch {
            // No camera (a simulator), or not allowed: the call goes on with voice.
            NSLog("Talk: the call's camera didn't change: %@", "\(error)")
            publish(videos: nil, own: .some(nil))
            if on { DispatchQueue.main.async { self.cameraFailures += 1 } }
        }
    }

    /// The tracks the call screen draws, set on the main thread.
    private func publish(videos: [String: VideoTrack]?, own: VideoTrack??) {
        DispatchQueue.main.async {
            if let videos { self.videos = videos }
            if let own { self.ownVideo = own }
        }
    }

    // MARK: - The room's events (as Android's LiveKitCallTransport.onEvent)

    private func tellOthers(_ room: Room) {
        let identities = room.remoteParticipants.values.compactMap { $0.identity?.stringValue }
        events?.others(identities: identities)
        var tracks: [String: VideoTrack] = [:]
        for participant in room.remoteParticipants.values {
            guard let who = participant.identity?.stringValue else { continue }
            let user = String(who.split(separator: ".").dropLast().joined(separator: ".")).nonEmpty ?? who
            if let track = participant.videoTracks.first(where: { $0.isSubscribed && !$0.isMuted })?.track as? VideoTrack {
                tracks[user] = track
            }
        }
        publish(videos: tracks, own: nil)
    }

    func room(_ room: Room, participantDidConnect participant: RemoteParticipant) {
        if current(room) { tellOthers(room) }
    }

    func room(_ room: Room, participantDidDisconnect participant: RemoteParticipant) {
        if current(room) { tellOthers(room) }
    }

    func room(_ room: Room, participant: RemoteParticipant, didSubscribeTrack publication: RemoteTrackPublication) {
        if current(room) { tellOthers(room) }
    }

    func room(_ room: Room, participant: RemoteParticipant, didUnsubscribeTrack publication: RemoteTrackPublication) {
        if current(room) { tellOthers(room) }
    }

    func room(_ room: Room, participant: Participant, trackPublication: TrackPublication, didUpdateIsMuted isMuted: Bool) {
        if current(room), participant is RemoteParticipant { tellOthers(room) }
    }

    func room(_ room: Room, trackPublication: TrackPublication, didUpdateE2EEState state: E2EEState) {
        // Whether the call's frames open with its key (seen in the log; a wrong key shows as decryption_failed).
        NSLog("Talk: call %@ track encryption: %@", trackPublication.kind == .audio ? "audio" : "video", "\(state)")
    }

    func room(_ room: Room, didUpdateMetadata metadata: String?) {
        if current(room) { events?.metadata(json: metadata) }
    }

    func room(_ room: Room, didDisconnectWithError error: LiveKitError?) {
        guard current(room) else { return }
        NSLog("Talk: the call's room was lost (%@)", error.map { "\($0)" } ?? "no error")
        events?.disconnected()
    }
}

private extension String {
    var nonEmpty: String? { isEmpty ? nil : self }
}
