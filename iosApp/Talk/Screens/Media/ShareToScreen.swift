import SharedLogic
import SwiftUI

/// Send to (docs/screens/share.md, "On iOS"): what other apps shared to Talk waits in the share extension's inbox; the
/// chats are listed, latest first, and a tap shares it there and opens that chat. Closing the sheet drops it.
struct ShareToScreen: View {
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var chats: ChatStore
    @EnvironmentObject var messages: Messages
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            let targets = model.shareInbox?.targets(state: chats.state, me: model.ptt.myUser) ?? []
            List {
                Section {
                    ForEach(targets, id: \.chat) { target in
                        Button { pick(target) } label: {
                            HStack(spacing: 12) {
                                Avatar(user: target.chat, name: target.name, size: 40, group: target.isGroup)
                                Text(target.name).font(.rowTitle).foregroundStyle(Palette.onBackground)
                            }
                        }
                    }
                } header: {
                    Text(L("share_count", model.sharedWaiting))
                } footer: {
                    if targets.isEmpty { Text(L("share_none")) }
                }
            }
            .navigationTitle(L("share_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(L("contact_rename_cancel")) { dismiss() } } }
        }
    }

    private func pick(_ target: ShareTarget) {
        model.shareInbox?.send(controller: model.ptt.messaging, chat: target.chat) { sent in
            if sent.int32Value == 0 { messages.error(L("ios_media_unreadable")) }
        }
        // The files are read by the shared code from here on; the sheet goes and the chat opens.
        model.sharedWaiting = 0
        model.opened = .conversation(target.chat)
    }
}
