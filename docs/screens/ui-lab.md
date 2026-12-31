# UI lab (debug builds only)

A pretend phone for feeling a new design in motion before it is wired into the app (2026-12-08, hen: "create ui-lab
app that I can click on buttons and simulate how it will feel without really talking to testbot. I want to feel the
animations"). Nothing in it is real: no server, enrollment, microphone, camera or LiveKit. Its first subject is the
hands-free call at the top of every screen (mocks: `docs/screens/mocks/handsfree-call/` mock4 and mock5).

## Opening it

Install a debug build (`./gradlew :androidApp:assembleDebug`, `adb install -r androidApp/build/outputs/apk/debug/…`).
The phone's home screen then has a second icon, **Talk UI lab** (Talk's icon on a teal ground). It is
`UiLabActivity` in `androidApp/src/debug/kotlin/com/chencohen/ptt/uilab/`, declared only in the debug manifest, in a
process of its own (`:uilab`) where `TalkApp` starts nothing: no services, sockets or permission prompts, and the real
app's state is untouched. From adb: `adb shell am start -n com.chencohen.ptt/.uilab.UiLabActivity`.

## What it shows

- **The pretend phone** (top): a chat (Family, or Dana one to one) with its header, a few bubbles, the writing row, Push
  (hold it: my push, voice only) and Hang up beside it while I'm in the call; a second chat (Noa); the Talk home list.
  The call stays at the top, centred, on all of them. **Outside the app** (`lab-go-outside`): a pretend phone home
  screen with Talk's floating window over it: the same pill or card at the top centre, 4 dp under the status bar, and
  **no floating bar** (2026-12-19, notifications.md "No floating bar"): their push pill with Silence at its end
  (`lab-pill-silence`), a tap on it (`lab-pill-tap-<user>`) opens a pretend drawer (`lab-drawer`: Silence, a text box,
  Push at 60 dp, Hang up `lab-drawer-hangup` while anything hands-free is live, my run alone too, else a close
  `lab-drawer-close`; `lab-drawer-silence`, `lab-drawer-push`, Push's two halves `lab-drawer-halves` (PushHalves, 2026-12-21, hen: the camera left, a tap there switching
  voice and video while I'm hands-free, the lock right; glyphs `lab-drawer-half-left-<camera|camera_off|dim>`,
  `lab-drawer-half-right-<lock|bell|on|dim>`); a tap on the call's pill opens it too, with its header as one
  grey pill, `lab-drawer-header-pill`, as the drawer's A of 2026-12-20 (hen chose C, then A): the face and name at
  its start, the contact's face ringed while they are on voice, the time and the other ringed faces at its far end,
  `lab-drawer-call`, and the tiles in it grown into a card, `lab-drawer-call-card`; a tap on either: full screen), and when the push ends the
  pill stays, ended (`lab-chip`, unread `lab-chip-unread`), for 10 s with Push and its halves to answer (`call-chip-push`; let go on one, the pretend me goes hands-free); a tap opens the drawer, a swipe
  up puts it away. The bar below is kept for when `FloatingView.BAR_SHOWN` is on (its dock button hides while it is off):
  the floating bar as one round face (FaceBar, notifications.md "The floating bar as one round face": the chat's face
  is Push, the half moon in the capsule's far end (`drawMoon`) opens Silence, Chat, Hang up, which take its place, and a tap outside folds them; a menu opened by hand folds by itself
  after 5 s untouched; the menu opens by itself while Dana or Avi pushes and 3 s after, and stays out in a call) on
  its dock: the side by default, the bottom, or the top, where it is one capsule with the call (`FaceBarMergedTop`:
  Dana's face, the call's faces, its time and "⋮", the call's own pill not drawn) (`lab-bar-dock`);
  `lab-bar-silence` silences it. Its Chat goes back into the chat. As the app's, a long press on the bar (not the face)
  lifts it and a drag moves it to the nearest dock (`labMove`, the shared `BarTouch`); a plain drag does nothing.
- **The call is drawn by the app's own code** (2026-12-09, hen: "the animations in UI lab seem good, use the same"):
  `ui/live/CallItems.kt` (the shell, each person, the time, "+N", the call-ended mark, full screen's bar, the small
  window's drag) moved by `CallMotion`, the same code the app's `CallTop` draws with; the lab only feeds it pretend
  people (a letter face, a pretend video, pretend voices) and its own taps (a long press for its sheet).
- **The call** follows the shared rules in `sharedLogic` `talk/live/CallCard.kt` (tested in `CallCardTest`), the lab
  only draws them:
  - two or more hands-free are a call; one alone is a single pill with no handset, but its time already runs: the
    call's time starts with the first hands-free and whoever joins joins it, the handset coming in with the join
    (`CallCard.started`; it goes on while anyone is still hands-free);
  - voice only: a small pill of every face (theirs in the order they joined, mine last), a teal handset and one call
    time, half over the header's line;
  - any camera: the pill grows down into a card under the header, one row of tiles (84 x 112 with a camera, 56 wide
    without), smaller down to 72 x 96, then three tiles and "+N"; the time is a chip on its bottom edge;
  - someone only holding Push: a small round pill with a ring in their colour beside the call (under it when there is
    no room), no clock; it never moves the call, and glides into it as a tile when they go hands-free;
  - a tap on the pill or card grows it into the full call screen; the chevron or Back shrinks it back, the call still
    on. Its grid is for cameras only (2026-12-08, hen: hands-free audio mustn't take a video's room): one video the
    whole screen, two halves, three or four the group grid, mine the small window beside one or two other videos.
    With anyone on voice the videos end above the voice strip, so its faces sit on their edge and never cover a
    video. Everyone without a camera is in the voice strip just above the buttons (44 dp circles with names, 36 dp when
    they don't fit, then "+N"), and whoever only holds Push at its end after a gap, lighter. No camera at all: the
    faces big in the middle. Chevron, title, time, Mute, Camera, Hang up;
  - Push as the real one: held, my push (voice); held and slid sideways onto the teal microphone, hands-free voice;
    slid up onto the camera, hands-free video. While I'm hands-free it is the calm teal live button (a white
    microphone, a ring breathing with my voice; hen chose it over a red Stop): a tap takes me out of hands-free, the
    others carry on and the time runs on. Only Hang up is red, and only it ends the call;
  - the ear switch at the call's end (2026-12-31; `lab-ear`, `lab-full-ear`) while I'm in it: a tap turns it, only its
    look, nothing sounds here;
  - Hang up: the call-ended pill (my face, a crossed microphone, the others sliding out), then up past the top.
- Every item has a frame worked out by `CallCard` and they all move together on one clock (`LabMotion`): 300 ms,
  FastOutSlowIn, straight lines; what comes grows from its centre, what goes shrinks into it. Pretend videos are each
  person's colour with a soft moving silhouette; pretend voices make the faces glow.

## The control panel

Under the pretend phone (never over its top), folded and unfolded by its handle (`lab-panel-handle`):

| Control | Tag |
|---|---|
| Presets: 1:1 voice call, 1:1 both video, Mix (2 video + 1 voice + 1 push), 4 videos, 6 people | `lab-preset-0` … `lab-preset-4` |
| One to one / group, "+2 more" (Eli and Maya: five or six people) | `lab-chat-one`, `lab-chat-group`, `lab-more` |
| Slow motion (every move x4) | `lab-slow` |
| Each person (Dana, Noa, Avi, Eli, Maya, You): Off, Push (held), Hands-free voice, Hands-free video | `lab-<user>-off/-push/-voice/-video` (`me` for You) |
| Call chat, Other chat, Talk home, Outside the app, Back; the floating bar's dock (side, bottom, top: one tap each; only while `BAR_SHOWN`), its Silence | `lab-go-call`, `lab-go-other`, `lab-go-home`, `lab-go-outside`, `lab-back`, `lab-bar-dock`, `lab-bar-silence` |
| Outside the app with no bar (2026-12-19): the pill's Silence and tap, the chip and its unread count, the pretend drawer (growing out of the pill and back, `DrawerMorph`, 2026-12-20) | `lab-pill-silence`, `lab-pill-tap-<user>`, `lab-chip`, `lab-chip-unread`, `lab-drawer`, `lab-drawer-morph`, `lab-drawer-outside`, `lab-drawer-expand`, `lab-drawer-header-pill`, `lab-drawer-call`, `lab-drawer-call-card`, `lab-drawer-silence`, `lab-drawer-push`, `lab-drawer-hangup`, `lab-drawer-close` |
| The new floating bar (FaceBar, 2026-12-09): its capsule, face (Push), "···", menu items, the capsule at the top | `face-bar`, `face-bar-face`, `face-bar-more`, `face-bar-silence`, `face-bar-chat`, `face-bar-hangup`, `face-bar-close`, `face-bar-badge-*`; at the top `face-bar-time`, `face-bar-call-face-N` |
| Full screen, Hang up, Mute | `lab-full`, `lab-hangup`, `lab-mute` |
| Keyboard up/down (focuses the writing field) | `lab-keyboard` |

In the pretend phone: `lab-call-shell` (the pill or card), `lab-person-<user>`, `lab-clock`, `lab-more`, `lab-push`,
`lab-hangup-chat`, `lab-writing`, `lab-floating-bar`, `lab-floating-chat`, `lab-floating-push`, `lab-floating-hangup`, `lab-full-close`, `lab-full-mute`, `lab-full-camera`, `lab-full-hangup`.

In the lab, Hang up ends the call for everyone in it (the pretend people go Off); push-only people go on.

One thing the lab can't stop: Android 15+ sends the app its boot broadcast when it leaves the stopped state (after an
install, an update or a force stop), whichever of its screens opens first; the real app's `RightsOnBoot` then starts
Talk is ready in the main process, as on any update. Opening the lab otherwise starts nothing of the app's.

## Full screen as a bar (2026-12-09)

- The videos take the whole screen, edge to edge, with the system bars hidden.
- All the controls sit in one solid bar: along the bottom in portrait, upright on the right in landscape. It holds the chevron, the name and time, Mute, Camera and Hang up.
- A tap on the videos hides or shows the bar. The bar slides out and the videos grow into its room in the same 300 ms move.
- The voice faces are a band on the video side of the bar: 44 dp with names when the bar shows, 32 dp without names when it is hidden (at the very bottom in portrait, the very right in landscape).
- The tiles' split gives the biggest tiles: two videos are stacked in portrait and side by side in landscape.
- My camera is always the small window, the size of the card's video tile. Drag it anywhere. It stays where it is let go and keeps that place, relative to the video area, through the bar toggle and rotation.
- A long press on the videos opens the lab's controls as a sheet. The lab rotates with the phone; in landscape the panel sits at the right.
- Rules: `CallCard.placeFull`, `grid`, `strip`, `smallWindow` and `smallFraction`, with tests.

## The voice pill below the header (2026-12-09)

hen asked for the voice pill to hang just below the header, like the video card does. It keeps the card's top gap (`HANG`), so a pill grows into the card from its top edge. The chat and the Talk home screen make room for it as their list's top padding only: the list scrolls under it, no band behind it (2026-12-09, hen; the same in the app). Outside the app, it stays under the status bar.
