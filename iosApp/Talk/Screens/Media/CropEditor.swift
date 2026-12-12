import SharedLogic
import SwiftUI

/// Crop and focus on the pictures of a message (docs/screens/viewer.md, "Crop and focus", "On iOS"): black, icons only.
/// The picture with a frame across it, the rest dimmed; drag a line near the frame's top or bottom to trim, drag the
/// picture under the frame, pinch to trim the sides too, tap for the point of interest. The rules are the shared
/// `CropMath` (through `IosCropEditor`); this only draws and passes the fingers in. Anyone in the chat can edit.
struct CropEditor: View {
    let messageId: String
    let startItem: String
    let close: () -> Void
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var progress: MediaProgress
    @State private var editor: IosCropEditor?
    @State private var frame: IosCropFrame?
    @State private var images: [String: UIImage] = [:]
    @State private var index = 0
    @State private var mode: Int?
    @State private var last: CGSize = .zero
    @State private var travelled: CGFloat = 0
    @State private var lastZoom: CGFloat = 1
    @State private var area: CGSize = .zero

    private var controller: MessagingController { model.ptt.messaging }
    private let ink = Color(red: 0.067, green: 0.067, blue: 0.067)

    var body: some View {
        ZStack {
            ink.ignoresSafeArea()
            VStack(spacing: 0) {
                topBar
                GeometryReader { box in
                    ZStack(alignment: .topLeading) { content }
                        .frame(width: box.size.width, height: box.size.height)
                        .clipped()
                        .contentShape(Rectangle())
                        .gesture(dragGesture)
                        .simultaneousGesture(pinchGesture)
                        .onAppear { start(box.size) }
                        .onChange(of: box.size) { _, size in start(size) }
                }
                bottomBar
            }
        }
        .environment(\.layoutDirection, .leftToRight)
        .task { prepare() }
        .onChange(of: progress.originals.count) { _, _ in loadReady() }
    }

    // MARK: Drawing

    @ViewBuilder
    private var content: some View {
        if let editor, let frame, let item = current {
            if let image = images[item.id] {
                Image(uiImage: image).resizable()
                    .frame(width: frame.imageW, height: frame.imageH)
                    .offset(x: frame.imageLeft, y: frame.imageTop)
            } else {
                ProgressView().tint(.white).frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            Canvas { context, size in
                let dim = Color.black.opacity(0.6)
                let left = frame.frameLeft, top = frame.frameTop, right = left + frame.frameW, bottom = top + frame.frameH
                context.fill(Path(CGRect(x: 0, y: 0, width: size.width, height: top)), with: .color(dim))
                context.fill(Path(CGRect(x: 0, y: bottom, width: size.width, height: size.height - bottom)), with: .color(dim))
                context.fill(Path(CGRect(x: 0, y: top, width: left, height: frame.frameH)), with: .color(dim))
                context.fill(Path(CGRect(x: right, y: top, width: size.width - right, height: frame.frameH)), with: .color(dim))
                let edge: Color = frame.blurry ? Color(red: 1, green: 0.35, blue: 0.3) : .white
                context.fill(Path(CGRect(x: left, y: top, width: frame.frameW, height: 2)), with: .color(edge))
                context.fill(Path(CGRect(x: left, y: bottom - 2, width: frame.frameW, height: 2)), with: .color(edge))
                if frame.sides {
                    context.fill(Path(CGRect(x: left, y: top, width: 2, height: frame.frameH)), with: .color(edge))
                    context.fill(Path(CGRect(x: right - 2, y: top, width: 2, height: frame.frameH)), with: .color(edge))
                }
                for i in 1...2 {
                    context.fill(Path(CGRect(x: left + frame.frameW * CGFloat(i) / 3, y: top, width: 1, height: frame.frameH)), with: .color(.white.opacity(0.35)))
                    context.fill(Path(CGRect(x: left, y: top + frame.frameH * CGFloat(i) / 3, width: frame.frameW, height: 1)), with: .color(.white.opacity(0.35)))
                }
                // Handles on the two lines.
                for y in [top, bottom] {
                    context.fill(Path(roundedRect: CGRect(x: size.width / 2 - 20, y: y - 3, width: 40, height: 6), cornerRadius: 3), with: .color(edge))
                }
            }
            .allowsHitTesting(false)
            // The kept part's size in the original's pixels and the widest screen it fills, in numbers only.
            if item.width > 0 {
                let below = frame.frameTop + frame.frameH + 8
                let y = below + 30 <= area.height + 4 ? below : max(frame.frameTop - 36, 0)
                HStack(spacing: 6) {
                    pill("\(frame.sharpW) × \(frame.sharpH)", red: frame.blurry)
                    pill(frame.fills == 0 ? "< 1080p" : "\(frame.fills)p", red: frame.fills == 0)
                }
                .frame(width: area.width).offset(y: y)
                .environment(\.layoutDirection, .leftToRight)
                .allowsHitTesting(false)
            }
            if frame.hasFocus {
                ZStack {
                    Circle().strokeBorder(.white, lineWidth: 2).frame(width: 44, height: 44)
                    Circle().fill(.white).frame(width: 6, height: 6)
                }
                .offset(x: frame.focusX - 22, y: frame.focusY - 22)
                .allowsHitTesting(false)
            }
            Color.clear.onAppear { _ = editor }
        }
    }

    private func pill(_ text: String, red: Bool) -> some View {
        Text(text).font(.small).foregroundStyle(.white).monospacedDigit()
            .padding(.horizontal, 10).padding(.vertical, 3)
            .background(red ? Color(red: 1, green: 0.35, blue: 0.3) : Color(white: 0.17), in: RoundedRectangle(cornerRadius: 12))
    }

    private var topBar: some View {
        HStack {
            Button(action: close) { circle("xmark") }.accessibilityLabel(L("crop_close"))
            Spacer()
            if let editor, editor.items.count > 1 { Text("\(index + 1) / \(editor.items.count)").font(.small).foregroundStyle(Color(white: 0.72)) }
            Spacer()
            Color.clear.frame(width: 44, height: 44)
        }
        .padding(.horizontal, 12)
    }

    private var bottomBar: some View {
        VStack(spacing: 10) {
            Button { editor?.reset(); refresh() } label: { circle("arrow.up.left.and.arrow.down.right", outlined: true) }
                .accessibilityLabel(L("crop_whole")).padding(.top, 10)
            if let editor, editor.items.count > 1 {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(Array(editor.items.enumerated()), id: \.element.id) { i, item in
                            CropThumb(item: item, selected: i == index, set: editor.isSet(i: Int32(i)))
                                .onTapGesture { editor.select(i: Int32(i)); index = i; refresh() }
                                .accessibilityLabel(L("crop_picture", i + 1))
                        }
                    }.padding(.horizontal, 12)
                }
            }
            HStack {
                if let editor, editor.items.count > 1 {
                    Button { editor.sameForAll(); refresh() } label: { circle("square.on.square", outlined: true) }.accessibilityLabel(L("crop_same_for_all"))
                }
                Spacer()
                Button {
                    editor?.apply { close() }
                } label: {
                    Image(systemName: "checkmark").font(.system(size: 22, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 56, height: 56).background(Palette.inverse, in: Circle())
                }.accessibilityLabel(L("crop_done"))
            }
            .padding(.horizontal, 16).padding(.bottom, 8)
        }
    }

    private func circle(_ name: String, outlined: Bool = false) -> some View {
        Image(systemName: name).font(.system(size: 18, weight: .semibold)).foregroundStyle(.white)
            .frame(width: 44, height: 44)
            .background(outlined ? Color.clear : Color(white: 0.17), in: Circle())
            .overlay(Circle().strokeBorder(outlined ? Color(white: 0.4) : .clear, lineWidth: 1))
    }

    // MARK: State

    private var current: IosMediaItem? { editor.flatMap { $0.items.indices.contains(index) ? $0.items[index] : nil } }

    private func prepare() {
        guard editor == nil, let message = controller.mediaMessage(id: messageId) else { return }
        let items = IosMediaViews.shared.items(message: message).filter { $0.kind == 1 }
        guard !items.isEmpty else { return close() }
        let start = items.firstIndex { $0.id == startItem } ?? 0
        let made = IosCropEditor(controller: controller, items: items, start: Int32(start))
        editor = made
        index = start
        // The whole picture is needed: its original (or the preview, when the picture has no composition yet).
        for item in items {
            controller.openOriginal(messageId: item.messageId, itemId: item.id)
            Task {
                if !item.hasCrop, let preview = await MediaImages.preview(model.ptt, item) { images[item.id] = preview }
            }
        }
        if area != .zero { made.layout(width: area.width, height: area.height); refresh() }
        loadReady()
    }

    private func start(_ size: CGSize) {
        area = size
        editor?.layout(width: size.width, height: size.height)
        refresh()
    }

    private func refresh() { frame = editor?.frame() }

    private func loadReady() {
        guard let editor else { return }
        for item in editor.items {
            guard let phase = progress.originals["\(item.messageId)/\(item.id)"], phase.phase == "ready" else { continue }
            let path = phase.path
            Task.detached(priority: .userInitiated) {
                guard let data = try? Data(contentsOf: URL(fileURLWithPath: path), options: .mappedIfSafe), let image = MediaImages.decode(data, maxPixel: 3000) else { return }
                await MainActor.run { images[item.id] = image }
            }
        }
    }

    // MARK: Fingers

    private var dragGesture: some Gesture {
        DragGesture(minimumDistance: 0)
            .onChanged { value in
                guard let editor else { return }
                if mode == nil {
                    mode = Int(editor.down(y: value.startLocation.y)); last = .zero; travelled = 0
                }
                let delta = CGSize(width: value.translation.width - last.width, height: value.translation.height - last.height)
                last = value.translation
                travelled += hypot(delta.width, delta.height)
                guard travelled > 6, lastZoom == 1, let mode else { return }
                editor.drag(mode: Int32(mode), dx: delta.width, dy: delta.height)
                refresh()
            }
            .onEnded { value in
                defer { mode = nil; last = .zero }
                guard let editor else { return }
                if travelled <= 6 {
                    editor.tap(x: value.location.x, y: value.location.y)
                    refresh()
                } else { glide() }
            }
    }

    private var pinchGesture: some Gesture {
        MagnifyGesture()
            .onChanged { value in
                guard let editor else { return }
                let step = value.magnification / lastZoom
                lastZoom = value.magnification
                editor.pinch(zoom: step, cx: value.startLocation.x, cy: value.startLocation.y, panX: 0, panY: 0)
                refresh()
            }
            .onEnded { _ in lastZoom = 1; glide() }
    }

    /// Frame and picture glide together: to the width that fits and to the middle.
    private func glide() {
        guard let editor, let target = editor.glideTarget(), let from = editor.frame() else { return }
        let toW = target[0].doubleValue, toTop = target[1].doubleValue
        Task { @MainActor in
            let steps = 15
            for i in 1...steps {
                let v = Double(i) / Double(steps)
                editor.glideTo(width: from.frameW + (toW - from.frameW) * v, top: from.frameTop + (toTop - from.frameTop) * v)
                refresh()
                try? await Task.sleep(nanoseconds: 16_000_000)
            }
        }
    }
}

private struct CropThumb: View {
    let item: IosMediaItem
    let selected: Bool
    let set: Bool
    @EnvironmentObject var model: TalkModel
    @State private var image: UIImage?
    var body: some View {
        ZStack(alignment: .topTrailing) {
            Group {
                if let image { Image(uiImage: image).resizable().aspectRatio(contentMode: .fill) } else { Color(white: 0.17) }
            }
            .frame(width: 48, height: 48).clipShape(RoundedRectangle(cornerRadius: 8))
            .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(.white, lineWidth: selected ? 2 : 0))
            if set { Circle().fill(Palette.accent).frame(width: 10, height: 10).padding(2) }
        }
        .task { image = await MediaImages.preview(model.ptt, item) }
    }
}
