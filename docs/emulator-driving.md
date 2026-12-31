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

`ui` dumps every window (`uiautomator dump --windows`): a plain dump has only the active one and never shows the
floating bar over another app. The status bar and keyboard are left out.

`uiautomator dump` can fail while an animation never idles (the pills' rings); `emu.sh` retries. If it still fails,
`state` is the source of truth.

## Sending a message

Enter sends (2026-12-22), in the app's own chat and in the floating chat; there is no Send button in the chat screen:

```sh
tools/emu.sh type chat-input "hi"        # the box under the chat
adb shell input keyevent 66              # Enter: sends
```

A line break: `tap chat-newline`. With Settings › Talk › Enter sends the message off it is the other way: Enter breaks the
line and `tap chat-send` sends.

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
`-a picture_add --es chat testbot --es files land.jpg[,b.jpg] [--es caption Sunset] [--ez video true] [--ez mine true]
[--el slowMs 2500] [--ez secret true]` does the same with a made-up picture message (an incoming one rests alone at the top, then the drawer comes as it moves into its
bubble: notifications.md, the drawer): the files are read from the app's external files folder
(`adb push x.jpg /sdcard/Android/data/com.chencohen.ptt/files/`), `slowMs` delays their previews (the slow download).
`-a quick_close --es chat <any>` closes the floating chat. Like every trigger these need
`--es chat`: without it nothing happens. Read `adb logcat -s FloatingPicture QuickReply` for its steps. Settings hides
other apps' overlays: try it over the Clock (`am start -a android.intent.action.SHOW_ALARMS`).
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
| `chat-push`, `chat-silence`, `chat-stop-sending`, `chat-hang-up`, `chat-input`, `chat-newline`, `chat-send` | the chat's Push (state "silenced" while it is), Silence (selected while on), Stop, Hang up beside Push (state: the number, with two or more chats), writing field, a line break at the caret (the app's own chat and a reply's box, once there are words; Enter sends there: "Sending a message" below), Send (the floating chat's box only) |
| `chat-attach`, `chat-camera`, `chat-attach-tray`, `chat-attach-camera/-series/-film/-gallery/-file/-location/-face` | the writing pill's + (it opens the tray and, as ✕, closes it), its camera (there until there are words, then `chat-newline` is), and +'s tray and its entries |
| `chat-options`, `chat-options-pill`, `chat-options-pill-tell`, `chat-options-card`, `chat-options-tone-normal/-whisper/-quiet/-urgent`, `chat-options-len` (the folded length; tapped, `chat-options-len-next/-hour/-8h/-7/-off`), `chat-options-whisper-level` (folded; tapped, `chat-options-whisper-10/-20/-30`), `chat-options-busy-note`, `chat-options-sound-next`, `chat-options-tell-arrives/-reads`, `chat-options-silence-voice/-messages`, `chat-options-silence-len` (folded; tapped, `chat-options-silence-len-5min/-hour/-8h/-off`), `chat-options-tell`, `chat-options-live-typing`, `chat-options-show-read`, `chat-options-push-words`, `chat-options-share-home/-driving`, `chat-options-sees-said`, `chat-options-show-push`, `chat-options-floating`, `chat-options-more` | the chat's options button (its pill's words), its drawer from the bottom (a sheet: each control also has its words as text or description, for `tap text:`), and the drawer's controls (conversation.md, Options button; compact since 2026-12-17: a length's choices exist only after its folded pill is tapped) |
| `location-bubble`, `location-bubble-head`, `location-keep`, `location-keep-menu`, `location-keep-15/-60/-480/-home/-together`, `location-finding`, `location-line` | a location's bubble (a tap opens the map), its line over the map ("Live · 15 min left", "Ended at 21:31 · home"), Share live at the end of mine for a minute, its menu and the choices in it (`-home` only with a home Wi-Fi chosen; on it, "Until I'm back home"), "Finding your place…", a share's line in the chat ([location.md](screens/location.md)) |
| `location-strip`, `location-stop`, `location-keep-going`, `location-sheet`, `location-more-15/-60/-home/-together`, `location-sheet-stop`, `location-stop-met/-home` | my live location, the first row of the chat's options (open them by `chat-options`, which wears `chat-options-location` meanwhile), its Stop and Keep going, its sheet: longer, until home or together, Stop, the two switches of Stop by itself |
| `location-map-history`, `location-path`, `location-path-back`, `location-path-navigate`, `location-path-when`, `location-path-apart`, `location-path-none`, `location-path-person-<user>/-me`, `location-path-play`, `location-path-clock`, `location-path-time` | the live map's clock button, and the map of saved paths: back, its last place in the maps app, the share's time, how far apart, each person, Play, the clock over the time bar, the bar |
| `location-banner`, `location-banner-faces`, `location-banner-more`, `location-banner-line`, `location-banner-map`, `location-banner-stop`, `location-banner-start` | the row under the chat's header while anyone shares live (a tap opens the map): the faces, "+3", "Sharon · 400 m" (only with room), Open map, and Stop sharing or Start sharing (live for an hour, at once) |
| `location-map-chat`, `location-map-chat-grip`, `location-map-chat-line`, `location-map-chat-unread`, `location-map-chat-push`, `location-map-chat-open`, `location-map-card-line`, `location-talking-<user>/-me` | the chat under the full map: folded, its grip (a tap or a pull moves it), its newest message (a tap pulls it up), the unread count, Push (`chat-push` in it); pulled up (the chat's own tags work in it), when the map's card is one line (a tap folds the chat); who talks now, on their face |
| `location-face-<user>/-me`, `location-map-paths`, `location-path-toggle-<user>/-me` | the live map: a face (a tap keeps them in the middle, a second one shows everyone), Paths (all on or off), and one person's path in the map's card (hold it; its state says "path shown" or "path hidden") |
| `location-map-compass` | the live map turns with the phone, or north is up; on an emulator the heading comes from Extended controls › Virtual sensors |
| `location-map-fit`, `location-edge-<user>/-me` | the live map's and the paths' Fit everyone (only after the map was dragged or pinched), the faces at the edge of whoever is outside (a tap brings them in) |
| `location-map-streets`, `location-bubble-streets`, `location-map-credit`, `privacy-street-maps` | a live street map is under the full map or the paths (there also before its first tile: the log below tells); a bubble's street picture has come; "© OpenStreetMap"; the switch in Settings › Privacy. `adb logcat -d -s TalkMap` says "streets loaded" (the style is in, tiles follow), "a bubble's streets loaded" (with its tiles), or that they failed; with no network the grid shows |
| `location-meet`, `location-meet-card`, `location-meet-title`, `location-meet-line`, `location-meet-person-<user>/-me`, `location-meet-mode`, `location-meet-walk/-drive`, `location-meet-waze`, `location-meet-auto`, `location-meet-stop`, `location-meet-point`, `location-meet-here`, `location-meet-over`, `location-meet-join-map`; in the chat `location-meet-chat-line`, `location-meet-join` | a meeting (two must share live): Meet on the map's card, then its card, how I move, Waze (driving), Best point again, Stop meeting (the starter's phone), the flag, Meet here (after holding the map), that it is over, Join; its line in the chat and Join there |
| `location-roads-ask`, `location-roads-get`, `location-roads-progress`, `location-roads-stop`, `location-roads-checking`; in Settings › Privacy `privacy-roads`, `privacy-roads-get`, `privacy-roads-delete`, `privacy-roads-trouble` | the roads on this phone: on a meeting's card (asked for on mobile data only), and their row in Settings |
| `header-face-location` (the pin on a sharing face), `location-map`, `location-map-back`, `location-map-card`, `location-map-title`, `location-map-line`, `location-navigate`, `location-map-stop`, `location-map-start`, `location-card-faces`, `location-card-face-<user>/-me`, `location-card-chosen` | that pin, the map, its card: the name and distance of the one chosen and the line under them, the round buttons Navigate, Stop or Start sharing, the row of faces, each one (a tap chooses, a hold turns their path), the chosen one's whole line |
| `chat-tell-me`, `chat-tell-me-on` | the "Tell me" chip under my last message that hasn't arrived after a minute, and its teal "I'll tell you when it arrives" (conversation.md, Tell me when) |
| `chat-hang-up-menu`, `chat-hang-up-row-<chat>`, `chat-hang-up-all` | Hang up's menu (the chat's, the floating chat's and the floating bar's): the card, a chat's row, Hang up all |
| `live-pill-mine`, `live-pill-theirs-<user>`, `live-pill-joined`, `live-pill-other`, `live-pill-call-ended` | the voice pills (mine, theirs, both hands-free, another chat's, mine after they ended the call) |
| `home-tab-talk`, `home-tab-chats`, `home-tab-calls` | the home tabs |
| `quick-header`, `quick-call-row`, `quick-messages`, `quick-bubble-<message id>`, `quick-handle` | the floating chat's drawer: the sender, the tiles' part of the header pill (while a camera is on in its call), the message list, a bubble, the handle |
| `quick-picture-centre`, `quick-picture-name`, `quick-picture-flying`, `quick-picture-<message id>`, `quick-picture-place-<message id>`, `quick-picture-more` | an incoming picture resting at the top (its own window, "Talk picture"), the sender's name pill over it before the drawer comes ("Talk picture name"), on its way home ("Talk picture home"), its bubble, the bubble's empty place while it shows, and the "+N" chip |
| `quick-header-pill`, `quick-header-call-shell`, `quick-header-call-card`, `quick-header-clock`, `quick-header-more`, `quick-header-expand` | the drawer's header pill (2026-12-20, A), its far end with the time and ringed faces (a tap: full screen), the tiles' part when it grows into a card, the time, "+N", the expand button (full screen; 2026-12-20); the people are `call-person-<user>` (the contact's ringed face at the start too) / `call-video-tap-<user>` |
| `call-mute`, `call-camera`, `call-flip`, `call-hangup`, `call-answer`, `call-decline` | the call screen |
| `call-top`, `call-person-<user>` (`call-person-me`), `call-time`, `call-more` | the hands-free call at the top of every screen (its pill or card; a tap opens full screen) |
| `call-pill-silence`, `call-pill-tap-<user>`, `call-chip`, `call-chip-unread` | outside the app with no floating bar (2026-12-19): Silence at the end of their push pill, the pill's tap (opens the floating chat's drawer), their pill for 10 s after they stopped, its unread count |
| `call-chip-push`, `call-chip-stopped`, `call-chip-sent`, `call-chip-time` | the ended pill's Push (its halves are `chat-half-left` / `-right`, its teal microphone `chat-stop-sending`), the ■, the ✓, my time while I hold it. Hands-free voice: `emu.sh slide call-chip-push 160 0 1500`; video: `emu.sh slide call-chip-push -160 0 1500` |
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
