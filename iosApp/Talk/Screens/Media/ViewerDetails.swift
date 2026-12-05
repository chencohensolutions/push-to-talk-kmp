import CoreLocation
import ImageIO
import MapKit
import SharedLogic
import SwiftUI

/// The viewer's details, from a swipe up or the ⓘ: where and when it was taken (a map, the place named on this
/// phone), then Info as Android's: the original, what this phone keeps, who has what (docs/screens/viewer.md).
struct ViewerDetails: View {
    let item: IosMediaItem
    let message: TextMessage?
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var progress: MediaProgress
    @EnvironmentObject var chats: ChatStore
    @State private var place: String?
    @State private var keeping: IosKeepingInfo?
    @State private var exif: [(String, String)] = []
    private var key: String { "\(item.messageId)/\(item.id)" }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if item.hasPlace {
                    let coordinate = CLLocationCoordinate2D(latitude: Double(item.latE7) / 1e7, longitude: Double(item.lonE7) / 1e7)
                    Map(initialPosition: .region(MKCoordinateRegion(center: coordinate, latitudinalMeters: 1200, longitudinalMeters: 1200))) {
                        Marker("", coordinate: coordinate)
                    }
                    .frame(height: 200).clipShape(RoundedRectangle(cornerRadius: 14))
                    if let place { Text(place).font(.system(size: 17, weight: .semibold)) }
                }
                if item.takenAt > 0 { Text(taken).font(.system(size: 15)).foregroundStyle(Palette.muted) }
                section(L("media_info_original")) {
                    row(ByteCountFormatter.string(fromByteCount: item.size, countStyle: .file))
                    if item.width > 0 { row("\(item.width) × \(item.height)") }
                    row(item.mime)
                }
                if exif.isEmpty {
                    Text(L("media_info_exif_later")).font(.small).foregroundStyle(Palette.muted)
                } else {
                    section("EXIF") { ForEach(Array(exif.enumerated()), id: \.offset) { _, pair in row("\(pair.0): \(pair.1)") } }
                }
                if let keeping {
                    section(L("media_info_here")) {
                        ForEach(Array(keeping.parts.enumerated()), id: \.offset) { _, part in
                            row("\(part.poster ? L("media_info_poster") : L("media_info_preview")) \(part.width) × \(part.height) · \(ByteCountFormatter.string(fromByteCount: part.bytes, countStyle: .file))\(part.shown ? " · " + L("media_info_drawn_here") : "")")
                        }
                        row(keeping.originalPath.isEmpty ? L("media_info_original_not_here") : (keeping.originalIsSource ? L("media_info_original_source") : L("media_info_original_copy", ByteCountFormatter.string(fromByteCount: keeping.originalBytes, countStyle: .file))))
                        if keeping.onlyCopy { row(L("media_info_only_copy")) }
                    }
                    if !keeping.peers.isEmpty {
                        section(L("media_info_who")) {
                            ForEach(Array(keeping.peers.enumerated()), id: \.offset) { _, peer in
                                row(peerLine(peer))
                            }
                        }
                    }
                }
            }
            .padding(18)
        }
        .background(Palette.background)
        .task(id: key) {
            IosMediaViews.shared.keeping(controller: model.ptt.messaging, messageId: item.messageId, itemId: item.id) { keeping = $0 }
            model.ptt.messaging.askHoldings(messageId: item.messageId, itemId: item.id)
            if item.hasPlace { await name() }
            readExif()
        }
        .onChange(of: progress.originals[key]?.phase) { _, _ in readExif() }
    }

    private func peerLine(_ peer: IosPeerInfo) -> String {
        let name = IosViews.shared.nameOf(state: chats.state, user: peer.user)
        if peer.original { return L("media_info_peer_original", name) }
        switch peer.has {
        case 1: return L("media_info_peer_has", name, Int(peer.previewWidth))
        case 0: return L("media_info_peer_not_yet", name, Int(peer.previewWidth))
        default: return L("media_info_peer_unknown", name, Int(peer.previewWidth))
        }
    }

    private var taken: String {
        let formatter = DateFormatter()
        formatter.dateStyle = .medium; formatter.timeStyle = .short
        formatter.timeZone = TimeZone(secondsFromGMT: Int(item.takenOffsetMin) * 60) ?? .current
        return formatter.string(from: Dates.date(item.takenAt))
    }

    private func name() async {
        let location = CLLocation(latitude: Double(item.latE7) / 1e7, longitude: Double(item.lonE7) / 1e7)
        guard let mark = try? await CLGeocoder().reverseGeocodeLocation(location).first else { return }
        place = [mark.name, mark.locality, mark.country].compactMap { $0 }.reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }.joined(separator: ", ")
    }

    /// Every EXIF and TIFF tag the original has, once it is on this phone.
    private func readExif() {
        guard let path = progress.originals[key].flatMap({ $0.phase == "ready" ? $0.path : nil }),
              let source = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil),
              let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any] else { return }
        var rows: [(String, String)] = []
        for group in [kCGImagePropertyTIFFDictionary, kCGImagePropertyExifDictionary, kCGImagePropertyGPSDictionary] {
            guard let dictionary = properties[group] as? [CFString: Any] else { continue }
            for (name, value) in dictionary.sorted(by: { "\($0.key)" < "\($1.key)" }) { rows.append(("\(name)", "\(value)")) }
        }
        exif = rows
    }

    private func section(_ title: String, @ViewBuilder _ content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.system(size: 13, weight: .bold)).foregroundStyle(Palette.muted).textCase(.uppercase)
            content()
        }
    }

    private func row(_ words: String) -> some View {
        Text(words).font(.system(size: 15)).foregroundStyle(Palette.onBackground).frame(maxWidth: .infinity, alignment: .leading)
    }
}
