import CoreGraphics
import Foundation

/// JPEG XL encoding of a picture's previews (lossy, quality 95, as Android's JxlCoder). ImageIO opens JPEG XL on iOS but
/// does not write it, so this is the one place a libjxl wrapper plugs in (docs/ios.md, "Media": waiting for the
/// package decision). Until then it answers nil and pictures can't be sent from iOS.
enum JxlEncoding {
    static let quality = 95

    static var available: Bool { false }

    static func encode(_ image: CGImage) -> Data? {
        nil
    }
}
