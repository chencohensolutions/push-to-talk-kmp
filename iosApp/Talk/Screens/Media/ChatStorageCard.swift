import SharedLogic
import SwiftUI

/// What this phone keeps of a chat's shared media, and Clear cache (docs/screens/conversation.md, "Media on iOS"): the
/// sizes are the shared `ByteSizes`; Clear removes only what can come again.
struct ChatStorageCard: View {
    let chat: String
    @EnvironmentObject var model: TalkModel
    @State private var storage: ChatStorage?
    @State private var cleared: Int64?
    @State private var requests: (all: Int, refused: Int) = (0, 0)

    private var controller: MessagingController { model.ptt.messaging }

    var body: some View {
        if let s = storage {
            SectionLabel(L("chat_storage"))
            Card {
                let lines = [
                    s.sentCount > 0 ? L("chat_storage_sent", bytes(s.sent), Int(s.sentCount)) : nil,
                    s.gotCount > 0 ? L("chat_storage_got", bytes(s.got), Int(s.gotCount)) : nil,
                    s.copiesCount > 0 ? L("chat_storage_copies", bytes(s.copies), Int(s.copiesCount)) : nil,
                    s.onlyCount > 0 ? L("chat_storage_only", bytes(s.only), Int(s.onlyCount)) : nil,
                    s.shared > 0 ? L("chat_storage_shared", Int(s.shared)) : nil,
                    s.lost > 0 ? L("chat_storage_lost", Int(s.lost)) : nil,
                ].compactMap { $0 }
                CardRow(title: bytes(total(s)), detail: lines.isEmpty ? L("chat_storage_empty") : lines.joined(separator: "\n"))
                RowDivider()
                let clearable = s.got - s.gotLasting + s.copies > 0
                CardRow(
                    title: L("chat_storage_clear"),
                    detail: cleared.map { L("chat_storage_cleared", bytes($0)) } ?? L("chat_storage_clear_body"),
                    action: clearable ? { clear(s) } : nil
                )
            }
            if requests.all > 0 {
                Card {
                    CardRow(title: L("chat_requests_count", requests.all), detail: requests.refused > 0 ? L("chat_requests_refused", requests.refused) : nil)
                }
            }
        }
        Color.clear.frame(height: 0).task(id: chat) {
            IosMediaViews.shared.storage(controller: controller, chat: chat) { storage = $0 }
            IosMediaViews.shared.requestCounts(controller: controller, chat: chat) { requests = (Int($0), Int($1)) }
        }
    }

    private func total(_ s: ChatStorage) -> Int64 { s.sent + s.got + s.copies + s.only }

    private func bytes(_ n: Int64) -> String { IosMediaViews.shared.bytes(n: n) }

    private func clear(_ s: ChatStorage) {
        let before = total(s)
        IosMediaViews.shared.clearStorage(controller: controller, chat: chat) { after in
            cleared = max(0, before - total(after))
            storage = after
        }
    }
}
