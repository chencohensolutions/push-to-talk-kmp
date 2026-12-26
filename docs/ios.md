# The iOS app

Talk on iOS (hen asked for it 2026-11-28): the same shared logic as Android, with only the screens native, in
SwiftUI. This page says how it is put together, what is built, and what is next. The screens themselves are the
ones [screens/](screens/) describes; where iOS differs, it says so here.

## How it is put together

```
iosApp/Talk (Swift)                      sharedLogic (Kotlin)
  Screens/, Parts/, Style/   ── draw ──▶   controllers' state (currentState, observe)
  App/TalkModel              ── calls ─▶   IosPtt: the controllers, the one Messaging hub
  Host/TalkHost              ◀─ asks ──    IosHost, IosSignal, IosDb (interfaces)
```

- **`IosPtt`** (`sharedLogic/src/iosMain/.../IosPtt.kt`) is iOS's entry, as `AndroidPtt.kt` is Android's: it builds
  the settings, the mTLS client, the key store, the encrypted store, the crypto engine, the one `Messaging` hub and
  the controllers (`connection`, `enrollment`, `renewal`, `settingsController`, `messaging`, `pairing`).
- **The screens** hold no logic. `TalkModel` keeps a `Store` per controller (its `currentState`, followed with
  `observe`); a screen reads the store it draws and calls the controller's methods. `IosViews` (Kotlin) picks out of
  `MessagingState` what a screen draws (the chat rows in order, one chat's last messages), so the state's big maps
  aren't copied into Swift on every change.
- **`IosHost`** is what only Swift can reach, implemented by `Host/TalkHost.swift` and handed to `IosPtt`:
  - `DeviceKeys.swift`: the device's mTLS key, EC P-256 in the Secure Enclave (in the Keychain as software on a
    simulator), never exportable; its certificate beside it; the `URLCredential` the TLS client presents.
  - `ServerTrust.swift`: the pieces of the server check. The rule itself (the pinned key of the enrollment link,
    else the server's own CA) is Kotlin's, in `IosMtlsHttpClientFactory`.
  - `SealedDb.swift`: the encrypted store (`IosDb`): the system's SQLite with every value sealed by AES-256-GCM
    under a key in the Keychain, bound to its space and key. Android's is SQLCipher (`SqlCipherStore`).
  - `SignalEngine.swift`: libsignal (`IosSignal`), through Signal's Swift library. The rules around it (who is
    trusted, which sessions exist, what is wiped) are Kotlin's, in `IosCryptoEngine`, the same as Android's
    `LibsignalCryptoEngine`. A Swift method can't throw into Kotlin, so each call answers a `SignalReply` whose
    `error` Kotlin turns into the engine's exceptions.
  - CryptoKit's AES-GCM for clips, media and call frames (`Aes256Gcm`).
- **Words.** Both apps say the same words under the same keys: `tools/ios-strings.py` writes
  `Localizable.strings` (English, Hebrew) from the Android app's `strings.xml`. Run it after changing strings and
  commit what it writes; the iOS build checks it. The few words only iOS has are in `Ios.strings` (keys `ios_…`).
- **Style.** `Style/Style.swift` is `LibraryStyle.kt`'s palette, type and shapes; one `MessageBar`, no alerts. Hebrew
  is right to left; addresses, codes and safety numbers stay left to right.
- **The project** is `iosApp/project.yml`, written into `Talk.xcodeproj` by XcodeGen (not committed). A build phase
  runs `./gradlew :sharedLogic:embedAndSignAppleFrameworkForXcode`, which builds the static `SharedLogic` framework
  for the SDK and configuration Xcode is building. libsignal is two packages of one release: its Swift source
  (`signalapp/libsignal`) and the prebuilt Rust half (`Packages/LibSignalFfi`, checksum pinned). Its version is the
  Android app's (`libs.versions.toml`).

## What is built

Milestone 1, the app in the foreground:

- Enrollment: the wizard (code, QR scan, paste, an invite's code), the key in the Secure Enclave, the certificate,
  `ptt://` links. Certificate renewal.
- Finding the server again (the DHT, the kept addresses), the Offline pill, Register again.
- Chats: the list with its cards (pair requests, group invitations, linking), a conversation with texts end to
  end, typing, online and last seen, my messages' look by how far they got, the faces for received and read, delete.
- Contacts: Add contact (QR both ways), Invite a friend, a contact's page, the safety number, block and remove.
- Groups: new group, a group's page, invitations, members.
- Settings: this phone, Your devices, Link a phone, presence, Live typing, email, how the app refers to you.

Live talk, voice, in the foreground (push-to-talk in LiveKit rooms, through LiveKit's Swift SDK 2.20.1):

- **The shared side.** `IosTalkTransport` keeps Android's rules (joined listening only; the microphone's track
  published muted while a Push button is on screen, so a press only unmutes it; muted 300 ms after the release; never
  taken from a call or another app) over `IosTalkRoom`, which `Host/LiveRoom.swift` implements; `TalkModel` hands it
  to `IosPtt.setTalkRoom` once. `IosViews.push`, `talking` and `inRoom` are what the Push button and the pills show; `handsFree`, `cantHear` and
  `pushUrgent` turn it into Stop sending, the side target's bell and the red urgent button. Its gesture is Android's
  (`IosPush` over the shared `PushGesture`): hold, a quick tap is nothing, slide left to hands-free voice or urgent.
- **The pipe to `/rtc`** (`Host/RtcPipe.swift`). The server takes LiveKit's signalling only from an enrolled phone
  (its certificate, as on `/ws`), and a home server's certificate is known by its pinned key or its own CA, not by
  the system's roots. LiveKit's SDK opens its own WebSocket and can do neither, so Swift listens on 127.0.0.1 (a port
  the system picks) and pipes each connection's bytes, both ways, into a TLS connection to the server made with this
  phone's key (HTTP/1.1, as the SDK speaks) and checked as `IosPtt.serverCheck()` says (read anew for each
  connection); the SDK is pointed at `ws://127.0.0.1:<port>`. The audio itself goes straight to LiveKit's media
  ports, encrypted with the talk keys.
- **The room** (`LiveRoom`): one key provider for the object's life (a key per sender, the ring size the shared code
  gives, frames without a key dropped), the room's events told to the shared code as Android's transport tells them
  (joined, gone, their audio decrypting, their microphone muted or gone, data with its topic, my microphone heard,
  the room lost). The media frames are encrypted as on Android (`E2EEOptions`; data messages aren't, as on Android:
  the beats are sealed by the app itself). `IosTalkTransport` routes the topics `beat` and `heard` (`RoomHeard`, "playing
  the news that a push was saved or then played, sealed with the talker's key) from the room's data to the listener, and `sendHeard` sends the latter.
- **Sound** (`TalkAudioSession`, in place of LiveKit's own session handling). Listening only, the session is
  playback mixed with others; with the microphone, play-and-record in the default mode on the loudspeaker, still
  mixed with others: media loudness, never a call's (hen: a push is always loud like the speaker). Apple's voice
  processing is off; WebRTC's own echo canceller and noise suppression take the room's playback as their reference,
  as on Android. The microphone counts as someone else's while a phone call is on (CallKit's call observer) or the
  audio session was interrupted. A microphone track that doesn't open within 6 s is given up on (the press then
  ends as refused instead of staying "connecting"), and only one is being opened at a time: a simulator whose
  Mac audio hung (a macOS microphone prompt for the Simulator not answered) never answers its audio session.
- **The Push button** in a conversation, under the line to write, and the voice pills over the chat
  (docs/screens/conversation.md, "On iOS"). A push goes into the room only (hen, 2026-11-27), so nothing is recorded
  on the phone: the transport's `capture` gives no packets.

Media, pictures and videos in chats (docs/screens/conversation.md, "Shared pictures, videos and files"):

- **Says it takes media.** `IosPtt` sets `ContentCodec.myCaps` to `CAPS_SAID or CAPS_MEDIA`, so others send previews and
  originals instead of the text fallback (not `CAPS_HEVC10` yet: iOS asks SDR previews until video is built).
- **Receiving.** `IosMediaViews` (Kotlin) flattens a message's items (`IosMediaItem`: kind, size, words, shape, place)
  and wraps the suspend preview call with a callback; `observeProgress` and `observeOriginals` follow the shared
  flows. Swift: `MediaProgress` (the one observer), `Parts/MediaImage.swift` (a preview from the shared code, decoded by
  ImageIO, which opens JPEG XL on iOS 17+, off the main thread, kept in an `NSCache`; the shape is held in Raised until it
  is there) and `Screens/Media/MediaInChat.swift` (each item as wide as the screen between the chat's side padding, the
  words above it, the transfer cloud, a video's length chip, a file as a row).
- **The viewer** (`Screens/Media/MediaViewer.swift`, `ViewerDetails.swift`, docs/screens/viewer.md, "On iOS"): a pager
  with a thumbnail strip, zoom whose numbers are the shared `ZoomMath` (commonMain, with tests), the original asked for
  and swapped in, the details sheet (MapKit, `CLGeocoder`, EXIF through ImageIO, `IosMediaViews.keeping`), Share (the
  share sheet) and Save (`PHPhotoLibrary`, add-only: `NSPhotoLibraryAddUsageDescription`).
- **Sending and the rest.** `IosMediaHost` (Kotlin, implemented by `Host/MediaWork.swift`: PhotoKit facts, ImageIO
  previews and EXIF, AVAssetReader/Writer clips, the original's file) under `IosMediaPreparer` (shared rules, as
  Android's), set with `IosPtt.setMediaHost`. The picker and the draft strip are in `ConversationScreen` and
  `Screens/Media/MediaDraftBox.swift`. The share extension (`iosApp/TalkShare`, app group `group.com.chencohen.ptt`)
  leaves files in the group's `inbox`; `ShareInbox` and `ShareTargets` (commonMain) and `IosShareInbox` do the rest.
  The crop editor is the shared `CropMath` (`IosCropEditor`). Playing a video: `Parts/ClipPlayer.swift`.
  **JPEG XL encoding** (`Host/JxlEncoding.swift`) is a stub that answers nil: the system's ImageIO opens JPEG XL
  but doesn't write it (checked on the iOS 27 simulator), so it needs a libjxl wrapper (the plan: `awxkee/jxl-coder-swift`,
  the same author as Android's library); pictures can't be sent from iOS until it is there. Not built: streaming an
  original video, the video poster for a clip being made on the sender's phone's progress, the Android hero move into the viewer.

## What is next

- **Live talk**, the rest of it: push-to-video's camera, playing clips and voice messages (`TalkPlayer`, Opus), the
  floating bar's iOS form, the Talk tab, hands-free and the urgent bell, talking from the background (the audio
  background mode and the PushToTalk framework, with notifications below).
- **Whisper** (Android since 2026-12-16, hen; conversation.md "Whisper", mock `send-volume/`): the drawer and the header
  are Android's only for now, and so is turning a whisper down. The shared code carries the gain to the room
  (`TalkTransport.soften(identity, gain)`, a default that does nothing in `IosTalkTransport` today) and to a clip's
  playback (`Playback.soften`); once the Swift room sets a talker's volume from it, set `Talk.playsWhispers` on the iPhone
  too. Until then an iPhone plays a whisper as an ordinary push and tells the talker so.
- **The hands-free call at the top** (Android since 2026-12-09, calls.md "The call at the top"): its rules are shared
  (`CallCard`, `CallOfLive`, `CallHold`), the SwiftUI pill, card, full screen with its bar, and the teal live
  microphone in Push's place are still to draw.
- **Settings › Backup** (Android since 2026-12-25, hen; [screens/backup.md](screens/backup.md)): the shared part runs on the
  iPhone too (`MessagingController.backup`, `connectJournal`, `pauseBackup`, `disconnectJournal`), and a Journal connected
  from an Android phone gets this phone's files. The page is still to draw, and `LinkRouteJournal` to open it from
  `TalkModel.open`; the strings (`backup_…`) are there.
- **Calls** in CallKit (`CallTransport`, `CallHost`), saved calls.
- **Media**: sending, the viewer, originals, videos, crop, the share extension (the rest of the media list above).
- **Notifications.** The server pushes through FCM only. iOS needs APNs: a notification service extension that
  decrypts a message on the phone, PushKit for calls, and the PushToTalk framework for talk. This needs an APNs
  sender in `ptt-server` and a paid Apple Developer account.
- **TestFlight**: signing, the App Store Connect record, the release workflow.
- Voice messages and clips, the Talk tab, chat colours, pictures (faces), editing a message, the widget.

## Building

Xcode 26 or newer (libsignal's Swift source needs Swift 6.2).

```sh
brew install xcodegen
cd iosApp && xcodegen && open Talk.xcodeproj     # then Run on a simulator or a phone
```

The first build compiles the Kotlin framework and libsignal's Swift source, a few minutes; later ones are quick.
While the app is being built it is compiled on the owner's Mac; `.github/workflows/ios.yml` builds it for the simulator
on one of GitHub's Macs by hand only (Actions › iOS › Run workflow) until the app is stable. CI compiles the shared logic for iOS on Linux on every push (`build.yml`).

Kotlin names in Swift: a sealed type's cases are `EnrollmentStepConfirm`; an object is `IosViews.shared`; an enum
value is `ServerHealth.offline`; `Int` is `Int32`, `Long` is `Int64`, and inside a callback or a nullable they are
`KotlinInt`, `KotlinLong`, `KotlinBoolean`. `Group` is `TalkGroup` in Swift (SwiftUI has its own `Group`).
