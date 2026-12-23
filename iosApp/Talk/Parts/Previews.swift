import SharedLogic
import SwiftUI

/// How a message reads in one line: a chat row's second line, and a call's or clip's line in the chat (Android's
/// previewOf and callLine).
enum Lines {
    /// 1:05
    static func length(_ ms: Int64) -> String { IosViews.shared.length(ms: ms) }

    static func call(_ message: TextMessage) -> String {
        guard let call = message.call else { return message.body }
        let kind = L(call.video ? "call_kind_video" : "call_kind_voice")
        switch call.outcome {
        case .answered: return call.durationMs > 0 ? L("call_line_length", kind, length(call.durationMs)) : kind
        case .missed: return L("call_line_missed", kind)
        case .declined: return L("call_line_declined", kind)
        case .noAnswer: return L("call_line_no_answer", kind)
        case .busy: return L("call_line_busy", kind)
        case .cancelled: return L("call_line_cancelled", kind)
        case .elsewhere: return L("call_line_elsewhere", kind)
        default: return L("call_line_failed", kind)
        }
    }

    /// What kind of message it is comes from the shared MessagePreview.of (both apps: a deleted message and media
    /// without words say so); only the words are here.
    static func preview(_ message: TextMessage) -> String {
        // Covered: opening it with Face ID isn't built on iOS yet, so it says only that it is private.
        if message.covered { return L("chat_private_message") }
        let preview = MessagePreview.companion.of(message: message)
        let length = preview.lengthMs > 0 ? Self.length(preview.lengthMs) : nil
        switch preview.kind {
        case .deleted: return L("chat_deleted")
        case .call: return call(message)
        case .burst: return length.map { L("chats_burst_length", $0) } ?? L("chats_burst")
        case .voice: return length.map { L("chats_voice_length", $0) } ?? L("chats_voice")
        case .picture: return L("media_picture")
        case .video: return L("media_video")
        case .file: return L("media_file")
        default: return preview.text
        }
    }

    /// A chat row's line (the shared ChatList.line) in words: "You: …", a group's "author: …", or what is wrong first.
    static func row(_ line: RowLine) -> String {
        switch line.kind {
        case .blocked: return L("chats_blocked")
        case .keyChanged: return L("chats_key_changed")
        case .waiting: return L("chats_waiting")
        case .gone: return L("group_gone_short")
        case .members: return L("group_members_count", line.count)
        case .last:
            guard let last = line.last else { return "" }
            let preview = Self.preview(last)
            if line.mine { return L("chats_you", preview) }
            return line.group ? "\(line.author ?? ""): \(preview)" : preview
        default: return L("chats_paired")
        }
    }

    static func groupName(_ group: TalkGroup) -> String {
        ChatNames.shared.group(group: group) ?? L("group_unnamed")
    }

    /// "online", "last seen …", or nothing when they don't show it.
    static func presence(_ presence: UserPresence?) -> String? {
        guard let presence else { return nil }
        if presence.online { return L("chat_online") }
        guard let seen = presence.lastSeen else { return nil }
        return L("chat_last_seen", Dates.full(seen.int64Value))
    }
}
