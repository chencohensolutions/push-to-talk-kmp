import ImageIO
import SharedLogic
import SwiftUI
import UIKit

/// Pictures of shared media, decoded with ImageIO off the main thread and kept in memory (docs/ios.md, "Media").
/// A preview is JPEG XL (the shared code seals it, ImageIO opens it); `maxPixel` keeps a big original from being
/// decoded whole.
enum MediaImages {
    private static let cache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.totalCostLimit = 128 * 1024 * 1024
        return cache
    }()

    static func key(_ messageId: String, _ itemId: String) -> NSString { "\(messageId)/\(itemId)" as NSString }

    static func cached(_ messageId: String, _ itemId: String) -> UIImage? { cache.object(forKey: key(messageId, itemId)) }

    /// The image of `data`, at most `maxPixel` on its long side, upright.
    static func decode(_ data: Data, maxPixel: Int) -> UIImage? {
        let options = [kCGImageSourceShouldCache: false] as CFDictionary
        guard let source = CGImageSourceCreateWithData(data as CFData, options) else { return nil }
        let thumb: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPixel,
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, thumb as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
    }

    /// The preview of an item: from memory, else asked of the shared code (fetched and kept there) and decoded.
    @MainActor
    static func preview(_ ptt: IosPtt, _ item: IosMediaItem) async -> UIImage? {
        if let hit = cached(item.messageId, item.id) { return hit }
        let data: Data? = await withCheckedContinuation { continuation in
            IosMediaViews.shared.preview(controller: ptt.messaging, messageId: item.messageId, itemId: item.id) { continuation.resume(returning: $0 as Data?) }
        }
        guard let data else { return nil }
        let image = await Task.detached(priority: .userInitiated) { decode(data, maxPixel: 2400) }.value
        if let image {
            let cost = Int(image.size.width * image.size.height * 4 * image.scale * image.scale)
            cache.setObject(image, forKey: key(item.messageId, item.id), cost: cost)
        }
        return image
    }
}

/// One item's picture at its shape: Raised until it is there, so nothing moves when it comes.
struct MediaImage: View {
    let item: IosMediaItem
    var fill = true
    @EnvironmentObject var model: TalkModel
    @State private var image: UIImage?
    @State private var failed = false

    var body: some View {
        Color.clear
            .aspectRatio(CGFloat(item.aspect), contentMode: .fit)
            .overlay {
                ZStack {
                    Palette.raised
                    if let image {
                        Image(uiImage: image).resizable().aspectRatio(contentMode: fill ? .fill : .fit)
                    } else if failed {
                        Image(systemName: "photo").foregroundStyle(Palette.muted)
                    }
                }
            }
            .clipped()
            .task(id: "\(item.messageId)/\(item.id)") {
                image = MediaImages.cached(item.messageId, item.id)
                guard image == nil else { return }
                image = await MediaImages.preview(model.ptt, item)
                failed = image == nil
            }
    }
}
