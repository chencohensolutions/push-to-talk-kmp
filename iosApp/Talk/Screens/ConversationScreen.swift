import SharedLogic
import PhotosUI
import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// A conversation with a contact or in a group (docs/screens/contacts.md): the messages, oldest at the top, and the
/// line to write in. My own messages show how far they got by their look alone: a dashed outline while sending, a
/// solid one once the server has it, filled when it was received.
struct ConversationScreen: View {
    let chat: String
    @Binding var path: [Route]
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var chats: ChatStore
    @EnvironmentObject var messages: Messages
    /// How many of the chat's last messages are drawn; more when scrolled to their top.
    @State var shown: Int32 = 120
    @State var text = ""
    /// They were told this line is being written (the shared logic keeps them told until it hears the end).
    @State var told = false
    @FocusState var writing: Bool
    @State var viewing: ViewerTarget?
    @State var drafts: [TextMessage] = []
    @State var draftRemoved: Set<String> = []
    @State var draftTexts: [String: String] = [:]
    @State var picking = false
    @State var pickedPhotos: [PhotosPickerItem] = []
    @State var importingFiles = false

    private var controller: MessagingController { model.ptt.messaging }
    private var isGroup: Bool { IosViews.shared.isGroup(chat: chat) }

    var body: some View {
        let state = chats.state
        let contact = IosViews.shared.contact(state: state, user: chat)
        let group = isGroup ? IosViews.shared.group(state: state, chat: chat) : nil
        let list = IosViews.shared.messages(state: state, chat: chat, limit: shown)
        let total = IosViews.shared.messageCount(state: state, chat: chat)
        let push = IosViews.shared.push(state: state, chat: chat)
        let talking = IosViews.shared.talking(state: state, chat: chat, me: model.ptt.myUser)
        VStack(spacing: 0) {
            banner(contact: contact, group: group)
            MessageList(
                chat: chat,
                messages: list,
                hasEarlier: Int(total) > list.count,
                isGroup: isGroup,
                state: state,
                loadEarlier: { shown += 120 },
                retry: { controller.retry(id: $0) },
                delete: { id, everyone in controller.deleteMessages(ids: [id], forEveryone: everyone) },
                openMedia: { viewing = ViewerTarget(messageId: $0.messageId, itemId: $0.id) }
            )
            // Live talk's pills float over the chat, under the header (docs/screens/conversation.md, "Voice pills").
            .overlay(alignment: .top) {
                TalkPills(chat: chat, push: push, talking: talking, state: state)
            }
            if canWrite(contact: contact, group: group) {
                composer
                // Push-to-talk in the middle, on its own strip below the line to write (docs/ios.md, "Live talk").
                PushButton(
                    chat: chat,
                    push: push,
                    handsFree: IosViews.shared.handsFree(state: state, chat: chat),
                    cantHear: IosViews.shared.cantHear(state: state, chat: chat),
                    urgent: IosViews.shared.pushUrgent(state: state, chat: chat),
                    ring: IosViews.shared.pushRing(state: state, chat: chat)
                )
                    .padding(.vertical, 8)
                    .frame(maxWidth: .infinity)
                    .background(Palette.background)
            }
        }
        .background(Palette.background.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(Palette.background, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .principal) {
                Button {
                    path.append(isGroup ? .group(TalkGroup.companion.idOf(chat: chat) ?? chat) : .contact(chat))
                } label: {
                    header(state: state, contact: contact, group: group)
                }
                .buttonStyle(.plain)
            }
        }
        .fullScreenCover(item: $viewing) { target in MediaViewer(target: target, close: { viewing = nil }) }
        .onAppear { controller.openChat(user: chat) }
        // A message that came while it is on screen is read now, as on Android (HomeApp): opened again, so the shared
        // code marks it read and tells them.
        .onChange(of: state.unread[chat]?.int32Value ?? 0) { _, now in
            if now > 0 { controller.openChat(user: chat) }
        }
        .onDisappear {
            if !drafts.isEmpty { IosMediaViews.shared.dropDraft(controller: controller, drafts: drafts); drafts = [] }
            if !text.isEmpty { controller.typing(user: chat, typing: false) }
            controller.openChat(user: nil)
        }
    }

    // MARK: Header

    private func header(state: MessagingState, contact: Contact?, group: TalkGroup?) -> some View {
        let name = group.map(Lines.groupName) ?? contact?.name ?? chat
        return HStack(spacing: 10) {
            Avatar(user: chat, name: name, size: 34, group: isGroup)
            VStack(alignment: .leading, spacing: 0) {
                Text(name).font(.rowTitle).foregroundStyle(Palette.onBackground).lineLimit(1)
                TimelineView(.periodic(from: .now, by: 2)) { _ in
                    if let line = subtitle(state: state, group: group) {
                        Text(line.text).font(.small).foregroundStyle(line.live ? Palette.accent : Palette.muted).lineLimit(1)
                    }
                }
            }
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
        .accessibilityLabel(L("chats_contact", name))
    }

    private func subtitle(state: MessagingState, group: TalkGroup?) -> (text: String, live: Bool)? {
        let typing = IosViews.shared.typing(state: state, chat: chat, now: Dates.nowMillis)
        if !typing.isEmpty {
            if isGroup {
                let names = typing.map { IosViews.shared.nameOf(state: state, user: $0) }.joined(separator: ", ")
                if typing.count > 1 { return (L("group_typing_many", names), true) }
                return (LG("group_typing", user: typing[0], state: state, names), true)
            }
            return (LG("chat_typing", user: chat, state: state), true)
        }
        if let group { return (L("group_members_count", group.readers.count), false) }
        let presence = IosViews.shared.presence(state: state, user: chat)
        return Lines.presence(presence).map { ($0, presence?.online == true) }
    }

    // MARK: Banners

    @ViewBuilder
    private func banner(contact: Contact?, group: TalkGroup?) -> some View {
        if let contact, contact.changedKey != nil {
            HomeCard(title: L("chat_key_changed", contact.name), text: L("chat_key_changed_body"), action: L("chat_key_changed_action"), warning: true) {
                controller.acceptKeyChange(user: contact.user)
            }
        } else if let contact, contact.waitingApproval {
            HomeCard(title: L("chat_approval_title", contact.name), text: L("chat_approval_body"), action: L("chat_approval_action"), warning: true) {
                controller.approveLink { link in
                    guard let link else { return }
                    let sheet = UIActivityViewController(activityItems: [L("approve_message", link)], applicationActivities: nil)
                    let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
                    var top = scene?.keyWindow?.rootViewController
                    while let shown = top?.presentedViewController { top = shown }
                    top?.present(sheet, animated: true)
                }
            }
        } else if let contact, contact.blocked {
            PageNote(L("chat_blocked", contact.name)).padding(16)
        } else if let group, group.gone {
            PageNote(L("group_gone")).padding(16)
        } else if let group, group.isInvitation(me: model.ptt.myUser) {
            PageNote(L("group_invitation_note")).padding(16)
        }
    }

    private func canWrite(contact: Contact?, group: TalkGroup?) -> Bool {
        if let group { return !group.gone && !group.isInvitation(me: model.ptt.myUser) }
        guard let contact else { return false }
        return !contact.blocked && !contact.awaitsApproval
    }

    // MARK: Composer

    private var composer: some View {
        VStack(spacing: 0) {
            if !drafts.isEmpty { MediaDraftBox(drafts: drafts, removed: $draftRemoved, texts: $draftTexts) }
            composerLine
        }
        .photosPicker(isPresented: $picking, selection: $pickedPhotos, matching: .any(of: [.images, .videos]), photoLibrary: .shared())
        .fileImporter(isPresented: $importingFiles, allowedContentTypes: [.item], allowsMultipleSelection: true) { result in
            guard case .success(let urls) = result else { return }
            addSources(urls.compactMap { MediaPickers.copy(fileAt: $0) })
        }
        .onChange(of: pickedPhotos) { _, items in
            guard !items.isEmpty else { return }
            pickedPhotos = []
            Task {
                var sources: [String] = []
                for item in items {
                    // The library's identifier keeps the original there; without it (limited access) a copy is made.
                    if let id = item.itemIdentifier { sources.append("ph://" + id) } else if let copy = await MediaPickers.copy(of: item) { sources.append(copy) }
                }
                addSources(sources)
            }
        }
    }

    private func addSources(_ sources: [String]) {
        guard !sources.isEmpty else { return }
        IosMediaViews.shared.draft(controller: controller, chat: chat, sources: sources) { made in
            if made.isEmpty { messages.error(L("ios_media_unreadable")) } else { drafts += made }
        }
    }

    private var composerLine: some View {
        HStack(alignment: .bottom, spacing: 8) {
            Menu {
                Button { picking = true } label: { Label(L("ios_attach_photos"), systemImage: "photo.on.rectangle") }
                Button { importingFiles = true } label: { Label(L("ios_attach_files"), systemImage: "doc") }
            } label: {
                Image(systemName: "plus").font(.system(size: 18, weight: .semibold)).foregroundStyle(Palette.onBackground)
                    .frame(width: 44, height: 44).background(Palette.raised, in: Circle())
            }
            .accessibilityLabel(L("ios_attach"))
            TextField(L("chat_write_hint"), text: $text, axis: .vertical)
                .lineLimit(1...6)
                .font(.system(size: 16))
                .focused($writing)
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(Palette.raised, in: RoundedRectangle(cornerRadius: 22))
                .overlay(RoundedRectangle(cornerRadius: 22).strokeBorder(Palette.line, lineWidth: 1))
                .onChange(of: text) { _, now in typed(now) }
                .onChange(of: writing) { _, _ in focusMoved() }
            Button(action: send) {
                Image(systemName: "arrow.up")
                    .font(.system(size: 17, weight: .bold))
                    .foregroundStyle(Palette.onInverse)
                    .frame(width: 44, height: 44)
                    .background(Palette.inverse.opacity(canSend ? 1 : 0.4), in: Circle())
            }
            .disabled(!canSend)
            .accessibilityLabel(L("chat_send"))
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(Palette.background)
    }

    private var canSend: Bool { !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !drafts.isEmpty }

    /// They are told once that this line is being written, and that it ended when it is emptied or left
    /// (`focusMoved`); the shared logic keeps "typing…" showing meanwhile. With Live typing on, it also sends the line
    /// itself (it decides; the screen only reports it).
    private func typed(_ now: String) {
        controller.draft(user: chat, text: now, selStart: -1, selEnd: -1)
        if now.isEmpty {
            if told { controller.typing(user: chat, typing: false) }
            told = false
        } else if !told {
            told = true
            controller.typing(user: chat, typing: true)
        }
    }

    /// What is written shows live there only while the line has the focus.
    private func focusMoved() {
        if writing {
            if !text.isEmpty { typed(text) }
        } else if told {
            told = false
            controller.typing(user: chat, typing: false)
        }
    }

    private func send() {
        let body = text.trimmingCharacters(in: .whitespacesAndNewlines)
        // Pictures picked go as one message with these words as their caption.
        if !drafts.isEmpty {
            IosMediaViews.shared.sendDraft(controller: controller, drafts: drafts, caption: body, removed: Array(draftRemoved), texts: draftTexts)
            drafts = []; draftRemoved = []; draftTexts = [:]
            text = ""; lastTypingAt = 0
            controller.draftDone(user: chat)
            return
        }
        guard !body.isEmpty else { return }
        text = ""
        told = false
        controller.draftDone(user: chat)
        controller.sendText(user: chat, body: body) { result in
            if let failed = result as? ContactResultFailed { messages.error(L("contact_failed", failed.message)) }
        }
    }
}

// MARK: - The list

/// The messages, kept at their end as new ones come. It is its own view so typing in the composer doesn't lay the
/// whole list out again.
private struct MessageList: View {
    let chat: String
    let messages: [TextMessage]
    let hasEarlier: Bool
    let isGroup: Bool
    let state: MessagingState
    let loadEarlier: () -> Void
    let retry: (String) -> Void
    let delete: (String, Bool) -> Void
    var openMedia: (IosMediaItem) -> Void = { _ in }

    var body: some View {
        // The last of my messages that was read, and the last that was received: a small face marks each.
        let lastRead = messages.last { $0.outgoing && $0.status == MessageStatus.read }?.id
        let lastReceived = messages.last { $0.outgoing && ($0.status == MessageStatus.delivered || $0.status == MessageStatus.read) }?.id
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(spacing: 0) {
                    if hasEarlier {
                        ProgressView().padding(12).onAppear(perform: loadEarlier)
                    }
                    ForEach(Array(messages.enumerated()), id: \.element.id) { index, message in
                        let previous = index > 0 ? messages[index - 1] : nil
                        if previous == nil || !Calendar.current.isDate(Dates.date(previous!.at), inSameDayAs: Dates.date(message.at)) {
                            DayLine(text: Dates.day(message.at))
                        }
                        MessageRow(
                            message: message,
                            // A group's bubble names its writer on the first of a run of theirs.
                            authorName: isGroup && !message.outgoing && previous?.author != message.author
                                ? message.author.map { IosViews.shared.nameOf(state: state, user: $0) } : nil,
                            startsRun: previous == nil || previous!.outgoing != message.outgoing || previous!.author != message.author,
                            retry: retry,
                            delete: delete,
                            open: openMedia
                        )
                        if message.id == lastRead {
                            ReceiptFace(chat: chat, read: true)
                        } else if message.id == lastReceived {
                            ReceiptFace(chat: chat, read: false)
                        }
                    }
                    Color.clear.frame(height: 1).id("end")
                }
                .padding(.horizontal, 12)
                .padding(.top, 8)
            }
            .scrollDismissesKeyboard(.interactively)
            .defaultScrollAnchor(.bottom)
            .onChange(of: messages.last?.id) { _, _ in
                withAnimation(.easeOut(duration: 0.2)) { proxy.scrollTo("end", anchor: .bottom) }
            }
        }
    }
}

private struct DayLine: View {
    let text: String

    var body: some View {
        Text(text)
            .font(.small.weight(.semibold))
            .foregroundStyle(Palette.muted)
            .padding(.horizontal, 12)
            .padding(.vertical, 4)
            .background(Palette.raised, in: Capsule())
            .frame(maxWidth: .infinity)
            .padding(.vertical, 10)
    }
}

/// The small face under my last message they received (a dashed ring) or read (a solid ring).
private struct ReceiptFace: View {
    let chat: String
    let read: Bool
    @EnvironmentObject var chats: ChatStore

    var body: some View {
        let name = IosViews.shared.nameOf(state: chats.state, user: chat)
        HStack {
            Spacer()
            Avatar(user: chat, name: name, size: 16, group: IosViews.shared.isGroup(chat: chat))
                .padding(2)
                .overlay(Circle().strokeBorder(Palette.mineLine, style: StrokeStyle(lineWidth: 1, dash: read ? [] : [2, 2])))
                .accessibilityHidden(false)
                .accessibilityLabel(L(read ? "chat_status_read" : "chat_status_delivered"))
        }
        .padding(.top, 4)
        .padding(.bottom, 6)
        .transition(.opacity)
    }
}

/// One message: a bubble at my side or theirs; a call or a talk as a line of its own.
private struct MessageRow: View {
    let message: TextMessage
    let authorName: String?
    let startsRun: Bool
    let retry: (String) -> Void
    let delete: (String, Bool) -> Void
    var open: (IosMediaItem) -> Void = { _ in }
    @EnvironmentObject var model: TalkModel
    @State private var writingFor: IosMediaItem?
    @State private var words = ""

    var body: some View {
        let items = mediaItems
        HStack(spacing: 0) {
            if !items.isEmpty {
                // Pictures and videos run as wide as the screen, out through the chat's side padding.
                VStack(spacing: 2) {
                    MediaInChat(message: message, items: items, open: { open($0) })
                    HStack(spacing: 0) {
                        if message.outgoing { Spacer(minLength: 48) }
                        bubble
                        if !message.outgoing { Spacer(minLength: 48) }
                    }
                    .padding(.horizontal, 12)
                }
                .padding(.horizontal, -12)
                .contextMenu { menu }
                .alert(L("media_text_above"), isPresented: Binding(get: { writingFor != nil }, set: { if !$0 { writingFor = nil } })) {
                    TextField(L("media_text_above_hint"), text: $words)
                    Button(L("contact_rename_save")) {
                        if let item = writingFor { model.ptt.messaging.setMediaText(messageId: item.messageId, itemId: item.id, text: words.trimmingCharacters(in: .whitespacesAndNewlines)) }
                        writingFor = nil
                    }
                    Button(L("contact_rename_cancel"), role: .cancel) { writingFor = nil }
                }
            } else {
                if message.outgoing { Spacer(minLength: 48) }
                bubble
                    .contextMenu { menu }
                if !message.outgoing { Spacer(minLength: 48) }
            }
        }
        // Messages of one run sit close; a new writer gets a little air.
        .padding(.top, startsRun ? 8 : 2)
    }

    private var status: MessageStatus { message.status }
    private var failed: Bool { message.outgoing && status == MessageStatus.failed }
    /// Filled once it was received (or read); until then only an outline.
    private var filled: Bool { message.outgoing && (status == MessageStatus.delivered || status == MessageStatus.read) }

    private var bubble: some View {
        // As wide as its widest line: the words wrap inside the room the row leaves, the time sits at their end.
        VStack(alignment: .trailing, spacing: 3) {
            VStack(alignment: .leading, spacing: 3) {
                if let authorName {
                    Text(authorName).font(.small.weight(.semibold)).foregroundStyle(Avatar.color(for: message.author ?? ""))
                }
                content
            }
            HStack(spacing: 4) {
                if failed {
                    Text(L("chat_status_failed")).font(.tiny).foregroundStyle(Palette.error)
                } else {
                    if message.editedAt != nil && !message.deleted {
                        Text(L("chat_edited")).font(.tiny).foregroundStyle(timeColor)
                    }
                    Text(Dates.time(message.at)).font(.tiny).foregroundStyle(timeColor)
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(fill, in: RoundedRectangle(cornerRadius: 18))
        .overlay(outline)
        .animation(.easeInOut(duration: 0.35), value: status)
        .contentShape(RoundedRectangle(cornerRadius: 18))
        .onTapGesture { if failed { retry(message.id) } }
        .accessibilityElement(children: .combine)
        .accessibilityValue(statusWords)
    }

    private var mediaItems: [IosMediaItem] { message.deleted ? [] : IosMediaViews.shared.items(message: message) }

    @ViewBuilder
    private var content: some View {
        if message.deleted {
            Text(L("chat_deleted")).font(.system(size: 16)).italic().foregroundStyle(textColor.opacity(0.7))
        } else if message.call != nil {
            Label(Lines.call(message), systemImage: message.call?.video == true ? "video" : "phone")
                .font(.system(size: 15))
                .foregroundStyle(message.call?.outcome == CallOutcome.missed ? Palette.error : textColor)
        } else if message.clip != nil {
            Label(Lines.preview(message), systemImage: message.clip?.video == true ? "video.circle" : "waveform")
                .font(.system(size: 15))
                .foregroundStyle(textColor)
        } else if message.media != nil {
            // The pictures are above; only the caption sits in this bubble.
            let words = IosMediaViews.shared.caption(message: message)
            if !words.isEmpty {
                Text(words).font(.system(size: 16)).foregroundStyle(textColor).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
            }
        } else {
            let words = message.body.isEmpty ? Lines.preview(message) : message.body
            Text(words)
                .font(.system(size: 16))
                .foregroundStyle(textColor)
                .multilineTextAlignment(.leading)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private var fill: Color {
        if !message.outgoing { return Palette.raised }
        return filled ? Palette.mine : Palette.mine.opacity(0)
    }

    private var textColor: Color {
        if !message.outgoing { return Palette.onBackground }
        return filled ? Palette.onMine : Palette.onBackground
    }

    private var timeColor: Color {
        filled ? Palette.onMine.opacity(0.75) : Palette.muted
    }

    @ViewBuilder
    private var outline: some View {
        if message.outgoing {
            let pending = status == MessageStatus.pending
            RoundedRectangle(cornerRadius: 18)
                .strokeBorder(
                    failed ? Palette.error : Palette.mineLine,
                    style: StrokeStyle(lineWidth: 1.5, dash: pending ? [5, 4] : [])
                )
                .opacity(filled ? 0 : 1)
        }
    }

    private var statusWords: String {
        guard message.outgoing else { return "" }
        switch status {
        case .pending: return L("chat_status_pending")
        case .sent: return L("chat_status_sent")
        case .delivered: return L("chat_status_delivered")
        case .read: return L("chat_status_read")
        default: return L("chat_status_failed")
        }
    }

    @ViewBuilder
    private var menu: some View {
        if !message.deleted {
            if !message.body.isEmpty {
                Button {
                    UIPasteboard.general.string = message.body
                } label: {
                    Label(L("ios_copy"), systemImage: "doc.on.doc")
                }
            }
            if message.outgoing {
                // My pictures and videos: words above one, and one taken out of a message of several (for everyone).
                ForEach(Array(mediaItems.enumerated()), id: \.element.id) { index, item in
                    if item.kind != 3 {
                        Button { words = item.text; writingFor = item } label: { Label(L("ios_media_text_for", index + 1), systemImage: "text.alignleft") }
                    }
                    if mediaItems.count > 1 {
                        Button(role: .destructive) { model.ptt.messaging.removeMediaItem(messageId: item.messageId, itemId: item.id) } label: {
                            Label(L("ios_media_remove", index + 1), systemImage: "minus.circle")
                        }
                    }
                }
                Button(role: .destructive) { delete(message.id, true) } label: { Label(L("chat_delete"), systemImage: "trash") }
            }
        }
        Button(role: .destructive) { delete(message.id, false) } label: { Label(L("chat_delete_for_me"), systemImage: "trash.slash") }
    }
}
