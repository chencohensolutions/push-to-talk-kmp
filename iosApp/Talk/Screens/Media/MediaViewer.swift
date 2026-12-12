import AVKit
import ImageIO
import Photos
import SharedLogic
import SwiftUI
import UIKit

/// What the viewer opens on: a message's item.
struct ViewerTarget: Identifiable, Hashable {
    let messageId: String
    let itemId: String
    var id: String { "\(messageId)/\(itemId)" }
}

/// A shared picture, video or file full screen (docs/screens/viewer.md, "On iOS"): black, edge to edge; a pager
/// between the message's items with a strip of thumbnails; zoom as Android's (the numbers are the shared `ZoomMath`);
/// the preview first, then the original; Info and Share and Save at the top.
struct MediaViewer: View {
    let target: ViewerTarget
    let close: () -> Void
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var chats: ChatStore
    @EnvironmentObject var progress: MediaProgress
    @State private var index = 0
    @State private var items: [IosMediaItem] = []
    @State private var chrome = true
    @State private var zoomed = false
    @State private var details = false
    @State private var shareFile: ShareFile?
    @State private var notice: String?
    @State private var cropping = false

    private var controller: MessagingController { model.ptt.messaging }
    private var message: TextMessage? { controller.mediaMessage(id: target.messageId) }
    private var current: IosMediaItem? { items.indices.contains(index) ? items[index] : nil }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            TabView(selection: $index) {
                ForEach(Array(items.enumerated()), id: \.element.id) { i, item in
                    ViewerPage(item: item, active: i == index, tap: { withAnimation(.easeInOut(duration: 0.2)) { chrome.toggle() } }, zoomed: i == index ? $zoomed : .constant(false), openDetails: { details = true })
                        .tag(i)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: .never))
            .ignoresSafeArea()
            .allowsHitTesting(true)
            if chrome {
                VStack(spacing: 0) {
                    topBar
                    Spacer()
                    if let current { OriginalPill(item: current) }
                    if items.count > 1 { strip }
                }
                .transition(.opacity)
            }
            if let notice {
                Text(notice).font(.small.weight(.semibold)).foregroundStyle(.white)
                    .padding(.horizontal, 14).padding(.vertical, 8).background(.black.opacity(0.75), in: Capsule())
                    .frame(maxHeight: .infinity, alignment: .bottom).padding(.bottom, 120)
                    .transition(.opacity)
            }
        }
        .statusBarHidden(!chrome)
        .onAppear {
            items = message.map { IosMediaViews.shared.items(message: $0) } ?? []
            index = items.firstIndex { $0.id == target.itemId } ?? 0
        }
        .sheet(isPresented: $details) {
            if let current { ViewerDetails(item: current, message: message).presentationDetents([.medium, .large]) }
        }
        .sheet(item: $shareFile) { file in ShareSheet(url: file.url) }
        .fullScreenCover(isPresented: $cropping, onDismiss: {
            items = message.map { IosMediaViews.shared.items(message: $0) } ?? items
        }) {
            if let current { CropEditor(messageId: current.messageId, startItem: current.id, close: { cropping = false }) }
        }
    }

    private var topBar: some View {
        HStack(spacing: 6) {
            Button(action: close) {
                Image(systemName: "chevron.backward").font(.system(size: 18, weight: .semibold)).frame(width: 44, height: 44)
            }.accessibilityLabel(L("media_back"))
            VStack(alignment: .leading, spacing: 1) {
                Text(senderName).font(.system(size: 16, weight: .semibold)).lineLimit(1)
                Text(Dates.full(message?.at ?? 0)).font(.small).opacity(0.75)
            }
            Spacer(minLength: 0)
            if items.count > 1 { Text("\(index + 1) / \(items.count)").font(.small.weight(.semibold)).padding(.trailing, 4) }
            if current?.kind == 1 {
                Button { cropping = true } label: { Image(systemName: "crop").foregroundStyle(current?.hasCrop == true ? Palette.accent : .white).frame(width: 40, height: 44) }
                    .accessibilityLabel(L("media_crop"))
            }
            Button { details = true } label: { Image(systemName: "info.circle").frame(width: 40, height: 44) }.accessibilityLabel(L("media_info"))
            Button(action: share) { Image(systemName: "square.and.arrow.up").frame(width: 40, height: 44) }.accessibilityLabel(L("media_share"))
            if current?.kind != 3 {
                Button(action: save) { Image(systemName: "arrow.down.to.line").frame(width: 40, height: 44) }.accessibilityLabel(L("ios_save_photo"))
            }
        }
        .font(.system(size: 18))
        .foregroundStyle(.white)
        .padding(.horizontal, 8)
        .padding(.bottom, 14)
        .background(LinearGradient(colors: [.black.opacity(0.65), .clear], startPoint: .top, endPoint: .bottom).ignoresSafeArea(edges: .top))
    }

    private var senderName: String {
        guard let message else { return "" }
        if message.outgoing { return L("group_you") }
        return IosViews.shared.nameOf(state: chats.state, user: message.author ?? message.user)
    }

    private var strip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(Array(items.enumerated()), id: \.element.id) { i, item in
                    ViewerThumb(item: item)
                        .frame(width: 44, height: 44)
                        .clipShape(RoundedRectangle(cornerRadius: 6))
                        .overlay(RoundedRectangle(cornerRadius: 6).strokeBorder(.white, lineWidth: i == index ? 2 : 0))
                        .opacity(i == index ? 1 : 0.7)
                        .onTapGesture { withAnimation { index = i } }
                }
            }.padding(.horizontal, 12)
        }
        .padding(.vertical, 8)
        .background(.black.opacity(0.5))
    }

    // MARK: Share and Save

    /// The original when it is here, else the preview as a JPEG.
    private func fileToSend() -> URL? {
        guard let item = current else { return nil }
        if let phase = progress.originals["\(item.messageId)/\(item.id)"], phase.phase == "ready" { return URL(fileURLWithPath: phase.path) }
        guard item.kind == 1, let image = MediaImages.cached(item.messageId, item.id), let data = image.jpegData(compressionQuality: 0.95) else { return nil }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(item.name.isEmpty ? "\(item.id).jpg" : (item.name as NSString).deletingPathExtension + ".jpg")
        try? data.write(to: url)
        return url
    }

    private func share() {
        if let url = fileToSend() { shareFile = ShareFile(url: url) } else { tell(L("media_share_wait")) }
    }

    private func save() {
        guard let url = fileToSend() else { return tell(L("media_share_wait")) }
        PHPhotoLibrary.requestAuthorization(for: .addOnly) { status in
            guard status == .authorized || status == .limited else { return DispatchQueue.main.async { tell(L("ios_save_denied")) } }
            PHPhotoLibrary.shared().performChanges({
                PHAssetCreationRequest.forAsset().addResource(with: .photo, fileURL: url, options: nil)
            }) { ok, _ in DispatchQueue.main.async { tell(L(ok ? "ios_saved" : "ios_save_denied")) } }
        }
    }

    private func tell(_ words: String) {
        withAnimation { notice = words }
        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { withAnimation { notice = nil } }
    }
}

struct ShareFile: Identifiable { let url: URL; var id: String { url.path } }

struct ShareSheet: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: [url], applicationActivities: nil) }
    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

/// A strip thumbnail: the preview when it is in memory, else Raised.
private struct ViewerThumb: View {
    let item: IosMediaItem
    @EnvironmentObject var model: TalkModel
    @State private var image: UIImage?
    var body: some View {
        ZStack {
            Palette.raised
            if let image { Image(uiImage: image).resizable().aspectRatio(contentMode: .fill) }
            else if item.kind == 3 { Image(systemName: "doc").foregroundStyle(Palette.muted) }
        }
        .task {
            guard item.kind != 3 else { return }
            image = await MediaImages.preview(model.ptt, item)
        }
    }
}

// MARK: - One page

/// One item: the preview, then the original, with the zoom.
private struct ViewerPage: View {
    let item: IosMediaItem
    let active: Bool
    let tap: () -> Void
    @Binding var zoomed: Bool
    let openDetails: () -> Void
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var progress: MediaProgress
    @State private var preview: UIImage?
    @State private var original: UIImage?
    @State private var originalFor: String = ""
    @State private var scale: CGFloat = 1
    @State private var offset: CGSize = .zero
    @State private var baseScale: CGFloat = 1
    @State private var baseOffset: CGSize = .zero
    @State private var lift: CGFloat = 0
    @State private var video: AVPlayer?
    @State private var videoFrom = ""

    private var key: String { "\(item.messageId)/\(item.id)" }
    private var shown: UIImage? { original ?? preview }

    var body: some View {
        GeometryReader { box in
            ZStack {
                if item.kind == 3 {
                    Image(systemName: "doc").font(.system(size: 64)).foregroundStyle(.white.opacity(0.7))
                } else if item.kind == 2 {
                    if let video { VideoPlayer(player: video).ignoresSafeArea() } else { ProgressView().tint(.white) }
                    VStack { Spacer(); originalButton }.padding(.bottom, 90)
                } else if let shown {
                    let math = zoomMath(box.size, shown)
                    Image(uiImage: shown)
                        .resizable().aspectRatio(contentMode: .fit)
                        .frame(width: box.size.width, height: box.size.height)
                        .scaleEffect(scale)
                        .offset(x: offset.width, y: offset.height + lift)
                        .gesture(pinch(math), including: .all)
                        .simultaneousGesture(pan(math), including: zoomed ? .all : .none)
                        .simultaneousGesture(liftGesture(), including: zoomed ? .none : .all)
                        .onTapGesture(count: 2) { location in
                            let target = CGFloat(math.doubleTapScale(scale: Float(scale)))
                            let focus = CGPoint(x: location.x - box.size.width / 2, y: location.y - box.size.height / 2)
                            let next = math.zoomTo(target: Float(target), scale: Float(scale), x: Float(offset.width), y: Float(offset.height), focusX: Float(focus.x), focusY: Float(focus.y))
                            withAnimation(.easeOut(duration: 0.25)) { apply(next) }
                        }
                        .onTapGesture(count: 1, perform: tap)
                } else {
                    ProgressView().tint(.white)
                }
            }
            .frame(width: box.size.width, height: box.size.height)
        }
        .task(id: key) { await load() }
        .onChange(of: active) { _, now in
            if !now { video?.pause() }
            if !now { withAnimation { scale = 1; offset = .zero; baseScale = 1; baseOffset = .zero; lift = 0 }; zoomed = false }
        }
        .onChange(of: progress.originals[key]?.phase) { _, phase in
            if phase == "ready", let path = progress.originals[key]?.path {
                if item.kind == 2 { swapToOriginal(path) } else { Task { await loadOriginal(path) } }
            }
        }
    }

    private func zoomMath(_ size: CGSize, _ image: UIImage) -> ZoomMath {
        let w = item.width > 0 ? Int(item.width) : Int(image.size.width)
        let h = item.height > 0 ? Int(item.height) : Int(image.size.height)
        return ZoomMath(viewW: Float(size.width), viewH: Float(size.height), ratio: Float(image.size.width / max(image.size.height, 1)), pixelSide: Int32(max(w, h)))
    }

    private func apply(_ z: ZoomMath.Zoom) {
        scale = CGFloat(z.scale); offset = CGSize(width: CGFloat(z.x), height: CGFloat(z.y))
        baseScale = scale; baseOffset = offset
        zoomed = scale > 1.01
    }

    private func pinch(_ math: ZoomMath) -> some Gesture {
        MagnifyGesture()
            .onChanged { value in
                let focus = value.startLocation
                let center = CGPoint(x: CGFloat(math.viewW) / 2, y: CGFloat(math.viewH) / 2)
                let z = math.transform(scale: Float(baseScale), x: Float(baseOffset.width), y: Float(baseOffset.height),
                                       focusX: Float(focus.x - center.x), focusY: Float(focus.y - center.y), zoom: Float(value.magnification), panX: 0, panY: 0)
                scale = CGFloat(z.scale); offset = CGSize(width: CGFloat(z.x), height: CGFloat(z.y)); zoomed = scale > 1.01
            }
            .onEnded { value in
                if let snap = math.settleScale(scale: Float(scale)) {
                    let z = math.zoomTo(target: snap.floatValue, scale: Float(scale), x: Float(offset.width), y: Float(offset.height), focusX: 0, focusY: 0)
                    withAnimation(.easeOut(duration: 0.25)) { apply(z) }
                } else {
                    apply(ZoomMath.Zoom(scale: Float(scale), x: Float(offset.width), y: Float(offset.height)))
                }
            }
    }

    private func pan(_ math: ZoomMath) -> some Gesture {
        DragGesture()
            .onChanged { value in
                let z = math.transform(scale: Float(baseScale), x: Float(baseOffset.width), y: Float(baseOffset.height), focusX: 0, focusY: 0, zoom: 1,
                                       panX: Float(value.translation.width), panY: Float(value.translation.height))
                scale = CGFloat(z.scale); offset = CGSize(width: CGFloat(z.x), height: CGFloat(z.y))
            }
            .onEnded { value in
                // A flick glides on and slows down.
                let glide = CGSize(width: value.predictedEndTranslation.width - value.translation.width, height: value.predictedEndTranslation.height - value.translation.height)
                let z = math.transform(scale: Float(baseScale), x: Float(baseOffset.width), y: Float(baseOffset.height), focusX: 0, focusY: 0, zoom: 1,
                                       panX: Float(value.predictedEndTranslation.width), panY: Float(value.predictedEndTranslation.height))
                _ = glide
                withAnimation(.easeOut(duration: 0.5)) { apply(z) }
            }
    }

    /// Not zoomed: a swipe up brings the details (map, place, size, EXIF).
    private func liftGesture() -> some Gesture {
        DragGesture(minimumDistance: 24)
            .onChanged { value in
                if abs(value.translation.height) > abs(value.translation.width) { lift = min(0, value.translation.height) / 3 }
            }
            .onEnded { value in
                if value.translation.height < -90, abs(value.translation.height) > abs(value.translation.width) { openDetails() }
                withAnimation(.spring(duration: 0.3)) { lift = 0 }
            }
    }

    /// "⤓ Original · N MB": the preview clip plays, and the original comes only on this button.
    @ViewBuilder
    private var originalButton: some View {
        let phase = progress.originals[key]?.phase
        if phase == nil || phase == "failed" {
            Button { model.ptt.messaging.openOriginal(messageId: item.messageId, itemId: item.id) } label: {
                Label(L("media_original_get", String(format: "%.1f", Double(item.size) / 1_048_576)), systemImage: "arrow.down.to.line")
                    .font(.small.weight(.semibold)).foregroundStyle(.white)
                    .padding(.horizontal, 14).padding(.vertical, 8).background(.black.opacity(0.6), in: Capsule())
            }
        }
    }

    private func loadVideo() async {
        // The preview clip first; the original replaces it, from where it stopped, once it is here.
        if video == nil, let url = await ClipFiles.file(model.ptt, item) {
            video = AVPlayer(url: url); videoFrom = "clip"
            video?.play()
        }
    }

    private func swapToOriginal(_ path: String) {
        guard videoFrom != path else { return }
        let at = video?.currentTime() ?? .zero
        let player = AVPlayer(url: URL(fileURLWithPath: path))
        player.seek(to: at)
        video?.pause()
        video = player; videoFrom = path
        player.play()
    }

    private func load() async {
        guard item.kind != 3 else { return }
        if item.kind == 2 {
            await loadVideo()
            if let phase = progress.originals[key], phase.phase == "ready" { swapToOriginal(phase.path) }
            return
        }
        preview = await MediaImages.preview(model.ptt, item)
        guard item.kind == 1 else { return }
        // The untouched original is asked for quietly; it replaces the preview once it is here.
        if let phase = progress.originals[key], phase.phase == "ready" { await loadOriginal(phase.path) }
        else { model.ptt.messaging.openOriginal(messageId: item.messageId, itemId: item.id) }
    }

    private func loadOriginal(_ path: String) async {
        guard originalFor != path else { return }
        originalFor = path
        let image = await Task.detached(priority: .userInitiated) { () -> UIImage? in
            guard let data = try? Data(contentsOf: URL(fileURLWithPath: path), options: .mappedIfSafe) else { return nil }
            return MediaImages.decode(data, maxPixel: 4096)
        }.value
        if let image { original = image }
    }
}

// MARK: - The original's pill

/// "Asking for the original", "Getting the original · 3 of 8 MB" with a thin bar and ✕, or why it can't come.
private struct OriginalPill: View {
    let item: IosMediaItem
    @EnvironmentObject var progress: MediaProgress
    @EnvironmentObject var model: TalkModel

    var body: some View {
        if let phase = progress.originals["\(item.messageId)/\(item.id)"] {
            switch phase.phase {
            case "asking": pill(L("media_original_asking"), bar: nil, stop: true)
            case "coming":
                let fraction = phase.total > 0 ? Double(phase.done) / Double(phase.total) : 0
                pill(L("media_original_coming", megabytes(phase.done), megabytes(phase.total)), bar: fraction, stop: true)
            case "gone": pill(L("media_original_gone"), bar: nil, stop: false)
            case "changed": pill(L("media_original_changed"), bar: nil, stop: false)
            case "unreadable": pill(L("media_original_unreadable"), bar: nil, stop: false)
            case "failed": pill(L("media_original_failed"), bar: nil, stop: false, again: true)
            default: EmptyView()
            }
        }
    }

    private func megabytes(_ bytes: Int64) -> String { String(format: "%.1f", Double(bytes) / 1_048_576) }

    private func pill(_ words: String, bar: Double?, stop: Bool, again: Bool = false) -> some View {
        VStack(spacing: 4) {
            HStack(spacing: 10) {
                Text(words).font(.small.weight(.semibold)).foregroundStyle(.white)
                if stop {
                    Button { model.ptt.messaging.cancelOriginal(messageId: item.messageId, itemId: item.id) } label: {
                        Image(systemName: "xmark").font(.system(size: 12, weight: .bold)).foregroundStyle(.white)
                    }.accessibilityLabel(L("media_original_stop"))
                }
                if again {
                    Button(L("media_original_again")) { model.ptt.messaging.openOriginal(messageId: item.messageId, itemId: item.id) }
                        .font(.small.weight(.bold)).foregroundStyle(Palette.accent)
                }
            }
            if let bar {
                ProgressView(value: bar).tint(Palette.error).frame(width: 160)
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 8)
        .background(.black.opacity(0.7), in: Capsule())
        .padding(.bottom, 8)
    }
}
