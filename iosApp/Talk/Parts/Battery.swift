import SharedLogic
import SwiftUI

/// A contact's shared battery (docs/screens/contacts.md, "Battery"): the drawn battery, its line in the chat's header
/// and under their name, the small badge on their face in the voice pill while it is low, and the switches on their page.

/// Red at 10% or less, green while charging, else grey (Android's batteryInk).
func batteryInk(_ battery: PeerBattery) -> Color {
    if battery.charging { return Color(red: 0.18, green: 0.62, blue: 0.36) }
    if battery.percent <= BatteryRules.shared.LOW { return Color(red: 0.85, green: 0.19, blue: 0.14) }
    return Palette.muted
}

/// A battery as the system draws one: an outline, its level filled from the left, the cap on the right; the same in
/// Hebrew, a battery doesn't turn with the writing.
struct BatteryGlyph: View {
    let percent: Int
    let color: Color
    var width: CGFloat = 18

    var body: some View {
        let height = width * 0.5
        let line = max(width / 12, 1)
        let gap = line * 1.2
        let inner = max(width - 2 * line - 2 * gap, 0)
        let fill = inner * max(CGFloat(min(max(percent, 0), 100)) / 100, 0.06)
        ZStack(alignment: .leading) {
            RoundedRectangle(cornerRadius: height * 0.22).strokeBorder(color, lineWidth: line).frame(width: width, height: height)
            RoundedRectangle(cornerRadius: height * 0.1).fill(color)
                .frame(width: fill, height: max(height - 2 * (line + gap), 1))
                .offset(x: line + gap)
            RoundedRectangle(cornerRadius: line).fill(color)
                .frame(width: width * 0.12, height: height * 0.4)
                .offset(x: width + line * 0.3)
        }
        .frame(width: width + width * 0.12, height: height, alignment: .leading)
        .environment(\.layoutDirection, .leftToRight)
        .accessibilityHidden(true)
    }
}

/// The chat header's battery and percent.
struct BatteryLine: View {
    let battery: PeerBattery

    var body: some View {
        HStack(spacing: 5) {
            BatteryGlyph(percent: Int(battery.percent), color: batteryInk(battery), width: 16)
            Text(L("battery_percent", Int(battery.percent))).font(.small).foregroundStyle(batteryInk(battery)).lineLimit(1)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel(L("battery_level", Int(battery.percent)))
    }
}

/// The small battery on a face in the voice pill while theirs is low.
struct BatteryBadge: View {
    let size: CGFloat

    var body: some View {
        BatteryGlyph(percent: 5, color: Color(red: 0.85, green: 0.19, blue: 0.14), width: size)
            .padding(2)
            .background(Palette.background, in: RoundedRectangle(cornerRadius: size * 0.3))
    }
}

/// Their battery under their name on their page: the glyph and level, then how long ago it was told and whether it charges.
struct BatteryUnderName: View {
    let battery: PeerBattery

    var body: some View {
        let ink = batteryInk(battery)
        let ago = RelativeDateTimeFormatter().localizedString(for: Dates.date(battery.at), relativeTo: Date())
        VStack(spacing: 0) {
            HStack(spacing: 7) {
                BatteryGlyph(percent: Int(battery.percent), color: ink, width: 20)
                Text(L("battery_level", Int(battery.percent))).font(.body).foregroundStyle(ink)
            }
            Text("\(ago) · \(L(battery.charging ? "battery_charging" : "battery_not_charging"))")
                .font(.caption13).foregroundStyle(Palette.muted).multilineTextAlignment(.center)
        }
        .padding(.top, 8)
        .accessibilityElement(children: .combine)
    }
}

/// A contact's page: Share my battery (off), Show their battery in the chat header (off), Save their battery when it's low (on).
struct BatteryCard: View {
    let user: String
    let state: MessagingState
    @EnvironmentObject var model: TalkModel

    private var controller: MessagingController { model.ptt.messaging }

    var body: some View {
        let talk = state.talkSettings
        SectionLabel(L("battery_title"))
        Card {
            CardRow(title: L("battery_share"), detail: LG("battery_share_body", user: user, state: state)) {
                toggle(talk.batteryShare.contains(user), 0)
            }
            RowDivider()
            CardRow(title: LG("battery_header", user: user, state: state), detail: L("battery_header_body")) {
                toggle(talk.batteryHeader.contains(user), 1)
            }
            RowDivider()
            CardRow(title: LG("battery_save", user: user, state: state), detail: L("battery_save_body")) {
                toggle(!talk.saveBatteryOff.contains(user), 2)
            }
        }
    }

    private func toggle(_ on: Bool, _ which: Int32) -> some View {
        Toggle("", isOn: Binding(
            get: { on },
            set: { controller.setTalkSettings(settings: IosViews.shared.withBatterySwitch(settings: controller.talkSettings, user: user, which: which, on: $0)) }
        ))
        .labelsHidden()
        .tint(Palette.accent)
    }
}
