import PhotosUI
import SharedLogic
import SwiftUI
import UniformTypeIdentifiers

/// What is picked and not sent yet, above the line to write (docs/screens/conversation.md, "Media on iOS"): each item
/// small with a ✕ to leave it out and Aa for words above it; the words written in the line are its caption, and Send
/// sends them together.
struct MediaDraftBox: View {
    let drafts: [TextMessage]
    @Binding var removed: Set<String>
    @Binding var texts: [String: String]
    @State private var writingFor: IosMediaItem?
    @State private var words = ""

    var body: some View {
        let items = drafts.flatMap { IosMediaViews.shared.items(message: $0) }.filter { !removed.contains($0.id) }
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(items, id: \.id) { item in
                    ZStack(alignment: .topTrailing) {
                        MediaImage(item: item)
                            .frame(width: 84, height: 84 / CGFloat(max(item.aspect, 0.4)) > 120 ? 120 : 84 / CGFloat(max(item.aspect, 0.4)))
                            .clipShape(RoundedRectangle(cornerRadius: 10))
                        HStack(spacing: 4) {
                            if item.kind != 3 {
                                Button { words = texts[item.id] ?? ""; writingFor = item } label: { badge("textformat", on: !(texts[item.id] ?? "").isEmpty) }
                            }
                            Button { removed.insert(item.id) } label: { badge("xmark", on: false) }.accessibilityLabel(L("ios_media_remove_draft"))
                        }.padding(4)
                    }
                }
            }
            .padding(.horizontal, 12).padding(.vertical, 6)
        }
        .background(Palette.background)
        .alert(L("media_text_above"), isPresented: Binding(get: { writingFor != nil }, set: { if !$0 { writingFor = nil } })) {
            TextField(L("media_text_above_hint"), text: $words)
            Button(L("contact_rename_save")) { if let item = writingFor { texts[item.id] = words }; writingFor = nil }
            Button(L("contact_rename_cancel"), role: .cancel) { writingFor = nil }
        }
    }

    private func badge(_ name: String, on: Bool) -> some View {
        Image(systemName: name).font(.system(size: 11, weight: .bold)).foregroundStyle(.white)
            .frame(width: 24, height: 24).background(on ? Palette.accent : .black.opacity(0.6), in: Circle())
    }
}

/// The two ways to add: Photos and videos (the library's picker, giving the item's identifier so the original stays in
/// the library), and Files. Each answers the sources the shared code reads: `ph://<identifier>` or a copy's path.
struct MediaPickers {
    /// A copy of a picked item's file, for when the library gave no identifier (limited access): deleted once uploaded.
    static func copy(of item: PhotosPickerItem) async -> String? {
        guard let file = try? await item.loadTransferable(type: PickedFile.self) else { return nil }
        return file.url.path
    }

    static func copy(fileAt url: URL) -> String? {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let target = MediaWork.copies.appendingPathComponent(UUID().uuidString + "-" + url.lastPathComponent)
        do { try FileManager.default.copyItem(at: url, to: target) } catch { return nil }
        return target.path
    }
}

struct PickedFile: Transferable {
    let url: URL
    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(importedContentType: .item) { received in
            let target = MediaWork.copies.appendingPathComponent(UUID().uuidString + "-" + received.file.lastPathComponent)
            try FileManager.default.copyItem(at: received.file, to: target)
            return PickedFile(url: target)
        }
    }
}
