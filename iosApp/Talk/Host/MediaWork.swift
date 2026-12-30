import AVFoundation
import ImageIO
import Photos
import SharedLogic
import UniformTypeIdentifiers
import UIKit

/// What only Swift can do for sharing media (`IosMediaHost`, docs/ios.md, "Media"): the facts of a picked item, a
/// picture's previews, a video's clip, and a readable file for an original. A source is `ph://<local identifier>`
/// (the Photos library: the original stays there and is read again when someone asks) or a file path.
final class MediaWork: IosMediaHost {
    static let shared = MediaWork()
    private let queue = DispatchQueue(label: "talk.media-work", qos: .userInitiated, attributes: .concurrent)
    private let exports = Directories.cache("media-exports")
    static let copies = Directories.cache("media-copies")
    /// The share extension's inbox (an app group folder): files in it are copies too.
    static var inboxPath = ""

    private func asset(_ source: String) -> PHAsset? {
        guard source.hasPrefix("ph://") else { return nil }
        return PHAsset.fetchAssets(withLocalIdentifiers: [String(source.dropFirst(5))], options: nil).firstObject
    }

    private func resource(_ asset: PHAsset) -> PHAssetResource? {
        let resources = PHAssetResource.assetResources(for: asset)
        return resources.first { $0.type == .photo || $0.type == .video || $0.type == .fullSizePhoto } ?? resources.first
    }

    // MARK: Facts

    func inspect(source: String, done: @escaping (IosMediaFacts?) -> Void) {
        queue.async { done(self.facts(source)) }
    }

    private func facts(_ source: String) -> IosMediaFacts? {
        if let asset = asset(source) {
            guard let resource = resource(asset) else { return nil }
            let kind: Int32 = asset.mediaType == .image ? 1 : (asset.mediaType == .video ? 2 : 3)
            let size = (resource.value(forKey: "fileSize") as? NSNumber)?.int64Value ?? 0
            let type = UTType(resource.uniformTypeIdentifier)
            let place = asset.location?.coordinate
            let at = asset.creationDate
            return IosMediaFacts(
                kind: kind, mime: type?.preferredMIMEType ?? "application/octet-stream", name: resource.originalFilename, size: size,
                width: Int32(asset.pixelWidth), height: Int32(asset.pixelHeight), durationMs: Int64(asset.duration * 1000),
                takenAt: at.map { Int64($0.timeIntervalSince1970 * 1000) } ?? 0,
                takenOffsetMin: at.map { Int32(TimeZone.current.secondsFromGMT(for: $0) / 60) } ?? 0,
                latE7: place.map { Int32($0.latitude * 1e7) } ?? 0, lonE7: place.map { Int32($0.longitude * 1e7) } ?? 0,
                hasPlace: place != nil
            )
        }
        return fileFacts(URL(fileURLWithPath: source.hasPrefix("file://") ? String(source.dropFirst(7)) : source))
    }

    private func fileFacts(_ url: URL) -> IosMediaFacts? {
        guard let values = try? url.resourceValues(forKeys: [.fileSizeKey, .contentTypeKey, .creationDateKey]) else { return nil }
        let type = values.contentType
        let size = Int64(values.fileSize ?? 0)
        let name = url.lastPathComponent
        if type?.conforms(to: .image) == true, let source = CGImageSourceCreateWithURL(url as CFURL, nil),
           let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any] {
            var w = (properties[kCGImagePropertyPixelWidth] as? Int) ?? 0
            var h = (properties[kCGImagePropertyPixelHeight] as? Int) ?? 0
            // Upright: EXIF orientations 5 to 8 turn it a quarter.
            if let o = properties[kCGImagePropertyOrientation] as? Int, o >= 5 { swap(&w, &h) }
            let when = exifDate(properties)
            let gps = properties[kCGImagePropertyGPSDictionary] as? [CFString: Any]
            var lat = (gps?[kCGImagePropertyGPSLatitude] as? Double) ?? 0
            var lon = (gps?[kCGImagePropertyGPSLongitude] as? Double) ?? 0
            if (gps?[kCGImagePropertyGPSLatitudeRef] as? String) == "S" { lat = -lat }
            if (gps?[kCGImagePropertyGPSLongitudeRef] as? String) == "W" { lon = -lon }
            let at = when ?? values.creationDate
            return IosMediaFacts(kind: 1, mime: type?.preferredMIMEType ?? "image/jpeg", name: name, size: size, width: Int32(w), height: Int32(h), durationMs: 0,
                                 takenAt: at.map { Int64($0.timeIntervalSince1970 * 1000) } ?? 0, takenOffsetMin: at.map { Int32(TimeZone.current.secondsFromGMT(for: $0) / 60) } ?? 0,
                                 latE7: Int32(lat * 1e7), lonE7: Int32(lon * 1e7), hasPlace: gps != nil && !(lat == 0 && lon == 0))
        }
        if type?.conforms(to: .movie) == true {
            let avAsset = AVURLAsset(url: url)
            let seconds = CMTimeGetSeconds(avAsset.duration)
            var w = 0, h = 0
            if let track = avAsset.tracks(withMediaType: .video).first {
                let size = track.naturalSize.applying(track.preferredTransform)
                w = Int(abs(size.width)); h = Int(abs(size.height))
            }
            let at = values.creationDate
            return IosMediaFacts(kind: 2, mime: type?.preferredMIMEType ?? "video/mp4", name: name, size: size, width: Int32(w), height: Int32(h), durationMs: Int64(seconds * 1000),
                                 takenAt: at.map { Int64($0.timeIntervalSince1970 * 1000) } ?? 0, takenOffsetMin: at.map { Int32(TimeZone.current.secondsFromGMT(for: $0) / 60) } ?? 0,
                                 latE7: 0, lonE7: 0, hasPlace: false)
        }
        return IosMediaFacts(kind: 3, mime: type?.preferredMIMEType ?? "application/octet-stream", name: name, size: size, width: 0, height: 0, durationMs: 0,
                             takenAt: 0, takenOffsetMin: 0, latE7: 0, lonE7: 0, hasPlace: false)
    }

    private func exifDate(_ properties: [CFString: Any]) -> Date? {
        guard let exif = properties[kCGImagePropertyExifDictionary] as? [CFString: Any],
              let text = exif[kCGImagePropertyExifDateTimeOriginal] as? String else { return nil }
        let formatter = DateFormatter()
        formatter.dateFormat = "yyyy:MM:dd HH:mm:ss"
        formatter.locale = Locale(identifier: "en_US_POSIX")
        return formatter.date(from: text)
    }

    // MARK: Previews

    func previews(source: String, widths: [KotlinInt], left: Double, top: Double, right: Double, bottom: Double, done: @escaping ([IosPreviewData]) -> Void) {
        queue.async {
            guard let path = self.file(source), let image = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil) else { return done([]) }
            guard let properties = CGImageSourceCopyPropertiesAtIndex(image, 0, nil) as? [CFString: Any] else { return done([]) }
            var w = (properties[kCGImagePropertyPixelWidth] as? Int) ?? 0
            var h = (properties[kCGImagePropertyPixelHeight] as? Int) ?? 0
            if let o = properties[kCGImagePropertyOrientation] as? Int, o >= 5 { swap(&w, &h) }
            guard w > 0, h > 0 else { return done([]) }
            let keptW = Double(w) * (right - left)
            var out: [IosPreviewData] = []
            for width in widths.map({ Int($0.int32Value) }) {
                // Scaled so the kept part is as wide as this preview, never past the original's own pixels.
                let scale = min(1.0, Double(width) / max(keptW, 1))
                let longest = Int((Double(max(w, h)) * scale).rounded())
                let options: [CFString: Any] = [
                    kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
                    kCGImageSourceShouldCacheImmediately: true, kCGImageSourceThumbnailMaxPixelSize: max(longest, 1),
                ]
                guard var cg = CGImageSourceCreateThumbnailAtIndex(image, 0, options as CFDictionary) else { continue }
                if left > 0 || top > 0 || right < 1 || bottom < 1 {
                    let rect = CGRect(x: Double(cg.width) * left, y: Double(cg.height) * top, width: Double(cg.width) * (right - left), height: Double(cg.height) * (bottom - top)).integral
                    guard let part = cg.cropping(to: rect) else { continue }
                    cg = part
                }
                guard let bytes = JxlEncoding.encode(cg) else { continue }
                out.append(IosPreviewData(width: Int32(cg.width), height: Int32(cg.height), bytes: bytes, mime: "image/jxl"))
            }
            done(out)
        }
    }

    // MARK: Clips

    /// The whole video as a 1080p HEVC MP4 at 3 Mbit/s, its own frame rate, SDR (an HDR source is tone-mapped by the
    /// reader into BT.709), the short side 1080 at most.
    func clip(source: String, width: Int32, height: Int32, durationMs: Int64, progress: @escaping (KotlinDouble) -> Void, done: @escaping (IosPreviewData?) -> Void) {
        queue.async {
            guard let path = self.file(source) else { return done(nil) }
            let url = URL(fileURLWithPath: path)
            let out = Directories.cache("media-clips").appendingPathComponent(UUID().uuidString + ".mp4")
            Task {
                do { try await self.transcode(url, to: out, durationMs: durationMs, progress: progress) } catch { return done(nil) }
                guard let data = try? Data(contentsOf: out) else { return done(nil) }
                try? FileManager.default.removeItem(at: out)
                let shown = self.shownSize(url)
                done(IosPreviewData(width: Int32(shown.width), height: Int32(shown.height), bytes: data, mime: "video/mp4"))
            }
        }
    }

    private func shownSize(_ url: URL) -> CGSize {
        let asset = AVURLAsset(url: url)
        guard let track = asset.tracks(withMediaType: .video).first else { return .zero }
        let size = track.naturalSize.applying(track.preferredTransform)
        let short = min(abs(size.width), abs(size.height))
        let scale = short > 1080 ? 1080 / short : 1
        return CGSize(width: (abs(size.width) * scale).rounded(), height: (abs(size.height) * scale).rounded())
    }

    private func transcode(_ url: URL, to out: URL, durationMs: Int64, progress: @escaping (KotlinDouble) -> Void) async throws {
        let asset = AVURLAsset(url: url)
        guard let track = try await asset.loadTracks(withMediaType: .video).first else { throw CocoaError(.fileReadUnknown) }
        let size = shownSize(url)
        let frameRate = try await track.load(.nominalFrameRate)
        let reader = try AVAssetReader(asset: asset)
        let readerOutput = AVAssetReaderVideoCompositionOutput(videoTracks: [track], videoSettings: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA])
        let composition = AVMutableVideoComposition(propertiesOf: asset)
        composition.renderSize = size
        composition.colorPrimaries = AVVideoColorPrimaries_ITU_R_709_2
        composition.colorTransferFunction = AVVideoTransferFunction_ITU_R_709_2
        composition.colorYCbCrMatrix = AVVideoYCbCrMatrix_ITU_R_709_2
        readerOutput.videoComposition = composition
        reader.add(readerOutput)
        let writer = try AVAssetWriter(outputURL: out, fileType: .mp4)
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.hevc, AVVideoWidthKey: Int(size.width), AVVideoHeightKey: Int(size.height),
            AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: 3_000_000, AVVideoExpectedSourceFrameRateKey: max(frameRate, 1)],
        ])
        input.expectsMediaDataInRealTime = false
        writer.add(input)
        // The sound is not part of the clip: it plays muted in the chat.
        guard reader.startReading(), writer.startWriting() else { throw reader.error ?? writer.error ?? CocoaError(.fileWriteUnknown) }
        writer.startSession(atSourceTime: .zero)
        let total = Double(max(durationMs, 1)) / 1000
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            input.requestMediaDataWhenReady(on: self.queue) {
                while input.isReadyForMoreMediaData {
                    if let buffer = readerOutput.copyNextSampleBuffer() {
                        input.append(buffer)
                        progress(KotlinDouble(value: min(1, CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(buffer)) / total)))
                    } else {
                        input.markAsFinished()
                        writer.finishWriting {
                            if writer.status == .completed { continuation.resume() } else { continuation.resume(throwing: writer.error ?? CocoaError(.fileWriteUnknown)) }
                        }
                        return
                    }
                }
            }
        }
    }

    // MARK: Files

    func fileFor(source: String, done: @escaping (String?) -> Void) {
        queue.async { done(self.file(source)) }
    }

    /// A readable file with the original: the file itself, or the Photos library's original exported once and kept.
    private func file(_ source: String) -> String? {
        if source.hasPrefix("file://") { return String(source.dropFirst(7)) }
        guard source.hasPrefix("ph://") else { return FileManager.default.isReadableFile(atPath: source) ? source : nil }
        guard let asset = asset(source), let resource = resource(asset) else { return nil }
        let name = String(source.dropFirst(5)).replacingOccurrences(of: "/", with: "_") + "-" + resource.originalFilename
        let url = exports.appendingPathComponent(name)
        if FileManager.default.fileExists(atPath: url.path) { return url.path }
        let semaphore = DispatchSemaphore(value: 0)
        var failed = false
        let options = PHAssetResourceRequestOptions()
        options.isNetworkAccessAllowed = true
        PHAssetResourceManager.default().writeData(for: resource, toFile: url, options: options) { error in
            failed = error != nil
            semaphore.signal()
        }
        semaphore.wait()
        if failed { try? FileManager.default.removeItem(at: url); return nil }
        return url.path
    }

    func isCopy(source: String) -> Bool {
        !source.hasPrefix("ph://") && (source.hasPrefix(MediaWork.copies.path) || (!MediaWork.inboxPath.isEmpty && source.hasPrefix(MediaWork.inboxPath)))
    }

    func dropCopy(source: String) {
        guard isCopy(source: source) else { return }
        try? FileManager.default.removeItem(atPath: source)
    }
}

/// App folders in Caches.
enum Directories {
    static func cache(_ name: String) -> URL {
        let url = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent(name, isDirectory: true)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }
}
