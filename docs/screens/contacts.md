# New chat, a contact, the safety number

`ui/contacts/`: the pages for contacts, under `MessagingController` (docs/design.md, "Pairing").

## New chat

`NewChatScreen.kt`, Signal's "New message", from the pencil in [Chats](chats.md):

- **Add someone** first (an ink circle with the Scan icon, "By email, or a QR code in person"): opens Add someone
  ([add-contact.md](add-contact.md), 2026-12-06).
- **Contacts**, by name (`ContactRow`, as in Chats without the last line): a tap opens the contact's page. With none:
  "No contacts yet. You add someone by scanning their QR code in person."

## A contact

`ContactScreen.kt`, Signal's conversation settings, titled with the name:

- The letter (80 dp), the name, and how paired: "Paired · 2 phones", "Waiting for them to confirm the pair", or
  "You blocked <user>".
- **A face for them** (2026-12-07, hen; Fable's mock in `/contact-face/`, "Build as mocked"): a card under the name
  while a paired contact has no face (`FaceGift.offer`): "Dana has no face yet. Make one from a photo of them. They can
  remove it or make their own." with **Make a face for Dana**, which opens A face for Dana
  ([picture.md](picture.md)). After sending, "Sent. Waiting for Dana’s phone" until their phone answers; then, with
  the face taken, "You made Dana’s face" with **Make another**. If they removed it: "Dana removed the face you made"
  with **Make another face** (no notification of the removal). If they turned Let contacts make me a face off: "Dana
  keeps their letter", no button. Nothing shows when their face is their own (or another contact's), even while only its id has reached this phone (2026-12-08, hen).
- **"<user>’s safety number changed"** (a warning card), when a message came with another identity key than the
  kept one (`Contact.changedKey`): nothing is sent to them until **Accept the new number**, which keeps the new key and
  clears Verified.
- **Name** and **Email** (a card).
- The chat's own choices in four groups (2026-12-06, hen: the settings reorganization, from fifteen cards;
  `ChatPageGroups.kt`, shared with a group's page), the first two named as in the chat's menu, and every switch of the
  menu is here too. A list of choices is one row showing the chosen one, opening its choices:
  - **What <name> sees**: Live typing, That I've read, When I'm home, When I'm driving, My battery (Share my battery),
    That I muted them (As in Settings, Tell them, Mute without telling them).
  - **When <name> sends to me**: When I’m away (Play aloud or Notify only), Let urgent pushes through Do Not Disturb,
    Ring loudly for urgent messages (with its level), Show their battery in the chat header, Save their battery when
    it's low.
  - **This chat on this phone**: Show talk button, Floating chat (As in Settings or its opposite), Keep voice in chat,
    Keep videos in chat, Both live becomes a call, Speech language, Chat direction, Chat colours (its own page with
    the preview; "Like everyone" or "Its own colours").
  - **Pictures and videos**: Download videos at once, Original videos; then the chat's Storage card.
- **About <name>**: **Safety number** (Verified, or "Not verified: compare it with them"; opens the safety number) and
  their app's version on each of their phones ("Their app").
- **Send enrollment link** (only on the phones of the server's admins, config.json `"admins"`, which `me.admin`
  says; 2026-12-04, hen), in its own card above Block: "A one-time link that sets up Talk as <name> on a new or reset
  phone. It works for 10 minutes." A tap asks the server for a one-time code for them (`createEnrollmentLink`), builds
  the enrollment link with the server's fingerprint, key and addresses (as Link a phone does), and opens the share
  sheet with "Open this link on your phone to set up Talk as <name>: <link> It works once, until <time>." The link is
  the web form, so WhatsApp and Gmail make it tappable; the wizard also finds it in the whole message pasted. For
  re-enrolling someone after a reinstall without going to the server's desktop.
- **Block <user>** (red: "They can’t reach you and you can’t reach them until you unblock.") or **Unblock <user>**.
- **Remove <user>** (red): asks first in the message bar, "Remove <user> from your contacts?" with **Remove**; then
  unpairs, says "<user> was removed" and goes home.

When the contact is gone (removed on the other phone), the page says "This contact isn’t in your list anymore."

## The safety number

`SafetyNumberScreen.kt`, Signal's "Verify safety number": "If this number is the same on <user>’s phone, no one is
in between. Compare it in person, or scan their code." Then their shared code (a QR code, 200 dp), the 60 digits in
12 groups of 5 (monospace, four to a row; TalkBack reads them in groups), Verified in teal when it is.

- **Scan their code** (ink): scans the code on their phone's safety number page. "The numbers match. <user> is
  verified." or "That code doesn’t match this safety number. Don’t trust messages until you’ve checked with <user>."
- **Mark as verified** / **Clear verification** (outlined), after comparing the digits by eye.

Both phones show the same digits and code (libsignal's numeric fingerprint, version 2, the user names as the
identifiers); the code is `ptt://safety?v=1&n=<base64url>`.

- **Name** (Rename; 2026-11-22, hen): on a contact's page, under their picture, a row with this user's own name for
  them ("Their own name" when none). A tap asks for it; empty goes back to theirs. It shows everywhere in the app
  (chats, Talk, calls, notifications) and goes to this user's other phones with the contact (ContactSyncContent).

- **Email** (2026-11-22, hen): under Name, their email: as this user typed it (on all of this user's phones), else the
  one their own phone shared (Settings › Contacts › Your email, sent end to end to each paired contact, ProfileContent;
  set by itself from an invite's email at enrollment). It goes on their Talk entry in Android Contacts, so Android
  joins it with the phone's card that has the same email.

## In the chat (2026-11-24, hen)

On a paired contact's page, before Chat direction: **Keep voice in chat**, **Keep videos in chat** and **Both live
becomes a call**, all off by default (docs/screens/conversation.md, "Live in the chat"). This phone's only; never
sent.

**When I mute them** (2026-11-29, hen), under those: As in Settings (the default; it says which it is now), Tell them
when I mute them, Mute without telling them: whether Mute, Hang up and Dismiss tell this chat's talkers (talk.md,
"Dismiss a push"). This phone's only.

**My pushes as text** (2026-12-10, hen), above Speech language: As in Settings (the default; it says Now: on or
off), On or Off for this chat only; the options drawer has it as a switch under Show I've read (a choice the same as
Settings is As in Settings again).

**Speech language** (2026-12-01, hen), under it: As in Settings (the default; it says
which language that is now, and when its model isn't on the phone that there are no words until it downloads), English,
Hebrew: the language this chat's voice bubbles are written out in (design.md, "Pushes as text"). A language whose model
isn't on this phone is greyed and can't be chosen, with "Download the English model first (156 MB), under Speech models in
Settings › Talk" under it; one already chosen stays chosen with the same words. This phone's only.

**Videos › Download videos at once** (a contact's page and a group's page, after Chat colours; 2026-11-28, hen; on by
default since 2026-12-04, hen: "use download videos immediately enabled by default"): on, a shared video's preview is
fetched as soon as it comes; off, when the chat is opened (and only then does it count as received). The chats turned
off are kept (`TalkSettings.videosLater`, under a new key, so the old opt-ins need nothing). Pictures always come at
once.

**Storage** (a contact's page and a group's page, after Videos; 2026-11-28, hen, `ui/media/ChatStorageCard.kt`): the
bytes this phone keeps of the chat's shared media, and what they are: previews of what I shared, previews I got,
originals opened here, only copies kept; how many of mine are read from where I shared them, and how many originals
aren't known to be anywhere. **Clear cache** removes what can come again (previews still on the server, originals
someone else has) and says how much it cleared; my shared previews and the only copies stay (docs/design.md, "Who
holds what").

**Originals asked for** (after Storage, when there are any): every request in this chat for one of my originals
(`MediaSharing.originalRequests`, kept on the phone, the last 2000), newest first, ten then Show all: whose phone, when,
and what came of it; a count of the refused ones in red.

## Urgent pushes and the shield (2026-11-25/26, hen)

- **When <name> sends to me › Let urgent pushes through Do Not Disturb**: see talk.md, "Who can hear you".
- **When <name> sends to me › Ring loudly for urgent messages** (2026-12-05, hen; off by default): under it, in the same group
  (test tag `urgent_loud`). On, it turns the switch above on too, and turning that one off turns this off
  (`ChatSwitches`, `UrgentRing.ringsLoud`); it asks for Do Not Disturb access as the one above does. While on, a
  **Loudness** slider (30% to 100% of the alarm volume, default 100%, one level for every contact, `urgentLoudLevel`;
  `urgent_loud_level`) and **Test** (`urgent_loud_test`), which plays it 3 seconds at that loudness. What it does:
  notifications.md, "Quiet and urgent texts". The contact isn't told; their way of sending urgent is unchanged.
- No shield for a verified contact anywhere; an amber shield shows only while a contact's safety number isn't verified,
  in Chats and the chat header, a tap opening the safety number.

## Battery (iOS has all of it since 2026-12-01: `Parts/Battery.swift`, the phone's own level from `UIDevice` in `TalkModel`) (2026-11-30, hen: "show the other peer what are my battery status")

Their level is under their name on the contact's page, and its switches are rows there (My battery under What <name> sees; the header row under When <name> sends to me; 2026-12-06), first in its chat settings
(`ui/talk/BatteryParts.kt`, mocks in the project's `mockups/battery/`):

- **Their battery**, when they share it with me, right under the paired devices line and centred as the lines above it
  (2026-12-01, hen: "the his battery below his name, on the same chat settings screen"): a drawn battery (it fills from
  the left in Hebrew too, as the system's) and "Battery 62%", then "4 minutes ago · not charging". Red at 10% or less,
  green while charging. The card has only the switches below.
- **Share my battery**, off by default for every chat: on, this phone tells this contact its battery end to end
  (`BatteryContent`; the server sees nothing). The level is not sent by itself on step changes (2026-12-02, hen:
  "send my battery state only when user requests"); it goes through the talk room (below), and in
  a message (`PushKind.NONE`: queued for a phone that is away, never a wake-up push) when the phone is plugged in or
  unplugged ("keep the plug and unplug"), once the contact has been told a reading; in the background the connection
  opens for that, as a push would. Turned on, the reading goes once at once, in the same kind of message (or as soon
  as this phone knows its battery). Off, it is told I stopped (-1), and my battery goes from their phone. One-to-one
  chats only for now.
- **Through the talk room** (2026-12-05, hen: "move the battery status updates to room", "i don't need to send
  dedicated push only for battery update"): no asks and no pushes for the battery. While both phones are in our
  one-to-one chat's room (one has the chat open, the other was warmed into it, or a push), their phone sends its level
  through the room's data channel (`RoomBattery`, sealed with my room key, the sender's "user.device" in its aad) when
  they join, then every 5 minutes while both stay (`BatteryRules.ROOM_EVERY_MS`). Only when I show their battery in
  my header (below) and they share it with me. Outside the room, the last reading stays with its age. **When I open
  the chat** (2026-12-30, hen: "can i get the status when inviting to room?"), their phone also answers the invite that
  already goes to it with its battery, at once and even if it doesn't join the room (Android may not let Talk sound
  there): under the same two switches, live only (never queued, no push of its own), again with each refresh of the
  invite, every 5 minutes, unless the room tells me already. A phone that is offline, or saving its battery and not connected
  anyway, doesn't answer. From 2026-12-01
  to 12-05 the open chat asked every minute over /ws, live only; that was removed whole, and an older phone's ask is
  ignored.
- **Show her battery in the chat header** (his, theirs by their gender; 2026-12-01, hen), off by default, for each
  chat: on, their shared battery is always in that chat's header line.
  Turning it on or off tells their phone (`BatteryWantContent`, queued, no push; again each time this phone connects
  and with a reading that comes by message, at most hourly, so a switch that was on before 1.4.58 or a reinstall on
  their side is covered): that is what lets their phone send it through the room.
- There is no **Save her battery when it's low** any more (2026-12-22, hen: "each user handles their own battery saving
  strategy, not me"): each phone saves its own, below.

In the chat, at 10% or less, or always with "Show her battery in the chat header" on (grey above 10%, red at 10% or
less, green while charging): the battery and its percent in the header's line (beside "Do Not Disturb" if
that shows; not on the header's face: hen, "without the small icon on the avatar in the header"). Only at 10% or less, a small red
battery at the bottom of their face in the voice pill (hen: "only on low battery, not faded"). Both come and go in
one move, a fade with the line's growth or the badge's scale. The floating window's pills don't show it yet. In a group's header, their face shows it too, at any level (groups.md, 2026-12-06).

## Saving battery (2026-12-22, hen: "each user handles their own battery saving strategy, not me")

A phone at 15% or less that isn't charging saves its battery by itself, and tells the server, which tells its contacts
and the members of its groups (only "saving", never a percent). It ends on a charger above 15% (hen), or at 20%, or with
**Don't save this time**. The rules are sharedLogic's `messaging/BatterySaver.kt` (`SaverRules`, `BatterySaver`,
`ChatSaving`); the frames and what the server holds back are its docs/messaging.md, "Saving battery". Mocks: project
files `battery-saver/` (hen chose "A: note above the text box"); drawn in `ui/talk/SaverParts.kt`.

- **What it does**: an open chat of someone else doesn't bring this phone into the talk room, talk arrives as a message
  with Play and not out loud (`HeardStatus.SAVED_LOW_BATTERY`), live typing stops both ways, and an asked original waits
  for the charger (one asked to be sent now goes). The server sends it no push for a warm-up, quiet syncing, an app
  update or a missed push's second wake. Messages, calls, urgent talk, the server's new address and
  **Tell me when** (both the asking phone and the one asked) work as always. Its own open chat joins as always;
  whom home shows at its top doesn't, and
  home doesn't keep the microphone ready.
- **In a chat with someone who saves**: the header's line says "Saving battery" in amber (a group: "2 of 4 saving
  battery", and an amber battery on those members' faces), and a note sits over the writing box: "Dana is saving
  battery. Your talk will wait for her as a message." with **Connect anyway**. It asks once in a sheet ("Connect Dana's
  phone?"), then wakes the phone into the talk room until I leave the chat; the header says "Connected · you asked".
  If she disconnects: "Dana stayed on saving", and no more asking until her saving ends. No button when her setting
  doesn't let contacts connect her.
- **On the phone that saves**: a card on home with **Don't save this time**, no notification (hen, 2026-12-22: "it is
  annoying"); "Sharon connected your phone", a heads-up with **Disconnect** (`SaverNotices.kt`).
- **Settings › Talk › Battery**: Save battery when it's low, and under it Let contacts connect me anyway, both on.
- **Charged with the app closed**: an alarm (`SaverNotices.look`) looks at the battery every 15 minutes while the phone
  saves, every 5 on a charger, and tells the server once the saving ended. A server from before this is told nothing; the phone still saves.

## Home and driving (2026-12-05, hen: "i want to be able to see if the other recipient is at home or driving")

Only a status, never a location (hen: "i don't want to be able to know his location, just his status"). Mock:
`driving-status/` in project files. Shared logic in `messaging/Status.kt` (`StatusRules`), the Android parts in
`ui/talk/StatusParts.kt`, `ui/settings/StatusSettingsScreen.kt`; `StatusShareTest`.

- **Where it comes from**, on the sharer's phone only: **Driving** while Android Auto is connected (the Car App
  Library's `CarConnection`, projection or a car's own Android; hen: "only when android auto is connected or
  disconnected", no motion sensing and no car Bluetooth). **Home** while the phone is on the Wi-Fi chosen in Settings ›
  Status (below). Driving wins over Home.
- On a contact's page, under What <name> sees (a card called My status until 2026-12-06): **Share when I'm home** and **Share when I'm driving**, both
  off by default; the same two switches are in the chat's options drawer (conversation.md). With Home on and no home
  Wi-Fi chosen, a row there opens Settings › Status.
- **What goes**: a message (`StatusContent`, Content 44: the kind and since when, nothing else; `PushKind.NONE`,
  queued for a phone that is away, never a push) to each contact it's shared with, only when what they should see
  changes (`statusTold`): driving starts or ends, home starts or ends, a switch is turned on or off (off: told to clear
  it at once). In the background with the connection closed it opens for that, as for a battery plug. No location
  and no Wi-Fi name ever leaves the phone; the server sees an ordinary sealed message.
- **What I see** of theirs, in teal: in the chat header, the car or the house as a badge on their face, bottom left
  (2026-12-05, hen: "like on phone or silent"; the can't-hear badge keeps bottom right, so both can show; mock
  `driving-status/header-badge-mock.png`), and "Driving · since 18:40" / "Home · since 17:10" in words only first on
  the header's line (hen: "i don't like to see two home icons in the header"), before Do Not Disturb and the battery;
  the icon and words under their name on their page (above the
  battery), a small badge on their face's corner in home's rows, and while they drive, "Dana is driving. She'll hear
  you through the car." above Push (Push works as always). A Driving with no word for 6 hours isn't shown (the phone
  died in the car: `StatusRules.DRIVING_STALE_MS`); Home has no such limit.
- One-to-one chats only. iOS doesn't detect or show it yet.

## Their app (2026-11-27, hen: "see what version the contact uses")

Under their name: "Talk 1.4.29" for each of their phones (with "Phone 2" when they have several) and when it was
told. Each phone tells its paired contacts its app version end to end (AboutContent, in the content the phones
already exchange; the server sees nothing new), once a run when it changed. Before their phone has told it: "Version
not known yet", "Their phone tells it from version 1.4.29 on, when the app opens."
A phone the server no longer lists for them (an old install, signed out when they reinstalled and started over) is
dropped from the list when the contacts are next read from the server, so one phone shows once (2026-12-05: Sharon's
old 1.4.54 install stayed as "Phone 3" beside her new "Phone 4").
