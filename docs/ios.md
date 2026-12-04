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
  as on Android. This phone's own frames go out under its own talk key's index (`setCurrentKeyIndex`: with a key per
  sender the SDK doesn't move it when a key is set), and without RED. While the microphone is live, `TalkAudioProbe`
  logs what it captures and the packets that leave, once a second. The microphone counts as someone else's while a phone call is on (CallKit's call observer) or the
  audio session was interrupted. A microphone track that doesn't open within 6 s is given up on (the press then
  ends as refused instead of staying "connecting"), and only one is being opened at a time: a simulator whose
  Mac audio hung (a macOS microphone prompt for the Simulator not answered) never answers its audio session.
- **The Push button** in a conversation, under the line to write, and the voice pills over the chat
  (docs/screens/conversation.md, "On iOS"). A push goes into the room only (hen, 2026-11-27), so nothing is recorded
  on the phone: the transport's `capture` gives no packets.

Calls, in the foreground (Calls.kt's rules, over LiveKit like live talk):

- **The shared side.** `IosCallTransport` (iosMain) is the shared `CallTransport` over `IosCallRoom`, which
  `Host/CallRoom.swift` implements; `IosPtt.setCalls` takes it and the platform's `CallHost` once, from `TalkModel`.
- **The room** (`CallRoom`): the same loopback pipe to `/rtc` as live talk, every frame encrypted with the call's one
  shared key (as Android's `LiveKitCallTransport`: a shared-key `BaseKeyProvider`, frames without it dropped), the
  camera's own 4:3 picture uncropped, VP8. The microphone and camera open after the join is told, so a slow or
  missing one doesn't hold the call. Its video tracks are kept for the call screen. The audio session is a call's
  while one is on (`TalkAudioSession.call`): play-and-record, voice chat at the ear, video chat on the loudspeaker,
  not mixed with music.
- **CallKit** (`Host/CallKitHost.swift`): a ringing call is reported to the system, a placed one is started through
  it, and its end reported; answering, hanging up and muting in the system's UI go to the shared code. The app's own
  call screen shows whatever CallKit does (a simulator refuses CallKit's calls).
- **Screens**: the call screen and the Calls tab (docs/screens/calls.md, "On
  iOS"). The camera and microphone are asked for when a call starts or is answered.
- Not on iOS yet: ringing while the app is closed or locked (PushKit's VoIP push: an APNs sender in `ptt-server` and
  a paid Apple Developer account), saving calls on the phone (the server can still keep a call), H.265, face hints and
  Follow face, the save prompt and the kept calls' player.

## What is next

- **Live talk**, the rest of it: push-to-video in the chat itself (the live panel's boxes, sliding up to video), playing clips and voice messages (`TalkPlayer`, Opus), the
  floating bar's iOS form, the Talk tab, Silence and Hang up beside Push, Send quietly, talking from the background
  (the audio background mode and the PushToTalk framework, with notifications below).
- **A contact's Voice call and Video call** (2026-12-01, hen) are hands-free in the chat, not the ringing call
  (`ContactTalk`, shared with Android, docs/screens/contacts.md).
- **Hands-free video and Full screen.** `IosTalkRoom` has the push-to-video camera (`publishCamera`, published muted so
  the camera isn't read; `setCameraLive`; `unpublishCamera`), and `IosTalkTransport` drives it as Android's transport
  does (`readyVideo`, `setVideo`). `LiveRoom` keeps the others' cameras for the screen. Full screen
  (`MessagingState.fullScreen`) is drawn by the call screen as `FullScreen.view` says (`IosViews.fullScreen`), with
  Full screen's own buttons (`fullScreenMedia`, `hangUpFullScreen`, the chevron's `closeFullScreen`). A phone without a
  camera (a simulator) turns Camera off again and goes on with voice. Not yet: the chat's live panel of video boxes,
  the floating bar, face hints.
- **Calls**, the rest: ringing while the app is closed (PushKit, with notifications below), saved calls, Follow face.
- **Media**: pictures and videos in chats (`MediaPreparer`, the viewer, the share extension).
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
