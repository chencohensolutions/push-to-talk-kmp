import AVFoundation
import Speech
import SharedLogic

/// Writes out the words of a voice clip with Apple's speech recognizer, on this phone only (`IosSpeech`; Android runs
/// a Zipformer model on the NPU). The clip is decoded to a file in the temporary folder, recognized there, and the file
/// goes. A language the phone can't recognize without the network gives no words (nothing leaves the phone).
final class PushSpeech: NSObject, IosSpeech, @unchecked Sendable {
    private let queue = DispatchQueue(label: "talk.speech")
    private var tasks: [UUID: SFSpeechRecognitionTask] = [:]

    func transcribe(packets: [Data], language: String, done: @escaping (String?, [KotlinInt]) -> Void) {
        queue.async { [self] in
            guard let file = Self.write(packets) else { return done(nil, []) }
            Self.authorized { allowed in
                guard allowed else {
                    try? FileManager.default.removeItem(at: file)
                    return done(nil, [])
                }
                self.recognize(file, language: language, done: done)
            }
        }
    }

    private static func authorized(_ then: @escaping (Bool) -> Void) {
        NSLog("Talk: speech recognition permission %ld", SFSpeechRecognizer.authorizationStatus().rawValue)
        switch SFSpeechRecognizer.authorizationStatus() {
        case .authorized: then(true)
        case .notDetermined: SFSpeechRecognizer.requestAuthorization { then($0 == .authorized) }
        default: then(false)
        }
    }

    private func recognize(_ file: URL, language: String, done: @escaping (String?, [KotlinInt]) -> Void) {
        let locale = Locale(identifier: language == "he" ? "he-IL" : "en-US")
        guard let recognizer = SFSpeechRecognizer(locale: locale), recognizer.isAvailable, recognizer.supportsOnDeviceRecognition else {
            NSLog("Talk: no on-device speech recognition for %@", language)
            try? FileManager.default.removeItem(at: file)
            return done(nil, [])
        }
        let request = SFSpeechURLRecognitionRequest(url: file)
        request.requiresOnDeviceRecognition = true
        request.shouldReportPartialResults = false
        request.addsPunctuation = false
        let id = UUID()
        var told = false
        let task = recognizer.recognitionTask(with: request) { [weak self] result, error in
            self?.queue.async {
                guard !told else { return }
                if let result, result.isFinal {
                    told = true
                    let words = result.bestTranscription.segments.filter { !$0.substring.trimmingCharacters(in: .whitespaces).isEmpty }
                    let text = words.map { $0.substring.trimmingCharacters(in: .whitespaces) }.joined(separator: " ")
                    let starts = words.map { KotlinInt(value: Int32(max(0, $0.timestamp * 1000))) }
                    self?.finish(id, file)
                    done(text, starts)
                } else if let error {
                    told = true
                    NSLog("Talk: speech recognition failed: %@", "\(error)")
                    self?.finish(id, file)
                    done(nil, [])
                }
            }
        }
        tasks[id] = task
        // A recognizer that never answers (a phone without its on-device model, a simulator) gives up in the end.
        queue.asyncAfter(deadline: .now() + 60) { [weak self] in
            guard !told else { return }
            told = true
            NSLog("Talk: speech recognition gave up after 60 s")
            task.cancel()
            self?.finish(id, file)
            done(nil, [])
        }
    }

    private func finish(_ id: UUID, _ file: URL) {
        tasks[id] = nil
        try? FileManager.default.removeItem(at: file)
    }

    /// The packets decoded into a CAF file of 48 kHz mono floats; nil when nothing could be.
    private static func write(_ packets: [Data]) -> URL? {
        guard let decoder = OpusPacketDecoder() else { return nil }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("speech-\(UUID().uuidString).caf")
        do {
            let file = try AVAudioFile(forWriting: url, settings: decoder.pcmFormat.settings, commonFormat: .pcmFormatFloat32, interleaved: false)
            var any = false
            for packet in packets {
                let samples = decoder.decode(packet)
                guard !samples.isEmpty, let buffer = AVAudioPCMBuffer(pcmFormat: decoder.pcmFormat, frameCapacity: AVAudioFrameCount(samples.count)),
                      let channel = buffer.floatChannelData?[0] else { continue }
                samples.withUnsafeBufferPointer { channel.update(from: $0.baseAddress!, count: samples.count) }
                buffer.frameLength = AVAudioFrameCount(samples.count)
                try file.write(from: buffer)
                any = true
            }
            if !any { try? FileManager.default.removeItem(at: url) }
            return any ? url : nil
        } catch {
            NSLog("Talk: a clip couldn't be written for speech recognition: %@", "\(error)")
            try? FileManager.default.removeItem(at: url)
            return nil
        }
    }
}
