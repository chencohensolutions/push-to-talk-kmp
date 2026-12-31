import SharedLogic
import SwiftUI

/// The language voice bubbles are written out in: Settings' choice (the phone's language, English, Hebrew) when `chat` is
/// nil, else that chat's own over it ("As in Settings" removes it). The default is the phone's language.
struct SpeechLanguageRow: View {
    let chat: String?
    @EnvironmentObject var model: TalkModel
    @EnvironmentObject var chats: ChatStore

    private var controller: MessagingController { model.ptt.messaging }

    var body: some View {
        let settings = chats.state.talkSettings
        let choice: String? = chat.map { settings.speechLanguageFor[$0] } ?? settings.speechLanguage
        let phone = Locale.preferredLanguages.first.map { String($0.split(separator: "-").first ?? "en") } ?? "en"
        let now = chat.map { IosViews.shared.speechLanguageIn(settings: settings, chat: $0, phoneLanguage: phone) }
        CardRow(
            title: L(chat == nil ? "speech_language_title" : "contact_speech_language_title"),
            detail: chat == nil ? L("ios_speech_language_note") : String(format: L("ios_speech_language_now"), name(now ?? "")),
            trailing: {
                Menu {
                    if chat == nil { option("phone", choice) }
                    else { option(nil, choice) }
                    option("en", choice)
                    option("he", choice)
                } label: {
                    HStack(spacing: 4) {
                        Text(name(choice)).foregroundStyle(Palette.muted)
                        Image(systemName: "chevron.up.chevron.down").font(.caption).foregroundStyle(Palette.muted)
                    }
                }
                .accessibilityIdentifier("speech-language")
            }
        )
    }

    private func name(_ code: String?) -> String {
        switch code {
        case "en": return L("speech_language_en")
        case "he": return L("speech_language_he")
        case "phone": return L("speech_language_phone")
        default: return L("media_original_videos_follow")
        }
    }

    private func option(_ code: String?, _ chosen: String?) -> some View {
        Button {
            let current = controller.talkSettings
            if let chat {
                controller.setTalkSettings(settings: IosViews.shared.withChatSpeechLanguage(settings: current, chat: chat, choice: code))
            } else if let code {
                controller.setTalkSettings(settings: IosViews.shared.withSpeechLanguage(settings: current, choice: code))
            }
        } label: {
            if code == chosen { Label(name(code), systemImage: "checkmark") } else { Text(name(code)) }
        }
    }
}
