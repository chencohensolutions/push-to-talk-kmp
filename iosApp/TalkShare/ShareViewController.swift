import UIKit
import UniformTypeIdentifiers

/// Talk in the share sheet (docs/screens/share.md, "On iOS"). An extension can't reach the server or the keys, so it
/// only copies what it was given into the app group's folder `inbox`; the app picks the chat when it is next open.
/// (Opening the app from here is not reliable, so the sheet says to open Talk.)
final class ShareViewController: UIViewController {
    static let group = "group.com.chencohen.ptt"

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        let label = UILabel()
        label.numberOfLines = 0
        label.textAlignment = .center
        label.font = .preferredFont(forTextStyle: .body)
        label.text = NSLocalizedString("Copying…", comment: "")
        label.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(label)
        NSLayoutConstraint.activate([
            label.centerXAnchor.constraint(equalTo: view.centerXAnchor),
            label.centerYAnchor.constraint(equalTo: view.centerYAnchor),
            label.leadingAnchor.constraint(greaterThanOrEqualTo: view.leadingAnchor, constant: 24),
        ])
        Task { await copyAll(label) }
    }

    private func inbox() -> URL? {
        guard let base = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: Self.group) else { return nil }
        let url = base.appendingPathComponent("inbox", isDirectory: true)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    private func copyAll(_ label: UILabel) async {
        guard let inbox = inbox() else { return finish(label, saved: 0) }
        let providers = (extensionContext?.inputItems as? [NSExtensionItem] ?? []).flatMap { $0.attachments ?? [] }
        var saved = 0
        for provider in providers {
            // The most specific type the provider has: a picture, a video, else whatever file it is.
            guard let type = [UTType.image, .movie, .item].compactMap({ t in provider.registeredTypeIdentifiers.first { UTType($0)?.conforms(to: t) == true } }).first else { continue }
            if let url = await load(provider, type: type) {
                let target = inbox.appendingPathComponent(UUID().uuidString + "-" + url.lastPathComponent)
                if (try? FileManager.default.copyItem(at: url, to: target)) != nil { saved += 1 }
            }
        }
        finish(label, saved: saved)
    }

    private func load(_ provider: NSItemProvider, type: String) async -> URL? {
        await withCheckedContinuation { continuation in
            provider.loadFileRepresentation(forTypeIdentifier: type) { url, _ in
                // The system deletes this file when the closure returns: it is copied to a name of ours first.
                guard let url else { return continuation.resume(returning: nil) }
                let temp = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "-" + url.lastPathComponent)
                continuation.resume(returning: (try? FileManager.default.copyItem(at: url, to: temp)) != nil ? temp : nil)
            }
        }
    }

    @MainActor
    private func finish(_ label: UILabel, saved: Int) {
        label.text = saved > 0 ? NSLocalizedString("Open Talk to choose a chat.", comment: "") : NSLocalizedString("Talk couldn't read what was shared.", comment: "")
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.6) { self.extensionContext?.completeRequest(returningItems: nil) }
    }
}
