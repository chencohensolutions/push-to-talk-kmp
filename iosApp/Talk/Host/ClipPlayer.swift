import AVFoundation
import SharedLogic

/// Plays clips (voice messages, saved and kept pushes, a push that comes as its clip) for the shared logic
/// (`IosClipPlayer`; Android's `AndroidTalkPlayer`): the Opus packets are decoded by the system's codec and played on an
/// AVAudioEngine of their own, as media on the loudspeaker, mixed with what else plays. For a live clip the shared
/// `CatchUp` decides each 20 ms frame (leave it out, or the speed, pitch kept).
final class ClipPlayer: NSObject, IosClipPlayer {
    func open(catchUp: CatchUp?, onProgress: @escaping (KotlinLong, KotlinLong) -> Void, onDone: @escaping () -> Void) -> IosClipPlayback {
        ClipPlayback(catchUp: catchUp, onProgress: onProgress, onDone: onDone)
    }
}

private final class ClipPlayback: NSObject, IosClipPlayback, @unchecked Sendable {
    private static let frameMs: Int64 = 20

    /// All the state below is touched on this queue only.
    private let queue = DispatchQueue(label: "talk.clip")
    private let catchUp: CatchUp?
    private let onProgress: (KotlinLong, KotlinLong) -> Void
    private let onDone: () -> Void
    private let engine = AVAudioEngine()
    private let node = AVAudioPlayerNode()
    private let pitch = AVAudioUnitTimePitch()
    private var decoder: OpusPacketDecoder?
    private var started = false
    private var failed = false
    private var finished = false
    private var stopped = false
    private var doneTold = false
    private var scheduled: Int64 = 0
    private var played: Int64 = 0
    private var dropped: Int64 = 0
    private var speed: Float = 1
    private var timer: DispatchSourceTimer?

    init(catchUp: CatchUp?, onProgress: @escaping (KotlinLong, KotlinLong) -> Void, onDone: @escaping () -> Void) {
        self.catchUp = catchUp
        self.onProgress = onProgress
        self.onDone = onDone
        super.init()
    }

    func write(packets: [Data]) {
        queue.async { [self] in
            guard !stopped, !finished, !failed else { return }
            if decoder == nil {
                decoder = OpusPacketDecoder()
                if decoder == nil || !begin() {
                    failed = true
                    complete()
                    return
                }
            }
            guard let decoder else { return }
            for packet in packets {
                let samples = decoder.decode(packet)
                if !samples.isEmpty { play(samples, format: decoder.pcmFormat) }
            }
        }
    }

    func finish() {
        queue.async { [self] in
            finished = true
            if decoder == nil { failed = true }
            checkEnd()
        }
    }

    func stop() {
        queue.async { [self] in
            stopped = true
            complete()
        }
    }

    // --- on the queue ---------------------------------------------------------------------------------------------

    private func begin() -> Bool {
        let session = AVAudioSession.sharedInstance()
        // Media on the loudspeaker, mixed with others; a room's own session (play and record) stays as it is.
        if session.category != .playAndRecord && session.category != .playback {
            try? session.setCategory(.playback, mode: .spokenAudio, options: [.mixWithOthers])
        }
        try? session.setActive(true)
        guard let format = decoder?.pcmFormat else { return false }
        engine.attach(node)
        if catchUp != nil {
            engine.attach(pitch)
            engine.connect(node, to: pitch, format: format)
            engine.connect(pitch, to: engine.mainMixerNode, format: format)
        } else {
            engine.connect(node, to: engine.mainMixerNode, format: format)
        }
        do {
            try engine.start()
        } catch {
            NSLog("Talk: a clip's audio engine didn't start: %@", "\(error)")
            return false
        }
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now() + .milliseconds(100), repeating: .milliseconds(100))
        timer.setEventHandler { [weak self] in self?.progress() }
        timer.resume()
        self.timer = timer
        return true
    }

    private func play(_ samples: [Float], format: AVAudioFormat) {
        if let catchUp {
            let behind = (scheduled - played) * Self.frameMs
            let step = catchUp.next(behindMs: behind, silent: ClipPlayback.silent(samples))
            if step is CatchUpStepDrop {
                dropped += 1
                return
            }
            if let step = step as? CatchUpStepPlay, step.speed != speed {
                speed = step.speed
                pitch.rate = speed
            }
        }
        guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(samples.count)),
              let channel = buffer.floatChannelData?[0] else { return }
        samples.withUnsafeBufferPointer { channel.update(from: $0.baseAddress!, count: samples.count) }
        buffer.frameLength = AVAudioFrameCount(samples.count)
        scheduled += 1
        node.scheduleBuffer(buffer, completionCallbackType: .dataPlayedBack) { [weak self] _ in
            self?.queue.async {
                guard let self else { return }
                self.played += 1
                self.checkEnd()
            }
        }
        if !started {
            started = true
            node.play()
        }
    }

    private static func silent(_ samples: [Float]) -> Bool {
        var sum: Float = 0
        for sample in samples { sum += sample * sample }
        return samples.isEmpty || (sum / Float(samples.count)).squareRoot() * 32768 < 180
    }

    private func checkEnd() {
        if (finished && played >= scheduled) || failed && finished { complete() }
    }

    private func progress() {
        guard !doneTold else { return }
        let behind = (scheduled - played) * Self.frameMs
        onProgress(KotlinLong(value: (played + dropped) * Self.frameMs), KotlinLong(value: behind))
    }

    private func complete() {
        guard !doneTold else { return }
        doneTold = true
        NSLog("Talk: a clip ended: %lld frames scheduled, %lld played, %lld left out, stopped %d", scheduled, played, dropped, stopped ? 1 : 0)
        timer?.cancel()
        timer = nil
        if started {
            progressFinal()
            node.stop()
        }
        if engine.isRunning { engine.stop() }
        onDone()
    }

    private func progressFinal() {
        onProgress(KotlinLong(value: (played + dropped) * Self.frameMs), KotlinLong(value: 0))
    }
}
