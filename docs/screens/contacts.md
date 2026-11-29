# New chat, a contact, the safety number

`ui/contacts/`: the pages for contacts, under `MessagingController` (docs/design.md, "Pairing").

## New chat

`NewChatScreen.kt`, Signal's "New message", from the pencil in [Chats](chats.md):

- **Add contact** first (an ink circle with the Scan icon, "Scan their QR code, or show them yours"): opens
  [Add contact](add-contact.md).
- **Contacts**, by name (`ContactRow`, as in Chats without the last line): a tap opens the contact's page. With none:
  "No contacts yet. You add someone by scanning their QR code in person."

## A contact

`ContactScreen.kt`, Signal's conversation settings, titled with the name:

- The letter (80 dp), the name, and how paired: "Paired · 2 phones", "Waiting for them to confirm the pair", or
  "You blocked <user>".
- **"<user>’s safety number changed"** (a warning card), when a message came with another identity key than the
  kept one (`Contact.changedKey`): nothing is sent to them until **Accept the new number**, which keeps the new key and
  clears Verified.
- **Safety number**: Verified, or "Not verified: compare it with them"; opens the safety number.
- **Quick talk** (a switch; paired, not blocked): the contact is a page of the [Talk tab](quick-talk.md). Then
  **When I’m away** (Play aloud or Notify only).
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

**Videos › Download videos at once** (a contact's page and a group's page, after Chat colours; off by default,
2026-11-28, hen): off, a shared video's preview is fetched when the chat is opened (and only then does it count as
received); on, as soon as it comes. Pictures always come at once.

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

- **Urgent pushes › Let urgent pushes through Do Not Disturb**: see talk.md, "Who can hear you".
- No shield for a verified contact anywhere; an amber shield shows only while a contact's safety number isn't verified,
  in Chats and the chat header, a tap opening the safety number.

## Their app (2026-11-27, hen: "see what version the contact uses")

Under their name: "Talk 1.4.29" for each of their phones (with "Phone 2" when they have several) and when it was
told. Each phone tells its paired contacts its app version end to end (AboutContent, in the content the phones
already exchange; the server sees nothing new), once a run when it changed. Before their phone has told it: "Version
not known yet", "Their phone tells it from version 1.4.29 on, when the app opens."
