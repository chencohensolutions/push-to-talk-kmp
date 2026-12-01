import AVFoundation
import CallKit
import Foundation
import LiveKit
import SharedLogic

/// Live talk's room on iOS (IosTalkRoom; docs/ios.md, "Live talk"): LiveKit's Swift SDK, its signalling through the
/// loopback pipe to the server's `/rtc` (RtcPipe), its frames encrypted per sender with the talk keys. When each thing
/// happens is the shared code's (IosTalkTransport keeps Android's rules); this only does it.
///
/// - Joined listening only. The microphone's track is published muted (nothing leaves the phone until a press unmutes
///   it) and closed again when it isn't wanted, so the system's microphone indicator goes out.
/// - What the room plays is media on the loudspeaker, at media loudness (hen: a push must always be loud like the
///   speaker, never quiet like a phone call), mixed with what else plays. The microphone is never taken from a phone
///   call or another app (micBusy), and WebRTC's own echo canceller and noise suppression take the room's playback as
///   their reference, as on Android (Apple's voice processing would make it sound like a call).
/// - A frame whose sender's key isn't here is dropped, never played or sent in the clear.
final class LiveRoom: NSObject, ObservableObject, IosTalkRoom, RoomDelegate, @unchecked Sendable {
    var events: IosTalkRoomEvents?

    /// The others' push-to-video cameras now, by user ("user" of "user.device"), for Full screen.
    @Published private(set) var videos: [String: VideoTrack] = [:]
    /// This phone's own camera while it goes out (hands-free video).
    @Published private(set) var ownVideo: VideoTrack?
    /// Counts the times the camera couldn't be opened (no camera, not allowed): Full screen turns it off again.
    @Published private(set) var cameraFailures = 0

    private let serverCheck: () -> IosServerCheck?
    private let lock = NSLock()
    /// Made at the first join with the ring size it gives, and kept for this object's life: keys may come before a
    /// join, and the SDK binds a room to its provider.
    private var keys: BaseKeyProvider?
    private var keyRing: Int32 = 0
    /// Keys set before the provider was there.
    private var pendingKeys: [String: (String, Int32)] = [:]
    private var room: Room?
    private var pipe: RtcPipe?
    private var mic: LocalAudioTrack?
    private var camera: LocalVideoTrack?
    /// A microphone publish is under way (it may hang in the audio system): no second one is begun beside it.
    private var publishing = false
    /// How loud each remote identity plays (set before their track may be here).
    private var volumes: [String: Double] = [:]
    /// Remote identities whose audio track decrypts now (E2EE state ok), told once each.
    private var decrypting: Set<String> = []

    private let calls = CXCallObserver()
    /// The audio session was interrupted (a phone call, another app's audio that doesn't mix) and not given back yet.
    private var interrupted = false

    init(serverCheck: @escaping () -> IosServerCheck?) {
        self.serverCheck = serverCheck
        super.init()
        TalkAudioSession.install()
        NotificationCenter.default.addObserver(self, selector: #selector(interruption(_:)), name: AVAudioSession.interruptionNotification, object: nil)
    }

    private func locked<T>(_ block: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return block()
    }

    // MARK: - IosTalkRoom

    func join(url: String, token: String, identity: String, ownKey: String, ownIndex: Int32, keyRing: Int32, done: @escaping (KotlinBoolean) -> Void) {
        leave()
        guard let pipe = RtcPipe(url: url, serverCheck: serverCheck) else {
            NSLog("Talk: the room's address can't be read")
            return done(false)
        }
        let provider: BaseKeyProvider = locked {
            if let keys, self.keyRing == keyRing { return keys }
            let made = BaseKeyProvider(options: KeyProviderOptions(
                sharedKey: false,
                keyRingSize: keyRing,
                discardFrameWhenCryptorNotReady: true
            ))
            keys = made
            self.keyRing = keyRing
            for (who, key) in pendingKeys { made.setKey(key: key.0, participantId: who, index: key.1) }
            return made
        }
        provider.setKey(key: ownKey, participantId: identity, index: ownIndex)
        // This phone's frames go out under its own key's index. With a key per sender the SDK doesn't move its current
        // index when a key is set (it may be someone else's), so without this they were encrypted at index 0, where no
        // key is, and dropped: nobody heard the iPhone (2026-12-01, with testbot).
        provider.setCurrentKeyIndex(ownIndex)
        let room = Room(
            delegate: self,
            connectOptions: ConnectOptions(),
            roomOptions: RoomOptions(
                defaultAudioCaptureOptions: Self.micOptions,
                adaptiveStream: false,
                dynacast: true,
                e2eeOptions: E2EEOptions(keyProvider: provider)
            )
        )
        locked {
            self.room = room
            self.pipe = pipe
        }
        pipe.start { [weak self] port in
            guard let self, let port else {
                NSLog("Talk: the /rtc pipe couldn't listen")
                self?.leave()
                return done(false)
            }
            Task {
                do {
                    try await room.connect(url: "ws://127.0.0.1:\(port)", token: token)
                    guard self.locked({ self.room === room }) else { return done(false) }
                    // Who is in the room already (the chat header's ring), before the join is told.
                    for participant in room.remoteParticipants.values {
                        if let who = participant.identity?.stringValue { self.events?.joined(identity: who) }
                    }
                    NSLog("Talk: in the room, listening only")
                    done(true)
                } catch {
                    NSLog("Talk: the room didn't open: %@", "\(error)")
                    if self.locked({ self.room === room }) { self.leave() }
                    done(false)
                }
            }
        }
    }

    func leave() {
        let (room, pipe, mic, camera) = locked { () -> (Room?, RtcPipe?, LocalAudioTrack?, LocalVideoTrack?) in
            let taken = (self.room, self.pipe, self.mic, self.camera)
            self.room = nil
            self.pipe = nil
            self.mic = nil
            self.camera = nil
            decrypting.removeAll()
            return taken
        }
        DispatchQueue.main.async {
            self.videos = [:]
            self.ownVideo = nil
        }
        guard room != nil || pipe != nil else { return }
        Task {
            if let mic { try? await mic.stop() }
            if let camera { try? await camera.stop() }
            await room?.disconnect()
            pipe?.stop()
        }
    }

    func setKey(identity: String, key: String, index: Int32) {
        let provider: BaseKeyProvider? = locked {
            pendingKeys[identity] = (key, index)
            return keys
        }
        provider?.setKey(key: key, participantId: identity, index: index)
    }

    func publishMic(done: @escaping (KotlinBoolean) -> Void) {
        // Asked for on the first press (the conversation's Push button), never here: without it there is no track yet.
        guard AVAudioApplication.shared.recordPermission == .granted else { return done(false) }
        guard let room = locked({ self.room }) else { return done(false) }
        if locked({ self.mic }) != nil { return done(true) }
        let begin = locked { () -> Bool in
            if publishing { return false }
            publishing = true
            return true
        }
        guard begin else { return done(false) }
        // Answered once: by the publish, or after micWait when the audio system doesn't answer (seen on a simulator
        // whose Mac audio hung). Then the press gives up instead of staying "connecting"; a late publish is undone.
        let answer = Once(done)
        DispatchQueue.global().asyncAfter(deadline: .now() + Self.micWait) {
            if answer.call(false) { NSLog("Talk: the microphone didn't open in time") }
        }
        Task {
            defer { locked { publishing = false } }
            let track = await LocalAudioTrack.createTrack(name: "talk", options: Self.micOptions, reportStatistics: true)
            do {
                // Muted before it is published: nothing of the microphone leaves the phone until a press unmutes it.
                try await track.mute()
                try await room.localParticipant.publish(audioTrack: track, options: AudioPublishOptions(name: "talk", dtx: true, red: false))
                // Kept only while this room is still the one, and the press hasn't given up on it (too late).
                let kept = locked { () -> Bool in
                    guard self.room === room else { return false }
                    self.mic = track
                    return true
                }
                if kept, answer.call(true) {
                    NSLog("Talk: microphone track ready in the room (muted)")
                    return
                }
                locked { if self.mic === track { self.mic = nil } }
                if let publication = room.localParticipant.localAudioTracks.first(where: { $0.track === track }) {
                    try? await room.localParticipant.unpublish(publication: publication)
                }
                try? await track.stop()
                _ = answer.call(false)
            } catch {
                NSLog("Talk: the microphone wasn't published: %@", "\(error)")
                try? await track.stop()
                _ = answer.call(false)
            }
        }
    }

    func unpublishMic(done: @escaping () -> Void) {
        let (room, track) = locked { () -> (Room?, LocalAudioTrack?) in
            let taken = (self.room, self.mic)
            self.mic = nil
            return taken
        }
        guard let track else { return done() }
        Task {
            if let room, let publication = room.localParticipant.localAudioTracks.first(where: { $0.track === track }) {
                // Unpublished and stopped (stopLocalTrackOnUnpublish): the microphone is closed.
                try? await room.localParticipant.unpublish(publication: publication)
            } else {
                try? await track.stop()
            }
            done()
        }
    }

    // MARK: - The camera (push-to-video, hands-free video)

    /// The camera's track, published muted: a muted camera track isn't read, so the camera is off until a video burst.
    func publishCamera(done: @escaping (KotlinBoolean) -> Void) {
        guard let room = locked({ self.room }) else { return done(false) }
        if locked({ self.camera }) != nil { return done(true) }
        Task {
            // The camera's own 4:3 picture, uncropped, as Android sends it.
            let track = await LocalVideoTrack.createCameraTrack(options: CameraCaptureOptions(position: .front, dimensions: .h720_43, fps: 30))
            do {
                try await track.mute()
                try await room.localParticipant.publish(videoTrack: track)
                let kept = locked { () -> Bool in
                    guard self.room === room else { return false }
                    self.camera = track
                    return true
                }
                if kept {
                    NSLog("Talk: camera track ready in the room (muted)")
                    return done(true)
                }
                try? await track.stop()
                done(false)
            } catch {
                // No camera (a simulator), or not allowed: the burst goes on as voice.
                NSLog("Talk: the camera wasn't published: %@", "\(error)")
                try? await track.stop()
                DispatchQueue.main.async { self.cameraFailures += 1 }
                done(false)
            }
        }
    }

    /// Front or back camera.
    func switchCamera() {
        guard let track = locked({ self.camera }), let capturer = track.capturer as? CameraCapturer else { return }
        Task { _ = try? await capturer.switchCameraPosition() }
    }

    func setCameraLive(on: Bool, done: @escaping (KotlinBoolean) -> Void) {
        guard let track = locked({ self.camera }) else { return done(false) }
        Task {
            do {
                if on { try await track.unmute() } else { try await track.mute() }
                DispatchQueue.main.async { self.ownVideo = on ? track : nil }
                done(true)
            } catch {
                NSLog("Talk: the camera's mute didn't change: %@", "\(error)")
                done(false)
            }
        }
    }

    func unpublishCamera(done: @escaping () -> Void) {
        let (room, track) = locked { () -> (Room?, LocalVideoTrack?) in
            let taken = (self.room, self.camera)
            self.camera = nil
            return taken
        }
        DispatchQueue.main.async { self.ownVideo = nil }
        guard let track else { return done() }
        Task {
            if let room, let publication = room.localParticipant.localVideoTracks.first(where: { $0.track === track }) {
                try? await room.localParticipant.unpublish(publication: publication)
            } else {
                try? await track.stop()
            }
            done()
        }
    }

    /// The others' cameras that are on now, by user, for Full screen.
    private func tellVideos(_ room: Room) {
        var tracks: [String: VideoTrack] = [:]
        for participant in room.remoteParticipants.values {
            guard let who = participant.identity?.stringValue else { continue }
            let user = who.split(separator: ".").dropLast().joined(separator: ".")
            if let track = participant.videoTracks.first(where: { $0.isSubscribed && !$0.isMuted })?.track as? VideoTrack {
                tracks[user.isEmpty ? who : user] = track
            }
        }
        DispatchQueue.main.async { self.videos = tracks }
    }

    func setMicLive(on: Bool, done: @escaping (KotlinBoolean) -> Void) {
        guard let track = locked({ self.mic }) else { return done(false) }
        Task {
            do {
                if on { try await track.unmute() } else { try await track.mute() }
                done(true)
                if on { self.probe(track) }
            } catch {
                NSLog("Talk: the microphone's mute didn't change: %@", "\(error)")
                done(false)
            }
        }
    }

    /// While the microphone is live: what it captures and what leaves, once a second, in the log (TalkAudioProbe).
    private func probe(_ track: LocalAudioTrack) {
        let counter = MicCounter.shared
        Task {
            var lastSent: UInt64 = 0
            var lastCaptured = counter.buffers
            while locked({ self.mic === track }), !track.isMuted {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                let sent = track.statistics?.outboundRtpStream.first?.packetsSent ?? 0
                let captured = counter.buffers
                NSLog("TalkAudioProbe: out +%llu packets, microphone +%d buffers", sent &- lastSent, captured - lastCaptured)
                lastSent = sent
                lastCaptured = captured
            }
        }
    }

    /// A phone call (any app's, through CallKit) or an interruption of the audio session not given back yet.
    func micBusy() -> Bool {
        if calls.calls.contains(where: { !$0.hasEnded }) {
            NSLog("Talk: the microphone is busy: a phone call is on")
            return true
        }
        let busy = locked { interrupted }
        if busy { NSLog("Talk: the microphone is busy: the audio session is interrupted") }
        return busy
    }

    func setVolume(identity: String, volume: Double) {
        let room = locked { () -> Room? in
            volumes[identity] = volume
            return self.room
        }
        guard let participant = room?.remoteParticipants[Participant.Identity(from: identity)] else { return }
        for publication in participant.audioTracks {
            (publication.track as? RemoteAudioTrack)?.volume = volume
        }
    }

    func audioLive(identity: String) -> Bool {
        guard let participant = locked({ self.room })?.remoteParticipants[Participant.Identity(from: identity)] else { return false }
        return participant.audioTracks.contains { !$0.isMuted }
    }

    func sendData(bytes: Data, topic: String) {
        guard let room = locked({ self.room }) else { return }
        Task {
            try? await room.localParticipant.publish(data: bytes, options: DataPublishOptions(topic: topic, reliable: true))
        }
    }

    // MARK: - The room's events (as Android's LiveKitTalkTransport.onEvent)

    private func current(_ room: Room) -> Bool { locked { self.room === room } }

    func room(_ room: Room, participantDidConnect participant: RemoteParticipant) {
        guard current(room), let who = participant.identity?.stringValue else { return }
        events?.joined(identity: who)
    }

    func room(_ room: Room, participantDidDisconnect participant: RemoteParticipant) {
        if current(room) { tellVideos(room) }
        guard current(room), let who = participant.identity?.stringValue else { return }
        _ = locked { decrypting.remove(who) }
        events?.gone(identity: who)
    }

    func room(_ room: Room, trackPublication: TrackPublication, didUpdateE2EEState state: E2EEState) {
        guard current(room), trackPublication.kind == .audio, trackPublication is RemoteTrackPublication,
              let who = owner(of: trackPublication, in: room)
        else { return }
        switch state {
        case .ok:
            let first = locked { decrypting.insert(who).inserted }
            if first { events?.audioDecrypts(identity: who, ok: true) }
        case .new, .key_ratcheted:
            break
        default:
            // Its key is missing or wrong: what it says isn't heard live.
            let was = locked { decrypting.remove(who) != nil }
            if was { events?.audioDecrypts(identity: who, ok: false) }
        }
    }

    func room(_ room: Room, participant: RemoteParticipant, didSubscribeTrack publication: RemoteTrackPublication) {
        if current(room) { tellVideos(room) }
        guard current(room), let who = participant.identity?.stringValue, let track = publication.track as? RemoteAudioTrack else { return }
        // Silenced for this burst (its clip plays) before the track was here: still not played over it.
        if let volume = locked({ volumes[who] }) { track.volume = volume }
    }

    func room(_ room: Room, participant: RemoteParticipant, didUnsubscribeTrack publication: RemoteTrackPublication) {
        if current(room) { tellVideos(room) }
        guard current(room), publication.kind == .audio, let who = participant.identity?.stringValue else { return }
        let was = locked { decrypting.remove(who) != nil }
        if was { events?.audioDecrypts(identity: who, ok: false) }
    }

    func room(_ room: Room, participant: RemoteParticipant, didUnpublishTrack publication: RemoteTrackPublication) {
        if current(room) { tellVideos(room) }
        guard current(room), publication.kind == .audio, let who = participant.identity?.stringValue else { return }
        let was = locked { decrypting.remove(who) != nil }
        if was { events?.audioDecrypts(identity: who, ok: false) }
        events?.audioStopped(identity: who)
    }

    // Their microphone muted (released, after its tail): they stopped transmitting.
    func room(_ room: Room, participant: Participant, trackPublication: TrackPublication, didUpdateIsMuted isMuted: Bool) {
        if current(room) { tellVideos(room) }
        guard current(room), isMuted, participant is RemoteParticipant, trackPublication.kind == .audio,
              let who = participant.identity?.stringValue
        else { return }
        events?.audioStopped(identity: who)
    }

    func room(_ room: Room, participant: RemoteParticipant?, didReceiveData data: Data, forTopic topic: String, encryptionType: EncryptionType) {
        guard current(room), let who = participant?.identity?.stringValue else { return }
        events?.data(identity: who, topic: topic, bytes: data)
    }

    func room(_ room: Room, didDisconnectWithError error: LiveKitError?) {
        // Only the room this phone is in: an older one's late end says nothing about the one joined since.
        guard current(room) else { return }
        NSLog("Talk: the room was lost (%@)", error.map { "\($0)" } ?? "no error")
        // Everything of it goes first, as when it is left, so no press stays "live" into nothing.
        leave()
        events?.lost()
    }

    /// The remote participant a publication belongs to.
    private func owner(of publication: TrackPublication, in room: Room) -> String? {
        room.remoteParticipants.values.first { $0.trackPublications[publication.sid] === publication }?.identity?.stringValue
    }

    // MARK: - The microphone

    /** How long a microphone track may take to open before the press gives up. */
    private static let micWait: TimeInterval = 6

    /// WebRTC's own echo cancelling and noise suppression (and gain control), as Android's room microphone.
    private static let micOptions = AudioCaptureOptions(
        echoCancellation: true,
        autoGainControl: true,
        noiseSuppression: true,
        highpassFilter: true,
        typingNoiseDetection: true
    )

    @objc private func interruption(_ note: Notification) {
        guard let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
              let type = AVAudioSession.InterruptionType(rawValue: raw)
        else { return }
        locked { interrupted = type == .began }
    }
}

/// Counts the microphone's buffers (TalkAudioProbe).
final class MicCounter: NSObject, AudioRenderer, @unchecked Sendable {
    static let shared: MicCounter = {
        let counter = MicCounter()
        AudioManager.shared.add(localAudioRenderer: counter)
        return counter
    }()

    private let lock = NSLock()
    private var count = 0

    var buffers: Int {
        lock.lock()
        defer { lock.unlock() }
        return count
    }

    func render(pcmBuffer: AVAudioPCMBuffer) {
        lock.lock()
        count += 1
        lock.unlock()
    }
}

/// A Kotlin callback answered once, from whichever side comes first.
private final class Once: @unchecked Sendable {
    private let lock = NSLock()
    private var answer: ((KotlinBoolean) -> Void)?

    init(_ answer: @escaping (KotlinBoolean) -> Void) { self.answer = answer }

    var done: Bool {
        lock.lock()
        defer { lock.unlock() }
        return answer == nil
    }

    /// True when this call answered it.
    func call(_ value: Bool) -> Bool {
        lock.lock()
        let pending = answer
        answer = nil
        lock.unlock()
        pending?(KotlinBoolean(bool: value))
        return pending != nil
    }
}

/// The audio session for the room, as LiveKit's engine turns playback and recording on and off: listening only, it is
/// playback mixed with others (media on the loudspeaker); with the microphone, play-and-record in the default mode
/// (media loudness, not a call's), on the loudspeaker, still mixed with others. Apple's voice processing stays off:
/// WebRTC's own echo canceller does that work, as on Android, and the chat modes would make the room sound like a call.
final class TalkAudioSession: AudioEngineObserver, @unchecked Sendable {
    var next: (any AudioEngineObserver)?

    private static var installed = false

    /// A call is on (CallRoom): the session is a call's, not live talk's. Set before the call's room opens its audio.
    /// Nil: no call. True: a video call, on the loudspeaker; false: a voice call, at the ear.
    static var call: Bool?

    /// Once, before the first room: replaces LiveKit's own session handling (which takes the microphone without
    /// mixing and plays as a call while recording).
    static func install() {
        guard !installed else { return }
        installed = true
        let manager = AudioManager.shared
        manager.audioSession.isAutomaticConfigurationEnabled = false
        do {
            try manager.setPlatformVoiceProcessingAllowed(false)
        } catch {
            NSLog("Talk: Apple's voice processing couldn't be turned off: %@", "\(error)")
        }
        manager.set(engineObservers: [TalkAudioSession(), manager.mixer])
    }

    func engineWillEnable(_ engine: AVAudioEngine, isPlayoutEnabled: Bool, isRecordingEnabled: Bool) -> Int {
        if !engine.isInManualRenderingMode {
            let session = AVAudioSession.sharedInstance()
            do {
                if let video = Self.call {
                    // A call is a call: it doesn't mix with music, plays at the ear for voice and on the loudspeaker
                    // for video, and takes a Bluetooth headset's microphone too.
                    try session.setCategory(
                        .playAndRecord,
                        mode: video ? .videoChat : .voiceChat,
                        options: video ? [.allowBluetoothHFP, .allowBluetoothA2DP, .defaultToSpeaker] : [.allowBluetoothHFP, .allowBluetoothA2DP]
                    )
                } else if isRecordingEnabled {
                    try session.setCategory(.playAndRecord, mode: .default, options: [.mixWithOthers, .defaultToSpeaker, .allowBluetoothA2DP])
                } else {
                    try session.setCategory(.playback, mode: .spokenAudio, options: [.mixWithOthers])
                }
                try session.setActive(true)
            } catch {
                NSLog("Talk: the audio session didn't open: %@", "\(error)")
                return -1
            }
        }
        return next?.engineWillEnable(engine, isPlayoutEnabled: isPlayoutEnabled, isRecordingEnabled: isRecordingEnabled) ?? 0
    }

    func engineDidDisable(_ engine: AVAudioEngine, isPlayoutEnabled: Bool, isRecordingEnabled: Bool) -> Int {
        let result = next?.engineDidDisable(engine, isPlayoutEnabled: isPlayoutEnabled, isRecordingEnabled: isRecordingEnabled) ?? 0
        if !engine.isInManualRenderingMode, !isPlayoutEnabled, !isRecordingEnabled {
            // Given back, so music another app ducked or paused comes back.
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
        return result
    }
}
