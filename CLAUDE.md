# Talk client (Kotlin Multiplatform)

Android and iOS (being built, [docs/ios.md](docs/ios.md)) app for push-to-talk, messages and calls through one self-hosted server,
`ptt-server` in `../push-to-talk-server-go`. "Talk" is a placeholder name. **Read [docs/design.md](docs/design.md)
first**: what is built and what is next. The whole plan (architecture, decisions, phases) is
https://claude.ai/artifact/CPewKaHcVw4FeLyKthu2Cm; follow it as written. Each screen is described in
[docs/screens/](docs/screens/); update those docs whenever a screen changes.

This project starts from `journal-client-kmp` (enrollment, mTLS, finding the server, the Journal look). When a piece
exists there, copy it and adapt it rather than invent a new one, and keep journal's versions.

## Layout

- `sharedLogic/` — all logic, shared. `commonMain`: controllers with a `StateFlow` state:
  `ConnectionController` (the connection check on `me`, `serverInfo` kept after it, checking again while offline;
  journal's `JournalController`), `EnrollmentController` (the wizard; `ptt://enroll` links in
  `parseEnrollmentLink`), `CertificateRenewal`, `SettingsController`. `discovery/`: `ServerFinder` (the order the
  server is looked for in), `DhtClient` and `DhtRecord` (BEP 44, salt `ptt-server/v1`), `KeptDiscovery` (the pinned
  key and the address list), `ServerId`, `Seal` (XChaCha20-Poly1305, HKDF). `tls/`: `ServerPin`, PEM.
  `enrollment/CertificateRequest.kt`: the PKCS#10 request; `enrollment/InviteFields.kt`: the invite screen's field for an error, the short server id. `server/ServerHttp.kt`: the one mTLS client, with the
  finder behind it. `settings/PttSettings.kt`: what the phone keeps. Phase 2: `crypto/CryptoEngine.kt` (the one
  door to the Signal protocol), `store/SecureStore.kt` (the encrypted store's spaces), `relay/` (`Frames.kt`, the
  /ws frames of `commonMain/proto/ptt.proto`; `RelaySocket`, the WebSocket with acks and backoff), `messaging/`
  (`Messaging`, the hub; `KeyUploader`; `Sender` with the STALE_DEVICES retry; `Content`, what is inside the
  ciphertext; `PairCode`, the Add contact QR code; `InviteLink`, the Invite a friend link; `LinkCode`, the Link a phone code and the sealed PROVISIONING messages; `InviteMessage`, the text it and its code go out in (phone to phone: the server sends no mail); `BatterySaver`, a phone saving its own battery from 15% and who here does; `PrivateMessages`, messages covered until the phone's own unlock; `Groups`, phase 4's groups (the owner's signed changes, sender keys, the group Send); `MessagingStore`; `ChatSlice`, the one chat's part of the state its screen reads (`ChatSlicer`); `ChatRows`, a chat's rows worked out whole (`UnreadLines`: the lines over what was unread as it opened; `WroteFrom`: "wrote from here" over what a message's writer hadn't seen), and `ChatRowsController`, which keeps the open chat's worked out in the background for its list; `ChatList` (home's list order, a row's line, `MessagePreview`), `ChatNames` and `ChatPicks`, `GroupPage` (a group's page and its chat's note), `GroupRing` (a group's picture of its members' faces in a ring), `MessageBar` (the writing pill's end, camera or new line, a line break at the caret, and +'s tray), `ByChat` (one chat's part of the "chat/user" maps), `OwnDevices` (Your devices' "seen" and key words), `FaceGift` (a face made for a contact who has none: its offer on their page, whether it is taken), `ChatSwitches` (a chat's own switches in TalkSettings), the rules both apps' screens draw; `MessagingController` and `PairingController`
  for the screens; `ApolloMessagingApi`). `talk/` (phase 5a): `Talk` (floor, bursts out and in, voice messages,
  playback queue), `ClipCrypto` and `ClipRecords` (segments and clip files), `Blobs.kt` (`/blob`, `ClipFiles`),
  `TalkAudio.kt` (`TalkCapture`, `TalkPlayer`, `CatchUp`); phase 5b's `LiveTalk` (the live room, talk keys,
  `TalkTransport`); `MicLinger` (the microphone open and muted for 10 s after a push); `NoticeRules` (a chat's notification id, a missed push's kind, sound or vibrate or nothing), `HeardPushes` (the pushes heard and not answered, a chat's notification), `live/EarListen` (a hands-free call listened to at the ear: raised, or kept by the pill's switch). `location/` (sharing my location, docs/screens/location.md: `Place`, `LocationRules`, `LocationSharing` the engine, `Glide` where a face is between two places and when mine goes, `Stillness` my phone at rest, `PlacesMap`, `MapEdge` who is outside it, `MapLook` whom it follows and whose paths it draws, `MapTurn` how it turns with the phone, `MapDrawer` the chat under it, `PeopleCard` its card, `MapStyle` the streets under it and when they are asked for, `LocationView` what the screens say, `PathBook` every place of a live share kept, `PathView` the paths' map at a moment, `BubblePaths` an ended bubble's; `meet/` meeting each other: `Meetings` the engine, `Meeting` its state and hand-over, `MeetingPoint`, `RoutePlanner`: `RoadPlanner` over the roads on the phone (`RoadData`: when they are got from the server), else `StraightPlanner`, `ValhallaJson`, `MeetView`). `backup/` (the account kept in the user's own Journal: `JournalBackup` gives the server each file's key, `BackupFiles` which files; docs/screens/backup.md). `calls/Calls.kt` (phase 6): call signalling, the call log, `CallTransport`, `CallHost`. `face/`: `FaceFrame` (where a face sits in its picture, the face tapped among many) and `FaceMotion` (the expressions' point moves and the thin-plate warp), `FaceTurn` (3DDFA_V2's pose and points, and the warp that turns a face to look straight). GraphQL schema and operations in `commonMain/graphql/` (the schema and the
  .proto are the server's: `./gradlew :sharedLogic:syncServerSchema`).
  `androidMain`: Keystore keys (`AndroidDeviceKeyStore`), the OkHttp mTLS client with the pinned key and the
  server's CA (`AndroidMtlsHttpClientFactory`, with Ktor's WebSockets), Opus capture and playback (`talk/OpusCodec.kt`, `AndroidTalkCapture`, `AndroidTalkPlayer`), LiveKit (`talk/LiveKitTalkTransport.kt`, `calls/LiveKitCallTransport.kt`, `calls/CallRecorder.kt` for Save calls),
  Valhalla over the roads on the phone (`location/AndroidRoads.kt`), libsignal (`crypto/LibsignalCryptoEngine.kt`,
  `SignalStore.kt`), SQLCipher (`store/SqlCipherStore.kt`, its key wrapped in the Keystore), and the factories
  (`AndroidPtt.kt`). `androidHostTest`: libsignal itself on the JVM. `iosMain`: iOS's implementations
  (`IosPtt.kt`, the entry; `ios/IosHost.kt`, `IosSignal.kt`, `IosDb`, `IosTalkRoom.kt` (a LiveKit room): what Swift implements; `talk/IosTalkTransport.kt`, the live path's rules over that room; `ios/IosViews.kt`: what the
  SwiftUI screens read out of the state; `crypto/IosCryptoEngine.kt`, `network/IosMtlsHttpClientFactory.kt`,
  `store/IosSecureStore.kt`).
- `iosApp/` — the SwiftUI app (docs/ios.md). `project.yml` (XcodeGen writes `Talk.xcodeproj`), `Talk/App/` (`TalkApp`,
  `TalkModel` with a `Store` per controller), `Talk/Host/` (`TalkHost`: Keychain keys, the sealed SQLite store,
  libsignal, TLS pieces), `Talk/Style/` (the library palette, `L("key")` for the words), `Talk/Parts/`, `Talk/Screens/`.
  `Talk/Resources/*.lproj/Localizable.strings` are written by `tools/ios-strings.py` from the Android strings: run it
  after changing `strings.xml`.
- `androidApp/` — Jetpack Compose UI. `ui/style/`: Journal's style (`LibraryStyle.kt` colors, type, shapes, icons;
  `LibraryButtons.kt`; `LibraryPages.kt` with `SettingsScaffold`, `EmptyState`, `TitleBar`; `LibraryMessages.kt`;
  `LibraryChrome.kt` with the Offline pill, the tabs, `HomeCard`, settings cards and rows). The names stay Journal's
  so its style.md applies. `ui/EnrollmentWizard.kt`, `ui/home/HomeApp.kt` (home: the Talk screen with its cards, no tabs; the stack of pages over home), `ui/home/ChatRoute.kt` (a chat's screen from its slice of the state),
  `ui/settings/SettingsScreen.kt`, `ui/contacts/` (New chat, Add contact, a contact's page, the safety number;
  `ContactParts.kt` with the letter circle and `ContactRow`; `InviteScreen.kt`, Invite a friend), `ui/settings/LinkPhoneScreen.kt` (Link a phone), `ui/contacts/ConversationScreen.kt` (a conversation, a group's too), `ui/groups/` (New group, a group's page), `Push.kt` (TalkApp, FCM registration and `TalkMessagingService`), `Notifications.kt` (notifications with Reply), `SaverNotices.kt` (saving battery), `LocationReader.kt` (this phone's place, as often as the shared rules need it), `LocationService.kt` (my live location's notification), `ui/location/` (a location's bubble, sheet, the banner under the chat's header, the full map moved by hand, `MapDrawerParts.kt` the chat as a drawer under it, `PeopleCardParts.kt` its card, `MapCompass.kt` its turning with the phone (`Heading.kt`, the sensor); `StreetMaps.kt` OpenStreetMap's streets under them, by MapLibre; `LocationMeet.kt` a meeting's flag, card and line, `RoadsParts.kt` its roads), `EarWatch.kt` (a hands-free call at the ear: the sensor, the earpiece, the dark screen), `Proximity.kt` (the one listener to the proximity sensor), `TalkServices.kt` (the Telecom talk session, Stay connected, talk notifications, hardware buttons), the floating window over other apps (no bar since 2026-12-19, `FloatingView.BAR_SHOWN`: their pill with Silence, a tap opens the floating chat's drawer, their pill 10 s after they stop, with Push to answer, sharedLogic `talk/live/FloatChip.kt`; `TalkBubble.kt`, the small door the app calls; `FloatingWindows.kt`: following the shared `FloatingView`, the windows, dock, fold, the bar's one `BarPose` animator; `FloatingBar.kt`: the bar's views and touches; `FloatingRow.kt`: the live row at the top; `FloatingPills.kt`, `FloatingLook.kt`; `FloatingPictures.kt`: a picture that came in, shown whole alone at the top for a second, then shrunk into its bubble as the floating chat's drawer comes, its rules in sharedLogic `messaging/FloatingPicture.kt`; its rules in sharedLogic `talk/live/` `FloatDock`, `BarPose`, `BarCard` (the bar and the pills as one card with levels), `LiveLayout`, where the live pills and boxes rest and move, the chat's too, and `PushGesture`, Push's one gesture on every surface with the bar's own touches, `PushHalves`, the chat's and the floating chat's Push with its camera and lock halves, `PillPush`, the same in their pill after they stopped, and `PillRun`, my hands-free from it, `BarTouch`, and the grip's `BarGrip`), `CallServices.kt` (calls in Telecom, ringing, the call service), `ui/calls/` (the call screen, the Calls tab), `ui/talk/` (Talk mode, clips, the voice button, When I'm away), `ui/settings/TalkSettingsScreen.kt`, `ui/Qr.kt` (ZXing QR codes, Google's code scanner).
  `PttViewModel.kt` keeps the controllers alive. Strings in
  `res/values/strings.xml`.
  `androidApp/src/debug/.../uilab/`: the UI lab ([docs/screens/ui-lab.md](docs/screens/ui-lab.md)), a debug-only launcher
  entry "Talk UI lab" with a pretend chat to feel new designs' moves; its rules live in sharedLogic (`talk/live/CallCard.kt`).
  `ui/film/`: Film live's camera ([docs/screens/film.md](docs/screens/film.md)) and the photo series' (`SeriesActivity`, `SeriesScreen`; [docs/screens/series.md](docs/screens/series.md); its rules: sharedLogic `media/PhotoSeries.kt`, `film/SeriesPlaces.kt`; `media/PackedOriginal.kt`: JPEG originals packed into JPEG XL): `FilmActivity` over `FilmCameraActivity`, `Filmer` (the camera), `FilmComments` and `FilmPeople` (what is written on a live film and who pushes, over its picture; `ui/media/FilmWatch.kt` has them for who watches), `FilmFile` (the original and the live film, `LiveTo`: where it goes), `FilmCaption` (the message that goes with it), `FilmScreen`;
  `ui/media/PicturesTogether.kt`: pictures of a message taken close together, turned by a swipe over a strip of small ones, and the links that join or split them, in the draft and in Group pictures (its rules: sharedLogic `media/PictureGroups.kt`; a shared picture's shape in the chat, a square unless it was cropped, chosen whole or the phone's switch is off: `media/ChatShape.kt`; crop's 1:1: `media/CropSquare.kt`; the strip as a reel under its ring: `media/PictureReel.kt`);
  `ui/media/FilmPlay.kt` (the one player of a live film) and `FilmParts.kt` (its bubble's row, its full screen, the way on it). Its rules: sharedLogic `film/` (`HandScale`, `HandSlide`, `FilmPlaces`, `FilmTalkPlaces`, `FilmMessage`, `ZoomDial`, `FilmSpot`, `FilmRoom`, `LiveMp4`, `HevcParts`, `FilmPlace`, `JpegQuality`) and `media/live/` (`LiveSend`, `LiveWatch`, `LiveIndex`, `LiveSpeed`, `LiveComments` (when the comments over a live film show), `LivePushes`, `LivePace`, `LiveFilms`, `FilmMap`).
  `androidApp/src/debug/.../filmtest/`: "Talk camera test" ([docs/screens/film-test.md](docs/screens/film-test.md)), the same camera with nothing sent.
  `androidApp/src/debug/.../phototest/`: "Talk photo test" ([docs/screens/photo-test.md](docs/screens/photo-test.md)), the ways a camera gives an app an HDR photo, compared.

## Conventions

- Logic goes in `sharedLogic` (with tests); the UIs only render state and call controller methods.
- Every screen follows the system's light or dark theme with the library palette; colors, buttons, type, shapes,
  messages, empty states and words follow [docs/screens/style.md](docs/screens/style.md). Ink is the one main action
  (later the talk button), teal is "live", red is leave, remove, revoke.
- Screens, flows and gestures follow Signal's messenger pattern; no Signal name, icon or artwork.
- Anything the server and the app must agree on (the schema, ptt.proto, the QR link, the DHT salt and info strings,
  the sealed record's format) changes in both repos together; `DhtRecordTest` opens a record sealed by the server's
  own test, and `FramesTest` decodes frames its Go code encoded.
- libsignal is reached only through `CryptoEngine`; its version is pinned and upgraded on purpose (its API changes
  without notice).
- Kotlin → Swift (later): `currentState` beside each `StateFlow`, `observe` for callbacks, no default arguments.
- Commits and docs: the docs change in the same commit as the code they describe.

## Commands

```sh
./gradlew :sharedLogic:testAndroidHostTest   # shared tests on the JVM
./gradlew :androidApp:assembleDebug
./gradlew :androidApp:assembleRelease          # signed with ~/.talk-release/keystore.properties when it's there
./gradlew :androidApp:bundlePlay               # the Google Play bundle: the release without self-update (src/play)
./gradlew :sharedLogic:syncServerSchema      # copy the GraphQL schema and ptt.proto from ../push-to-talk-server-go
./gradlew :sharedLogic:compileKotlinIosSimulatorArm64   # the shared logic for iOS (works on Linux too)
python3 tools/ios-strings.py                 # the iOS app's words, from strings.xml
cd iosApp && xcodegen && open Talk.xcodeproj # the iOS app (a Mac; brew install xcodegen)
```

Releases are built and signed on GitHub's servers (`.github/workflows/release.yml`, the key in the repository's
secrets): merge main into the `release` branch through a pull request whose description is the release notes (its
"Requested by" and "Generated" lines are left out). The
version is the latest release's plus one (a bigger jump: set `versionName` in `androidApp/build.gradle.kts`, the
higher wins) and the version code follows from it (major * 1000000 + minor * 1000 + patch). A build
without `-PversionName` (debug) takes the newest `v*` tag in the clone, or the build file's version when higher. Actions › Release › Run
workflow does the same by hand. Then `ptt-server app-update --push` on the server
tells the phones.

Test results land in `sharedLogic/build/test-results/<task>/*.xml`. CI: `.github/workflows/build.yml` runs both on
every push, and compiles the shared logic for iOS; after each push to main it puts the debug APK on the rolling
`debug-latest` prerelease (`releases/download/debug-latest/talk-debug.apk`, signed with the Mac's debug key from the
`DEBUG_KEYSTORE` secret so it installs over a Mac build; when the merged pull request's own run built the same code, same tree and commit count, main's run waits for it
and takes its APK instead of building, and the merged pull request's other runs still going are cancelled); `.github/workflows/ios.yml` builds the iOS app on one of GitHub's Macs,
by hand only until the app is stable (until then it is built on the owner's Mac; a failed run mails the owner).

## Gotchas

- Driving an emulator: text first, screenshots only to judge looks or animation ([docs/emulator-driving.md](docs/emulator-driving.md): `tools/emu.sh`, test tags, the `TalkState` log line, Maestro flows). New controls get a test tag. Test traffic only to hen and the testbots.
- Cloud sessions can't download the Android SDK (dl.google.com is blocked) or libsignal (build-artifacts.signal.org),
  so Android builds and the libsignal tests run only in CI there. The common code and its tests can still be checked
  on the JVM with a scratch Gradle project that adds a `jvm()` target over `sharedLogic/src/commonMain` and
  `commonTest` (actuals for `resolveIpv4`, `Aes256Gcm` and `SyncLock` are all it needs). When Maven Central answers 429, Google's mirror
  `https://maven-central.storage-download.googleapis.com/maven2/` works as the repository (plugins and dependencies).
- Swift can't be compiled in a cloud session: the Kotlin side of iOS can (`compileKotlinIosSimulatorArm64`), the app
  only on a Mac (CI's, or the owner's). Common code must keep to what Kotlin/Native has: no `synchronized` (use
  `util/SyncLock`), no `java.*`.
- In Swift, a Kotlin `Int` is `Int32` and a `Long` `Int64`; in callbacks and nullables they are `KotlinInt`,
  `KotlinLong`, `KotlinBoolean`. Swift must pass every argument (Kotlin's defaults don't cross), and `Group` is
  `TalkGroup` there.
- On a phone, an address typed by hand (no QR link) must be in a certificate the system trusts; enroll by the QR code
  or its link, which pins the server's key, for a home server.
- Samsung stops an app's display frames 4 s after it leaves the screen, its overlay windows included: a ComposeView over
  other apps needs `keepsTime`, an animator there `startKept` (`OverlayTime.kt`). Emulators don't show it.
- An emulator whose microphone is opened can hang QEMU in macOS CoreAudio (a microphone prompt for qemu); after
  that no emulator boots until it is answered or coreaudiod restarts. Instrumented tests don't open the real mic.
- Android 17 needs `ACCESS_LOCAL_NETWORK` to reach a server on the local network; `MainActivity` asks for it.
