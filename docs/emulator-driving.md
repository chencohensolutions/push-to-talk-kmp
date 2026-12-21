# Driving the emulator without screenshots

hen's rule (2026-12-01): **read an emulator screenshot only to judge how the UI or an animation looks.** Navigating,
tapping and checking state are done as text, which is faster and uses far less context.

Test traffic goes only to **hen and the testbots** (`testbot`, `testbot2`, `testbot3`), never to a real person such as
Sharon. `tools/emu.sh open` refuses any other name.

## The tools

`tools/emu.sh` (bash, python3, adb; `ADB_SERIAL=emulator-5554` picks a device):

| Command | What it does |
|---|---|
| `ui` | what is on screen, one line per node: `id \| text \| desc \| centre x,y \| flags` (C clickable, F focused, S selected, x disabled) |
| `tap <id>` / `tap text:<label>` | tap a control by tag, or by its text |
| `hold <id> [ms]` | press and hold, for Push |
| `slide <id> <dx> <dy> [ms]` | press, move, release: the hands-free lock |
| `type <id> <text>` | tap the field, type |
| `wait <id> [secs]` | until it is on screen |
| `state` | the app's `TalkState` line now |
| `expect <key=value> [secs]` | until the state line has it, e.g. `expect pill=joined` |
| `open <chat>` | Chats tab, then that chat's row |
| `go <chat>` | straight into that chat, no taps (the notification's open-chat intent) |
| `lab` | the UI lab |
| `anim [0\|1\|status]` | the three animation scales (`tools/anim.sh`; no value: toggle) |
| `shot <file.png>` / `rec <secs> <file.mp4>` | a screenshot or a recording, only to judge looks or motion |

`ui` dumps every window (`uiautomator dump --windows`): a plain dump has only the active one and never shows the
floating bar over another app. The status bar and keyboard are left out.

`uiautomator dump` can fail while an animation never idles (the pills' rings); `emu.sh` retries. If it still fails,
`state` is the source of truth.

## Fast emulators

- **Animations off while driving** (2026-12-21, hen): `tools/anim.sh 0` sets window, transition and animator scales to 0
  on every running emulator (`ADB_SERIAL=<serial>` for one device, a phone too); taps settle at once and
  `uiautomator dump` stops failing on rings that never idle. `tools/anim.sh 1` before judging any animation, and back
  to 1 when done: other work on the same emulator expects them on. `tools/anim.sh` alone toggles, `status` shows them.
- **Jump, don't tap**: `emu.sh go testbot` opens a chat in one intent; `DebugTriggers` pretends the rest (below).
- **The emulators** (Pixel_10 on 5554, PTT_Test3 on 5556; config in `~/.android/avd/<name>.avd/config.ini`): 4 cores,
  4 GB, `hw.gpu.mode=host` (Metal; PTT_Test3 was on software rendering until 2026-12-21), quick boot. Check the GPU
  with `adb shell dumpsys SurfaceFlinger | grep GLES`: it must name the Mac's GPU, not SwiftShader or lavapipe.

## Compose UI tests (no emulator)

`androidApp/src/testDebug/.../uilab/UiLabTest.kt` drives the UI lab by its test tags on the JVM with Robolectric:
`./gradlew :androidApp:testDebugUnitTest --tests '*UiLabTest*'`. Use it as the pattern for checking a flow by script
(tap tags, assert the lab's state or a node) before looking at it on a device. Move the clock by hand
(`mainClock.autoAdvance = false`): the rings and glows never stop, so Compose never idles by itself.

## State as text (debug builds)

The debug build logs one `TalkState` line whenever what the live surfaces show changes (`androidApp/src/debug/.../TalkStateLog.kt`):

```
TalkState: target=testbot chat=testbot pill=joined push=LIVE mode=HANDS_FREE_VOICE talkers=1 paused=false muted=false call=false bar=STOP_MINE/NONE/hang=true
```

`pill` is `joined`, `both`, `mine`, `theirs` or `none`; `push` is my push's state (`CONNECTING`, `LIVE`, `RENEWING`, `none`);
`mode` is `HELD` or `HANDS_FREE_*`. Read it with `adb logcat -d -s TalkState | tail -1`, or ask for it now:
`adb shell am broadcast -n com.chencohen.ptt/.DebugTriggers -a state --es chat x`.

`-a bubble_add --es chat testbot --es text hi [--ez mine true] [--el agoSeconds 890]` shows a made-up message in that
chat's floating chat only (nothing is sent or kept; `bubble_clear` removes them). Leave the app first.
`-a pretend_read --es chat testbot3` shows that chat as read whole by them while they are in it (their faces under my last message, in the chat and the floating chat; nothing is sent); `-a pretend_read_off` ends it.

## Receipts and faces in the log (debug builds)

`adb logcat -s TalkReceipt` (test builds only; `ReceiptTrace`, set in `TalkApp`): a line for each delivered or read
receipt this phone sends (`sent read to testbot2: 3fa9c1,…`, or `… waits for the connection`, `… refused`), each one it
gets (`got delivered from testbot2: …`), and each face that moves in a chat on screen (`face testbot2 dashed: 3fa9c1 ->
77be02`, `none` before its first place). No message text; ids are their last 6 characters. To tell "the other phone
sent nothing" from "it came and the face didn't move": its `sent`, this phone's `got`, then the `face` line.

## Tags

Compose screens carry `Modifier.testTag`; `TalkTheme` turns on `testTagsAsResourceId`, so every window's tags show in
`ui` as ids. The floating bar is Android views and has view ids (`res/values/ids.xml`). **A new control gets a tag in
the same change**; names are `area-control`, kebab-case, never translated.

| Tag | Control |
|---|---|
| `chat-push`, `chat-silence`, `chat-stop-sending`, `chat-hang-up`, `chat-input`, `chat-send` | the chat's Push (state "silenced" while it is), Silence (selected while on), Stop, Hang up beside Push (state: the number, with two or more chats), writing field, send |
| `my-draft-caret`, `my-draft-send`, `floating-draft-bubble`, `chat-box-lifted` | my draft's bubble while I type (its words, with the caret's place), its ↑ beside it, its frame in the floating chat, and the box left in the row unseen while the bubble shows it |
| `chat-attach`, `chat-camera`, `chat-attach-tray`, `chat-attach-gallery/-camera/-file/-face`, `my-draft-attach` | the writing pill's + (it opens the tray and, as ✕, closes it), its camera (there until there are words, then `chat-send` is), +'s tray and its entries, and the + beside my draft's bubble |
| `chat-options`, `chat-options-pill`, `chat-options-pill-tell`, `chat-options-card`, `chat-options-tone-normal/-whisper/-quiet/-urgent`, `chat-options-len` (the folded length; tapped, `chat-options-len-next/-hour/-8h/-7/-off`), `chat-options-whisper-level` (folded; tapped, `chat-options-whisper-10/-20/-30`), `chat-options-busy-note`, `chat-options-sound-next`, `chat-options-tell-arrives/-reads`, `chat-options-silence-voice/-messages`, `chat-options-silence-len` (folded; tapped, `chat-options-silence-len-5min/-hour/-8h/-off`), `chat-options-tell`, `chat-options-live-typing`, `chat-options-show-read`, `chat-options-push-words`, `chat-options-share-home/-driving`, `chat-options-sees-said`, `chat-options-show-push`, `chat-options-floating`, `chat-options-more` | the chat's options button (its pill's words), its drawer from the bottom (a sheet: each control also has its words as text or description, for `tap text:`), and the drawer's controls (conversation.md, Options button; compact since 2026-12-17: a length's choices exist only after its folded pill is tapped) |
| `chat-tell-me`, `chat-tell-me-on` | the "Tell me" chip under my last message that hasn't arrived after a minute, and its teal "I'll tell you when it arrives" (conversation.md, Tell me when) |
| `chat-hang-up-menu`, `chat-hang-up-row-<chat>`, `chat-hang-up-all` | Hang up's menu (the chat's, the floating chat's and the floating bar's): the card, a chat's row, Hang up all |
| `live-pill-mine`, `live-pill-theirs-<user>`, `live-pill-joined`, `live-pill-other`, `live-pill-call-ended` | the voice pills (mine, theirs, both hands-free, another chat's, mine after they ended the call) |
| `home-tab-talk`, `home-tab-chats`, `home-tab-calls` | the home tabs |
| `quick-header`, `quick-call-row`, `quick-messages`, `quick-bubble-<message id>`, `quick-handle` | the floating chat's drawer: the sender, the tiles' part of the header pill (while a camera is on in its call), the message list, a bubble, the handle |
| `quick-header-pill`, `quick-header-call-shell`, `quick-header-call-card`, `quick-header-clock`, `quick-header-more`, `quick-header-expand` | the drawer's header pill (2026-12-20, A), its far end with the time and ringed faces (a tap: full screen), the tiles' part when it grows into a card, the time, "+N", the expand button (full screen; 2026-12-20); the people are `call-person-<user>` (the contact's ringed face at the start too) / `call-video-tap-<user>` |
| `call-mute`, `call-camera`, `call-flip`, `call-hangup`, `call-answer`, `call-decline` | the call screen |
| `call-top`, `call-person-<user>` (`call-person-me`), `call-time`, `call-more` | the hands-free call at the top of every screen (its pill or card; a tap opens full screen) |
| `call-pill-silence`, `call-pill-tap-<user>`, `call-chip`, `call-chip-unread` | outside the app with no floating bar (2026-12-19): Silence at the end of their push pill, the pill's tap (opens the floating chat's drawer), the chip their ended voice shrinks into for 30 s, its unread count |
| `float_pill_theirs`, `float_pill_silence`, `float_chip`, `float_chip_unread` (view ids) | the same on the floating row's own pills, when the row draws them |
| `call-full-bar`, `call-full-close`, `call-full-mute`, `call-full-camera`, `call-full-hangup`, `call-full-mine` | its full screen: the bar, its chevron and buttons, my small window (drag it) |
| `chat-half-left`, `chat-half-right`; glyphs `chat-half-left-camera` / `-camera-off` / `-dim`, `chat-half-right-lock` / `-bell` / `-on` / `-dim`; `chat-half-hint` | Push's two halves in the chat and the floating chat (PushHalves): a tap on the left switches the camera while I'm hands-free, else a tap only hints. Hands-free voice: `emu.sh slide chat-push 160 0 1500`; video: `emu.sh slide chat-push -160 0 1500`; camera from the microphone: `emu.sh slide chat-stop-sending -120 0 900` |
| `chat-mute-camera-on`, `chat-mute-camera-off` | Stop sending's slide targets (the Talk tab only now), only while it is held (`emu.sh slide chat-stop-sending 0 -300`) |
| `talk-guest-mute-<chat>`, `talk-guest-hang-up-<chat>` | the Talk tab's guest row (a chat not on the tab, live to me): Silence, Hang up |
| `float_camera_on`, `float_camera_off` | the floating bar's Stop's slide targets, while held |
| `float_push`, `float_chat`, `float_stop`, `float_hang`, `float_mute`, `float_decline` | the floating bar (views: Push, Chat, Stop, Hang up, Silence, Decline) |
| `float_dismiss`, `lock-push`, `lock-push-video` | the lock view: Dismiss (in Chat's place), its black screen, their video on it. Lock the emulator (`input keyevent 223`), then `-a wake --es chat <testbot> --es push voice\|video` pretends it (Open Talk when someone talks to me on) |

Full screen opens with a tap on `call-top` (calls.md, "The call at the top"). While the call shows, its faces' glow
keeps the screen from ever idling, so `ui` may fail: tap by coordinates then (`adb shell input tap x y`), and the
floating bar's Push takes a slide only as `input motionevent DOWN`, a pause, `MOVE`s and `UP`.

## Maestro

`-a hang_fake --es chat x --es chats testbot,testbot3` shows Hang up as with those chats live to me, to look at it
with any number of them (`--es chats ''` takes them away); hanging up one only takes it off, nothing is sent.

`tools/maestro/*.yaml` use the same tags: `open-testbot`, `push-hold`, `hands-free`, `hang-up`. Run
`maestro test tools/maestro/hands-free.yaml`.

## Looking at a screenshot

Only to check looks or an animation. Then `adb exec-out screencap -p > shot.png` (or a screen recording for motion),
and say what you are judging.

The emulator microphone caveat in CLAUDE.md (CoreAudio) still applies.
