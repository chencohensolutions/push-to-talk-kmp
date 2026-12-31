# Design

What is built and what comes next. The whole plan (architecture, decisions, phases) is
https://claude.ai/artifact/CPewKaHcVw4FeLyKthu2Cm; this page only keeps what the code relies on. The server is
`ptt-server` in `../push-to-talk-server-go`.

## Placeholders

- **"Talk" is a placeholder name** (`app_name`, `Theme.Talk`, `TalkTheme`, the launcher icon). The package and
  applicationId, `com.chencohen.ptt`, stay when the app gets its own name.
- **The launcher icon is "One roof"** (hen chose it 2026-11-27): two speech bubbles, white with a voice and mint,
  under one teal roof, on Talk's coral. Its layers are PNGs per density (`drawable-*/ic_launcher_foreground`,
  `_background`, `_monochrome` for themed icons), rendered from `docs/screens/mocks/app-icon-one-roof.html` (the soft
  shadows need a raster; a vector drawable can't blur). Re-render from that file to change it. The iOS icon is the same
  drawing's middle at 1024 px (`tools/ios-icon.js`).
- **iOS is being built** (2026-11-28): `iosApp` is a SwiftUI app over the same `sharedLogic`, whose `iosMain` holds
  iOS's implementations. [ios.md](ios.md) says how it is put together, what is built (enrollment, chats, contacts,
  groups, settings, in the foreground) and what is next (live talk, calls, media, notifications, TestFlight).
- **Strings are in English and Hebrew** (`values/strings.xml`, `values-iw/strings.xml`), screens right to left in
  Hebrew ([screens/style.md](screens/style.md), "Hebrew and right to left").
- **The GraphQL schema** (`sharedLogic/src/commonMain/graphql/*.graphqls`) and **the /ws frames**
  (`sharedLogic/src/commonMain/proto/ptt.proto`) are the server's, copied by `./gradlew :sharedLogic:syncServerSchema`
  (`-PpttServerDir=…` when the server isn't in `../push-to-talk-server-go`). Commit what it copies.

## Phase 1: enroll and find the server

Copied from journal-client-kmp and adapted: the build setup and versions (minSdk 35, targetSdk 37), enrollment, mTLS,
renewal, finding the server and the Journal look.

- **Enrollment** ([screens/enrollment.md](screens/enrollment.md)). An 8-character code made on the server with
  `ptt-server enroll-code` and shared as a QR link `ptt://enroll?server=…&code=…&fingerprint=…&key=…&address=…`
  (`parseEnrollmentLink`). The phone creates an EC P-256 key in StrongBox (or the TEE, or software on an emulator)
  and sends a PKCS#10 request with the code (`enrollDevice`). It gets back a certificate signed by the server's own
  CA, its device number, and the CA itself. Nothing is built into the app: a link pins the server's key
  (`fingerprint`, the sha256 of its SubjectPublicKeyInfo), and the CA is kept after enrolling.
- **The connection.** One mTLS client per identity and address (`ServerHttp`), so the phone keeps one HTTP/2
  connection. `ConnectionController` checks it with `me` when the app comes to the front. While the server is
  offline it checks again after 5, 15, 30 and then every 60 seconds, and stops when the app goes to the back. After
  each check that works it asks `serverInfo` (`discovery { fingerprint id key addresses }`, `caCertificate`,
  `version`, `deviceNumber`) and keeps it.
- **Renewal.** In a certificate's last 30 days the app makes a new key and renews with `renewCertificate`
  (`CertificateRenewal`).
- **Home** ([screens/chats.md](screens/chats.md)) and **Settings** ([screens/settings.md](screens/settings.md)).

## Finding the server

A home server's address changes: a new IP from the provider, the phone leaving the home network. The phone looks
for the server again by itself (`ServerFinder`, behind `ServerHttp` on network errors) in this order:

1. **The last address that worked** (`serverUrl`). The request that failed went there.
2. **The addresses the phone keeps** (`KeptDiscovery`): the one it enrolled at, the link's `address=`s, and the ones
   `serverInfo.discovery.addresses` listed, newest first. Each starts 400 ms after the one before, and the first to
   answer wins.
3. **The DHT.** The server publishes a BEP 44 mutable item under its DHT key (`key`) with salt `ptt-server/v1`. The
   value is a record sealed with XChaCha20-Poly1305: its key is HKDF-SHA256 over the fingerprint with info
   `ptt dht seal v1`, and the salt is the AAD, so only who knows the server's fingerprint can read its addresses
   (`DhtRecord`, `Seal`). The DHT is asked at most every 2 minutes, and the addresses in the record are tried as in 2.

**Pushes** (2026-12-08, hen) are quicker than the DHT: every FCM push carries the same sealed record in `data.where`
(base64), and the server pushes `moved` to every phone when its address changes. `takePushedRecord` opens it with the
kept fingerprint, puts its addresses first in the kept list (step 2), and lets the next failure try them at once;
the push then connects as any push does. A phone finds a moved server within seconds of the push instead of after
the DHT's 2 minutes (and the server's own 5-minute check).

The address that answers becomes `serverUrl` and goes first in the kept list. The finder runs only once a fingerprint
is kept: then the mTLS client pins the server's key, so any address that answers is the server.
`DhtRecordTest.opensTheRecordSealedByPttServersOwnTest` opens a record sealed by the server's own test, so the two
repos can't drift apart.

## Phase 2: keys, the encrypted transport and pairing

The server side is `docs/messaging.md` in push-to-talk-server-go; the plan's
"End-to-end encryption" section is the design. The server only routes and stores ciphertext.

### Keys and sessions

- **`CryptoEngine`** (`crypto/CryptoEngine.kt`) is the one door to the Signal protocol: identity key, prekeys
  (signed EC, Kyber last resort, one-time EC and Kyber), PQXDH session start from a bundle, Double Ratchet
  encrypt/decrypt, safety numbers. Android implements it on **libsignal** (`LibsignalCryptoEngine`,
  `org.signal:libsignal-android` 0.108.5 from Signal's Maven repository, content-filtered to `org.signal` in
  `settings.gradle.kts`; its stores are `SignalStore`). The shared tests use `FakeCryptoEngine`, and
  `LibsignalCryptoEngineTest` (androidHostTest) runs libsignal itself on the JVM (the plan's risk check R2): a session
  from a checked bundle, both ways, replay refused, matching safety numbers, forged and untrusted keys refused.
- **One identity key per user**, made by the user's first phone. A phone that finds another key on the server
  (`me.identityKey`) uploads nothing (`KeysState.OtherIdentity`): linking it from the phone that has the key comes
  later; until then it can start over with a new key (`replaceIdentityKey`), which signs out (revokes) the other phones (2026-12-04: a reinstalled phone was stuck until an admin revoked the old install).
- **Upload** (`KeyUploader`): on a device's first connection the identity key, registration id, a signed prekey, the
  last-resort Kyber prekey and 100 one-time prekeys of each kind; a new signed prekey every 7 days (old ones kept 30
  days); 100 more of a kind whenever `prekeyCount` is under `refillBelow`, checked at each start and before each /ws
  connection. `MISSING_KEYS` (the server dropped the device's keys) uploads the full set again.
- **Trust.** A user's identity key is trusted from their QR code (the scanning side), from a pair request that carried
  this phone's secret (the showing side), or, for a contact this phone didn't pair itself, from the server's
  `contacts` until the safety number is compared. A bundle whose identity key isn't the trusted one is refused, and so
  is a message from another key; libsignal checks every bundle's signatures against the key. An
  `IDENTITY_KEY_CHANGED` envelope (or another key in `contacts`) marks the contact "security key changed" until the
  user accepts it.
- **Safety numbers** are libsignal's numeric fingerprints, version 2, 5200 iterations, the user names as the stable
  identifiers: 60 digits in 12 groups of 5, and a QR code `ptt://safety?v=1&n=<scannable, base64url>` to compare.

### The encrypted store

Keys, sessions, contacts, pair requests and messages live in one SQLCipher database, `ptt.db`
(`store/SqlCipherStore.kt`, `net.zetetic:sqlcipher-android`), opened with a random 32-byte raw key that an AES-256-GCM
key in the Android Keystore wraps (`DatabaseKey`). It is a set of named spaces of keys and values (`SecureStore`,
`Spaces`; `MemoryStore` in tests), one table, so no code generator is needed; the plan named SQLDelight, and phase 3's
history can move to tables of its own in the same database. Nothing of it is backed up. The store belongs to one user
on one server: enrolled as another, it is wiped. A database whose key is lost is replaced by an empty one.

### /ws

`RelaySocket` (`relay/`) holds the device's WebSocket, `wss://<server>/ws`, over Ktor on the same OkHttp mTLS client
(which speaks HTTP/1.1 for a WebSocket and pins the server's key). Each binary message is one `ptt.v1.Frame`,
encoded by `relay/Frames.kt` with kotlinx-serialization-protobuf (hand-written classes, one runtime library, no code
generator; `FramesTest` decodes frames the server's Go code encoded and encodes as it does). An envelope is
acknowledged once it is handled; a Send waits for its `SendResult`, whose `server_timestamp` (2026-12-07) is the time
every recipient's envelope got: the phone files its own message there, as the others do (one order on every phone,
by when the server got each message: hen chose "by arrival"), and learns from it how far its clock is from the
server's (`ServerClock`, kept in the store), so a bubble shows when its message was sent on the server's clock
(`TextMessage.sentAt`, carried as the text's `sent_at`; `at` is where it is filed). A dropped connection opens again after 1, 2, 5,
10, then every 30 seconds (with jitter), and a GraphQL call (`prekeyCount`) runs first so the finder follows the
server to a new address. Close code 4001 (this device connected elsewhere) and 4003 (revoked; the connection is
checked again so home shows Register again) stop it. **Foreground only**: `MessagingController.start` and `stop` run
with the app's onStart and onStop; background delivery is phase 3 (FCM).

`Sender` sends one message as the server's rules want: one envelope for each device of the recipient and each other
device of this user (with `recipient_registration_id`), and on `STALE_DEVICES` it drops the sessions with gone
devices, opens sessions with new ones from their bundles and sends again (3 tries).

### Inside an envelope

A `PREKEY_MESSAGE` or `MESSAGE` envelope's ciphertext opens to one protobuf `Content` (`messaging/Content.kt`, only
the phones read it), padded to a multiple of 160 bytes (a 0x80 byte, then zeros): `pair_request` (1: `secret`,
`user`, `identity_key`), `text` (2: `body`, `sent_at`, `id`), `contact` (3, to one's own phones only), `receipt` (4:
`read`, `ids`), `typing` (5: `typing`), and on the copies for the sender's own devices `destination` (15). Later
fields are added the same way and older apps skip them; among them `tell_ask` (49, 2026-12-17: `TellAskContent`
`arrives`, `reads`, `ids`; the sender's "Tell me when" › reads ask in the chat and the messages it covers, queued with
`PushKind.NONE`; the receiver's phone answers with the receipt and a `PushKind.MESSAGE` wake-up whose `push_user` is
the asker; `arrives` is always false since the server watches for It arrives (2026-12-17, `watchArrival` and the
`ARRIVED` envelope), and a `true` from a phone on the build before is still answered; see docs/screens/conversation.md,
Tell me when), `about` (27: the app version) and `colors` (28:
`ColorsContent` `mine`, `theirs`, `at`, `light`, `dark`, `brightAt`: the colours and bubble brightness the sender chose
for the chat, in the sender's words, and `all_mine` … `all_bright_at` (7 to 12): what their Settings has for every chat; sent with `PushKind.NONE` when they change; see docs/screens/conversation.md, Chat colours), and `reply_to` (36: `ReplyToContent` `id`, `item`; beside a `text`, the message, or the one picture of it, that the text answers; also kept in a history item, 9; see docs/screens/conversation.md, Replies). (41 was `battery_ask`, 2026-12-01 to 12-05: removed, the battery goes through the talk room; see docs/screens/contacts.md, Battery.) `battery` (40: `BatteryContent` `percent`, `charging`; the sender's battery to a chat they share it with, -1 when they stopped; `PushKind.NONE`; queued when sharing is turned on and when the phone is plugged in or unplugged, plus -1 when sharing stops (2026-12-02: not on level steps); see docs/screens/contacts.md, Battery), `battery_want` (43: `BatteryWantContent` `on`; the sender shows the receiver's battery in their chat header, or stopped; queued with `PushKind.NONE`; the receiver then sends its battery through the talk room, `RoomBattery`), and on `clip` `save_battery` (8: the talker's phone saw the listener's shared battery low, so the push isn't to bring them into the room), `quiet` (9: a quiet push, kept for the listener as a saved push unless the chat is open there; never with `urgent`), `whisper` (13, 2026-12-16, hen: a push or voice message sent as a whisper, the level 10, 20 or 30, percent of the listener's full loudness; the listener's app turns that voice down to it, `Whisper.gain`, never above the volume its phone is at, its system volume untouched; never with `urgent` or `quiet`; an older app skips it and plays it as always; the chat's Whisper is a way of sending, never a `text` `tone`, so texts go as 0; see docs/screens/conversation.md, Whisper, mock `send-volume/`), on `talk_heard` `whisper` (4, 2026-12-16: it played as a whisper, its `volume` being the one after the gain; "✓ Heard as a whisper at 20%"), and on `text` `tone` (5: 1 sent quietly, 2 urgent, 0 as always; the receiver's notification and bubble follow it, an unknown value is an ordinary message; see docs/screens/conversation.md, Options button, and notifications.md, Quiet and urgent texts), and `seen` on `text` (6) and on a voice message's `clip` (10) (2026-12-07: `SeenContent` `id`, `at`, the newest message the writer's phone had in the chat as they sent it; the receiver draws "wrote from here" over what came between from others; an older app sends none; see docs/screens/conversation.md, Wrote from here). On `about` `urgent_ok` (4, 2026-12-02: whether the sender's phone lets the receiver's urgent pushes through its Do Not Disturb, 1 yes, 2 no, 0 not said; sent with the About whenever it changes, per contact; the receiver keeps it in `urgent_from` and greys Urgent in the chat's options drawer on a no; an older app's silence counts as yes; see docs/screens/conversation.md, Options button). It is all inside the encrypted Content: the server learns nothing, and `ptt.proto` and the GraphQL schema are unchanged.

### Pairing

By QR code in person, by an invite link, or (2026-12-06, hen: one door to add someone) by email:

1. **The Add contact code.** The showing phone asks `pairingToken` and shows
   `ptt://pair?v=1&u=<user>&k=<identity key>&t=<token>&s=<secret>&f=<server>` (`PairCode`): the user name, the
   33-byte identity key, the token, 16 random bytes kept on the phone for a week (`Invite`) and never sent to the
   server, and the first 16 hex digits of the server key's fingerprint (a code from another server is told apart).
   Bytes are base64url without padding. A phone that reads a higher `v` says it needs a newer app. A new code is made
   30 seconds before the old one expires while the screen is open, and once a pair request used it.
2. **Scan and send.** The scanning phone trusts the code's identity key, fetches `prekeyBundles(user, token)`, refuses
   them when their identity key isn't the code's, opens a session with each device and sends a `pair_request` with
   the secret, its user name and its identity key, every envelope carrying the token. Then it calls `confirmPair`
   (`WAITING`).
3. **Check and confirm.** The showing phone keeps the request only when the secret is one of its codes', the user
   in it is the envelope's sender, and the identity key is the one the session came on; then it confirms by itself
   (2026-12-06, hen: one scan pairs both; showing the code was the yes) with `confirmPair` (`PAIRED`), both phones get
   a `PAIRED` envelope, and it says "<user> added you" with **Undo** (unpair), on the page and as a notification
   (`MessageNotifier.addedInPerson`, `Messaging.addedInPerson`). The scanning phone asks nothing either: the scan is
   its user's yes.
4. **By email** (Add someone): `userByEmail(email)` says who has the address; `Messaging.askToPair(user)` asks the
   server for a pairing token of theirs made for this user (`requestPair`, usable only by this user's pair request),
   takes their identity key from `prekeyBundles(user, token)`, and pairs as after a scan with an **empty secret**. Their
   phone keeps a request with no secret as an ask (`PairRequest.asked`), after the same checks of the sender and the
   key, and asks its user ("<user> wants to add you", Add or Ignore; `MessageNotifier.pairAsked`); Add confirms. Both
   sides are **not verified**, the key having come from the server. An ask from someone who is already a contact, or
   blocked, is dropped; one from someone this phone asked too is confirmed at once.

The screens: [Add contact](screens/add-contact.md) (from the pencil, New chat), and New chat, a contact's page and
the safety number in [screens/contacts.md](screens/contacts.md); pair requests are cards in [Chats](screens/chats.md).
A contact's page has the safety number, block and remove; the conversation is its own page (phase 3).

A contact paired by QR is marked verified (both phones, 2026-12-06). `contacts` brings the list in line with the server (unpaired by the other
side, blocked, devices, another identity key). Unpair forgets the contact, its sessions and its messages; block and
unblock only change the server's block and the contact's flag.

### Invites

One link that enrolls a friend and pairs them with whoever invited them (the server's docs/authentication.md,
"Invites"), for a friend who isn't in front of you. **The phones send the invite; the server sends no mail** (owner's
decision, 2026-11-22: enrollment and invitations go from client to client). Made simpler on 2026-12-06 (hen:
onboarding "extremely simple and pleasant"; [screens/invite.md](screens/invite.md), [screens/enrollment.md](screens/enrollment.md)):

1. **Make it.** Home's Invite your family card, or Add contact → Invite a friend: the person's name and email (both
   needed) and `createInvite(email, name, hours: 24)` (`PairingController.makeFamilyInvite`,
   `Messaging.newFamilyInvite`) answers a code and a `passcode`, working once, for 24 hours; the server keeps the
   name, which `invitePreview` gives back to fill in the friend's name. `Messaging.newInvite` builds
   `ptt://invite?v=1&code=…&server=…&fingerprint=…&key=…&address=…&u=…&k=…&s=…&e=…&p=…` (`InviteLink`): an
   enrollment link's server part, the invite code, the passcode, and the Add contact code's pairing part without a
   token, with a new secret kept as an `Invite` with `viaLink`. iOS still calls `makeInvite(email)` (anyone may use
   it, 7 days) until its screen moves.
2. **Send it.** The share sheet opens by itself with "Hi <name>! Join me on Talk…" and the link's web form; Share
   again and Copy send the same; the screen's QR code is the same link, for someone in the room.
3. **A phone without Talk** opens the web page, which offers Google Play with the invite in the install referrer
   (Talk reads it once on its first start: `InstallInvite`, `AppLinks.fromReferrer`) or the APK, copying the invite
   for Paste invite link.
4. **A phone that isn't enrolled** opens it (the app's `ptt://invite` intent filter, a scan, Paste, or the referrer):
   `EnrollmentController.openInvite` pins the server's key from the link, `invitePreview` says who it is from, the
   email it is for and the name the inviter gave, and the wizard goes straight to the join screen: the name filled
   in, the email shown, the gender asked, **Join**. `enrollWithInvite` (the code and passcode, the email, their name,
   the certificate request) makes the user and the certificate in one step. Its pairing token goes into
   `PttSettings.pendingInvitePair` as the inviter's `PairCode`, and `Messaging` pairs with it once the keys are up and
   `/ws` is live, as after a scan. Get ready follows (notifications, microphone, over other apps, Say hi).
5. **An enrolled phone** opens it (the link, or a scan of the QR code in Add contact): Add contact asks "Pair with
   <inviter>?" (`PairingController.openInvite`); Pair calls `acceptInvite` for a token, then pairs the same way.
6. **The inviter's phone** recognises the pair request by the invite's secret and confirms it without a tap: making
   the invite was the decision. It then shows "<name> joined Talk" (`MessageNotifier.joined`) with Say hi and
   **Not them? Remove** (`removeInvitedUser`, the inviter only, for 7 days: the server deletes the user, which signs
   that phone out and unpairs). Both sides mark the contact **not verified**, since a link can be forwarded; they
   compare safety numbers to verify.

**The code is in the link** (2026-12-06, hen: no typed code, no waiting for approval). Until then the six digits went
separately so that the link alone did nothing. Now the link alone lets the friend in, so it is kept small instead:
it works once, for 24 hours, only for the email the inviter typed, and the inviter hears at once who joined and can
remove them. An older link without the code still works: the join screen asks for it.

**The email.** For an invite with one, the friend's account gets that email (shown, locked); for an invite to anyone
the friend may type theirs, or leave it empty. Nothing checks it: no code is sent there. The server names the user
from the email (`dana.cohen`), or without one from the name (`Dana Cohen` → `dana.cohen`); the friend's own name is a
display name (`Contact.displayName`, shown as "Dana Cohen · dana.cohen").

**Signing back in** (2026-12-06, hen): an invite to an email that already has a user signs a reinstall or a new phone
of theirs back in. `invitePreview.account` says so; the phone asks `requestSignIn` with the SHA-256 of a secret it
keeps (`PendingSignIn`), the server mails a sign-in link (`ptt://signin?t=…`, `SignInLink`) to the account's own email,
and `completeSignIn` takes it only with that secret, once, within an hour. The phone then starts over by itself
(`PttSettings.startOverAfterSignIn`) and pairs with the inviter by the invite's token, which OKs the new key on the
inviter's phone ("<name> is back on Talk"); other contacts OK it from the "has a new phone" notification, and history
comes back after each OK ([screens/enrollment.md](screens/enrollment.md), "Signing back in").

### Linking a phone

A user's second phone joins the same account with the same identity key (the plan's "Linked, lost and revoked
phones"), from a QR code the first phone shows, so it needs no admin step and no key ever reaches the server:

1. **Show it.** Settings → Linked devices → **Link a phone**: `createLinkCode` gives an ordinary enrollment code
   for this user (10 minutes, once). `Messaging.newLinkCode` builds
   `ptt://link?v=1&code=…&server=…&fingerprint=…&key=…&address=…&u=<user>&d=<device>&s=<secret>` (`LinkCode`): an
   enrollment link's server part, who shows it, and 32 random bytes that never leave the two phones. It keeps a
   `LinkOffer` (the secret and a new X25519 key) in the encrypted store, used once, answered until an hour past the
   code's end. The code is only shown; it has no Share or Copy.
2. **Scan it.** On the new phone, Scan QR code in the wizard (or the camera: the `ptt://link` intent filter) opens
   it as an enrollment link (`EnrollmentController.openLinkCode`), and once enrolled the code goes to
   `PttSettings.pendingLink`. `Messaging.start` turns it into a `LinkJoin` with its own X25519 key, makes **no
   identity of its own** (`KeysState.Linking`), opens `/ws`, and sends the showing phone a `PROVISIONING`
   envelope: a `LinkRequest` with its public key and an HMAC over it, its user and device number, keyed by
   HKDF(secret, "ptt link request v1"). It sends it again on each connection until answered.
3. **Answer it.** The showing phone keeps a request only from its own user, whose MAC matches one of its offers;
   it drops the offer, and sends back a `LinkAnswer`: its public key, a nonce, and `LinkData` (the identity key
   pair, and each paired contact's name, identity key, verified flag and display name) sealed with
   XChaCha20-Poly1305 under HKDF(X25519 shared secret, salt = the secret, "ptt link seal v1"). Link a phone then
   says "Phone N is linked" (`MessagingState.linkedDevice`).
4. **Take it.** The new phone opens the answer with its own key (another one doesn't open), takes the identity
   key pair with a registration id of its own (`CryptoEngine.importIdentity`), trusts each contact's key as the
   other phone did, verified or not, then uploads its prekeys under that identity like any phone.

The server only relays the two envelopes (it lets `PROVISIONING` through between two devices of one user only).
Without the secret it can't open the answer; with the server's help an attacker who saw the QR code could, which is
why the screen says to show it only to one's own phone. A phone enrolled already whose account's key is elsewhere
(`KeysState.OtherIdentity`) can scan a Link a phone code from Chats (**Scan the code**,
`MessagingController.linkWithScanned`): it drops its unused key and asks the same way.

This differs from the plan's wording (the new phone showing a second QR code with its key for the old phone to
scan): one scan instead of two, with the same end-to-end sealing, since the secret in the one QR code authenticates
both directions. Message history isn't moved.

**Contacts between your own phones.** `Content.contact` (`ContactSyncContent`), sent with `Sender` to the user's own
other phones only, says what one phone now knows of a contact: when a pair is made, accepted, verified or not, or a
key change is accepted. The other phones trust that key and take the verified flag (`takeContactSync`); without it
they would only learn of the contact from the server's `contacts`, not verified. A text sent from one phone already
reaches the others as a copy (`Content.destination`).

## Phase 3: messages and FCM

The server's side is its docs/messaging.md, "Push" and "Presence".

**Texts.** `Messaging.sendText` keeps a `TextMessage` first, with its own `id` (12 random bytes, hex) that is the same
on every phone, as `PENDING`; `deliver` sends it with `PushKind.MESSAGE` and marks it `SENT`. Not connected
(`SocketUnavailableException`, or the server unreachable) it stays `PENDING`: **the outbox**, sent oldest first once
`/ws` is live (`flushOutbox`). Refused (blocked, unpaired) or impossible (their key changed) it is `FAILED`, and the
conversation offers to try again (`retry`). A text that comes in is kept unless one with its id is (a second copy),
and answered at once with a delivered receipt.

**Delivered and read.** `ReceiptContent` (`read`, `ids`) goes back to the texts' sender: delivered when a phone
stored them, read when the conversation is on screen (`MessagingController.openChat` → `markRead`). It wakes no one
but the reader's own other phones (2026-12-06): a delivered one with `PushKind.NONE`, a read one with `PushKind.SYNC`
and `push_user` the reader's own user. The one exception is "Tell me when" (2026-12-17): a receipt that answers the
sender's ask (`TellAskContent`) goes again with `PushKind.MESSAGE` and `push_user` the sender, so their phone wakes
and tells (docs/screens/conversation.md, Tell me when; It arrives is the server's `ARRIVED`). Statuses only go up (`PENDING` < `SENT` < `DELIVERED` < `READ`). A read receipt's copy reaches the
reader's own other phones (`destination`), which mark those texts read and take their notification down. A read
receipt that can't go yet (a notification's Mark as read while offline) waits for the connection.

**Typing** (`TypingContent`) goes with `PushKind.NONE`, only while connected: from when the writing box has the focus
and text, told again every 5 s (`KEEP_WRITING`) until 30 s pass with nothing written (`WRITE_IDLE`; 2026-12-23,
hen; a pause of 6 s used to end it); the next letter starts it again. It stops too when the box empties or loses the focus, when the app goes to the back
(and starts again as it comes back), or by the text itself; the other side shows "typing…" for at most 8 s after the
last one (`TYPING_FOR`). The screens only say when a box is written in and when it no longer is (`Messaging.typing`).

**Presence.** On each connection `refreshPresence` asks `presence(contacts)`, and `Presence` frames on `/ws`
(`RelaySocket`'s `onPresence`) keep `MessagingState.presence` current: the conversation's header says "online" or
"last seen <time>". Settings → Privacy → **Show when I'm online** (`setPresenceVisible`, kept in
`PttSettings.presenceVisible`) hides it both ways.

**Push.** The phone holds no socket in the background. Firebase starts by itself from the resources
`androidApp/build.gradle.kts` makes out of `google-services.json` (the google-services plugin isn't used); its
analytics are off. `Push.register` gives the server the FCM token and whether notifications are on
(`registerPush`, only when one of them changed, kept as `PttSettings.pushRegistered`): when the app comes to the
front, after enrolling, and when FCM makes a new token. `TalkMessagingService.onMessageReceived` gets
`{"kind": …, "where": …}` (`where`: the server's sealed address record, "Finding the server") and calls `Messaging.wake`: open `/ws` unless the app is on screen, take the queue, send the outbox and
pending receipts, close again (at most ~20 s). A wake-up that ends while another still holds the connection (a
burst playing, its reply time, a warm room) leaves it open: the last one closes it (2026-11-27: the server also
pushes a connected phone that is slow to say it plays a burst, so a run of pushes left a line of wake-ups, and each
closed `/ws` under the one before, 15 times in 25 seconds in the server's log). The texts it took show as **notifications**
([screens/notifications.md](screens/notifications.md)) through `MessageNotifier`, which the app sets on the hub; a
conversation on screen reads them instead. The hub (`AndroidPtt.hub`) is one per process, shared by the screens
and the push service.

**Key changes.** A contact whose server key isn't the trusted one shows "safety number changed" in Chats and on top
of the conversation; texts to them fail until the new key is accepted on their page.

Not done yet from the plan's phase 3: the idle battery run, and checking `RemoteMessage.getPriority()` against
what was shown (the server sends HIGH only to phones that registered notifications as on).

## Phase 4: groups

`messaging/Groups.kt`, under `Messaging`; the server's side is its docs/messaging.md, "Groups". Screens:
[groups.md](screens/groups.md).

- **Two lists.** The server's `groups` (owner, members, invited) only routes: group Sends, and prekey bundles and
  pairwise sends between members who never paired. Who reads a group is what its owner's devices say: a
  `GroupStateContent` (id, owner, version, name, a picture of at most 192 pixels a side, the members and the invited,
  each with the identity key the owner trusts for them, deleted), encoded and signed with the owner's identity key
  (`CryptoEngine.sign`), sent as `Content.groupChange` over the pairwise sessions to everyone in it, to whoever just went,
  and (as copies) to the owner's other phones. A phone takes one only when the sender is the group's owner, the
  signature verifies against the key it trusts for them (its own for its user), and the version is newer
  (`max(version + 1, now)`, so the owner's phones stay in order).
- **Readers** (`Group.readers`): the signed members, and the signed invited whom the server lists as members (they
  accepted; the owner's phone then signs them in as members when it sees the server's list). A user only on the
  server's list is never one: editing groups.json adds nobody who can read (GroupsTest checks it).
- **Members this user never paired with** are trusted on the key the owner named, and show as "Added by the owner, not
  verified by you" on the group's page. Their sessions open from the server's prekey bundles only on that key. That
  includes a contact whose pairing never finished (2026-12-06: Hadar's phone kept Sharon's old key from such a pairing,
  so after Sharon started over nothing of hers opened in the group). Each refresh of the groups puts right a phone that
  trusts another key for them than the one every group of theirs names: it trusts the named key and asks the owner for
  the group's history, for what it couldn't open meanwhile (`Groups.trustNamedKeys`).
- **Sender keys.** Each device has one libsignal sender key per group (`Group.senderKeyId`, a distribution id). It goes
  as `Content.senderKey` over the pairwise sessions to readers' devices (and this user's other phones) that don't have
  it (`Group.keyHolders`), never to anyone else; a phone takes one only from a member or one the owner invited, on the
  key the owner named (2026-12-04: one who just accepted sends their key and first message before the others' phones
  have taken GROUP_CHANGED; taken only from readers, it was dropped and nothing of theirs ever opened). A group message
  that doesn't open for want of its author's key is held (in memory) and the key asked for again over the pairwise
  session (`Content.senderKeyRequest`, at most once a minute per key); their phone sends its current key again, and
  what comes after it opens (libsignal can't open what came before). It is
  replaced (a new distribution id, nobody holds it) when a reader goes (left, removed, declined) or the group is gone
  for this user, and when a device that held it is gone from the server's list or re-registered (a revoke).
- **A group Send** is one `SENDER_KEY_MESSAGE` (`Content` with `group` set: a text, or typing with PUSH_NONE) and
  `group_devices`: the server's devices as last listed (`Group.devices`), with the registration id each key holder had
  (0 for devices given no key: the server insists on naming every member device, but those get nothing they can open).
  The first Send, and any after a change, is refused STALE_DEVICES with the members' devices; the new ones get the key
  and it goes again (three tries).
- **ARRIVED** (2026-12-17, made by the server for this device alone, no ciphertext; `sender_user` the contact or
  `group` the group): the arrival watch this phone set (`watchArrival`, `Messaging.sendArrivalWatch`) was answered, so
  "Tell me when" › It arrives fires (`takeArrived`; docs/screens/conversation.md, "How it wakes my phone").
- **GROUP_CHANGED** fetches `groups` again (launched, not awaited in the read loop): invitations appear, groups this user
  is out of turn read only (`Group.gone`), and on the owner's phones the signed members follow the server (accepted,
  left, declined).
- **Group chats** use phase 3's pieces under the chat key `#<id>` (`Group.chatOf`): the outbox, notifications (the
  group's name, each line with its author), typing (`MessagingState.typing` keyed `#<id>/<user>`), unread counts.
  Group texts carry their `author`; there are no delivered or read receipts in groups yet.
- **Anyone on the server** (2026-12-06, hen: groups take anyone): the owner may invite someone who isn't its contact
  (the server lets the owner and the invited reach each other until they answer). Their key is the one this phone
  trusts for them from another group, or the one their prekey bundles give (not verified). A **contact's** invitation
  is joined without asking (`Groups.joinByContact` once the owner's signed change names this user, then
  `MessageNotifier.addedToGroup`: "<owner> added you to <group>" with Open and Leave); anyone else answers it. An email
  nobody on the server has becomes an invite that carries the group (`Invite.group`, `Messaging.newGroupInvite`): once
  the friend joined and paired, the owner's phone invites them, and theirs joins by itself.
- **Not yet:** linking a phone doesn't send the groups' signed state (the new phone lists the groups from the server,
  and takes the state from the owner's next change); MLS if groups grow past 50.

## Phase 5a: talk, the clip path

`talk/` in `sharedLogic`; the server's side is its docs/messaging.md, "Talk" and "Blobs". Screens:
[talk.md](screens/talk.md).

- **A burst** (`Talk.press` / `release`). The microphone opens on the press (`TalkCapture`: 20 ms Opus packets,
  24 kbit/s mono 48 kHz, `AndroidTalkCapture` on MediaCodec's Opus with the echo canceller, noise suppressor and
  automatic gain control; while the button is held, `SpeakerphoneMic` gives the microphone the speakerphone's tuning
  so a voice at arm's length is heard: communication mode with the built-in speaker as the communication device,
  only for the press, then back to the normal mode so playback stays media; not with a headset or during a phone
  call; logcat `TalkCapture` logs the first second's level) and
  `TalkStart` (a new 32-hex burst id, the conversation) goes on `/ws`, once my last burst has let go of its floor
  (up to 3 s: a renewal or a handover would otherwise find my own floor still held). What is recorded before the answer is kept
  and sent first, so nothing of the start is lost. **GRANTED**: the burst is kept in the chat (`Clip`, kind BURST),
  its key goes in an encrypted "clip start" message (`Content.clip`, `ClipContent`, with PUSH_TALK), and each 200 ms
  segment (ten packets) goes as a `ClipSegment`. Release sends the last segment (`last`), which ends the floor.
  **BUSY**: nothing is kept or sent; "Dana is talking" shows. **REFUSED** or no microphone: said, nothing sent.
  **Not connected**, no answer within 3 s, or the connection breaking mid-burst: it goes on recording and becomes a
  voice message (below). The server ends a floor after 60 s (TIMEOUT: the phone lets go) or 3 s after the talker's
  connection dropped (DROPPED: what was recorded goes as a voice message).
- **Segments** (`ClipCrypto`): AES-256-GCM under the clip's own random 32-byte key; the nonce is the index
  (big-endian in the last 4 of 12 bytes: one key per clip, so a nonce never repeats); the authenticated data is
  `ptt clip v1|<clip id>|<index>|<0 or 1>`, so a segment moved to another clip or index, or marked last, doesn't open.
  Inside, the packets, each with a 2-byte length. A clip as a file (`ClipRecords`) is the server's records: a 4-byte
  big-endian length and a `ClipSegment` without its burst id. The phone keeps its clips that way (`ClipFiles`,
  `files/clips` outside backups; ciphertext only, the keys are in the encrypted store).
- **Listening.** `STARTED` (live, from the server) shows who talks (`TalkUiState.talking`, read through the live view); a phone that will play
  answers `TalkAck` (or the server wakes it by FCM after 0.5 s). Segments forwarded on `/ws` and the key from the
  clip-start message meet in an `Incoming`, are opened in order and played (`TalkPlayer`). A gap (a slow phone
  missing forwarded segments), an ENDED without the last segment, or a phone that saw no STARTED reads the clip with
  `GET /blob/<id>` from its start (the server follows a growing clip) and plays from there. One clip plays at a time;
  others queue. Once whole, the clip is kept and its length set.
- **Who plays.** On screen, or with Stay connected: at once. Otherwise only a burst newer than 30 s, and by the
  chat's **When I'm away**: Play aloud asks the platform (`TalkHost.prepareToPlay`) for a talk session, Notify only (or
  a session that can't start) shows a notification with Play and Reply (`TalkHost.talkNotify`).
- **Catch-up** (`CatchUp`, Settings › Talk › Catch up to live): while a live clip plays more than 350 ms behind, the
  pauses are shortened (a pause keeps its first 100 ms), and with Shorten pauses and speed up (the default until 2026-12-06; now Shorten pauses only) the speech plays 1.1 times faster
  (1.25 more than 2 s behind) with the pitch kept (AudioTrack's time stretching), until it is back at 250 ms. A pause
  is a 20 ms frame under about -45 dBFS (`Silence`). Off plays at normal speed. Clips from the history play at normal
  speed.
- **Voice messages** (`Talk.startVoice`, the composer's microphone): the same clip format without the floor, kept
  `PENDING` with its file, then `PUT /blob/<id>?peer=` or `?group=` (resumable: a 409 goes on from the server's
  `Blob-Offset`) and its key in a `ClipContent` (kind VOICE, PUSH_MESSAGE). The outbox sends them as it sends texts.
  Voice messages and bursts get delivered receipts like texts, and notifications ("Voice message").
- **Woken by `talk`** (`TalkMessagingService`): the wake-up runs on in the app's scope. Android 17 lets an app play
  from the background only from a foreground service with while-in-use rights; one started by the push doesn't get
  them, and its sound is silenced without an error (logcat `AudioHardening`; 1.0.3 to 1.2.0 were silent). So:
  - **Talk is ready** (`TalkReadyService`, always; 2026-11-22, hen's idea; its setting from 1.2.3 removed in 1.2.5): a media-playback foreground service started each time the app comes to the
    screen, so it has while-in-use rights. It holds no connection, wake lock or timer, with a silent notification on
    its own least-important channel ("Talk is ready", Stop until the next app open; the channel can be turned off in
    Android's settings and the service keeps working). A woken burst takes transient audio focus through it
    (`TalkReady`, through `AndroidTalkFocus`, shared with the room's dimming; none with Lower other audio while
    someone talks off) and plays as media: the loudspeaker (or the headset in use) at media volume. The focus goes back
    20 s after the last burst came, or after the last clip played (one heard for longer is dimmed for by `TalkDuck`);
    until 2026-12-24 a push heard live in the room off screen kept it, so music could stay low. Never started at boot
    (Android would mute it).
    **Without media rights** (2026-11-25, hen: "i don't hear some times"): Talk is ready started by a push (after a
    restart or an install, the app not opened since) has no while-in-use rights, so Android mutes its media ("AudioHardening
    background playback muted") and refuses its focus. `TalkReadyService.withRights` says whether it was started (or
    started again, from `MainActivity.onStart`) with the app on screen; without them a burst goes straight to the call
    session, and the live room is joined with its audio as call audio (`TalkAudio.playAsCall`, LiveKit's
    `CallAudioType`), since a call session mutes media too. When its chat comes on screen, a room joined that way is
    joined again as media (`TalkTransport.stale`).
    **Heard honestly** (2026-11-30, measured on Android 17 emulators: a room warmed in the background without rights
    was muted by Android for the whole push, the server kept nothing for a phone in the room, and the talker was told
    HEARING). One answer to "may Talk sound now" (`SoundRights`, Android's: Stay connected, or Talk is ready with its
    rights, which a later start from the background no longer clears; Android's own mute reports on the app's players,
    `TalkMuteWatch`), and the rules on it (`HeardRules`, tested): no room for others' sake off screen without rights
    (no warm-up, no room for their push, no linger: `RoomInputs.forOthers`), so the server keeps the push for this phone
    and it plays by its clip; HEARING goes to the talker only once the sound plays unmuted (the room: on screen or with
    rights; a clip off screen: after its first 300 ms played, `MUTE_SETTLE`); a push that can't sound is saved
    (`HeardStatus.SAVED_ASLEEP`, 10, "Saved: phone asleep"; older apps skip it) with the loud "pushed to you · tap to
    play" notice. Off screen without rights a push opens Talk full screen with the screen off, the way a call does
    (the Open Talk when someone talks path, whatever that setting says; Do Not Disturb, a muted chat and low battery
    still stop it), which gives the rights, and it plays once they come (within 10 s); with the screen on (or Talk not
    opening in time) the call session plays the saved push whole, late, by itself (2026-11-30, hen: "plays late by
    itself"), and only a push that can't sound there gets the notice ([notifications.md](screens/notifications.md),
    "Pushed to you"). That part is
    Android's own (`AndroidTalkHost.prepareToPlay`): iOS has no such mute. Shared, for both: HEARING only when
    audible, the saved status, the notice's kind and the room plan's input. A burst being readied keeps the woken
    connection (`Talk.busy`). After a restart or an update (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`), with the right to
    draw over other apps (the floating bar's), Talk opens an invisible screen for an instant (`RightsOnBoot`,
    `RightsActivity`, allowed from the background by that right): Talk is ready started from it has the rights, so
    nothing waits for the app to be opened (2026-11-30, hen: "launch the app in background on boot or on update"; on
    the emulator the rights came after both, and a warmed push then played live as media). A kill by the system sends
    nothing, so the rest above still covers that.
  - **The call session** when Talk is ready isn't running (after a restart until the app is opened, or stopped) or focus is refused: a Telecom talk session (Core-Telecom `CallsManager.addCall`, an incoming audio
    call the app answers itself, "Talk · Family", run by `TalkSessionService` as a phone-call service), in which the
    burst plays as the call's voice (`TalkAudio.inCallSession`: Android mutes media during a call) on the loudspeaker
    (`requestEndpointChange`), quieter than media. It ends 20 s after the last burst.
  - The "Talk playing" notification while it plays, Talk back from it, and the 30 s reply window for hardware talk
    buttons ([notifications.md](screens/notifications.md), "Talk (background)"; `TalkPlaying`, `TalkReply`).
  - **Open Talk when someone talks to me** (off by default, 1.2.5): with the screen off, a voice or video push turns
    it on; on a locked phone the lock view shows the floating window's pieces over black with Dismiss, Push and Hang
    up (2026-12-01, hen; `talk/live/LockWake`, `FrontEvent.LockView`, `FloatingWindows.enterLock`;
    [talk.md](screens/talk.md), "Woken by a push").
  - **The talk widget** ([widget.md](screens/widget.md), 1.2.5): one conversation per home-screen widget; a tap talks
    through `TalkReadyService` (the tap grants the microphone in the background), the next tap sends.
  - logcat `TalkHost` says which path ran; `TalkPlayer` logs the track's usage, route, Android's playback record and
    the volumes. `Messaging.wake` keeps `/ws` until the path's reply time is over (at most 2 minutes). If neither
    plays, the talk notification shows instead.
- **Stay connected** (`StayConnectedService`, Settings › Talk): a foreground service of types microphone and media
  playback, started from the screen, with an ongoing notification and Turn off; `Messaging.keepConnected` keeps `/ws`
  open while it runs. It resumes when the app is next opened after a restart (nothing starts at boot). Its media
  session takes headset and Bluetooth talk buttons with the screen off.
- **Hardware buttons** (Settings › Talk): with a conversation chosen in Buttons talk in, a volume key held more than
  350 ms talks while the app is on screen (a short press still changes the volume), and a headset's button
  (HEADSETHOOK, PLAY_PAUSE, CALL) presses and releases (`talkButton`).
- **Secrets.** The hub's `random` is the system's `SecureRandom` (clip keys and ids; and the pair, invite and link
  secrets, which used Kotlin's default generator before).

Not done yet from the plan's 5a: measuring press-to-hear on two phones (the plan's 0.7 s), R1 on a sleeping Pixel
and Samsung, the 8-hour idle run, and Stay connected's measured cost shown in the setting; the optional chirp when
the microphone opens.

## Phase 5b: talk, the live path

The server's side is its docs/messaging.md, "Live talk": `talkToken(peer | group)` signs a LiveKit token for the
conversation's room (`u-…` for a pair, `g-<id>` for a group) as identity `user.device`, LiveKit's signalling goes
through ptt-server's `/rtc` (mTLS, like `/ws`), and `serverInfo.liveTalk` says whether LiveKit is there.

- **`talk/LiveTalk.kt`** (common): one room at a time. It joins the room of the conversation on screen (or its Talk
  mode, through `MessagingController.openChat`), or of a burst that just started; it leaves 60 s after the last burst
  once that conversation is off screen. `LIVE_OFF`, a refused token or an unreachable LiveKit leave talk on the clip
  path, which always runs.
- **Talk keys** (2026-11-30, hen: one voice key per chat). Each device has one random 32-byte key for its audio per
  chat (index 0–15 of LiveKit's key ring, the slot after its newest key), kept in the encrypted store (`talk_keys`)
  and used for every join of that chat's room. It goes end to end to the conversation (`Content.talkKey`, field 10,
  no push, inside the Signal or group sender-key ciphertext; never in LiveKit's metadata): a new key before the join,
  so the others hold it before the first words; a kept one again after each join, and whenever someone joins. A new
  key is made when the chat's readers or their devices changed (a group's readers and the devices its Send goes to, a
  pair's devices with a session and their registration ids: a reader removed, a device lost, replaced or added; the
  same triggers that replace a group's sender key), and once it is 7 days old (`KEY_LIFE`), checked at each join.
  Keys that come are kept by chat, `user.device` and slot (`talk_keys_in`; the key message is the chat's), and a
  chat's room is given only that chat's keys, on its join and as they come: past 16 chats a device's keys in two
  chats can share a slot, and one would overwrite the other in a shared key ring. A push the server kept opens with
  its chat's key in the frame's slot (its last byte), so one kept under a key replaced since still opens. LiveKit relays only ciphertext. Before, each join made a new key sent after it, and a push right after
  opening a chat lost about its first second (the listener held the old slot only).
  **The trade-off:** one key covers up to 7 days of a chat's pushes, not one join. Someone who recorded LiveKit's
  ciphertext and later takes a member's key (a stolen, unlocked phone with its store) opens every push under it in
  that period. A removed member or a revoked device gets no new key; the one it held opens what it can still capture
  until the next join of each talker (the change is seen then; the server also refuses it a talk token). Calls keep
  their own fresh key per call.
- **`TalkTransport`** is the carrier, so phase 7's QUIC would only replace it. On Android,
  **`talk/LiveKitTalkTransport.kt`**: LiveKit 2.30 with the same mTLS OkHttp client (pinned key and the server's CA),
  frame encryption per sender (`BaseKeyProvider`, no shared key, frames dropped while a cryptor isn't ready), no
  audio handler (the room takes no audio focus and doesn't change the audio mode while it only listens).
- **Other apps dimmed** (2026-11-25, hen: "Sharon now listen to audio on other app and barely hear me"; Settings ›
  Talk › Lower other audio while someone talks, on by default): while someone else's push is heard in the room (chat
  open, the floating window, or in the background), `TalkDuck` (sharedLogic) holds transient audio focus, "others may
  duck" (`AndroidTalkFocus`: usage media, content speech), so music and videos in other apps go quieter. The first
  heard burst takes it; it goes back 2 s (`RELEASE_AFTER_MS`) after the last heard burst ends (its floor's end, all its
  segments in, or the stale-floor limit), so a push right after keeps the music down. Refused: talk plays anyway.
  Own pushes never take it. `AndroidTalkFocus` is the one focus holder for the room and Talk is ready (`TalkReady`),
  so they don't fight: asked when the first takes it, given back when the last lets go. Off: neither takes focus,
  other apps play on at full volume. Some music apps pause rather than dim (their own choice).
- **The microphone** is published only for a burst and unpublished (stopped) after it, so the microphone indicator
  shows only while talking (R3). While in the room the clip records from that same microphone (the track's sink,
  encoded to Opus by `SampleCapture`), so it isn't opened twice. The talker's phone publishes at the press, without
  waiting for the grant; Busy stops it like the clip. LiveKit's track has WebRTC's echo canceller, noise suppressor
  and gain control, and the press takes the speakerphone tuning (`SpeakerphoneMic`) like the clip path. The unmute
  comes first and the tuning after it, off the messaging thread (2026-11-27, hen: "sometimes the partner doesn't hear
  my first words"): Android takes a few hundred ms over the audio mode and route, and that used to pass before the
  unmute, on the thread that also asks for the floor. The log says how long each took ("microphone live in the
  room, N ms after the press reached it", "speakerphone tuning took N ms"). The track is disabled before it is
  published, so nothing of the microphone leaves the phone between the publish and its mute.
  **Nothing but a push is sent** (2026-11-30, hen: no audio packet, not even silence, unless the UI shows me live). The
  engine opens its recorder when the send stream starts, after the pre-publish disable, and Opus DTX sent a silence
  packet about every 400 ms until the first press. `LiveKitTalkTransport.quietNow` ends it: the device module's microphone
  mute around two enabled edges (the second makes the engine stop native recording). It runs on the published track's
  first audio buffer while no press is on (`QuietOnFirstBuffer`, once per publish, off the recorder's thread), because
  the engine started its recorder after the old fixed 150 ms in 3 of 9 publishes (emulators) and packets left until the
  watchdog; a timer stays as the fallback when no buffer came by then, 1 s since 2026-12-24 (at 150 ms it ran beside the
  first buffer, and the second quiet opened the just stopped recorder again).
  **The microphone opens only for a push** (2026-12-24, hen: "why the mic is opening for a brief time when opening a
  chat?"): WebRTC starts the recorder for a new track without looking at its mute, so the phone's microphone came on for
  a moment at each chat opened. `micOpens` (the device module's `setAudioRecordEnabled`) keeps it shut from the publish
  until a press or a prewarm; the recorder that runs meanwhile hands out silence, 10 ms at a time.
  `probeAudio` is the watchdog: every 2 s it reads the outbound `packetsSent` and `bytesSent`, muted or not; growth with
  no push of mine live (and none ended in the last 2.5 s: the 300 ms tail) is logged as a warning and made quiet again;
  debug builds log each quiet tick (`quiet: +0 packets, +0 bytes`). The transport tells LiveTalk when its microphone
  appears or goes (`TalkTransportListener.micChanged`), so `micReady` and Push's ring follow it.
  **It lingers after a push** (2026-12-24, hen: "keep the microphone warm but muted for 10 seconds after push"): with the
  setting below off, each end of a push prewarms the recorder for 10 s more (`MicLinger`, `lingerMic`), muted and sending
  nothing, so the next push of a quick back and forth goes live at once. A new push starts the time over. It closes when
  the time ends, the chat is left, or Talk goes off the screen (looked at every 250 ms: a recorder in the background needs
  Android's microphone service); not while this phone saves its battery.
  **The recorder is prewarmed** (Settings › Talk › Keep the microphone ready while Push shows, off by default since 2026-12-06 (on before); hen:
  "every time the button is visible, open the mic to be able to push quickly"): `LiveKitTalkTransport.prewarm` calls
  the device module's `prewarmRecording()`, which starts the Java AudioRecord and its thread without the native and
  client flags, so no sample reaches the engine or the encoder until a press, and nothing is sent (the engine's own held-recorder path, `requestStartRecording`, leaked
  packets and aborted the app on a native stop; it is gone). It runs when `quietNow` has finished (after a publish,
  by the first buffer or the timer, and after the watchdog's quiet, 100 ms later because the edges' native stop lands after `quietNow` returns and would close a recorder prewarmed before it) and at the end of every push's muting job in
  `setTalking(false)`, which every end arrives at: a release, the Mute button (it stops transmission) and a
  hands-free stop. So the microphone is ready again after each push. It runs off the main thread (the call blocked
  122 to 749 ms on the emulator), one at a time, never while a push is on, without the quiet lock, and logs "microphone
  prewarmed (...): result, N ms". `disableAudioPrewarming` stays true (LiveKit's own room-level prewarm is not used;
  the transport calls the device module directly). `releaseMic`, `leave` and `listenOnly(true)` call
  `requestStopRecording()`, which closes a prewarmed recorder; the switch turned off does the same
  (`keepReadyChanged`, from `TalkApp`), turned on it prewarms. A prewarm buffer may fire `QuietOnFirstBuffer` once after
  a timer fallback; that edge is harmless. Where Push shows is `RoomPlan` → `LiveTalk.prepareMic` → `prepareAudio(on)`;
  with the bar gone, or the screen off or locked, `Messaging.pushShowing(null)` releases the microphone, so the green
  dot goes with the button. The floating bar's Push (since 2026-12-19, with no bar outside the app, the floating chat's
  drawer's Push: docs/screens/notifications.md, "No floating bar") also keeps the microphone service type while it shows
  (`PushRuns.holdMic`, from `Messaging.pushShowing`), so the recorder isn't silenced in the background. Off, the
  recorder opens only on a press.
  **Later: Talk owns the microphone.** Instead of LiveKit's recorder, Talk keeps its own AudioRecord (voice-communication
  source) open while Push shows and reads it into a one-second ring; LiveKit's device module opens no recorder
  (`setAudioRecordEnabled(false)`) and takes 10 ms at a time from the ring through the track's audio buffer callback,
  only while a push is live. Tried on the emulator on 2026-12-01 (scratch only, never committed): on the emulator its
  best presses were about 10 ms faster than prewarm's; the medians (20 vs 65 ms) are within that emulator's noise. Its
  real gain is that the recorder never closes between pushes, so a press right after a release never waits for it to
  reopen. No packet left the phone while idle (24 idle checks); no crash. About 300 lines, all Android-only
  (`LiveKitTalkTransport`). Not chosen now because prewarm is LiveKit's own path and far smaller. Before it can ship it
  needs an S25 test: echo cancelling with the room on the speaker, Bluetooth and wired headsets, another app taking the
  microphone, and a longer idle run (150+ checks).
- **Hearing.** A listener in the room with the talker waits up to 400 ms at STARTED for the talker's live audio to
  decrypt (`hearsLive`); if it does, the burst's clip is kept but not played (and acked). If the clip's segments have
  come by then, the clip plays, from its first segment, and that talker's live track for this burst is silenced, so
  the two never play over each other. If neither has come, the phone goes on waiting for whichever comes first (it
  acks at 400 ms, so the server doesn't wake it by FCM): the live track used to be silenced at 400 ms whatever
  happened, and a room-only push whose microphone opened late was then not heard at all. A talker who isn't in the
  room is not waited for. While a burst's way of playing is being decided (this wait, or readying a talk session
  off screen, which takes seconds), its segments wait (`Incoming.deciding`); they used to be taken unplayed, and the
  clip then began after them.
- **Debug readout.** In Talk mode a debug build shows "Live: in the room", then "Live: heard 230 ms after the press"
  (STARTED to the first decrypted live audio on this phone).

Not done yet from the plan's 5b: R3 on the real setup (LiveKit on hen-server, UDP 7882 from 4G, the microphone
indicator), the 4G press-to-hear against 0.3 s, and the packet capture.

## Phase 6: calls

The server's side is its docs/messaging.md, "Calls": `callToken(call, peer | group)` makes the call's own LiveKit room
`c-<call id>` (at most 8 devices) and signs a token for it. Everything else is end to end between the phones.

- **Signalling** (`Content.call`, field 11, `CallContent`): INVITE (a new 32-hex-digit id and the call's fresh 32-byte
  media key, voice or video, sent with PUSH_CALL), ACCEPT, DECLINE, BUSY, HANG_UP, RECORDING. Sent as ordinary
  messages to the conversation, so the user's own other phones get copies.
- **`calls/Calls.kt`** (common): one call at a time. The caller sends the invite and waits in the room; nobody in
  it after 45 s is No answer. An invite rings for 45 s; one older than 30 s when it comes (the phone slept) doesn't
  ring and is a missed call; one that comes during a call is answered BUSY. Answering joins the room and sends ACCEPT,
  whose copy makes this user's other phones stop ringing ("Answered on another phone"); DECLINE's copy too. A
  one-to-one call ends when either side hangs up, declines, is busy, or leaves the room; a group call ends for a phone
  when it hangs up or is the last one in the room (the caller's hang-up while ringing stops the ringing). A call
  releases Talk and leaves the talk room first.
- **The call log** is in the chats: each call is a `TextMessage` with `call` (`CallEntry`: video, `CallOutcome`,
  length), keyed by the call's id. A missed one is unread. Its chat's row on the Talk screen says it in red (the Calls tab, which listed them, is gone
  since 2026-12-02).
- **`calls/LiveKitCallTransport.kt`** (Android): LiveKit with the same mTLS OkHttp client, the call's key as
  LiveKit's shared key (frames dropped while a cryptor isn't ready), LiveKit's own audio handling (focus, call audio
  mode), the camera and microphone published at join, video in LiveKit's simulcast layers.
- **Telecom** (`CallServices.kt`): every call is a Core-Telecom call (incoming or outgoing), so the system rings and
  routes it and keeps the process; `CallService` is its phone-call foreground service (with the microphone and camera
  types when allowed) and ongoing notification; an incoming call has a full-screen notification; a push that wakes
  the phone for a call keeps the process while it rings. Telecom's own answer and disconnect (a headset, the car) act
  on the call. The one registration (`Telecom.kt`) is shared with the talk session; the audio mode's owner
  (`AudioOwner`) and the host callbacks' order (`CallHostOrder`): docs/screens/calls.md, "Ringing outside the app".

- **Save calls** (6b; Settings › Calls: Off, Ask each time, Always; `TalkSettings.saveCalls`): with Always, saving
  starts once someone else is in the call; with Ask each time the call screen asks then. `Calls.setRecording` starts
  the transport's recorder and sends RECORDING, so everyone shows the badge; the file's name goes on the call's entry
  (`CallEntry.savedAs`). **`calls/CallRecorder.kt`** (Android) draws the call picture (the others' cameras in a grid,
  this phone's own in a corner, from the room's own EGL context) into one hardware H.264 encoder at 720×1280, 30 fps,
  and mixes every voice (each track's sink, 48 kHz mono, summed every 20 ms) to AAC, in an MP4 in the app's private
  `files/calls/`; a voice call saves the audio only. It leaves the app only through Share (a FileProvider for that
  folder alone).

- **Kept calls** (2026-11-22, hen: the server keeps a call only while someone records it; [calls.md](screens/calls.md),
  "Playing a kept call"): Save also asks the server to keep the call (`recordCall`; Stop is `stopRecordingCall`).
  `Calls` reads the LiveKit room's metadata to know while the server keeps the call (no badge is shown), and keeps
  the call's key on the entry (`CallEntry.keptKey`) once the server kept it. **`calls/LiveKitFrames.kt`** undoes LiveKit's frame encryption
  (PBKDF2-SHA256 of the key's base64 with salt "LKFrameEncryptionKey", 100 000 rounds, AES-128-GCM; the clear header
  as authenticated data; H.264 unescaped first), **`calls/KeptCallFile.kt`** downloads and decrypts each track blob
  and **`calls/Matroska.kt`** writes one file without re-encoding. The player is one ExoPlayer per person over that
  file. `tools/keptcall` makes the test fixture with Go's own crypto, so the decryption is checked against another
  implementation.
- **Download saved calls** (2026-11-23, hen; Settings › Calls › Save calls › Download saved calls): when a call this
  phone saved ends, `TalkApp` schedules **`CallDownloads`**, a WorkManager job (the Wi-Fi and/or charging terms from
  `TalkSettings.autoDownload*`) that reuses `loadKeptCall`/`saveKeptCall` to download and decrypt the kept call into
  the chosen folder once the server has it, retrying until then. A saved call's id is recorded in
  `TalkSettings.downloadedCalls` (`Messaging.markCallDownloaded`, by both the worker and a manual Save), and its
  **Save as file** button is then hidden on the Calls-tab row and in the player (2026-11-24, hen).

- **H.265 video** (2026-11-22, hen; Settings › Advanced › Call video format): `LiveKitCallTransport` publishes the camera in H.265
  with VP8 as LiveKit's backup codec when chosen and the phone has a hardware HEVC encoder (`hasHevcEncoder`). The
  frame cryptor keeps the first slice segment's 2-byte NAL header clear and escapes the rest as for H.264
  (`LiveKitFrames`); a kept call's H.265 track goes into the file as V_MPEGH/ISO/HEVC with its hvcC.

Not done yet from the plan's 6: R4 (HEVC; calls and saving use H.264 and LiveKit's default codec now); the 720p cap
set explicitly; the tests on phones (a call ringing a sleeping phone, three on 4G, a saved call played from Share).

## Quick talk (1.1.0)

The app opens on the **Talk** tab ([quick-talk.md](screens/quick-talk.md); 2026-11-22, hen: the main screen is push
to talk): a pager of the contacts and groups marked Quick talk, each with the hold-to-talk circle. The marks are
`TalkSettings.quickTalk` (an ordered list in `PttSettings`, per phone), the last page `quickTalkPage`. Since
2026-12-02 every chat is on the Talk screen, and since 2026-12-04 the marks are gone (hen: "remove the 'show in talk
screen' from contact settings"): `TalkSettings.quickTalk` and `QuickTalk` were removed, and only `quickTalkPage`, the
chat on the stage last time, is kept. Pressing on a page
is `Talk.press` in that chat, as in Talk mode.

## Push-to-video (1.4.4)

2026-11-22 (hen): a press can send the camera with the voice (a Talk screen's Video, off by default). It goes in the
same burst, through the same encrypted clip path (live, woken, from the history), so the server doesn't change: the
"clip start" says `video`, and every packet is tagged (`TalkVideo`): the Opus packets as before, and the camera's
frames in pieces of at most 3 KB, a segment cut early so it stays under the server's 16 KB. The camera is the front
one into a hardware encoder (`AndroidTalkVideoCapture`), 640×480, 15 fps, 350 kbit/s (a minute fits the 4 MB clip),
frames as captured with their rotation. One format per burst: H.265 only when Settings › Advanced › Call video format is H.265,
this phone has the encoder and every other phone in the chat said it decodes H.265 (`ContentCodec.caps`, on every
message, end to end); otherwise VP8, or H.264 (which every phone decodes) where VP8 can't be set up (the S25 has
only Android's software VP8, which refused the encoder's settings). The listener splits the packets, plays the voice (without catch-up, so the
pictures keep up) and draws each frame when the voice gets there (`AndroidTalkVideoOut`), on the Talk screen or in
the reply bubble (its own Video switch, off by default).

## App updates (1.2.0)

The release app updates itself from this repo's GitHub releases (2026-11-22, hen), and the **server** tells it when:
ptt-server reads GitHub's latest release every hour (pre-releases skipped) and, on a tag it hadn't seen, sends every
device an `app_update` data push (normal priority, kept 7 days). The phone never asks GitHub for releases and never
looks on a timer. `AppUpdate` (sharedLogic) decides what is offered (`offer`: a newer version, an https APK, a real
SHA-256) and whether a push notifies (`notify`: once per version); `UpdateMachine` (sharedLogic, step 8's second sweep)
the states and what comes next (a check's answer, the background work's step, the installer's answer). `AppUpdates`
(androidApp) downloads, checks the file and installs:

- **When it looks:** on an `app_update` push (`TalkMessagingService`), each time the app comes to the screen
  (`MainActivity.onStart`), and on Settings › App updates › **Check now**: the server's `appRelease` query (version,
  APK address, size, SHA-256, notes), compared with the app's own version.
- **Automatic** (Settings › App updates › Install updates automatically, on by default; 2026-11-22, hen: updates with no
  intervention): after a push, or when the app opens and the server has a newer release, `UpdateWorker` (WorkManager:
  network, battery not low) downloads and installs it in the background. It installs only when nothing is going on
  (`AppUpdate.quiet`: no call, no talk playing, queued or held, no live room) and the app isn't on screen, and tries
  again every few minutes otherwise; installing restarts the app. The session asks for no confirmation
  (`USER_ACTION_NOT_REQUIRED`, and update ownership on Android 14+). Android grants that to an app updating itself
  that holds `UPDATE_PACKAGES_WITHOUT_USER_ACTION` (in the manifest since 2026-11-28, hen: "auto update without
  interaction"; before it Android ignored the flag and asked every time) and targets a recent SDK, whoever installed
  the version on the phone. What a phone still needs, once: Install unknown apps turned on for Talk (Android's own
  switch, which no app can turn on), and Samsung's Auto Blocker off where it is on. When Android still wants the user, its screen isn't popped from the background: the
  notification "Talk 1.3.0 is available. Tap to update." opens it. Install unknown apps off: the notification too,
  once per version. Off: a notification once per version, and the update starts on its tap.
- **Seeing it** (2026-12-12, hen): while an update downloads, a quiet notification shows its progress (the same
  "Downloading Talk x… n%" as Settings), gone when the download ends. After an update Talk installed itself, Android's
  `MY_PACKAGE_REPLACED` (`RightsOnBoot`) brings "Talk updated to x" (`AppUpdates.onReplaced`; the version is kept when
  the install session is committed and dropped if it fails). An install by hand (adb, a browser) shows nothing.
- **Sound** (2026-12-02, hen): the update notification is on `app_updates_chime` with Talk's sound, as every incoming
  notification is: `messages_chime`, `talk_chime` (missed pushes) and `calls_missed_chime` too, those three kinds
  following Settings' Notification sound ([screens/notifications.md](screens/notifications.md), "Sound").
- **Offer:** a home card on Talk and Chats with **Update**; Settings says where it stands (up to date and when it
  looked, downloading with a percentage, installing, failed with why).
- **Update** (the card, the notification's tap, or Settings): with Install unknown apps off for Talk, Android's page
  for it opens first (then Update again). The APK is downloaded to the cache, its SHA-256 checked against the
  server's, and it must be this package, a higher version code, and signed with the same key. Then PackageInstaller
  installs it; when Android asks, its confirm screen shows. The app restarts on the new version with its data and
  enrollment.
- **Test (debug) builds** update themselves from CI, never from a release (another key; 2026-12-12, hen: "i want the
  test release to auto update also"). Their source is the rolling `debug-latest` prerelease, the newest build of main,
  signed with the same Mac debug key. The server reads debug-latest every two minutes and pushes `app_update` when it
  changes, and `build.yml` tells it at once after publishing (a `test-build` dispatch to the server's repository with
  the `SERVER_DISPATCH_TOKEN` secret, run by the server PC's runner; ptt-server's docs/install.md, "Test builds"), so
  a merge reaches them minutes after; they also ask GitHub's
  API each hour (WorkManager, the same constraints), each time the app comes to the screen, and on Check now. A debug build's version code is
  1000000000 plus ten for each of main's commits it is built on, and one for each of a branch's own, nine at most
  (`build.gradle.kts`; "fast" too; a shallow clone or `-PversionCode` keeps the release code), and `build.yml` writes it in the release's notes ("Version code: N"):
  `AppUpdate.testBuildOffer` offers it only when higher than the phone's, with the asset's SHA-256 from GitHub's
  `digest`. A Mac build of a branch is higher than the main it came from, and main's next build is higher than both
  (2026-12-23: branch commits used to count as main's, so a phone with a branch build stopped updating). Then it downloads, checks and installs exactly as a release would (automatic or Update, Settings' rows),
  shown as "1.4.84 build 5123". On any `app_update` push it looks at debug-latest, not the server's release. It
  registers with `registerPush`'s `testBuild`, so the server pushes only test builds for main (2026-12-12, hen: "update
  only my phone"). A branch's build (its code doesn't end in 0, `AppUpdate.branchBuild`) isn't replaced by itself
  (2026-12-23, hen): main's next build shows as the home card and a notification, once per build, and installs when
  Update or the notification is tapped, whatever Install updates automatically says. After that updates are automatic
  again. Installing an older build over it by hand
  needs `adb install -r -d` (the data stays); never raise a version code for it, or the phone stops updating.
- **The Play build** (build type `play`, 2026-11-30, hen: Google Play's internal testing; `./gradlew
  :androidApp:bundlePlay`, and each release attaches `talk-<version>-play.aab`): the release build without updating
  itself, as Play's rules ask. `src/play/AndroidManifest.xml` removes `REQUEST_INSTALL_PACKAGES`,
  `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, `ENFORCE_UPDATE_OWNERSHIP` and the install receiver; `R.bool.self_update`
  is false, so `AppUpdates` does nothing. Play updates it. The release key is only Play's upload key: Play signs the
  build with its own app signing key, so a Play install can't update a GitHub install (or the other way); moving a
  phone to Play is uninstall, install from Play and enroll again.
  Its updates go through Play, one tap (`PlayUpdates`, Play's in-app updates; 2026-12-04, hen: "make the one tap to
  install" instead of waiting hours for Play's auto-update, then "download in background": Play's flexible flow, not
  the immediate full-screen one). The server knows of a release before Play's cache on the phone does, so what the
  server says shows at once: the `app_update` push notifies "Talk 1.5.0 is available. Tap to update." when
  `appRelease` is newer than the app (`PlayUpdate.newer`), and the home card and Settings › App updates show the same.
  The tap (`PlayUpdate.asked`) opens Play's "Update?" dialog when Play has the build (one tap; Play downloads it in the
  background while Talk goes on, Settings shows how far), else Talk's page in the Play Store, which makes Play look
  again and whose Update is the one tap. When the download ends it installs by itself (`completeUpdate`; 2026-12-23,
  hen: no second tap to install; Google recommends asking before the restart, but doesn't require it), as soon as it
  cuts nothing off (`PlayUpdate.downloaded`, looked at every 2 s by `PlayUpdates.installWhenFree`): no call or talk,
  and Talk off screen (it installs with nothing to see) or on home or App updates with no pictures left unsent (Play
  shows its full-screen install and reopens Talk). Until then, in a chat, filming or in a call, the home card and
  Settings say "Talk 1.5.0 is ready to install" with Restart, which installs it now. A downloaded build found as Talk
  opens (its process was stopped before installing) waits until Talk is left. If Play fails to install it off screen,
  a notification offers Restart. Play's own dialog can't be skipped: Play always asks once. Opening Talk by itself (`PlayUpdate.opened`) offers Play's dialog once per
  version and only when nothing is going on. Nothing is required: the dialog can be declined, and the card stays.
  Play has a build a few minutes after it is uploaded to a testing track; its in-app answer can lag behind for hours,
  which is what the Store page covers.
  The Release workflow uploads each release's bundle to the internal track as a completed release (2026-12-04, hen:
  testers' phones update by themselves, nobody approves), through the Play Developer API with a service account whose
  JSON key is the `PLAY_SERVICE_ACCOUNT_JSON` secret; without it, it uploads nothing. Testers join once from the
  internal track's opt-in link and install Talk from Play; Play's auto-update does the rest.

## Android Auto (1.3.0)

Conversation notifications with Reply and Mark as read for any car, and a Car App (messaging) whose tiles talk from
the car's microphone and end by themselves when the speech does (Silero VAD on LiteRT from Play services, or in plain Kotlin; `VoiceEnd`):
[android-auto.md](screens/android-auto.md). The same `SpeechDetector` and `VoiceEnd` can later end the phone's Talk
back and widget bursts (not turned on there).

## Pictures (2026-11-24, hen)

Each user can have a picture: an illustration of their face, made on their own phone, cut out on a clear background and
drawn wherever the letter circle was (chats, the chat list, the reader circle, the floating window,
calls). People without one keep the letter circle. Since 2026-12-15 every face is cut by a circle (hen: "in all the app, the circle should crop the face … a little bigger so the image will start at the bottom of the circle but avoid to crop the hair"): drawn 1.03 times as big from its bottom middle, so the shoulders fill the circle's bottom and the hair's top stays inside (`circled` in `ui/face/Faces.kt`, applied as each picture is decoded, so the floating window has it too).

- **Made on the phone only.** A selfie or a photo from the gallery is the input and is never kept or sent (the camera
  writes it to `cache/selfie`, which is read once and deleted). ML Kit finds the face; the head and shoulders (about 2.4
  face widths) are cropped to 384 px; MediaPipe's selfie segmenter (Apache-2.0, bundled, 250 KB) gives the outline,
  firmed up, softened and faded out at the bottom; a style model draws it; the result is a 256 px WebP with alpha,
  about 15 KB (`FaceMaker`).
- **The passport portrait** (2026-12-14, hen: "more resemble the real person and less cartoon"; "it should look like
  a passport photo, but inside a circle … the neck and a little shoulders … only the circle cut the image"; "the
  background should be transparent, zoomed a little, more face, less shoulders, don't crop the face or the top of the
  hair"): drawn first, with DCT-Net below as the fallback when it can't be (no network, ML Kit outlines no face, too
  little memory). Stable Diffusion 1.5 on the phone (`Portrait`): a 50/50 merge of Realistic Vision 5.1 and
  DisneyPixarCartoon768 (no LCM-LoRA since 2026-12-15, hen: "test the normal model without the shortcut"), 25 DPM++ 2M
  Karras steps at classifier-free guidance 7, the like-the-photo/like-the-words dial setting the IP-Adapter's scale
  (1.0 to 0.5, a graph input), img2img at strength 0.9 from a passport
  canvas (the head cut-out on grey with a simple neck and shirt, `PortraitCanvas`; the head from a crop of its own, 512 px, cut by MediaPipe's multiclass selfie segmenter (hair, face skin and glasses only, each pixel given to the nearest face, within 0.75 face heights and above the chin, `PortraitHead`: a concert selfie kept the crowd and the next person's face; downloaded with the portrait set), with the face 0.62 times as big as the picture's and the eyes halfway down, held only below the jaw and to the piece joined to the head, so tall or curly hair isn't cut: hen's first portrait on the S25 lost his curls; its light evened out first, `PortraitLight`: the face's shadows partly flattened, its skin brought to the same brightness and about a third of a colour cast taken out, the skin kept warm, hen: "can you make the lightning even on all images?"; gentler since a red stage light came out grey-green), the person kept by IP-Adapter
  full-face (CLIP ViT-H in the same graph) from the head alone; the prompt ("a person") is stored; with the prompt box's words (hen: "yes, add the prompt box") the prompt is the passport framing, the words (Hebrew translated by ML Kit on the phone), then the background, cut to 77 tokens (`PortraitPrompt`, `ClipTokens`), and CLIP's text encoder runs on the phone (fp16 QAIRT on the S25, int8 LiteRT elsewhere, tools/face/sd/textenc.py), downloaded only the first time words are given. Then MODNet's matte held to the selfie segmenter's person and its biggest piece, the grey background
  un-mixed from the edge, and framing: the face 52% of the square, centred on the face, the hair's top 5% down
  (`PortraitMatte`, `PortraitSteps`: the arithmetic, tested on the JVM). A debug build keeps each step's picture in Android/data/<app>/files/portrait/ (`PortraitDebug`). The expressions bend the portrait itself
  (`Expressions.onPhoto`). The head is drawn as the photo has it (turning it is gone, 2026-12-15).
  Models, 1.7 GB, only this phone's set and only the first time a face is generated (hen: "download first only when
  trying to generate face"), pinned to a Hugging Face commit and checked by SHA-256, resumed when cut: on the S25
  (SM8750) QAIRT 2.40 context binaries from `hencohen83/talk-face-sd15-qnn-sm8750` (UNet and image encoder w8a16,
  VAE and MODNet fp16; `QnnPortrait`, `src/main/cpp/qnn_graph.cpp`), elsewhere LiteRT dynamic int8 on the CPU from
  `hencohen83/talk-face-sd15-litert` (about 22 s on an M5; RAM about 3 GB for the UNet). No ONNX Runtime (hen: "don't
  add onnx"). `tools/face/sd/` builds both sets; `litert_pipeline.py` and `canvas.py` are the reference the Kotlin
  follows. The models' licences are non-commercial or OpenRAIL-M (hen: "my app is for non commercial use").
- **One style**, Soft: DCT-Net (menyifang/DCT-Net, Apache-2.0: 3d), converted to LiteRT fp16 at 384 px by
  `tools/face/` (3.25 MB). Painted, Hand-drawn (DCT-Net) and Ink (Informative Drawings) were offered too until
  2026-12-06 (hen: "use only the first style, remove the other styles"); a phone deletes their downloaded models. Anime
  was tried and dropped: it changed the eyes too much. It runs on LiteRT from Play services, 4 threads.
- **Downloaded on first use** from the app repository's release `face-models-1`, as the Your picture step opens,
  with a progress ring. Without a network the step still opens and Skip
  works. The fast build carries them in its assets for testing.
- **Head only** (2026-11-24, hen): below the jaw line (ML Kit's face contour) the outline fades out over a few
  pixels, and only what joins the head is kept. The segmenter marks every person, so in a crowd it marked the whole
  picture (2026-12-13, hen: a selfie at a show came out with the people behind, cut by straight lines): the outline is
  kept only inside the chosen head's room (`HeadShape`), an egg around the framed face, the jaw's width plus the hair
  and the ears (hen: "also include the ears") down to under the nose, narrowing to the cheeks below them, soft at
  its edge.
- **No outlines from ML Kit**: it outlines only the most prominent face, so a picked face is looked for again close
  around it, on a grey border (a selfie's forehead at the photo's edge). When it still has none, 3DDFA_V2's 68 points
  (`HeadShape.partsOf`) give the jaw and the expressions' points, even with turning off; before, the jaw was a V and
  every expression came out as the same face.
- **The same frame for every face** (2026-12-07, hen: "the eyes of every face will be at the same position … same face
  size for all"): the crop is turned so the eyes are level, scaled so they are a quarter of the picture apart, and
  placed so their middle is at the centre across and 45% down (`FaceFrame`); without eyes, the old 1.9 face sizes.
  The style model sees the crop 0.7 times smaller around the eyes, on white, and its drawing is scaled back
  (`FaceMaker.MODEL_FACE`): DCT-Net draws a small face as a 3D cartoon and a big one nearly as the photo, and with this
  frame faces came out looking like the photo (2026-12-11, hen: "it suppose to look like 3d animation cartoon").
- **Looking straight** (2026-12-07, hen: "use 3ddfa_v2"): 3DDFA_V2 (cleardusk, MIT; the LiteRT port
  litert-community/3DDFA-V2-LiteRT, 6.6 MB, plain CPU kernels since its fp16 weights don't run on XNNPACK) reads the
  face in a 120 px square into its pose and 68 points in 3D; the crop is warped (thin-plate spline) from those points to
  the same face with no turn to the side, its eyes at FaceFrame's place, a ring around the head moving rigidly so the
  hair goes with it (`FaceTurn`). After hen's first try (2026-12-08: "making the face very distorted"): each axis keeps
  the model's own scale (one scale for both stretched every face), the nod is kept (its guess is rough), the inner lips
  are left out of the spline, and at most 25° is made up. A switch on the screen turns it off for a photo (2026-12-08,
  hen: "togglable"; `FaceMaker.prepare(turn)`). Since 2026-12-15 off and the switch gone (hen: "remove the turn face
  feature, it is not working good": a flat warp can't show the hidden side, so it bent the face, and the drawing kept
  it); 3DDFA_V2's 68 points still stand in for ML Kit's outlines when there are none. The far side's jaw points are left out past 20° (hidden behind the cheek). Past 40° the face is still
  drawn, with a muted line asking for a photo facing the camera. Its shape and expression bases derive from the Basel
  Face Model, which is non-commercial (hen chose it anyway, 2026-12-08: family use). Downloaded on first use from the
  release `face-models-2` (hen: "both models should be downloaded on first use"), checked by SHA-256; without it, a face
  is drawn as the photo has it.
- **Many faces in a photo** (2026-12-07, hen): ML Kit finds them all (biggest first, down to 5% of the photo); with more
  than one the photo is shown with a ring on each to tap (`FaceFrame.hit`); faces under 64 px get a dashed ring and a
  line that they are too small. ML Kit gives contours only for the most prominent face, so the picked one is found again
  in a crop around it (`FaceMaker.findFaces`, `closer`).
- **Expressions** (2026-11-24, hen: "used as emoticons"; remade 2026-12-07, hen: "use better approach", "exaggerated in
  a cartoon way"): smiling, laughing, sad, surprised, winking, angry. As cartoon-avatar work does (GenEAva), each is
  made on the photo first and drawn after, so the style redraws the new mouth, cheeks and eyes. `FaceMotion` moves
  ML Kit's lip, eye, brow, nose and outline points by FACS action units (smile: lip corners up and out, cheeks up, lower
  lids up; sad: corners down, inner brows up; angry: brows down and in, lids narrowed; surprise: brows up, eyes wide,
  jaw open; wink: one eye shut) and warps the photo with a thin-plate spline through them, the nose and the picture's
  edges kept; a photo that smiles already gets less smile. An open mouth's inside (teeth for laughing) and a shut lid
  are painted on the photo (`Expressions.onPhoto`). The motion is 1.6 times a real face's by default; a slider for
  each face (2026-12-07/08, hen: "let me pick the motion in a slider", "a level for each face") sets it from 0.6 (Real)
  to 2.6 (Cartoon) and draws that face again (`FaceMaker.drawOne`). Nothing learned beyond the style model, so no licence question. Each is a 256 px WebP with alpha.
- **Faces as messages and reactions.** `TextContent.face` (the Expression code + 1) sends one of the sender's faces;
  its `body` is the matching emoji, which apps without faces show. `ReactionContent` (field 22) reacts to a message
  with one of the reacter's faces (0 takes it back). Each phone draws the face from the sender's own set, so only its
  owner can send it. The set travels with the picture (`ProfileContent.faces`, about 12 KB each, only where the
  picture's bytes go); `faceCount` lets a phone with fewer ask again (`needPicture`).
- **End to end.** `ProfileContent` carries `pictureId` ("-": none) and, only to a chat that doesn't have that id yet,
  the picture's bytes (at most 96 KB taken). Contacts get it with the profile (email, gender); each group gets it as a
  group message. Which id each chat was sent is kept (`picture_sent`), so the profile said again at each start sends no
  bytes. A phone told of an id it doesn't have (it had an app without pictures) asks with `needPicture`, and the bytes go
  again. The server sees only sealed envelopes.
- **Full size, lossless** (2026-12-15, hen: "save the original resolution", "all expressions should save lossless",
  lossless WebP picked over PNG). Faces are kept at the size they are drawn (the portrait 512 px) as lossless WebP
  (70 to 140 KB each), which a profile can't carry inline (the server's 256 KiB envelope). So the inline bytes above
  stay the small copy (256 px lossy WebP, `FaceMaker.encode`), which older apps take as before, and right after them
  each full-size face goes in its own message: `Content.full_face` (48: `FullFaceContent` `picture_id`, `code` (-1
  the picture, else the Expression code), `image`, at most 240 KB taken). A phone holding that picture id shows it
  in place of the small one and keeps the small copy beside it (`MessagingStore.putFullFace`) for what it sends inline
  (a reinstall's face back). They go once per chat, with the picture (`picture_sent`). A face gift's follow after
  its message goes, under the id its receiver gives it ("g" + the message id); the receiver's own contacts get them
  from it as they arrive.
- **A face for someone who has none** (2026-12-07, hen: "set someone else's face if he hasn't generated one … he can
  remove it if he wants and i could set it again"; `messaging/FaceGift.kt`). A paired contact draws it from a photo
  on their phone and sends `Content.face_gift` (45: `FaceGiftContent` `picture`, `faces`) beside a `text` that older
  apps show; the bytes wait in the store until it went. The receiver takes it as their own picture (its id "g" + the
  message's id, so each of their phones has the same) unless they have their own, another contact's, or turned Let
  contacts make me a face off; the one who made it may send another. `ProfileContent` says who made the picture
  (`made_by`, 8), whose made face was removed (`removed_from`, 9) and the switch (`gifts_off`, 10), so the maker's page
  shows what became of it. The user's own choice (Your picture) clears `made_by`; removing a made face sets
  `removed_from`. Only a contact with no face, or with the face this user made, can be given one (2026-12-08, hen:
  "don't allow to set face for someone which already have a face that you didn't set"): the page offers nothing and
  `sendFaceGift` refuses otherwise, counting a picture whose id their profile named even before its bytes are here
  (`Contact.theirPictureId`).
- **Back after a reinstall** (2026-12-07, hen: "recover his face from the first member"). A history's first part
  carries the asker's picture as the answering phone holds it (`HistoryContent.your_face`, 4: a `ProfileContent` with
  the bytes, faces, `made_by`, `gifts_off`), for a chat's and for a group's history. A new install takes the first one
  that comes while it has no picture, its user hasn't chosen one and history is still wanted, keeping the same id; until
  then its profile says nothing of a picture (`picture_id` ""), so contacts keep the face they have.

## Push-to-video through LiveKit (2026-11-24, hen: "do it")

A video burst also goes through the conversation's talk room (the same room, token and per-sender E2EE keys as live
voice), so the picture arrives as the voice does instead of in clip segments over `/ws`:

- **Sending.** When a video burst starts and this phone is in the chat's room, the push-to-video camera's frames go to
  the room as well: `TalkCameraCapturer` gives LiveKit a surface (`SurfaceTextureHelper`) that
  `AndroidTalkVideoCapture.setLiveTarget` adds to the camera's session in Follow face's small copy's place (the camera
  keeps three outputs: the clip's encoder, the preview, the room). Published as `talk-camera`, 640×480 at 30 fps in
  simulcast layers with `MAINTAIN_FRAMERATE`; the server's congestion control picks the layer per listener and the
  room has dynacast on, so a weak link gets a lower layer instead of a growing lag (adaptive stream stays off: it
  pauses a track no visible view shows, and the frames are watched before one does). It is unpublished when the burst ends (each hands-free part is its own burst).
  The camera that can't take the extra output (the session fails) sends by clips only.
- **Receiving.** The room subscribes to it like any track; `LiveTalkVideo` watches each talker's video for frames and
  calls it "arriving" from the first frame until a second passes without one. The chat's top box and the floating
  window show the room's video (`RoomVideoView`, a `TextureViewRenderer`) while it arrives, and the clip's pictures
  otherwise, never both; the box takes the shape of whichever shows. The listener's camera and microphone stay off.
- **The clips stay.** Every burst still goes as clip segments over `/ws`: they wake a sleeping phone (full screen),
  make the "Keep videos in chat" copy, and show when the room can't be reached or its key isn't there yet.
- **Delay readout.** The debug and fast builds show, on the received video, which path it came by and how long after
  the server started the floor its first picture came ("LiveKit · first +380 ms", or "clips · first +900 ms · behind
  120 ms"); every build logs the same per burst under the `TalkDelay` tag.
- **Server.** Nothing changed: the talk token already lets a device publish any track.
- **Make it a call** (2026-11-25, hen: "instant"): while both are live in the chat, the talk room itself becomes the
  call (`Messaging.startRoomCall`, `Content.roomCall` field 25): floor bursts stop, both microphones (and cameras, if
  live) stay unmuted in the room, no reconnect, no new room; the call screen shows it (`RoomCallScreen`; the in-chat `RoomCallTop` and
  `RoomCallBottom` are gone, refactor step 6), and the call log gets a line when it ends. Not yet: a Telecom
  call session for it, Save calls (the server's `recordCall` knows call rooms only), and the floating window's chip
  (it still starts the usual call). Not in the room: the usual video call starts, as before.

## Voice back in the talk room, and the silent warm-up (2026-11-24/25, hen)

**Why voice had left the room (1.4.0, commit 2fa066b).** A press published a new microphone track, which took a
moment to start (first words lost), and the release unpublished it at once (the end still on its way lost), while the
listener played the room's audio instead of the clip.

**Now.** The microphone's track is published once, muted, while the chat is on screen (`prepareAudio`), unmuted at the
press and muted 300 ms after the release (`TAIL_MS`). The clip records the same samples (`SampleCapture`), starting
with the 300 ms before the press from a ring it keeps while muted, and stays the record (sleeping phones, "Keep voice
in chat"). The listener counts a talker as heard through the room only while their microphone publication is unmuted
and decrypting (`hears`); otherwise it plays the clip. Off screen (a warm room in the background) no microphone track
is published. While muted, no voice leaves the phone, but the microphone itself is open while the chat is on screen
(Android's microphone dot), as LiveKit's audio device keeps recording for the published track.

**Silent warm-up.** Opening a chat sends `Content.warm` (field 24) to its other phones, pushed as `PUSH_WARM` (the
server's ux/warm-push branch; older servers deliver it as `sync`), again every 5 minutes while it stays open, and once
more when it is left. The phone it reaches joins the chat's talk room quietly, keeps `/ws` open, and Talk's quiet
service (`TalkReadyService`, the least important, silent notification) keeps the process: no sound, no heads-up,
nothing lights the screen. It stays as long as the sender's chat is on screen (the app in front, screen on: it
refreshes every 5 minutes), and ends when the sender leaves the chat or goes to the back, or 6 minutes pass without a
refresh (2026-11-25, hen chose this over a 10-minute cut-off without a burst, after a push to a long-open chat came
cold). A phone that joins this way only listens (2026-11-25, hen: "don't open microphone if the user entered the room
in the background"): no microphone or camera track, and LiveKit's audio prewarming is off, so no microphone opens and
no privacy dot shows. The microphone is published, muted, only once that phone's own chat is on screen; a press
from outside the chat (the floating window) publishes it at the press. Android may demote high-priority pushes
that end in no notification: the app logs each push's priority as sent and as delivered. The `TalkDelay` log says
whether the phone was in the room before a push.

## The hands-free call at the top (2026-12-09, hen)

The UI lab's call (docs/screens/ui-lab.md) built into the app: two or more hands-free in a chat are a call, drawn by
one layer over every screen (`ui/live/CallTop.kt`) from shared rules (`talk/live/CallCard.kt`, `CallOfLive.kt`), the
pill or the one-row card under the header, growing into the full screen with its one bar. Leaving the chat inside
the app keeps my hands-free run (`HandsFreeLeave`); Push while hands-free is the teal live microphone. The floating
window and iOS still draw their own (ios.md). Details: calls.md, "The call at the top".

Raised to the ear, or kept there by the switch at the pill's end, the call plays in the earpiece as a phone call does
(2026-12-31, hen; `talk/live/EarListen.kt`, Android's `EarWatch`). Details: talk.md, "Listening at the ear in a hands-free
call".

## Live in the chat (2026-11-24, hen)

- Presence is per chat only: the viewing signal (`ViewingContent`, every 20 s while the chat is open and in view, from
  those who show their presence) rings the reader's face at the chat's end; the header no longer shows online or last
  seen.
- `TalkSettings.keepVoice`, `keepVideo`, `bothLiveCall` (sets of chats, this phone's own, off by default; stored as
  `talk_keep_voice`, `talk_keep_video`, `talk_both_live_call`). `keeps(chat, clip)` decides whether a burst shows as a
  message or as a muted line; the clip itself is stored as before, so turning the switch on shows past ones again.
- Hands-free is the app's: the Talk button's lock keeps pressing, letting go at 55 s and pressing again as soon as the
  last burst is let go (the server's floor limit is 60 s). `Content.liveWaiting` (field 23, a `ViewingContent`, live
  only) tells the chat this user is hands-free and waiting for the floor; with it both sides know they are both live.
- "Make it a call" (since 2026-11-25 the talk room itself, below) first started an ordinary video call; the other
  phone, both live in that chat, still accepts a video call from it at once, on the call screen (the call shown inside
  the chat is gone, refactor step 6). Nothing changes on the server.

## Sharing media (2026-11-28, hen; being built)

Pictures, videos and files shared into a chat from Android's Share menu (or the composer's + button), one or many at
a time. The build plan is https://claude.ai/artifact/M4ptCwXCPZgeMMtK1v1zY9 and the design is
https://claude.ai/artifact/K8LQASQNarMxVAYKQdMQoQ. The server side is done (ptt-server PR #24: open, growing blobs,
`?keep=media` kept `media_days`, `PUSH_MEDIA` with `push_user`, the disk guard). Built so far in the app (A1):

- **What goes in the message.** `Content.media` (`MediaContent`: id, time sent, caption, items) with one
  `AttachmentContent` per item: its own random 32-byte key, the original's SHA-256, size, type, name, picture size,
  length, when and where it was taken (from EXIF; each phone names the place itself), its previews and a video's
  poster (`PartContent`: blob, size, codec, HDR, `growing`), which of the sender's devices holds the original, and a
  ThumbHash. `mediaRequest` asks that device for a part, and `mediaReply` answers (ready, waiting for Wi-Fi, gone,
  changed). `AboutContent` now carries the screen size, so the sender makes each preview as wide as that screen.
- **Caps.** `CAPS_MEDIA` (it takes shared media) and `CAPS_HEVC10` (HDR video previews keep their HDR for it).
- **Encryption** (`media/MediaCrypto.kt`). Each part has its own key, HKDF-SHA256 of the item's key (salt: the blob
  id; info: `talk media v1|preview`, `|poster` or `|original`). Parts are AES-256-GCM in 64 KiB chunks. The nonce is
  the chunk index, and the authenticated data binds the blob, the index and the last flag, so the server can't change,
  move, reorder or cut a part. Chunk i starts at i × (64 KiB + 16), so a video seek reads only the chunks it needs.
  The key is only on the sender's and recipients' phones, never the server's or Journal's.
- **Frames.** `Send.push_user` and `PushKind.MEDIA` (7), synced from the server's ptt.proto.

- **Sending (A2).** `MediaSharing.prepare` reads each item through the platform's `MediaPreparer`
  (`AndroidMediaPreparer`: name, size, type, SHA-256, EXIF time and place, a video's own
  metadata, for pictures one JPEG XL per width, upright, quality 95, effort 7: hen chose Journal's "max" preview
  quality, with the original's EXIF in it (below), and on hen's photos a 1080 × 1440 preview is about 450 to 500 KB). The widths are `PreviewSpec.widths`:
  each receiving screen's (from `AboutContent`, kept in `contact_screens`; 1080 when a phone didn't say) and this
  phone's, none wider than the picture, at most three. Each item gets its own key; its previews are sealed and kept in
  `MediaFiles` (the sender's in app storage, `media-sent`; what came in the cache, `media`). The message is a text
  (caption, or 📷 / 🎬 / 📎 for older apps) with `media`; `deliver` uploads the previews first, so the outbox retries
  a broken upload with the message. The original isn't copied: its URI is kept (`media_sources`).
- **Receiving.** The three text paths (one to one, a copy from another of this user's phones, a group) keep
  `MediaSharing.accept`'s checked media on the message. `MediaSharing.preview` picks the preview for this screen
  (`PreviewSpec.pick`), opens it from `MediaFiles`, else downloads it once (several asks share one download), checks
  its size and every chunk, and keeps it; a cleared cache is fetched again the same way.

- **Originals on request (A3).** Opening an item (`MediaSharing.openOriginal`) shows it at once on the phone that
  shared it (its URI) or when it came before; otherwise it sends `mediaRequest` in the chat with `PushKind.MEDIA` and
  `push_user` = the sharer, so only that user's phones wake. The device that keeps the item's source answers
  (`MediaSharing.took`): it reads the file again through `MediaPreparer.open` (an `OriginalReader` that works out the
  SHA-256 as it reads), seals it in 64 KiB chunks and PUTs it in about 1 MB pieces with `?keep=media` (`BlobApi.putPiece`),
  telling the chat `mediaReply` READY once its first piece is on the server. Its last chunk goes only after the whole
  file matches the SHA-256 that was shared: a changed file is deleted from the server and answered CHANGED, a file that
  is gone GONE. An upload done in the last 29 days is answered with the same blob, and a wake-up keeps the connection
  while an upload runs (`MEDIA_WAKE_LIMIT`, 30 minutes). The asker reads the blob with `?follow=1` from its last whole
  chunk (`BlobApi.readFrom`), opens each chunk and appends it to `media-originals` in the app's cache (opened, so the
  viewer and the player read it; only Talk can read that folder), and `originals` says how far it got. When the sharer's
  setting makes a request wait (below), it is answered WAITING with what it waits for (`waitFor`: Wi-Fi, charging, the
  sharer's answer), the asker's viewer says so with Cancel request (`MediaRequestContent.cancel`), and DECLINED ends it.
- **The viewer** (`ui/media/MediaViewer.kt`, docs/screens/viewer.md): growing out of its place in the chat and back into it, an Info sheet (EXIF, what this phone keeps, who has what), the preview at once, the original swapped in when
  it is here, pinch and double tap zoom, swipe between a message's items, a video's original played with ExoPlayer, a
  file opened in an app that reads it (the FileProvider serves `media-originals`). A pill at the bottom says "Getting the
  original · 3 of 8 MB" with ✕, or why it didn't come, with Try again.

- **Drafts and half bubbles** (2026-11-28, hen). `Messaging.draftMedia` prepares what was picked without keeping it
  (`MediaSharing.prepare(keep = false)`; its previews show from `MediaSharing.drafts`), the writing bubble shows it
  (`MediaDraftBox`), and `sendDraft` keeps it with the caption, less the items taken out, and delivers it;
  the previews start uploading on `prepare` (`draftUploads`; `upload` on Send waits for that job and skips what
  went up), and `MediaSharing.drop` (or an item taken out) deletes the previews here and, with `BlobApi.delete`, on
  the server. `Messaging.sendPicturesFirst` sends them `quiet` (PushKind.SYNC, no notification) and
  `commitCaption` sends the caption as an `EditContent` with `notify`, which `takeCaption` keeps and notifies. A box left open never stays open: mine empty goes alone when the app goes to the back, one the app was killed with on the next start (`TextMessage.captionHere`, `finishCaptions`); theirs closes two minutes after its last sign (`MediaSharing.shownAt`, `TextMessage.captionAt`), and while open is drawn as their live bubble (`ChatRow.MediaBottom.caption`). `MediaSharing.uploads` says how far each message's previews
  uploaded, which my half bubbles' dashes show. Pictures in the chat sit between half bubbles
  (docs/screens/conversation.md).

Still to build: each person's download shown as a ring on their face (mock `sending-progress.png`; needs each phone
to tell how far it got), the top half bubble's place name (hen to pick what it says), files' copies, albums, the viewer's Share and Save. Journal as a source for originals that
are gone from the phone is the next phase (shed).

## History from contacts (2026-11-28, hen)

"Make it resilient by requesting history from the peer": a new install (a contact that comes from the server's
`contacts` with no messages here) keeps them in `Meta.historyWanted` and asks each for our chat's history
(`Content.historyRequest`, field 32), again on each start until answered. Their phone opens it only once its user
accepted this install's new key, then sends the chat back end to end in parts under the 256 KiB envelope
(`Content.history`, field 33, `historyParts`), oldest first, an empty last part when there is none; clips and calls
stay out. It arrives quietly, read, no notification. Pictures keep their shape, when and where, so the chat lays them
out at once; only the last 30 days' previews are fetched as the history comes, older ones as they scroll in. Groups too
(below); this user's other phones are next, and a backup on the Journal server later (hen).
(`MessagingTest.aNewInstallGetsTheHistoryFromItsContact`.) No restart is needed (2026-12-04, hen: "I don't want to
need to close the app and open it"): Start over asks again under its new key; accepting a contact's new key sends
them our history at once (their phone keeps only what it lacks); and anything of theirs that opens while their
history is still wanted asks again, at most once a minute, for a contact on an older version.
(`startingOverGetsTheHistoryOnceTheContactAccepts`, `aMessageFromTheContactAsksForTheHistoryAgain`.)

**Both sides approve before anyone writes** (2026-12-04, hen: "don't allow to send messages if both didn't
approved"). After Start over every contact is `Contact.waitingApproval` on the new phone (`Meta.keyReplacedAt`; also
contacts that arrive from the server afterwards), and the contact's phone has `changedKey` until it accepts:
`Contact.awaitsApproval` closes the writing box and Talk on both. Accepting always sends the history (an empty last
part when there is none), and anything of theirs that opens under the new key clears `waitingApproval`. The waiting
phone's card sends an **approval link** through any app (`ApproveLink`, `ptt://approve?v=1&u=<user>&k=<new identity
key>`, web form `…/approve#…`; hen: "so they will not need to be near each other to scan the code"). It holds only the
public key; opening it approves only when its key is the one the server announced, and then the safety number counts
as compared, since it came from them through another app; any other key approves nothing ("doesn't match").
(`anAcceptWithNoHistoryStillOpensTheNewPhonesWriting`, `anApprovalLinkApprovesOnlyTheAnnouncedKey`.)
The other way works too (hen: "a new user will need to get invite links in WhatsApp ... that way to skip the
approval"): a contact sends the phone that started over an Invite a friend link, and opening it there approves both
sides. Their phone can't open the new key's first message before accepting it, so while it has an invite out it opens
it with the announced new key for a moment and keeps it only if it is a pair request with that invite's secret
(`Messaging.underInvite`); the contact keeps its names. (`aContactsInviteApprovesBothWaysAfterStartingOver`.)

**Groups' history** (2026-12-04, hen: "does the history recovery work on groups? make it happen"). The owner's signed
state names when each member was invited (`GroupMemberContent.since`, field 3, the owner's clock; 0 before this). A
member who starts over has the group only from the server's list (no members, no name) until the owner names their new
key: the owner's phone does that when its user accepts the key change, and on each refresh for a key accepted earlier
(`Groups.memberKeyChanged`). A phone that first gets a group's signed state with no messages there, as a reader
invited more than ten minutes before, keeps it in `Meta.groupHistoryWanted` and asks every other reader
(`HistoryRequestContent.group`, field 2), again on each start, after Start over, and when a member's message opens.
Each reader's phone answers, once a minute at most, with what it holds of the chat from the asker's `since` (unknown:
from the asker's first message there; the owner: all of it), in `HistoryContent` parts with `group` (field 3) and each
item's `author` (field 10); the asker keeps what it doesn't have. Only a reader on the key the owner named is answered
or taken from. (`GroupsTest.aReinstalledMemberGetsTheGroupAndItsHistoryBack`,
`aNewMemberGetsNoHistoryFromBeforeTheyJoined`.)
The owner's change naming the new key goes once; if it is missed (2026-12-10, Yaakov: the owner's phone trusted his
new key but his phone kept the group empty through every restart), the member's phone, holding a group only from the
server's list, asks the owner on each refresh (a group `HistoryRequestContent`, once a minute at most). The owner's
phone answers a member with the group's signed state first, then the history; a member on a key the group doesn't
name yet is named first when it is the key the owner trusts for them as a paired contact.
(`aReinstalledMemberWhoMissedTheOwnersChangeAsksForTheGroup`.)
A member's sender key and requests are taken on the key the group names, or on the key this user accepted for them as
a paired contact; in the second case this phone asks the owner for the group's state again (2026-12-10: Sharon paired
with Hadar and Yaakov on their new keys but still held the group naming their old ones, and nothing of theirs opened).
(`aMemberPairedOnTheNewKeyOpensTheGroupThoughTheOwnersChangeWasMissed`.)
Two more guards (2026-12-11, hen: "how to prevent it in the future?"): a member's phone that meets a member on a key
its copy doesn't name (a sender key on another key, or the server's key for them when it asks for their sender key)
asks the owner for the group's state, and trusts only what the owner signed; and the owner's phone keeps the members
a change didn't reach and sends them the group's last state again on each refresh until it gets through.
(`aMemberWhoMissedTheOwnersChangeAsksForItWhenAKeyDoesntMatch`, `theOwnerSendsAMissedChangeAgainOnTheNextRefresh`.)

## Who holds what (2026-11-28, hen)

"Monitor who have what in a smart way, so the app could clear its cache but make sure all the original images exist
somewhere; if my image is in the journal server it counts as existed." Each phone tells the chat what it holds of each
shared item when that changes (`Content.holdings`, field 34, `HoldingsContent`; no push, batched 3 s, only what
changed since it last said): the original (`HeldOriginal`: the shared file itself, a copy opened here, or a copy kept
as the only one), the widest preview it keeps, and (the last phase) whether its Journal server has the original. The
others keep it per item and phone (`MediaSharing.holdersOf`, `#holders` beside the item's source); the sharer's
answer to a request for the original counts too (ready: its file is there; gone or changed: it isn't), so older apps
are followed. The viewer's Info asks the chat again (`ask`) and shows what each phone said and when.

The sharing phone checks its shared files once a day as it comes to the front (`checkSources`): one deleted or changed
is told. A copy of an original opened on this phone that is then the only one known (the sharer's file gone, no one
else has one, nor a Journal) is moved out of the cache (`MediaFiles.keepOriginal`, `media-originals-kept` in the app's
no-backup files), so neither Android nor Clear deletes it; once another holder is known it goes back to the cache.

Talk keeps no copy of what it shares, so it reads each original again from where it was picked (2026-11-28, hen
chose it over copies). **Talk asks for no photo access** (2026-11-30, hen: "remove completely full photo access";
`READ_MEDIA_*` is out of the manifest; the photo picker is Android's own and needs none).

**Where it was taken, and every other detail, go along** (2026-12-26, hen: "i want the preview in talk will also have the
location and every metadata", for everyone in the chat). **Talk asks for no permission
for it** (2026-12-26, hen: "i don't want to allow photos and videos because play store will cancel me"):
`ACCESS_MEDIA_LOCATION` alone makes Android ask "access photos and videos". So + picks in Android's own photo picker
instead of Samsung's Gallery, asked to offer the place (`PickWithPlaces`: "Include location info?", which Android
remembers). What another app shares, and what File opens, comes without its place: Android takes it out. Never through
`setRequireOriginal`, which can't open such a URI. A picture's previews,
cropped ones too, carry its EXIF tags written again (`PictureExif`: without the turn, the maker's notes and serial
numbers) in the JPEG XL's `Exif` box (`JxlBoxes`), which Info, Save to Gallery and Journal read. A video's clip gets the
place its original starts at, and the path of a film (`FilmPlaceTrack`), which Media3's Transformer drops: `Mp4Places`
reads the points from the original and adds them to the finished clip. Settings › Storage › Send where my pictures were
taken (`sendPlaces`, on) turns it off: every picture and video shared is then copied first, and the place written over
in the copy (`SharedSources`: the EXIF's GPS values, XMP's, a video's starting place and its path;
`PlaceEraser`, `Mp4Places.hide`), so the original that goes up has none either; one it can't be taken out of isn't
sent. Such a copy isn't byte for byte the gallery's, so Journal may keep it beside the phone's own. iOS doesn't do any of
this yet.

What is shared is checked first (`SharedSources`): an item whose pass Talk can keep (the photo picker's, Open document's) needs nothing more. Any other
(a Share from another app) is copied into `files/media-copies` and sent from there, without asking. A copy is
temporary (2026-11-30, hen: "stored temporarily until the file gets uploaded to the server, then deleted"): its
original goes up when any other would, by When originals go up below (`MediaPreparer.temporaryCopy`; until
2026-12-11 it went at once on any network, and hen: "don't upload the original video by default"), so the copy stays
in `files/media-copies` until someone asks for it or Upload my originals sends it. Once the server has it the copy is deleted and the item's source forgotten, so it is read from the server (which keeps shared
media forever) by everyone, this phone too. It goes up with `&only=true`: the server has the only copy and never
deletes it to make room, only its maker does, from Settings › Storage › On the server (`ServerFilesScreen`,
`MediaSharing.serverFiles` over the server's `myFiles`; docs/screens/settings.md). Deleting the message first deletes the copy too. A shared file
found unreadable counts as gone until it can be read again (`sourceBack`).

A chat's settings show its Storage (`ChatStorage`: previews sent and got, originals opened here, only copies kept,
how many of mine are read from where I shared them, and how many originals are known to be nowhere), and Clear cache
removes only what can come again (`clearChat`): previews got that are still on the server (shared within 29 days) and
copies of originals someone else has. My own shared previews (the others may ask for them) and the only copies stay.

The whole cache has a limit (2026-11-28, hen: Settings › Storage, 10 GB by default, 1 GB at least; `trimCache`): over
it, what was read longest ago goes first (`MediaFiles.cached`, each part's last read: a preview's file time is set when
it is read, an original's when it is opened). Only what can come again goes, as with Clear cache, and nothing read in
the last 10 minutes (on screen or playing). It runs a few seconds after the cache grows and each time the app comes to
the front. With Clear when storage is low (on by default), under 2 GB free on the phone all of it that can go goes.

What I share is kept on the server forever (2026-11-28, hen: "don't use the 1 year, keep forever everything"; the
server's `media_total_gb`, 1 TB, lets what was fetched longest ago go): previews and originals go up with
`&keep=media` (`BlobApi.putMediaPiece`) and the message says so (`MediaContent.keepDays`, `FOREVER`; 0 from older
apps means 30 days), so a phone that got it lets its previews go from the cache, to be fetched again. **When originals go up** (2026-12-06, hen: "automatically upload original disabled by default"; a requested one
"over wifi and charging, the default"). `media/OriginalUploads.kt` decides from `UploadPolicy`, the Storage settings:
- Upload my original pictures (`uploadPictures`, on by default; 2026-12-11, hen: "images should upload the original by
  default"): a picture's original goes up at once after its message, on any network, and the chat is told with a READY
  reply, so opening it full screen (which asks for a picture's original by itself) gets it from the server.
- Upload my original videos (`uploadOriginals`, off by default; also files, and pictures with the switch above off;
  2026-12-11, hen: "don't upload the original video by default"): every such original goes up after its message, with Only on
  Wi-Fi while charging (`uploadWifiCharging`, on) holding it until the phone is on an unmetered network and charging.
  The chat is told with a READY reply as if someone had asked: it then opens for anyone straight from the server.
- When someone asks for an original (`requestedOriginals`): On Wi-Fi or while charging (default since 2026-12-22, no approval;
  hen: "when charging or on wifi"; `WaitFor.EITHER`; charging off Wi-Fi it uses mobile data), On Wi-Fi while charging
  (both, the default before), At once (any network), or Ask me each time (a notification with Send now, Later and Don't send). A waiting asker is kept in
  `#asked` beside the source; Send now on the notification, or the Waiting to upload page, sends it at once.
An upload keeps its blob id (`#part`) and sealed chunks are deterministic, so a broken upload goes on from what the
server holds (`BlobApi.uploaded`, a HEAD's `Blob-Offset`). `Messaging.setWifi` and `setBattery` call
`MediaSharing.conditionsChanged`, which starts what may go now and stops what must wait; on Android a WorkManager job
(`OriginalUploads.kt`, unmetered and charging; two jobs, one for each, where either is enough) wakes the app for what
waits. Charging that the phone doesn't report (iOS for now) counts as charging where both are needed, and as not
charging where either is enough. A phone saving its battery holds a requested original until it charges. Pictures still ask for their original when opened full screen (hen: "the picture
logic keep as is").

**Video clips** (2026-11-28, hen: 1080p HEVC at 3 Mbit/s flat, 5 Mbit/s and any length since 2026-12-11 (hen: "5mb
per second, unlimited length"), the video's own frame rate and HDR, autoplay muted, no
loop). It is made after the draft shows, while the caption is written (hen: "the encoding should happen while writing
a message with progress indication"): `MediaSharing.makeClips` runs in the draft's upload job, one video at a time,
says how far each got (`encoding`, by item id; a ring round the video's ▶), and puts the clip on the draft, or on the
kept message when Send came first (the outbox's `upload` waits for it, then sends the message with it).
Send never waits and needs nothing more of the user (2026-12-06, hen: "push send before everything uploaded and forget
about it"): `Messaging.mediaSends` lists the messages whose clips and uploads run now, the connection stays open in the
back while there are any, and Android's `MediaSendService` keeps the app alive with a notification (`MediaSend`: the
step and how far) whose Stop (`stopMediaSends`, `MediaSharing.stopSending`) fails them for Retry; Retry, and a send the
app was closed in the middle of, make any clip not made yet (`makeClips` from `upload`; a video given up on in this run,
`clipsTried`, isn't tried again). It is one queue (hen: "encode only one file at a time, upload only one file at a time,
its a smart queue"): one clip is made at a time (`encoder`) and one preview or clip goes up at a time (`uploader`),
first come first served across every message and draft; the waiting ones show at 0. Originals keep their own path.
Deleting a message that is still sending (for everyone or for me) stops its send, so it never goes and doesn't come
back; what it uploaded is removed from the server when the Undo passes, and Undo puts it back failed, for Retry
(2026-12-06, hen: "if i cancel the message after everything is uploaded, will it get removed from server?").
A draft's uploaded previews are noted in the store (`draftUploads`), so a draft the app was closed with has them
deleted from the server on the next start (`dropLeftDrafts`; a draft lives only in memory).
`AndroidMediaPreparer.clip` makes it with Media3 Transformer (`Presentation.createForShortSide(1080)` when the
video is larger, `DefaultEncoderFactory` at 5 Mbit/s, HDR kept as Transformer does by default, the sound as it is) into
an MP4 of any length (it was capped at 60 MB, about two and a half minutes, while previews were handled whole in
memory). A clip is never whole in memory (2026-12-11): the preparer hands a file (`PreparedClip`) that `sealClip` reads
in pieces, seals a chunk at a time and keeps as it goes (`MediaFiles.appendGrowing` / `finishGrowing`); uploads read the
kept file a piece at a time (`putKept`, 1 MB pieces for a big file); `MediaSharing.fetchClip` keeps it here from the
server a chunk at a time, each checked to open (asked of the sharer again with `MediaPart.CLIP` when the server let it
go); and `streamClip` plays it a chunk at a time, from the kept file (`MediaFiles.readPart`) or from the server. It is
sealed as `AttachmentContent.clip` (field 22, `MediaCrypto.Part.CLIP`, its own blob) and goes up with the previews
(`uploaded`); `fetchPreviews` fetches it with the video's frame when videos come at once. The first frame stays in `previews`, so the chat, the receipt and older apps are unchanged.

A preview the server has let go (404) is asked of the phone that shared it (`MediaRequestContent` with `PREVIEW` and
the width, `askAgain`, at most once an hour for a part): that phone puts the very sealed file it keeps back on the
server for that chat (`answerPreview`; shared again when another chat still has it), so the key in the message still
opens it, and answers READY; the asker then fetches it. Only for an item of a message it sent in that chat, not
deleted, to someone still in it, as for originals. With that phone gone or off, the preview stays missing until it
answers.

Every file has its own key, and a chat gets the keys of exactly the files it may read (2026-11-28, hen chose "a key
per file, inside each chat's message" after Fable's review found that a re-share handed chat B the item key chat A
has, which would open what is made later for B). A first share sends the item's key, from which each part's is
derived (`MediaCrypto.partKey`, salted by its blob id). Shared again to another chat (`again`), the item goes
without its key: each preview and the poster carry their own (`PartContent.key`), the same blobs, so it is still
stored once; its original's key goes in the READY reply (`#okey`, the first chat's original's own key, or a new random
one when it is uploaded for this chat). A new crop's previews get random keys of their own in every chat, and an
edit never changes an item's key. A fetched original is checked against the SHA-256 its message named.

Original videos can stream (2026-11-28, hen): a video bigger than the cache limit always does, and with Settings ›
Storage › Stream original videos (off by default) every one does. Opening one gets its blob as usual (asking the
sharing phone when the server doesn't have it) and then `OriginalState.Streaming` instead of fetching: the viewer's
player reads it through `StreamDataSource`, which asks `streamOriginal` for the bytes from where it plays; that reads
the blob from the chunk there (`Range: bytes=N-`), opens chunk by chunk in memory and writes nothing. A seek opens it
again; a file still being uploaded is followed as it grows.

Every request for an original is logged on the sharing phone (2026-11-28, hen: "every original image that requested
will log somewhere; how can we be sure there isn't a way to download all my images"), refused ones too
(`OriginalRequest`, `RequestResult`). A request names only a message and an item; it is answered only for a message
this phone sent in the very chat it came from, not deleted, to someone still in that chat (a group's reader), and the
file read is the one kept when it was shared: nothing in a request names a file, and the ids are random. The original
goes up sealed with that item's own key, which only the chat has.
(`MediaOriginalTest.everyRequestForAnOriginalIsLoggedAndOnlyMineInThatChatAreAnswered`.)

A picture deleted for everyone by its sender is gone for everyone (2026-11-28, hen: "if i delete image i sent from chat,
the peer no longer have access to that image"): its previews, poster and uploaded original are deleted from the
server and the sender's phone (`revoke`), the others' phones delete what they kept, the only copies too
(`forgetTaken`), and a later request for the original finds no message and is refused. Delete for me only removes it
from this phone. (`MediaOriginalTest`.) Next, the last phase: a Journal server's copy counts as existing, and the
originals sent to me can be backed up there.

A picture shared again, to another chat or the same one, is stored once (2026-11-28, hen: "share images between groups
without doubling the storage"). When it is picked, `prepare` looks for an item this phone shared before that is the same
file (`earlier`: the same source, else the same size and then the same SHA-256) whose file was readable when last
checked and whose previews are still here; it is sent again as that item with its own id (`again`: the same key,
previews and poster, so the same blobs; `#from` names the first item). Its previews aren't made or uploaded again: the
server is asked to let the new chat read them too (`POST /blob/<id>?peer=` or `?group=`, the server's
docs/messaging.md, "Blobs"), and only if they are gone from there are they uploaded. A request for its original is
answered with the original already uploaded for the first sharing when it is still on the server, shared the same way.
Deleting it in one chat takes the blobs out of that chat only (`DELETE /blob/<id>?peer=`): the server deletes a blob
when no chat is left, and this phone keeps a preview while another message names it. The previews are the widths made
for the first chat's screens. (`MediaSharingTest.aPictureSharedToAnotherChatIsStoredOnce`.) An item first shared
without when or where it was taken (before HEIC's EXIF was read right) gets them read again from its file
(`MediaPreparer.takenWhere`, `withTakenWhere`; 2026-11-28, hen: "why no time above image?";
`aPictureSharedAgainGetsTheTimeAndPlaceItWasFirstSentWithout`).

Each picture may have a composition of its own (2026-11-28, hen: "pick the point of interest of every image i send ...
when composing an image, by default its the full width of the image and the top and bottom border can be trimmed";
"edit the composition after message sent"). `AttachmentContent.crop` (`CropContent`, in 1/10000 of the original) says
how much is trimmed off the top and the bottom (a tenth stays at least) and the point of interest; `width` and `height`
stay the original's, and `shownHeight` is what the chat shows. `MediaSharing.recrop` makes the previews again from the
original's kept part (`MediaPreparer.crop`; Android decodes it upright again and cuts it before encoding), seals them
with the item's own key under new blob ids, and drops the old ones here and on the server. A draft's go up with the
rest (`keep` and `drop` read the draft as this phone holds it now); a sent message's go up first, then the chat is told
with a quiet edit (`EditContent.item`: the same item id, kind and key, its new crop and previews; `takeRecrop` refuses
anything else and keeps what the item is, so only its look changes). Opening it still shows the whole original; until
the original is here, the cropped preview sits where its part lies. Where a box is another shape than the crop, the
picture is cut around the point of interest. (`MediaSharingTest.aDraftsPictureIsCroppedBeforeItGoes`,
`aSentPicturesCompositionChangesQuietlyOnTheirPhone`.)

Anyone in the chat may change a picture's composition, not only its sender (2026-11-29, hen: "every user in the chat
can edit the crop image of a message"; hen's pick: the sender's phone redraws it). A phone that didn't share the
picture sends only the numbers, a quiet edit (`EditContent.cropAsk`, `CropAskContent`: the item, its crop, when it was
asked); the phone that shared it (it can still read the file) makes the previews as above and sends the usual
`EditContent.item` edit, so only that phone ever changes what a picture shows. Until it does (it may be off), every
other phone shows the new crop cut from the previews it has: `AttachmentContent.previewCrop` (kept on the phone only,
dropped by `accept`) says what those previews show, `drawnCrop` reads it, and the chat draws the part of both
(`askedPart`). The latest ask wins (`#cropat` beside the item's source: an older ask or redraw is ignored, and a redraw
that answers an older ask leaves the newer crop showing). The editor works on the whole picture: the original shared
from this phone, or fetched to it, or a preview that shows all of it; otherwise it waits for the original.
(`MediaSharingTest.anyoneInTheChatCropsAPictureAndTheSendersPhoneDrawsIt`.)

## Pushes as text (2026-11-30, hen: "ignored voices i send turn into a text message with ability to hear what i sent")

A voice bubble (a missed push, a voice message) shows as its words, with a small Play line over them that plays the voice (mock A,
`mockups/push-to-text/push-to-text.png` in the project files; [conversation.md](screens/conversation.md)).

- **Each phone writes out its own** (2026-12-01, hen: "everyone transcribing for itself", "it happens automatically,
  it can be disabled from settings", and not everything I send; first built, 2026-11-30, on the talker's phone, which
  sent the words to the chat as `Content.pushText`, dropped: field 39 stays unused). `PushTexts.bubble` opens this
  phone's copy of a clip (`clipContents`: the Opus packets), has `SpeechToText` write it out and keeps the words on its
  bubble (`Clip.text`, `Clip.textStarts`). It runs for the clips this phone shows as bubbles: a push kept as missed
  (`Talk.keep`: neither played nor heard live), a voice message that came (`Talk.receiveClip`), one sent (`Talk.finish`)
  and a live push of mine the server kept for someone away (`Talk.addKept` or `Talk.finish`, whichever comes last).
  **Held pushes too** (2026-12-08, hen: "every voice that pushes without handsfree will also be get as voice to text"):
  a voice push held all along, never hands-free, is written out on the talker's phone from its own clip
  (`Talk.finish`). On a listener's phone that heard or played it, only as a fallback, when its talker sent no words
  ("My pushes as live words", below; 2026-12-10, hen: "keep both settings, the local transcribing of incoming voice is
  as fallback and could be disabled"): from what it played, or from what the room brought (`Talk.keepHeard`, which keeps
  that as the push's clip). A push with words is a bubble whatever the chat's Keep voice says (`ChatRows`,
  `ChatSlice.keeps`, `Replies.shownAsBubble`, `FloatingBubbles`). Hands-free is known by the talker's run
  (`Outgoing.handsFree`) and told to the listeners in the clip start (`ClipContent.handsFree`, field 11: from the start
  for a hands-free renewal, sent again at the lock), and by the room's hands-free beats. Hands-free pushes (and video
  pushes) stay the quiet line they were, unless missed or kept by the server for someone away; neither are clips of under 1 s or
  ones that already have words. Nothing is sent: the audio is the same on both phones but each writes its own words, so
  they may differ a little. A phone without the model (or iOS, for now) shows its bubbles without words. A missed
  push's notification shows the words (`TalkNotifications.words`, which re-posts it silently if it is still up).
- **Editing my words** (2026-12-11, hen: "i want to be able to edit voice messages transcribes that i sent"): a double
  tap on the words of my own voice bubble (a voice message, or a push written out, not a video) edits them in place
  as a text is edited (`EditBubble`); ✓ saves (`Messaging.editText` → `editWords`): my clip's `text` is the new words,
  their timing (`textStarts`) goes, it shows "edited", and an `EditContent` with `words` (field 12) takes them to the
  chat, where they replace the words that phone wrote out for itself (and a later writing out there leaves them, as it
  does any words). Nothing live while I edit, and not emptied. A push sent as words is a text: it is edited as one.
- **My pushes as live words** (2026-12-10, hen: "when I push voice i will send the text, it will look resemble to live
  typing but with indication that this is voice", "and when i release the push button the message will commit"; Fable's
  mocks `push-to-text-live/` in the project files, hen picked B, "just like typing, mic caret"). With **Send my pushes as
  text** on (Settings › Talk, on by default; a chat's own **My pushes as text**, As in Settings / On / Off, on its page
  and in its options drawer: `TalkSettings.pushWords`, `pushWordsFor`, `pushWordsTo`; hen: "it should be enabled on the
  sender"), a voice push I hold (not hands-free, not video, not a voice message) with a speech model here is written out
  on my phone as I say it (`Outgoing.words`, `Talk.hearMore`: again each 1.2 s more of it, from its Opus packets,
  `PushTexts.hear`). What it heard shows in my writing box (`OwnTalk.words`) and goes to the chat as my live draft marked
  as voice (`Messaging.sendVoiceDraft`: `TypingContent.voice`, field 6, and `voiceMs`, field 7, the push's length so
  far; only with Live typing on for the chat, as typed drafts). Over there it is a live draft like a typed one, with a
  small teal mic where the caret is and the seconds in teal by the time (`Draft.voiceMs`, `ChatRow.LiveDraft.voiceMs`).
  On release it is written out once more, whole (`Talk.commitWords`), and sent as an ordinary text of mine
  (`Messaging.sendVoiceText`) carrying the push (`TextContent.voice`, field 7: its clip id and length;
  `TextMessage.voice`), which lands in the draft as a typed message does and shows a small voice chip (mic, Play,
  length) that plays the push. The clip start says so (`ClipContent.words`, field 12): the listener doesn't write that
  push out, keeps what the room brought of it as its clip for the chip's Play (`Talk.keepHeard`), and the chat shows
  the text, not the push again (`ChatRows.build` and `FloatingBubbles.shown` leave out a clip a text's `voice` names).
  Going hands-free takes the live words back (an empty draft), as does a push cancelled, refused or under 1 s; nothing
  heard leaves it a push. The text follows the chat's quiet and urgent as any text. On the listener's phone (2026-12-12,
  hen: "the number badge shouldn't count when sharon uses her phone while i push voices because she hears it, if she
  silenced me then it should count as unread"), the text comes read when the push was heard there (`Talk.heardHere`:
  live, played, waiting its turn, or in person; `Messaging.heardAsVoice`): no unread count and no notification. It is
  not told read though (2026-12-16, hen: "push message shouldn't mark as read"; `TextMessage.readUntold`): only a
  delivered receipt goes, so the talker's ringed face of the listener stays on what they opened (a heard push used to
  put it under the push, with the dashed one up on a text skipped before it), and the read receipt goes when the chat
  is read. The push itself the same (2026-12-21, hen: "i don't think a push should automatically concidered as
  heard"): a push heard or played here is read here but told read only with the chat, so a text read after it leaves
  no dashed face on the push above. Silenced
  (Silence, Dismiss, the chat's voice muted), muted by Android, sent quietly or missed, it waits unread, and the push
  itself is marked read so one push counts once. Such a text never opens the quick reply window (2026-12-12, hen: "it
  opens the chat floating window, it shouldn't"; Android `Notifications.showOrHold`): the shade instead, unless the
  window is already open on that chat.
- **The language** (2026-12-01, hen: "the model language should be selected per chat, default as system language and
  allowed to change in global settings"): `SpeechLanguage` (Hebrew, English; sharedLogic `talk/SpeechLanguage.kt`) and
  `SpeechLanguages.of`: the chat's own choice (`TalkSettings.speechLanguageFor`, set by `ChatSwitches.withSpeechLanguage`,
  on its contact's or group's page), else Settings › Talk's Speech language (`speechLanguage`: the phone's language, the
  default, English or Hebrew), else the phone's (Hebrew on a Hebrew phone, English on any other: those are the models there
  are). `PushTexts.bubble` asks `SpeechToText.transcribe(opus, language)` for its chat's. English comes out of its model in
  capitals with no punctuation (LibriSpeech's transcripts): `SpokenWords.of` lowercases it and capitalises the first
  letter and the word I. A language's model not on the phone gives no words yet and downloads on Wi-Fi (Settings
  shows each language's model with its own Download). The pickers (Settings, a chat's page) grey a language whose
  model isn't here and say what to do (`SpeechLanguages.selectable`); the phone's language and As in Settings stay selectable. English's graphs have the Hebrew ones' shapes (141-frame chunks
  every 128, 98 states, 512-wide frames; the vocabulary, 500 tokens, is read from the joiner), checked on the
  litert-torch conversion. English QNN is published (hencohen83/zipformer2-66m-streaming-en-qnn-sm8750); English on
  LiteRT is published too (2026-12-01, hen): hencohen83/zipformer2-66m-streaming-en-litert (CPU, 72 MB) and
  ...-en-litert-sm8750 (NPU, compiled like the Hebrew one; not yet run on a phone).
- **The Hebrew model** (Android, `speech/PushSpeech.kt` in androidApp): ivrit.ai's Zipformer2 66M streaming Hebrew model
  (CC-BY-4.0, Yakov Kolani), the one hen's Audio Logs app (`transcriptor-kmp`) runs. **The English model** is icefall's
  streaming Zipformer2 66M, the same architecture (Zengwei Yao and k2-fsa, Apache-2.0, trained on LibriSpeech, CC-BY-4.0). No onnxruntime and no sherpa-onnx
  since 2026-11-30 (hen: "Qualcomm NPU directly", and "support cpu for phones without Qualcomm"): Talk does what
  sherpa did itself, in sharedLogic (`talk/Fbank.kt`, `talk/Transducer.kt`, tested): Kaldi's 80-band fbank with
  sherpa's settings (checked against kaldi-native-fbank), 1.5 s of quiet after the push, the encoder over chunks of
  141 frames every 128 with its 98 state tensors fed back, and greedy search (blank 0, a context of 2 tokens, 40 ms a
  frame). The graphs are behind `TransducerGraphs`:
  - **NPU** on the Snapdragon 8 Elite (`Build.SOC_MODEL` SM8750, the S25), by one of two engines, switched in
    Settings › Advanced › Speech engine to compare them (2026-12-01, hen: "add litert on npu too, i want to compare them both"):
    - **Qualcomm directly** (the default): `QnnTransducer`, a small JNI bridge (`src/main/cpp/qnn_transducer.cpp`,
      0.2 MB) that loads the context binaries (compiled with QAIRT 2.40, 155 MB,
      hencohen83/zipformer2-66m-streaming-he-qnn-sm8750) and votes the HTP to burst for the push (the default clock
      is about five times slower). The QNN headers (2.40) are read at build time out of Qualcomm's public SDK zip by
      HTTP ranges and checked against a pinned sha256 (`qnnHeaders`).
    - **LiteRT on the NPU**: `LiteRtNpuTransducer`, LiteRT 2.4.1's `CompiledModel` (NPU only, burst) on graphs
      converted with litert-torch and compiled ahead for the chip with QAIRT 2.52 (156 MB,
      hencohen83/zipformer2-66m-streaming-he-litert-sm8750), through Qualcomm's LiteRT dispatch library.
    Both load one set of Qualcomm's libraries, QAIRT 2.52's (`com.qualcomm.qti:qnn-runtime`, only the CPU side and
    Hexagon V79; they must be files on the phone: useLegacyPackaging; `libcdsprpc.so` asked for in the manifest):
    LiteRT 2.4.1 needs 2.52, and 2.52 loads the 2.40 context binaries. LiteRT's Kotlin API and libraries are taken
    out of its AARs by the build (`unpackLitertLibs`, `litertKotlinApi`) without their `org.tensorflow.lite`
    classes: as a dependency, litert-api 2.4.1 replaces the 1.4.1 Play services' LiteRT needs, which then opens no
    model (the CPU's speech model, Silero, the face models).
  - **CPU** everywhere else, and on SM8750 once the chosen NPU engine failed to load there (until it is chosen
    again or the app is installed again; the error is logged. Before 2026-12-01 the failure stayed for good, and the
    S25 kept the first build's, which couldn't reach the NPU): `LiteRtTransducer`, LiteRT from Google
    Play services (the runtime Silero already uses: nothing added to the APK), with the graphs converted with
    litert-torch (int8 weights for the encoder: 76 MB in all, hencohen83/zipformer2-66m-streaming-he-litert).
  On the S25 (2026-12-01, a 20 s clip, the model loaded): Qualcomm directly 0.29 s, LiteRT on the NPU 0.58 s, the CPU
  0.7 to 0.9 s. The encoder takes the same on both NPU engines (about 0.2 s); LiteRT's extra time is in the decoder and
  joiner, hundreds of small calls at about 0.5 ms more each. Loading takes about 0.3 s on each; the app's memory (PSS)
  grows about 25 MB on either NPU engine and about 190 MB on the CPU; battery wasn't measured. Both NPU engines wrote
  the same text. A 30 s clip on sherpa-onnx took 2.4 s. The NPU path gives the text sherpa's did (one word apart in
  3 clips); the CPU's int8 weights move a few words. A model downloads from its publisher at a pinned commit,
  sha256-checked, into noBackupFiles/speech: by itself on Wi-Fi, or on any network from Download in Settings › Talk ›
  Speech model, which shows the model in use, its size and progress. It is kept loaded 2 minutes after a clip is
  written out. The whole clip is fed at once (48 kHz decoded with Android's Opus, low-passed and taken to 16 kHz by
  `SpeechDownsample`); words and their starts come from the model's pieces (`SpokenWords`). No punctuation of its own. Debug builds: `am broadcast -n com.chencohen.ptt/.DebugTriggers -a transcribe --es wav
  <file in files/> --es engine qnn|litert_npu|cpu` writes out a 16 kHz WAV (logcat PushSpeech).
- **Settings › Talk › Write out voice bubbles**: on by default (`PttSettings.writeOutPushes`); the Speech language and
  Speech models sections under the switches and, on SM8750, the engine in Advanced (screens/settings.md).
- iOS: no `SpeechToText` yet (the shared fbank and search are ready for it; the graphs would need a runtime there);
  its bubbles show without words.
- Not yet: Edit text on my bubble, Copy text, writing out again in another language (a chat's language applies to bubbles written from now on), the listener writing out a push
  from an older app, the words in the Chats list's preview.

## The live talk code's refactor (2026-11-30, hen: "clever layers sound good")

Seven steps, each shipping alone, towards one shared live view per chat that every screen draws (the study:
`talk-refactor-report.md`, at a8e5f69). **Step 0, small repairs, done:** the chat's slice passes the whole talk state
(cut only where it is by chat: `ChatSlicer`, tested), Full screen tells Talk its hands-free ("full"), what the
floating window and the services change in Messaging, Talk and LiveTalk runs on Messaging's thread
(`chatInFront` published from it), and End call goes through `Talk.endCall` alone.

**Step 1, the live view, read-only, done** (`talk/live/`, `LiveViewTest`): `LiveView.of(talk, LiveInputs)` is a pure
function of Talk's state and what beside it says so (this phone, the clock, the room's arriving pictures, each push's
message, each chat's Voice | Video, its people's "can hear"; `MessagingState.liveInputs`, Android's `liveView`). Per
chat a `ChatLive`: `talkers` (everyone else talking to me, by start, never this phone's own push, with
`showsTalking`'s mute and urgent rules; the rest `silenced`), `them` (them rather than my other phone, P10), `mine`
(my push, held or hands-free), `myHandsFreeSince`, `callSince`, `joined` (`Joined`), `mutedUntil`, `mutedBy`,
`cantHear` (`CanHearRules.cantHear`), `hungUp`, and the talk buttons' `bar` (`BarButtons`, now shared and pure, read by the floating bar and the chat: Stop sending
in Push's place while I'm hands-free, and Silence left of every Push; right of it one Hang up for the chats live to me, `HangUps`, `HangUpButton`). `LiveView.live`/`order`/`target` (with the bar's `TalkTarget` memory
as `LiveRuns`) and `heard` (the notification's "heard in the room"). A talker's video is decided once
(`LiveInputs.video`: pictures arriving, or the message says so). The notification, the widget, the floating window,
the chat, the Talk tab (`TalkLine` for the button's words), full screen's renewal loop, the woken screen and iOS read
it; `TalkUiState.talkers`, `otherTalker`, `otherTalking`, `liveChats` are gone. Left for later steps: my push's run,
hands-free and renewals (the chat's, the bar's and full screen's UI-held flags and loops, step 2), the bar's own
burst hold and the floating chat's `LiveNow` (step 3), rooms (step 4), `front` and `floating` (not stubbed), the
clocks (`elapsedSince`, `elapsed`, step 7) and the Swift side's own `liveSince`.

**Step 2, my push in shared code, done** (`talk/live/PushRun.kt`, `PushRunTest`; docs/screens/talk.md, "My push's
run, in shared code"). `PushRuns`, on Messaging's thread, owns my push's run: events in (`PushDown(chat, video?)`,
`PushUp`, `Lock(kind)`, `MarkUrgent`, `Stop`, `EndCall`), `TalkUiState.runs` out, read as `ChatLive.mine` (`MyPush`:
state, mode, urgent, `since`, `handsFreeSince`; `ChatLive.paused`). It decides tap or hold with its own timer (D11),
hands-free (D3: `setHandsFree` and its holder names are gone), the 55 s renewals (D5: the chat's `LaunchedEffect` and
`TalkRun`, the floating bar's `renew`, full screen's loop are gone), video per press (D13), and asks
`TalkHost.keepMic` at the lock and at a press from outside the app (decision 10; Talk is ready lost its seconds cap and
`adopt`). One run-stitching gap, `LiveRun.GAP_MS` (D6). The pause/resume stack (hen, 2026-11-30): a push in chat B
pauses a hands-free run in chat A (A's members see me leave) and A resumes when B's run ends; chains; a call ends
every run and is never touched. Left for later: A's room kept listen-only while paused (step 4), the floating bar's
own drawing flags (`talking`, `locked`; step 3 and 5), the auto-call timer and auto-accept (step 6). Next: step 3,
front and the floating window's content in shared code.

**The room stays where my push is live** (2026-11-30, found testing pause/resume on the testbots): `LiveTalk.show`
moved the one room to whatever chat came on screen, so opening another chat while hands-free in a group left the
group's room and the run ended (REFUSED). `LiveTalk.mineIn` (PushRuns' active chat) now keeps that room; the chat on
screen is only listened in beside it until I press there. `PushRuns` logs each step through `TalkHost.log` (logcat tag
`PushRuns`). The resumed run's call time restarting on the others' phones is fixed in step 3 (the beat's age).

**Step 3, the front and the floating window's content in shared code, done** (`talk/live/Front.kt`,
`talk/live/FloatingView.kt`, `FloatingViewTest`; docs/screens/notifications.md, "What shows is the shared
FloatingView"). What is on screen is one `Front` in the state (`MessagingState.front`): the app in front (`AppFront`:
`start`/`stop`) and the chat each surface shows (`Showing(surface, chat)`: CHAT is `openChat`, TALK_TAB `setHere`'s
screen, FLOATING_CHAT the floating chat, FULL_SCREEN full screen; `Messaging.showing`, `MessagingController.showing`);
`chatInFront` is derived from it (D8). `FloatingStore.update(liveView, front, now)` works out the `FloatingView`
(`bar`: the target chat, the faces when two or more are live, who talks there and my push there, its buttons, a
hang-up by them for 5 s; `row`: the items of every chat live off screen and of the floating chat's chat; `barStays`;
`rowChat`), keeping the bar's target (`TalkTarget`, D9), what was swiped away and what stays for a reply.
`TalkBubble.follow` draws it on every change; the eleven hand-made calls (`show`, `burstEnded`, `liveRow`,
`takeOver`, `handBack`, `backFromFull`, `chatOpened`, `leftApp`, `leftChat`, `cameToFront`, `windowClosed`) and
their 300/400 ms sleeps are gone (P3); "came over in place" is the window's own matter, keyed by the chat leaving the
front within 1.5 s. `TalkPlaying` only draws the notification, the widget and the volume keys from the live view.
Two things hen asked for came with it: nothing floats over an open chat's screen (the bar had sat over its Talk
button), the chat's live row showing the other chats' small pills instead (`OtherChatPills.inChat`, LiveViewTest;
conversation.md, "The other chats' pills"), and the floating bar says "Dana hung up". Since (hen's "A" for the Talk
tab): the Talk tab counts as a chat screen too (`Front.chatScreen`), so nothing floats over it; its chosen row draws my
push's pill inside it (`TalkRowLive`: options A and C of hen's "row-pill" mock; quick-talk.md). The beat carries the run's
hands-free age (`TalkBeat.sealSince`; talk.md, "Across a pause"), so a talker's call time is kept across a pause on
the other phones. Left for later: the Talk tab's chosen chat and the hardware buttons' reply chat still decide on
their own (decision 6, one target while someone is live: not yet), `LiveTalk.onScreen`/`pushShowing` (step 4's
RoomPlan reads the front), the other "on screen" checks (`MainActivity.onScreen`, `TalkReadyService.appOnScreen`,
`QuickReplyWindow`'s `chatInFront`), the bar's own drawing flags and burst hold (step 5), iOS's floating view (none
yet).

**Step 4, rooms by plan, done** (`talk/live/RoomPlan.kt`, `RoomPlanTest`, `LiveTalkTest`; docs/screens/talk.md, "Rooms
by plan"). Which talk rooms this phone is in is one pure rule, `RoomPlan.of(RoomInputs, RoomCapabilities)`: a role per
chat, Main (may publish), Listening or None. Main is a call's chat, else my push's (PushRuns' active run, or a press
waiting for its room), else the chat on screen, else a warm one, else the room this phone is in while it lingers, else
the newest chat with a live talker. Listening is my paused hands-free runs' chats (`PushRuns.pausedChats`, so I keep
hearing A while my push is in B, hen 2026-11-30), every other chat with a live talker that isn't muted or hung up, the
chat on screen beside my push elsewhere, and a warm chat beside the main one. Since 2026-11-30 the chat the floating
bar's Push shows for is an input too (`RoomInputs.pushShown`): Main after the chat on screen, so a press on the bar
goes out at once and its ring isn't grey (hen's S25: the room was left 0.4 s after a hands-free Stop on the bar;
docs/screens/talk.md, "The floating bar's Push holds its chat's room"). Android holds four rooms, iOS one (only
Main). `LiveTalk`'s reconciler compares the plan with its rooms after each event (show, warm, cool, a burst, a push's
end, my runs changing, mute, Hang up, a linger running out) and joins, leaves, promotes or demotes: when the main room
moves from A to B with A still live, A's transport is kept and demoted (`TalkTransport.listenOnly(true)`: microphone
and camera unpublished, LiveKit's room still joined) and a spare transport joins B, so A is never left (the S25,
2026-11-30: ~20 s of nothing from testbot2 until its next renewal, P7); when A is Main again (B's run ended, A
resumed) the same transport is promoted, with no new join. Nothing is published in a Listening room; a call's room is
never demoted or left. The checks scattered over `enter`, `warm`, `burst`, `show`, `leaveLater`, `holdOff` and
`hangUp` (`onScreen`, `warmChat`, `lastBurst`, `held`, `mineIn`, P6) are now inputs of the plan; the mute that rejoined
can't, since a muted chat is None unless it is on screen or I talk in it. Left outside the plan: the microphone's
readiness (`micWanted`: the chat or the floating bar's Push on screen, hen's 2026-11-25 rule), going to the back
(`background`'s wait for a burst to end, then no linger), the press's own waiting (`readyForPress`), the stale
call-audio rejoin, `leaveNow` (a call, the connection stopped), and the room lost under the phone; `onScreen` is still
told by `show` rather than read from `Front`. Next: step 5, splitting `TalkBubble`.

**Step 5, the floating window split, done** (`FloatingWindows.kt`, `FloatingBar.kt`, `FloatingRow.kt`,
`FloatingPills.kt`, `FloatingLook.kt`; `talk/live/BarPose.kt`, `BarPoseTest`; docs/screens/notifications.md, "One pose,
one move"). `TalkBubble`'s 5250 lines are five objects, each member moved whole, reaching each other by named imports
so every name means what it meant: `FloatingWindows` follows the shared `FloatingView` and owns the windows, the dock,
folding, lifting, swiping and the places kept on the phone; `FloatingBar` draws the bar from `BarButtons` and turns its
touches into events (`makeBar`; its window is `FloatingWindows.addPill`'s); `FloatingRow` is the live row at the top
(LiveLayout, LiveMotion, its own window); `FloatingPills` its drawing pieces; `FloatingLook` the sizes and colours.
`TalkBubble` is the small door the rest of the app calls. P5's four movers of the bar's place (`foldMove`, `slideOff`'s
own animator, the settle and arrival animations) are one `BarPose` (shown, folded, away, dragging; shared, with what
each ask does from each pose and each pose's offset) and one animator (`FloatingWindows.glide`): a fold
can no longer stop a swipe away, or the fade into the chat, half way. `FloatDock` (docking, the drop rule, the swipe
speed, the fold rule, where the videos rest) moved to sharedLogic with its tests. Recordings before and after on the
testbots: `oneclock-video/tests/step5-before`, `step5-after`. The quiet fold and its beat (`FloatDock.QUIET_MS`,
`BarPose.beat`) were removed on 2026-11-30 (hen: "remove this auto hide feature"); the keyboard, full-screen and
by-hand folds stay. Left: the bar's own drawing flags (`burstLive`, `talking`,
`locked`, `outside`) beside the shared view, `pillMorph` (the bar's shape) and `joinAnim` (the row's joined pill, deleted 2026-12-09), which
move other things than the bar's place. Next: step 6, calls and Telecom.

**Step 6, calls and Telecom, done** (`calls/InCall.kt`, `calls/AudioOwner.kt`, `calls/CallHostOrder.kt`,
`talk/live/RoomCall.kt`, `talk/live/FullScreen.kt`, `androidApp/.../Telecom.kt`; `CallStageTest`, `AudioOwnerTest`,
`CallHostOrderTest`, `FullScreenTest`, cases in `LiveViewTest`, `RoomPlanTest`, `LiveTalkTest`, `PushRunTest`;
docs/screens/calls.md, "Ringing outside the app" and "Live talk full screen"). `Calls` itself is unchanged. The talk
room's call (`roomCall`) moved from Messaging into Talk's state (`TalkUiState.roomCall`) and is read as
`ChatLive.call` (`LiveView.call`). One "in a call" (D15): `CallStage` (none, ringing, placing, on, ended, from Calls'
call and the room call) with `carriesMedia` (Talk.inCall), `going` (the chat's warm camera, the floating bar's video)
and `screen` (over the lock screen). One audio owner (P9): `AudioOwner` (CALL from a call's ring to its end, TALK while
talk is in use, else NONE; `Messaging.audioOwner`, followed on Android by `TalkAudio`): while a call has it,
`SpeakerphoneMic` and the room's call speaker leave the mode and the communication device alone and no Telecom talk
session starts (a running one ends at the ring), and no talk room is joined (`RoomInputs.phoneCall`, the plan looks
again when the call ends). The host callbacks in order (P9): `AndroidCallHost` takes ring, ongoing, ended and missed one
at a time as they came, none for a call already ended (`CallHostOrder`). One Telecom adapter (D17): `Telecom.kt`
registers once with video calling, for both the talk session and calls. Full screen is a view of my hands-free run:
`MessagingState.fullScreen` (`FullScreenOpen`) instead of the app's `LiveFull`, the call it draws worked out in shared
code (`FullScreen.view`, no `CallUi` made up in the screen), opening (a held press goes on hands-free), its microphone
and camera, leaving (the run kept only for the floating window) and Hang up decided there. Hang up's meanings (D16):
the call screen's is `Calls.hangUp`, the room call's `endRoomCall`, and full screen's is now the floating bar's End
call (`Talk.endCall`, nobody muted, hen's decision 7 as 2026-11-30 left it), going back to where it came from (the app
to the back when it came from the floating window; before, it always opened the chat); the bar keeps End call and
Mute. The dead in-chat call code is gone (D18, decision 9: `BothLiveChip`, `RoomCallTop`/`RoomCallBottom`,
`InChatCall`, `ChatCallTop`/`ChatCallBottom`, `inChatCallFor`). Left: the 10 s auto-call timer
(`ConversationScreen`'s `LaunchedEffect`) and the auto-accept of a video call while both live (`HomeApp`) still sit in
the UI; `CallSession.ringing` (keeping the process for a ringing call) is still Telecom's own. Next: step 7.

**Step 7, clean up, done** (`talk/Mute.kt`, `util/Elapsed.kt`, `talk/live/BothLive.kt`; `ElapsedTest`, `BothLiveTest`,
cases in `TalkTest`; docs/screens/talk.md, "One mute with a duration"). One mute with a duration (D10, hen's decision
4: merge): the playing notification's Mute <name> 1 h was an Android preference of its own (`TalkPlaying.mute`, read
in `prepareToPlay` and the wake-up); it is now `Talk.dismiss` for `MuteLength.HOUR`, so it is the one state every
mute is (`TalkUiState.dismissed`, `ChatLive.mutedUntil`): the bar's Silence shows it for the hour, a countdown
"<name> muted for 1 h" has Undo, the talker is told (their word taken for up to an hour, `MuteLength.heard`; it was cut
at ten minutes), its pushes are saved, its room left, and urgent pushes come through (they didn't under the old hour).
The visible options are as before (Dismiss · 5 min, Mute 1 h, a volume key, the bar's Mute). Decision 5 (a muted
chat open on screen: its talker dimmed with a mute mark) isn't recorded as decided, so the chat and the Talk tab still
show nothing of my mute; iOS has no mute yet. One clock helper (D14): `Elapsed` (a running clock in whole seconds
gone, a countdown rounded up, a length to the nearest second, and when a ticking clock's second turns) is what the
chat's pills, the Talk tab, the call screens (`ticking`, `timeLeft`), the floating bar and row, the notifications, the
widget, the car and iOS show; the chat and the Talk tab rounded a running clock to the nearest second while the bar
cut it, so the two read a second apart for half of each second. iOS's own pill time (`liveSince`, from when Swift first
saw the pill live) now reads my push's run's start (`IosViews.pushSince`, `clockSince`, `length`). Left-for-later
items done: the floating bar's "a new call end, not an old one at its first look" is `HungUp.follows`; both live
(`BothLive.of`) and its 10 s (`BothLive.AUTO_CALL_MS`) are shared, and home takes a ringing video call from a chat where
I'm hands-free (`BothLive.takesAtOnce`, read from the live view: before, only while that chat's screen had told home
so through `onBothLive`, now gone). Left, and why: the bar's own drawing flags (`talking`, `locked` are the finger's
gesture on the bar before the shared run hears of it; `burstLive` holds the bar over a renewal's gap; `outside` is the
floating chat's row, not the bar's): deriving them changes how a press feels and needs the touch path redone, so not a
clean-up; the 10 s auto-call wait still runs in the chat's `LaunchedEffect` (it is a "while this chat is on screen"
timer, moving it means a Front-driven timer in Messaging); decision 9's second half (removing "Send through the
server when they're away") was decided later (2026-11-27, hen: "push = LiveKit only, no upload fallback") and is done
(see "LiveKit only"); decision 6 (one target while someone is live), the
other "on screen" checks and `CallSession.ringing` as steps 3 and 6 left them. Debug builds mute by adb as the notification does (`DebugTriggers` `-a mute --es chat <user> [--es length hour]`, `-a unmute`). Next: step 8, the whole-app sweep into
shared code.

**Step 8, the whole-app sweep, done (first sweep)** (`messaging/ChatList.kt`, `ChatNames.kt`, `GroupPage.kt`,
`ByChat.kt`, `OwnDevices.kt`, `ChatSwitches.kt`, `enrollment/InviteFields.kt`, `talk/NoticeRules.kt`,
`talk/live/LiveLayout.kt`; `ChatListTest`, `GroupPageTest`, `ByChatTest`, `OwnDevicesTest`, `ChatSwitchesTest`,
`InviteFieldsTest`, `NoticeRulesTest`, `LiveLayoutTest`, `LiveGroupLayoutTest`). The Android and iOS screens were
swept for rules they held themselves (the inventory: `oneclock-video/step8-inventory.md`, 58 items); the 17 with the
most worth, first those both apps wrote, moved, with behaviour unchanged. Both apps now read: the Chats list's order,
its invitations and a row's line (blocked, a changed key, waiting, the last message with "You:" or its writer, paired;
a group's gone or count), a message's one-line kind (`MessagePreview`), contact titles and chat names, who can be
picked, a group page's owner, header, people and member labels, one chat's part of the "chat/user" maps (viewing,
typing, live drafts, carets, replies; iOS's typing and Android's home had each), Your devices' "seen" and key words,
and the invite screen's field for an error and the short server id. Android alone, now shared for iOS: the Calls
tab's list, the unread badge, a group chat's note (the quick reply window; ChatRoute after the caption-box work), a
chat's own switches in TalkSettings (`ChatSwitches`), a chat's notification id (written twice and bound to agree),
the missed push's kind, sound or vibrate or nothing (twice), and the live overlay's whole layout (`LiveLayout`, pure
and tested but in the app; ConversationScreen reaches it through a typealias in `ui/live` until the caption-box work
lands). Differences kept on purpose, each platform's own: iOS shows the plain unread count, names deleted messages
and media in a preview, and says a device's last time relatively at any age (Android's way for both since the second
sweep). Next, from the inventory: the subtitle
and auto-call timer in the chat and the rest of ChatRoute/ConversationScreen after the caption-box PR; the Push
gesture (three implementations: the floating bar, the Talk tab, the chat), the floating row's pill-or-box rules, the
update state machine, the playing notification's wake rules, the quick reply window's `answered`, the link routing
(Android's and iOS's), the Talk tab's chosen row, the call screen's layout choice, byte sizes, the face letter (five
rules, hen to pick one). Bugs seen on the way are listed there too (the gender card never shows; home's `hearOf`
misses the per-chat Dismissed rule; two running clocks rounded as lengths; a group notification names its writer by
user name).

**Step 8's bugs, fixed** (the inventory's eight; tests `HearOfTest`, `MediaSharingTest`, `NoticeRulesTest`,
`TalkWidgetStateTest`, `InterruptionFilterTest`): the gender card shows on Chats (it sat in the Talk tab's branch
asking for Chats); home's "can hear" is the shared `MessagingState.hearOf` (a chat's mute of my pushes shows as
Dismissed on the Talk tab too: `LocalHearIn`); the voice button's, the recording strip's and the live video bubble's
running clocks are `ticking` (`Elapsed.since`), not a rounded length in their own loops; a group notification names
each writer by their contact's name (`ChatNames.user`); the viewer's Info says until when the server keeps an original
from the message's keepDays, or no date when kept for good (`MediaSharing.onServerUntil`; it said 29 days always); the
woken screen stays while anything of talk goes on and closes at once otherwise (`NoticeRules.wokenScreenStays`: it
left out a push beside, my run and my press connecting; its "3 quiet seconds" had become hen's "immediately", so the
comment is what changed); the car's clock reads my push's start in the store (`CarTalkClock`); Do Not Disturb is one
definition, any filter but "all" and not "unknown" (`NoticeRules.doNotDisturb`), for who can hear, the message sound,
the ringer, the woken screen and Talk volume.

**One Push gesture** (2026-11-30, step 8's B13; `talk/live/PushGesture.kt`, `PushGestureTest`, `BarTouchTest`;
recordings `oneclock-video/tests/gesture-before`, `gesture-after`). Push's gesture was written three times (the chat's
`holdOrLock` with its `PushLock` decision, also drawn by the Talk tab and the floating chat; the floating bar's `touch`;
iOS's hold only). It is one pure state machine now, `PushGesture(PushOffer)`, fed the finger (`down`, `move(dx, dy)`
in dp from where it went down, `up`, `cancel`; `hearing` when someone stops hearing, `lost` when the screen goes off)
and saying what to do (`Down`, `Up(tap)`, `Lock(kind)`, `Urgent`, `Target`, `Warm`, `AskCamera`, and on the bar
`Swipe`/`SwipeEnd`), which each surface turns into PushRuns' events (PushDown, PushUp, Lock, MarkUrgent) and draws
(`toSide`, `toLock`, `bell`, `urgent`). `PushOffer` says where the targets lie (`PushAxes`: the screen's lock above,
side target left; the bar's from its edge, with a swipe toward the edge) and what is offered (iOS: no video yet). The
chat's feel is the reference: thresholds 72 dp to the side target and to the lock (`SIDE_DP`, `LOCK_DP`; the bar had 48
and 56), 16 dp for the camera's warm-up and the bar's swipe from Push (`WARM_DP`, `EDGE_DP`), a target only lighting
while the finger is on it and taking the press only when the finger lets go on it (2026-12-01, hen: the video lock
switched at once on the slide over; now sliding off a target before letting go aborts it, `Step.Leave`; the bell turns
the press urgent on release, `Lock(URGENT)`), the camera asked once per press. The floating bar's own touches (a 400 ms hold or a drag lifting it, a swipe toward its edge, folded tap or
swipe in, the grip) are the shared `BarTouch` beside it. iOS feeds `IosPush` (the gesture with the controller's
events) and gains the side target and Stop sending.

**Mute's slide** (2026-12-01, hen; `talk/live/MuteGesture.kt`, `MuteGestureTest`). While I send hands-free, Mute
(Stop sending) takes a slide beside its tap, fed like Push's gesture and decided in one state machine, `MuteGesture`:
voice offers **camera on** where Push's video lock is, video offers **camera off** where Push's side target is
(`PushAxes`: on a screen up and left, left in either language; on the floating bar toward the screen's inside and in
Chat's place, up on a bar standing upright). The target lights past 72 dp (`TARGET_DP`, one buzz) while the finger
heads for it (more along than across), goes out when the finger slides off, and only letting go on it switches: the
store's `Lock(VIDEO)` or `Lock(VOICE)`, so it is one run and one call time, urgent stays urgent, and nothing about
sending changes. Letting go anywhere else after a slide (past 16 dp), a cancelled touch or the screen going off
changes nothing; a tap stops sending as before. Toward the camera the camera warms past 16 dp (`WARM_DP`); without
the permission it is asked once per press, the target never lights and my sending goes on. No slide in a call, while
my run is paused for a push elsewhere (`MuteGesture.offerFor`), or on iOS (no video push there yet).

**Step 8, second sweep** (the inventory's "later" items, moved with both apps reading them; where Android and iOS did
something differently, Android's way for both, 2026-11-30). Small and pure: byte sizes (`util/ByteSizes`: the chat's
storage card, the viewer's Info and its "Get the original (N MB)", Storage's cache in GiB, each its own rule as
before; `ByteSizesTest`), a picture's upright shape (`talk/VideoShape`, four copies in the floating row, the Talk video
view, the viewer and a kept call's player; `VideoShapeTest`), fit and cover (`CallGrid.content` read by the cover and
fitted boxes and the kept call's tile, `CallGrid.cropShare` for the crop outlines), face hints (`FaceHints.lost`, the
1.5 s the call tile and the Talk view wrote beside `EXPIRES_MS`; `ease`, the following's smoothing; `moved`, the call
tile's jitter rule; `CallGrid.Face.of`, a head's width; `FaceHintTest`, `CallGridTest`) and "user.device"
(`messaging/Identity`, the call screens', the kept call's, Calls', LiveTalk's, Talk's and Groups' own parsing;
`IdentityTest`).
The face letter is one rule (`messaging/FaceLetter`, `FaceLetterTest`), in every circle of both apps: the name's first
character as a person sees it, after leading spaces (`util/Graphemes.first`, 2026-11-30, hen: a whole emoji with its
skin tone, a family's ZWJ sequence, a flag's pair, a keycap, a letter with its marks; Kotlin/Native has no
BreakIterator), upper-cased only when it is a letter ("ß" stays one), none for a blank name. The sweep first took the
Chats list's Android rule (one UTF-16 character, an emoji cut in half); before, the floating bar and iOS took
the trimmed name's first code point or character (an emoji whole), the live panels, the read marks, the composer's
faces and the floating row and pills `take(1).uppercase()`. The four differences kept in the first sweep are Android's
way on iOS too: the unread badge says "99+" (`ChatList.badge`), a row's preview is `MessagePreview.of` (2026-11-30, hen:
a deleted message says "Message deleted" and media without words its caption or "Picture", "Video", "File", as iOS did,
on Android too; the sweep's body-only `MessagePreview.row` left them blank and is gone), a device seen over a day ago says the date, and an
error that isn't the invite's is said under the code (`InviteFields.of`; `InviteField.OTHER` is gone).
Where an opened link goes is `AppLinks.route` (`LinkRoute`, `PairingController.route`; `AppLinksTest`), Android's
rules for both: an invite of this phone's server pairs with its inviter, any other invite enrolls with it (iOS
ignored one from another server once enrolled), a Link a phone code and an enrollment link only while not enrolled.
An Add contact code opened as a link (the phone's own camera reading the QR code, its web form or `ptt://pair`)
opens Add contact on it as if scanned there (`LinkRoute.Contact`, `PairingController.scanned`), and before enrolling
the wizard's note that it is a contact code (`LinkRoute.ContactBeforeEnrolling`, `EnrollmentController.openContactCode`;
2026-11-30, hen: since the sweep it did nothing, and on Android it never had). Android opens `ptt://pair` too, and
iOS's Add contact QR code is the web form, as Android's; an enrollment link with only a code (no server) is an
enrollment link (`AppLinksTest` has every kind).
The Talk tab's chosen row and its faces' ring are `talk/live/TalkTabChoice` (`TalkTabChoiceTest`).
The call screen's layout (group, normal, solo or plain; when the controls hide; a picture's shape before its frames
say it) is `calls/CallLayout`, and full screen's "microphone off turns the camera off, the camera on turns the
microphone on" `MicCamera` (`CallLayoutTest`).
The playing notification's rules are `talk/PlayingNotice` (`PlayingNoticeTest`): why a push doesn't wake the screen
(Open Talk off, the screen on, Do Not Disturb, muted, the battery low), a push (voice or video) waking it once, a quiet
record or a heads-up, and when a volume key mutes the push playing; TalkNotices keeps the notification itself and the
waking (Android's windows and intents).
The update state machine is `update/UpdateMachine` with `UpdateState` (moved from AppUpdates; `UpdateMachineTest`):
busy, a check's answer or failure, Update with or without Install unknown apps, the background work's step (nothing,
notify once, later, download) and the installer's answer (confirm on screen or by notification, offered again when
cancelled, failed).
The quick reply window's holding is `messaging/QuickReplyHold` (a message held while a woken push plays, held by the
window with its sound only when it opens it, or the shade; posted silently when left unanswered or the woken push is
over) and its `answered` flag `QuickReplyAnswer` (answered, more came, switching away or closing on a chat left
unanswered; `QuickReplyHoldTest`).

## The call management refactor (2026-12-09, hen: "refactor everything that related to call management, remove unused code, make it better")

The hands-free call at the top (`CallCard`, `CallOfLive`; drawn by `CallTop` in the app and `FloatingCall` over other
apps) is the design; the layers that grew before it are trimmed to what still draws. No change anyone sees but the
double shapes it removes. In steps, each building and passing:

**Step 1, what nothing calls any more, removed:** `LiveFullScreen` (the call screen as the live full screen; the new
full screen replaced it) with `FullScreen.view` and `FullScreen.keepsRun` (closing full screen says `keepRun` itself);
`TalkTabGuests` (the Talk tab's guest rows, gone since every chat is on its list) with its test; the chat's
`LiveBoxes`, private `VoicePill` and `LocalLiveBoxHeight` (never provided); the Android `ui/live/LiveLayout` alias
(the chat reads the shared `talk/live/LiveLayout`). Kept: `LiveVideos` and `CallScreen`'s `live`, `minimize` and
`canFlip` (an ordinary call's screen; for hen to decide).

**Step 2, one keep-through-a-gap rule:** the chat a call is drawn for stays `CallHold.HOLD_MS` (8 s) after it stops
being found (a renewal's gap), unless hung up or no longer shown there. The app's call at the top (`HomeApp`, its
`CallKept`) and the call over other apps (`FloatingCall`, its `goneAt`) each had a copy; both are now
`CallChatKeep` (`talk/live/CallOfLive.kt`, `CallChatKeepTest`). The hold only rides over someone else's gap (2026-12-09:
"full screen closes at once when I hang up"): it keeps a chat only if someone other than me was hands-free in it when
last found (`CallChatKeep.theirs`), and never once the call there ended, hung up by me or by them
(`CallChatKeep.over`, so not after my own Hang up, and after theirs only while its call-ended pill shows), nor after my own Stop alone. Which chat each surface draws stays its own
(the app: full screen's, else the open chat when `CallOfLive.onTop`, else `CallOfLive.shown`; over other apps: the
shown call among the floating window's chats). One clock: the chat's call time (`TalkUiState.callSince`, `CallStarts`),
else the first hands-free start (`CallOfLive.since`); `HandsFreeClock` is left only to the old rows that still draw
(the lock view, push video, split views).

**Step 3, the words nothing says any more:** 16 strings no code reads (in both languages, and iOS's from
`tools/ios-strings.py`): the old live panel's "live" and "live, hands-free", the old bar's "You're talking" and "%1$s
and you are talking", the old talk screen's Talk, Hold the button to talk, Back to the chat, Full chat, Video on and
off, the old call screen's End, Fit and Fill, and three old debug lines.

## Together: no echo from a phone next to me (2026-12-10, hen)

hen: "when i near Sharon and i push voice there is echo from her phone. suggest smart way to prevent my voice on her
phone in a group when we near each other", then "maybe a quick way to set the people near me", "or a way to identify
the echo and stop the voice on other phone"; chose **Echo catch + quick picker** from Fable's mocks (project files
`near-silence/`). Shared rules in `talk/Together.kt` and `talk/EchoCatch.kt`; `TogetherTest`.

- **Together** is one state for a pair, both ways, in every group the two share: neither phone plays the other's voice,
  live or as a clip, because each hears the other in person. Never in their own one-to-one chat (2026-12-12, hen:
  "when i set that sharon is near me in a group i should be able to send her push in the private one on one chat"):
  a push there is played as always, its echo isn't listened for, and its options drawer has no Who's with me?
  (`TogetherRules.appliesIn`). The push is still kept there, written out, with Play
  (`HeardStatus.IN_PERSON`, "Heard in person" for the talker, counted as heard; no notice, marked read). Kept by user
  in `PttSettings.together` (`Messaging.isTogether`, `setTogether`, `endTogether`); Talk asks `togetherWith` for each
  push in a group; `LiveTalk.holdUsers` keeps every device of theirs at 0 in every group's room from the first word (Android:
  `LiveKitTalkTransport.holdUsers`; iOS has only the per-push silencing so far).
- **Told end to end** as `Content.together` (`TogetherContent`: on, minutes, Wi-Fi, echo), queued, never a push: in our
  one-to-one chat, else through each group we share with `users` naming who it is for.
- **How it ends:** "We leave this Wi-Fi" (the default): each phone watches only its own Wi-Fi, the one it was on when it
  began, and ends it for both when it leaves (nothing about a Wi-Fi leaves the phone; on none, or its name hidden, two
  hours instead); "2 hours"; "I turn it off"; or by hand (Undo, Play here, the sheet).
- **Who's with me?** (the chat's options drawer, first row): the chat's other people as faces to tick, then how long.
  Their faces in a group's header carry two linked rings, and its line says "With Sharon".
- **The echo catch:** while I push, `EchoCatch` listens to my own microphone (`MicTap`, fed by both capture paths) for
  my voice coming back from a nearby phone's speaker: between my words, what the microphone hears has the spectral
  shape of what I said a fixed moment earlier (160 ms to 1.5 s). Each frame's 16 bands, less the voice's long-term
  shape, are compared at every lag; a lag that holds for 200 ms, clearly more alike than the rest and than the lags
  80 ms either side (a room's reverb spreads, an echo is sharp), is the echo. Pushes in one chat within two minutes
  add up. Who it came from: the listeners playing my push live (HEARING, or in the room). One: together with them now,
  a note "Sharon is next to you · Not playing your voice on her phone · Undo", and theirs says "hen is next to you ·
  hen's voice isn't played here · Play here". Several can't be told apart yet: the note asks Who's with me?. Each
  release logs what it saw ("echo caught at 380 ms; best likeness …") for tuning on phones; the thresholds are a first
  guess from made-up speech.

## Next

iOS's next milestones ([ios.md](ios.md), "What is next"): live talk, calls, media, notifications, TestFlight.

The Firebase project for phase 3's push is `talk-3e556` (2026-11-22): `androidApp/google-services.json` is its
Android app `com.chencohen.ptt`. It isn't wired in yet (no google-services plugin, no Firebase dependency); phase 3
adds them. That file holds only public identifiers; the server's service-account key never goes in git.

## Sending only while the screen shows it (2026-11-25, standing rule)

hen: "when sending video or voice, only when the UI says it's transmitting, then transmit." What the screen shows and
what goes out are one thing:

- A press is live (pill or box, Stop) from the moment its sound goes into the talk room, and the room's microphone and
  camera are unmuted only while it is live.
- Nothing waits for a floor (2026-11-27, hen: "remove this logic"; TalkPhase.WAITING is gone): a Busy with my own
  floor asks again after letting go of my recent bursts, a Busy from anyone else ends the press as busy.
- Let go offline, or with no answer to the floor: nothing of it is kept or sent (it used to be kept as a
  voice message, which put 0:01 bubbles in the chat). Only the composer's voice message button records to keep.
  An answer that comes after the press gave up on it lets the floor go at once (2026-12-13; talk.md, "A stop
  before the start").
- A burst that was live and then lost the connection keeps what went out as its clip.

Tests: TalkTest aPressWhileTheOtherTalksWaitsSendingNothingAndGoesLiveWhenTheirsEnds,
aPressLetGoWhileWaitingSendsAndKeepsNothing, aPushWhileOfflineIsShownOfflineAndNothingIsKeptOrSent.

## The microphone only while Push shows (2026-11-25, standing rule)

hen: the microphone is open and ready (muted) only while a red Push button is on screen, in the chat or the floating
window, and no other app holds the microphone. Everywhere else (warmed in the background, the chat list, the app in
the back without the floating window, the screen off) the phone only listens: no microphone track, no recording, no
privacy dot. The exception is a hardware button (a headset's or a PTT key) pressed with no Push on screen: it opens the
microphone at the press; the clip records from the press and the room catches up.

Never taken from someone else (hen: "if the phone already uses the microphone for some reason don't hijack it"): in a
phone call, or while another app records, the microphone isn't opened ahead and a press is refused ("The microphone
isn't free", nothing shown live). If another app starts recording while ours is open and idle, ours is let go at once
and comes back when the microphone is free and Push still shows (MicGuard, AudioRecordingCallback).

## The camera only while the slide-up shows (2026-11-25, standing rule)

hen: "the camera should open only when the slide-to-video is appearing on screen". The camera (and its encoder and the
room's video track reading it) is open only from the moment the finger starts sliding up toward the video target (PushGesture's `Warm`, 16 dp up;
2026-12-01: a plain push never opens it; the old Settings › Talk › Get camera ready while talking switch is gone), or while video is live. Sliding back down, letting go or turning aside closes it (the bar at once, the chat after
`COOL_AFTER_MS`, 1.5 s; the room's own linger is none); the video box grows open only after the camera's first picture (`firstFrame`, Android
side; a failed camera never grows it); a quick press again opens it anew one step at a time, so it never comes up black. The room's camera track follows
the same rule (2026-12-01, hen: "the camera was on while I wasn't live"): it is published only from the slide up or
while video is live (`VideoGate`, shared), not when the room is joined or Push shows; sliding back, a Stop or a release
with no video live closes it (`closeVideo`: muted, not enabled, not read, unpublished, stopped), and a watchdog in the
room's probe closes it if its outgoing video still grows 2.5 s after nothing wanted it (`VideoLeak`; log "video left
while nothing is pushed"). A push let go before its floor was asked for ends at once, so no stale own push keeps the
"you" box and the camera. A camera another app
holds is not taken (CameraManager's availability): the slide up stays voice only and says "The camera is in use by
another app".

## Each push sent once: the room, or the clip (2026-11-25, hen; replaced)

A push went through the talk room when the other side heard it there, its clip uploaded only as the fallback (the
phone waited up to 500 ms at the grant to see the other side subscribed; a chat keeping its pushes and a group always
uploaded). Replaced by the server buffer below and then by "LiveKit only" (2026-11-27): a push never uploads its
clip, and that wait and the subscription check (`LiveTalk.allHearing`, `TalkTransport.subscribed`) are gone. Still so:
the receiver that heard a push live doesn't read the clip from the server afterwards; a woken phone's screen shows
the room's picture and keeps it through a moment without frames (a simulcast layer switch had blanked it).

## The server buffer for pushes (2026-11-25, hen: "server buffer", "send each push once")

A push goes out once, into the chat's talk room. Whoever isn't in the room gets it from the server's buffer, so the
phone never uploads a second copy.

**Sending.** Nobody waits to send, and there is no "Waiting for …" anywhere: in a one-to-one chat and in a group,
every talker has a floor of their own (a group no longer has one floor for all). A press unmutes the microphone track
(and, for video, the camera track) already published, muted, in the room.

**LiveKit only** (2026-11-27, hen: "livekit only, show connection indication without words, only visual"). A push goes
into the room and nowhere else: nothing is uploaded beside it. A press the room can't take yet waits for it instead
of going another way (the phone isn't in the room yet: right after a chat opens, a hardware button, the floating
window, the widget, a notification's talk-back, the car; or the room has no microphone track of this phone's):

- `Talk.connect` shows the press as `TalkPhase.REQUESTING` (the Push button's connecting look, no words) while
  `LiveTalk.readyForPress` joins the room and publishes the microphone's track, asking again every 500 ms for 10 s at
  most. Nothing is recorded meanwhile: what is said before the press is live isn't sent.
- The moment the room can take it, and the button is still held, the press begins like any other: the unmute, then
  the floor. The floor is asked for only once the voice is live in the room (`Outgoing.room`, `LiveTalk.talking`'s
  answer), so the others are never told of a push that reaches nobody. `TalkPhase.TALKING` shows from the grant.
- Let go while connecting: back to ready, nothing sent or kept.
- The room can't be reached in 10 s, or doesn't take the unmute: the press ends as `TalkPhase.REFUSED` with
  `OwnTalk.ROOM` (the button falls back to ready with a short buzz, no words), nothing sent or kept.
- The room is lost during a push (`LiveTalk.onLost`, or a segment recorded while the microphone is no longer live
  there): the press ends the same way; what went into the room until then is the push, kept on the talker's phone
  as its clip.

No upload fallback (decision 9, 2026-11-27, hen: "push = LiveKit only, no upload fallback"): the setting "Send
through the server when they're away" (the phone's own clip upload beside the room, for a server without the buffer)
is gone, with its words; an old saved value (`talk_clip_upload`) is left in the phone's settings and never read. A
chat that keeps its pushes (Keep voice / Keep video) keeps them on each phone, from what it played, and uploads
nothing either. Only a server without live talk at all (no LiveKit, `LIVE_OFF`) still takes a push by its clip,
uploaded as it is said, as phase 5a did. Each push's end says which in the log (Android: tag PushRuns, "push <id>
ended: into the room only, no clip uploaded"). Voice messages are unchanged: recorded, then sent as clips (PUT /blob).

**The recorder in the room.** ptt-server's recorder (package recorder, as for saved calls) joins a chat's talk room as
a hidden participant right after the first phone joins it (on its talk token), so it is there before any press. It
subscribes every talker's microphone and camera (the best video layer) and sends nothing.

**What it buffers.** For each push (a talker's track from unmute to mute), while any of the chat's members isn't in
the room with that track subscribed (the other user of a one-to-one chat; in a group, each member), the recorder
writes the push's frames, still encrypted end to end with the talker's room key (which the server never has), into a
growing blob of kind TalkBuffer, in the saved calls' track record format (microseconds since the push began, a key
frame flag, the frame). When nobody is missing, nothing is written. The blob's readers are the members who weren't in
the room (the relay's rules apply: pairing, blocks, group membership).

**Telling the absent.** Each of those members' devices gets a BufferedTalk frame on /ws (proto/ptt.proto: blob id,
the push's burst id, the talker's user.device, the chat (peer or group), audio and/or video, when it began) and, when
not connected, a talk push (the existing kinds), so a sleeping phone wakes for it.

**Keeping.** The buffer goes when every reader has read it to its end, or after livekit.talk_buffer_hours (default
24). It is not the kept-in-chat copy: each phone keeps a push in its chat (Keep voice / Keep video) from what it played
(the sender from what it sent); never a second upload.

**Playing.** The phone reads /blob/<id> as it grows, decrypts each frame with the talker's key (the talk key ring sent
end to end when it joined; the saved calls' decryption), and plays it through Opus and the video decoders with the
usual catch-up until live. If the same push is also heard live in the room, it plays once: whichever is live wins,
never both, and the picture never flips between the two (the last frame stays until the next draws).

**Fresh pushes only play by themselves.** A phone that learns of a buffered push plays it with catch-up only if the push
is still live or ended at most 5 s ago. Older than that (a phone that was offline for hours), it never plays by itself:
it downloads in the background and shows in the chat as a voice or video message bubble, a missed push at its own
time, with a usual message notification; it plays on a tap. The same for audio and video, one to one and in groups. Such a push is kept with
`Clip.missed` (neither played nor heard live here), and the chat shows a missed push as its bubble whatever the
chat's Keep voice / Keep video say (`ChatRows`; 2026-11-30: it showed no row at all). A phone that was away is told
of each kept push when it connects (the server's `TellUnread`, 2026-11-30: before, it was told only if connected at
that moment). The server's copy is read only once the talker's room key is here (it comes in a queued message,
after the server's word; waited for up to 5 s), its frames are added in order and all before the last segment is
made (2026-11-30: added each on a coroutine of its own, the push was kept as nothing), and a kept push told without
its burst id more than 10 s after it began is left alone (it can't be matched; kept before the server noted ids).

**Which way up.** The server's copy loses the rotation that rode beside each picture in the room. The pictures can be
the camera's own, on their side (wider than tall), or already upright (taller than wide). The phone gives them the
usual front camera's 270 unless the talker's camera said it is sideways, including when it hasn't said (a phone just
woken or restarted), and whenever a clip is read, a VP8 or H.265 key frame that was encoded taller than wide is not
turned a quarter (`TalkVideo.Splitter`, `CodedSize`; 2026-12-01, hen: a portrait video was sideways on the other
phone). So clips already kept that way show upright too.

**The sender's bubble, and taking a push back.** A push someone didn't hear live shows on the sender's phone too, as a
voice or video message bubble made from its own recording, with its state (waiting, delivered, played; per member in
a group). The sender can delete it for everyone before or after it is played: deleteTalkBuffer(id) (its talker only)
removes the server's buffer at once, and an end-to-end delete, as for a message, removes it from the phones that
already have it. A push everyone heard live makes no bubble (unless the chat keeps pushes).

**Telling the talker** (2026-12-01, hen: "when video or audio transmission turn into a message, i want to see it in chat
also, not just him, and i want to be able to delete it"). The server sends the talker's devices a `TalkKept` frame (blob
id, burst id) for each buffer it keeps (a video push: two), live and again on connecting. `Talk.onKept` puts the blobs on
my own message of that push (`Clip.keptBlobs`; told before the message exists, held until `granted`). Such a live push
of mine is written out on this phone, once, when it has both its blobs and its end ("Pushes as text"). A message with
`keptBlobs` is kept in the chat as a bubble whatever Keep voice / Keep video say (`ChatRows`, `ChatSlice`,
`TalkSettings.keeps`). Deleting it for everyone calls `deleteTalkBuffer` for each blob (after the Undo, with the rest,
NOT_FOUND counts as done) before the end-to-end delete. A frame without a burst id is ignored.

**The talker's whole copy** (2026-12-20, hen: "is it possible to save the original video, before the streaming, is it
possible that the recipient will get this?", picked "Yes, send my copy after"). The talker's phone records a video push
from the camera into its own clip (640×480, 30 fps) beside the room's stream, voice from the start and pictures from the
switch when a voice push turns video. When such a push ends and is kept as a message (this phone's chat keeps videos, or
the server kept it for someone away: `TalkKept`, even when told after the end; or a listener asked for it), that copy goes up once to a blob of its own
for the chat (`Talk.sendWhole`; not /blob/<burst id>, which is the server's clip of the push and takes no upload: the
first try got a 400 there), in the background, and a `ClipContent` with `wholeBlob` (its id) tells the listeners. Their phones
fetch it and keep it in place of what came through the room (`fetchWhole`; `Clip.whole`, and a copy they make later
never overwrites it); the bubble's first picture is read again from it. A listener who silenced the talker (or it was
sent quietly, or was heard in person, or Android wouldn't let it sound) while still in the room keeps the push from the
room, which leaves only its voice, and the server keeps none for them: at its end their phone asks for the talker's copy
(`TalkHeardContent.wantsWhole` with status 0, 2026-12-23; before, such a push stayed black). The ask gives no reason and
the talker is shown nothing, so "mute without telling" stays so. A push nobody keeps sends nothing; not
connected or refused, it stays as it was (no retry). Each push is its own: in a two-way hands-free video call each phone
sends its own pushes, one per renewal (55 s).

**Groups.** Members with the group chat open are in its room live; the others get the buffer and a push. Opening a
group doesn't warm its members (no silent group warm-up) unless hen asks for it.

## Open issues

### A push saved as kept message bubbles (fixed 2026-11-25 by the rule above)

At 12:50 a quick push from the S25 to testbot (voice, then slide up to video) ended as two kept bubbles on hen's side, a
0:01 voice and a 0:01 video, although testbot's keep switches were off. The pushes after it folded into the quiet line as
they should.

Likely cause: Talk.finish keeps any push that never got the floor (`!out.granted`: the start frame failed, or no answer
within GRANT_WAIT, so toVoice) as a voice message (ClipKind.VOICE, kept, sent by deliverVoice with ClipContent.VOICE). The
slide-up ends the voice burst and starts the video one 300 ms after the first lets go, so both can miss the grant together.
Since the burst was already heard live through the talk room, it should still be delivered, but as a burst (BURST kind,
folded into the session's line on both phones), not as a kept voice message. To do: reproduce with a quick
press, slide and Stop; log each message's kind and keep decision; add a test.

## Who can hear you, urgent pushes, live as long as they transmit (2026-11-25, hen)

Server: TalkStart/TalkState.urgent, HearState frame (15), Presence.hear, setHearVisible (server ux/dnd-hear). App: this
phone's Hear (AndroidHear: call, Do Not Disturb, ringer, media volume) goes to the server as HearState; a push that
comes while it can't hear is saved (CanHearRules), the talker told end to end (TalkHeardContent, HeardStatus); urgent
pushes through Do Not Disturb with the contact's switch and Do Not Disturb access (AndroidDndGate). Screens:
docs/screens/talk.md, "Who can hear you". The listener's live state follows the talker's room beats (TalkBeat,
LiveSigns): docs/screens/talk.md, "Live for exactly as long as they transmit".
**Heard through the room** (2026-12-01, hen: "i want to be able to know if she is not hearing me, and make this through the
room if she is in the room. but i can assume that if i see her in room, she can hear me"): seeing someone in the talk
room (`LiveState.present`, the header avatar's "in room") already says they hear me, so while I hold Push my face's ring
goes solid by presence alone (`HeardFace.of(listeners, told, present)`, `LiveInputs.present`: PLAYING when each listener who
can hear is there or told a heard status; no buzz on that, the buzz is for a told status). What the room carries is the
exception, `RoomHeard`: a tiny data message on the room's reliable channel (topic `heard`, plaintext "burst|status", any
`HeardStatus` 1..10, AES-GCM with a 12-byte nonce, aad "talk heard v1|" + the sender's "user.device"), sealed with the
TALKER's room key for that chat (one copy per distinct key of theirs, normally one), which the listener holds. `Talk.tell`
sends it (`LiveTalk.tellHeard`, from the Main room or a room only listened in) once per status change of a burst, only
the news: a push saved there (Do Not Disturb, silent, in a call, dismissed, asleep, urgent not allowed), or a played one
after a saved one (an urgent push let through), which clears it; the first HEARING goes by the chat message only.
With "tell when I mute" off a silent mute sends nothing. The talker opens it with its own key and the true sender
(`LiveTalk.onHeard`, `Talk.onRoomHeard`) and applies it in the order it comes, for a burst of mine in that chat, never
for my other device, in memory only (never `clip.heardBy`). The chat message (`takeHeard`) is unchanged, always applies,
and is the stored record. Who can't hear (`ChatLive.unheardBy`: can't hear and in the room, or told saved) gets a small
crossed speaker on my face (a group: a row of their own small faces below mine) and one rejecting buzz per burst (`cantHearBuzz`). Android-only: the badge drawing
(`LocalMyUnheard`, `LocalMyUnheardFaces`, `GlowRing.unheard`, `FloatingPills.UnheardRow`), the haptic, and `LiveKitTalkTransport`.

## The photo series (2026-12-28, hen)

+ › Series: Talk's camera, each photo sent as it is taken into one message, a film streamed while a button is held, and JPEG originals packed losslessly into
JPEG XL: [screens/series.md](screens/series.md).

## Pictures taken close together (2026-12-31, hen)

Pictures of one message taken within 2 minutes of each other share one place in the chat, turned by a swipe, over a strip of small ones; their
sender chooses which shows first, and joins or splits groups by hand, before sending or after: [screens/conversation.md](screens/conversation.md), "Pictures taken close together are one".
sharedLogic `media/PictureGroups`; `AttachmentContent.mainAt`, `together` and `togetherAt` (fields 25 to 27), `EditContent.seams` (13). Android only; the server knows nothing of it.

## Film live (2026-12-22, hen)

An event filmed in full quality and seen live in a chat: [screens/film.md](screens/film.md). Server: blobs that are open while they grow
(`/blob`'s Blob-Open, Blob-Last, Blob-Complete, `?follow=1`, `?live=true`). App: `AttachmentContent.live` (field 24), the film and its index
(`media/live/`), Talk's own camera (`ui/film/`). Android only.

## Saving battery (2026-12-22, hen)

Each phone saves its own battery from 15% and says so to the server (`SavingBattery`, `Savers`, `Send.wake_saving`), and a
contact may connect it anyway: [screens/contacts.md](screens/contacts.md), "Saving battery". Kept in the store settings
(`savingBattery`, `savingSkipped`), and told again on each connection. Connect anyway is a `ViewingContent` with
`anyway`, answered with `refused` by a phone whose user disconnected. The Android screens only: iOS tells no battery yet.

## Private messages (2026-12-22, hen)

Sent while Private is on in a chat's options, covered on every phone until its own fingerprint, face or PIN:
[screens/conversation.md](screens/conversation.md), "Private messages". `PrivateMessages` (sharedLogic) has the rules;
`Content.privately` (field 51) carries the content, so older apps show only a placeholder. The server knows nothing of it.

## Backup into Journal (2026-12-25, hen)

hen: "keep everything forever and avoid saving an encryption key because the key can be destroyed". A user may connect their
own Journal server; the Talk server then hands it the pictures, videos and voice messages of their chats, opened. The
server's side is push-to-talk-server-go `docs/backup.md`, the page [screens/backup.md](screens/backup.md). This changes the
rule that a file's key never goes to the server (2026-11-28), **only for a user who connected a Journal**: without one no key
leaves the phone.

- **Nothing is uploaded twice.** The files are on the Talk server already, sealed; the phone sends each one's own key
  (`MediaCrypto.partKey`, or the voice message's), never a message's or a chat's.
- **What goes** (`backup/BackupFiles.kt`): of a picture its biggest preview, of a video its 1080p clip, of both the original
  once it is on the server, and voice messages, sent and received. Not private messages, deleted ones, or ones not sent yet.
  They carry the place and the camera's details, which Journal reads. A preview names its original's SHA-256, so the original takes its place in Journal; a cropped picture's doesn't, as it
  shows only a part.
- **When** (`backup/JournalBackup.kt`): a whole look over the chats once connected to the server (at most every 10 minutes),
  5 seconds after new messages, and a few times while files wait. So on connecting, everything the server still has of the
  old chats goes too. What was asked for is kept in the store (`Spaces.BACKUP`), so it isn't asked again; a file that was gone
  or failed is asked for again after 10 minutes, an hour and a day.
- **The link** `ptt://journal?…` comes from the Journal app (`JournalLink`). The page always asks before it connects.
- The sealed formats are now the server's to read too: `theServerOpensWhatIsSealedHere` and
  `theServerOpensAVoiceMessageSealedHere` check the same hashes as its `TestTheAppsFormat`.

Not built yet: texts, pushes, other files and saved calls; uploading again what the server no longer has; restoring on a new
phone; telling contacts, in the chat, that a message they delete for everyone stays in the backup; a switch per chat.

## Sharing my location (2026-12-31, hen)

One tap in +'s tray sends where I am; the same message can go live, with a strip of the map under the
chat's header, a full map, and stops by itself: [screens/location.md](screens/location.md).
`location/` (sharedLogic) has the rules and the engine; places go end to end to the phones connected now, like typing, and
only what changes the share is queued. The server and its frames didn't change. Android reads its place in one spot
(`LocationReader`), as often as the engine says and only while it needs it; `LocationService` keeps a live share going.
Every place of a live share is kept whole beside its message (`PathBook`), and a phone asks the one that shared for what it lacks; the
ended share's map plays everyone's path back over a time bar (`PathView`). The streets under the maps are
OpenStreetMap's tiles, drawn by MapLibre under Talk's own drawing (`MapStyle`, `ui/location/StreetMaps.kt`; Settings › Privacy › Street maps). Everyone who shares can **meet** at one point (`location/meet/`), each phone planning its own way by
Valhalla over the roads it got once from the server (`RoadData`, `RoadPlanner`). Next: the streets
from a map file on our own server, and iOS.
