import AVFoundation
import AudioToolbox

/// Talk's Opus packets (20 ms, 48 kHz, mono; TalkAudioFormat) decoded with the system's own codec, one packet at a
/// time. Not thread safe: one decoder per clip.
final class OpusPacketDecoder {
    static let sampleRate = 48_000.0
    static let samplesPerPacket = 960

    let pcmFormat: AVAudioFormat
    private let converter: AVAudioConverter
    private let compressed: AVAudioCompressedBuffer
    private let output: AVAudioPCMBuffer

    init?() {
        var description = AudioStreamBasicDescription(
            mSampleRate: Self.sampleRate, mFormatID: kAudioFormatOpus, mFormatFlags: 0, mBytesPerPacket: 0,
            mFramesPerPacket: UInt32(Self.samplesPerPacket), mBytesPerFrame: 0, mChannelsPerFrame: 1, mBitsPerChannel: 0, mReserved: 0
        )
        guard let input = AVAudioFormat(streamDescription: &description),
              let pcm = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: Self.sampleRate, channels: 1, interleaved: false),
              let converter = AVAudioConverter(from: input, to: pcm),
              let output = AVAudioPCMBuffer(pcmFormat: pcm, frameCapacity: AVAudioFrameCount(Self.samplesPerPacket * 4))
        else { return nil }
        pcmFormat = pcm
        self.converter = converter
        self.output = output
        compressed = AVAudioCompressedBuffer(format: input, packetCapacity: 1, maximumPacketSize: 4_000)
    }

    /// One packet's samples (about 960 floats in -1...1); empty when it can't be decoded.
    func decode(_ packet: Data) -> [Float] {
        guard !packet.isEmpty, packet.count <= 4_000, let descriptions = compressed.packetDescriptions else { return [] }
        packet.copyBytes(to: compressed.data.assumingMemoryBound(to: UInt8.self), count: packet.count)
        compressed.byteLength = UInt32(packet.count)
        compressed.packetCount = 1
        descriptions[0] = AudioStreamPacketDescription(mStartOffset: 0, mVariableFramesInPacket: 0, mDataByteSize: UInt32(packet.count))
        output.frameLength = 0
        var supplied = false
        var failure: NSError?
        let status = converter.convert(to: output, error: &failure) { _, inputStatus in
            if supplied {
                inputStatus.pointee = .noDataNow
                return nil
            }
            supplied = true
            inputStatus.pointee = .haveData
            return self.compressed
        }
        guard status != .error, let channel = output.floatChannelData?[0] else { return [] }
        return Array(UnsafeBufferPointer(start: channel, count: Int(output.frameLength)))
    }
}
