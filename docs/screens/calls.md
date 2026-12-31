# Calls

`ui/calls/CallParts.kt`, with the platform's part in `CallServices.kt`. How calls work is in
[design.md](../design.md), "Phase 6".

## Starting a call

A [conversation](conversation.md)'s header has **Video call** and **Voice call** buttons before the Talk button,
for a paired contact and for a group (where one can talk). The first call asks for the microphone, and for a video
call the camera too; without the camera a video call goes on as a voice call. Without the microphone the message bar
says "Calls need the microphone. Allow it in the app's settings."

## The call screen

`CallScreen`, over everything (Back does nothing) while a call is on, on a dark background whatever the theme:

- **Ringing** (an incoming call): the caller's letter circle and name, "Incoming voice call" or "Incoming video
  call", and two round buttons: **Decline** (red, a cross) and **Answer** (teal, the call or video icon). Answering
  asks for the microphone (and camera) first if needed.
- **Calling** (this phone called): the name and "Calling…"; then **Connecting…** after an answer here.
- **In the call**: the others' cameras fill the screen, stacked (or their letter circle and the conversation's name
  for a voice call), with the length "1:24" (and who is in it, in a group). This phone's own camera sits in a
  corner, mirrored. Round buttons: **Mute** / Unmute, **Camera off** / Camera on, **Flip** (front and back camera,
  while the camera is on), and **Hang up** in red.
- **Saving** (Save calls on, or a server that keeps calls (`serverInfo.keepsCalls`), in a running call): a **Save**
  pill above the buttons starts saving, **Stop saving** (red) stops it. With Ask each time, a card "Save this call?"
  (**Not now** and **Save**) shows once the call is on; with Always saving starts by itself. Nothing is shown to the
  others that the call is being saved.
- **Kept on the server only while someone records** (2026-11-22, hen): Save also asks the server to keep the call
  (`recordCall`), encrypted end to end so only the people in the call can open it. **Stop saving** on the phone that
  started it ends it (`stopRecordingCall`). The server also stops by itself when the recording phone leaves the call,
  when the room empties, or after 4 hours, so hanging up sends nothing. A server that doesn't keep calls (or an older
  one) is ignored: the phone's own saving goes on.
- **Video as the camera sends it** (2026-11-22, hen): each phone sends its camera's own 4:3 picture, uncropped. The
  phone showing it has two layouts (2026-11-23, hen, from the approved mockups), one pill at the top that names the
  layout a tap switches to, kept for next time:
  - **Maximized** (the default): their video covers the whole screen, cropped, behind the camera cutout and status
    bar too; your video is a small window. One-on-one (2026-11-23, hen):
    - **Face height**: one finger up or down on their video moves where their face sits (default just below the
      cutout, about the upper third); with Follow face off the same drag pans the picture up and down. Kept.
    - **Your window** rests in one of six places (top or bottom; left, centre or right), clear of the bars and the
      cutout, of the top lines and buttons while they show, and on its side of the buttons' column. Drag it and it
      follows the finger; let go and it slides to the nearest place, kept for next time.
    - **Not over their face**: when your window would cover their face at the chosen height, the face goes just below
      it (or above, whichever is nearer and still on screen), with Follow face on or off.
    - A tap still shows or hides the controls; a pinch still zooms.
  - **Normal**: upright, their whole picture as wide as the screen at its own shape from the very top, and your video
    in the rest, at its own shape, as big as fits there (`CallGrid.normal`; both shrink together when that would
    leave yours under a quarter of the screen), centred, the buttons floating over it. On its side, side by side: theirs at full height
    on the camera's side, yours in the rest, as big as fits, centred.
  On its side (2026-11-23, hen), whichever way it is turned and in Hebrew too: the call's buttons are a column along
  the edge away from the camera, and in Maximized your window sits beside that column, not under it. A half turn
  swaps the sides at once (the display's rotation is followed, not the configuration).
  The name, pills and buttons float over the video on soft shades; a single tap on the video hides or shows them all
  (no double tap).
- **Group video calls** (2026-11-23, hen: "with 4 or 6 people, all faces are centred and the boxes are evenly
  sized"): with two or more others, everyone (this phone too) gets an equal tile, the columns and rows chosen for the
  screen's shape and turn (`CallGrid.shape`: the biggest equal tiles for a 3:4 picture; 4 in 2×2, 6 in 2×3 upright and
  3×2 on its side, 3 stacked on a tall phone). Every tile is cropped to fill; with Follow face each tile's crop slides
  and zooms (`CallGrid.place`, up to 1.5x) to put that person's face in its middle at the same head-and-shoulders
  size, so the grid looks even; the face finder takes turns, about three looks a second in all. No layout pill.
- **Face hints** (2026-11-23, hen: "the sender sends the face position", then "don't crop the face before
  sending"): while its camera runs, the sending phone sends its whole picture untouched and looks for the biggest face
  up to 15 times a second, as fast as it keeps up (`FaceHinter`, a LiveKit VideoProcessor, ML Kit's on-phone detector, bundled, offline). Each
  face found goes to the others as a hint (`FaceHint`: centre and height as shares of the picture, the frame's time),
  sealed with the call's key, over the call's data channel (topic `face`, lossy). Receivers keep each sender's last
  few (`FaceHints`); a hint stands for 1.5 s.
- **Follow face** (2026-11-23, hen; a pill at the top while someone's video shows, kept for next time; the one face
  option): on this phone's view of the received video only, framed by the sender's hints, or, from a sender that sends
  none (an older app), by the same face finder here (2 looks a second, shared across the tiles in the group grid); calm (2026-11-23,
  hen: "more mellow, 2 key frames a second"): the sender sends a hint twice a second; turned on, at a call's start or
  when a tile appears it goes straight to the face, then glides to each new hint over about half a second, ignoring
  small head moves (5% of the view, 0.08 of zoom), and eases back to the plain picture when the face is lost. **Pinch
  to zoom** (2026-11-23, hen) on the one big remote video: from the whole picture fitted (letterboxed, even in
  Maximized) up to Follow face's most (Maximized: the fill zoom × 1.5; Normal: 1.8); Follow face keeps the face centred
  at the zoom pinched; the zoom is kept per layout for next time; a single tap still only shows or hides the controls; the view
  pans and zooms to keep the face near the upper third, head
  and shoulders about 45% of the height, back to the plain picture 1.5 s after the face is lost. Maximized: the picture is drawn whole and clipped to the screen, so the crop slides to
  the face, with at most 1.5x more zoom; Normal: at most 1.8x inside the tile. Only this phone's view changes.
- **Stats** (2026-11-22, hen; Call settings › Advanced › Show video stats, off by default): a **Stats** pill at the top
  right shows or hides, on each video and your preview, its frame rate, bit rate, size and codec from WebRTC's stats,
  once a second (your camera: all simulcast layers' bytes, the biggest layer's size and rate). Kept for next time.
- **Your crop, on your preview** (2026-11-22, hen): each phone tells the others how it shows their video (VIEW in the
  call's messages: Fill or Fit, and its tile's shape). Your own preview is your whole picture, in its own shape, with
  a thin outline of the part each Fill viewer sees (their name on it when there are several); nothing for Fit.
- **Orientation** (2026-11-22, hen): the pill beside it cycles **Auto rotate** (the phone's sensor, even with
  Android's auto-rotate off), **Portrait** and **Landscape**, kept for next time; back to the app's own when the call
  screen goes. In landscape the others' videos sit side by side and this phone's own picture is wide; the camera's
  picture is sent upright either way.
- **Ended**: for two seconds, "Call ended", "Busy", "Declined", "No answer", "Couldn't connect" or "Answered on another
  phone", then the screen goes.


## Playing a kept call

A call the server kept (someone recorded it) has **On the server · Play** under its line in the chat, and **Play** and
**Save as file** in its player's top bar. The call's key stays on its entry (`CallEntry.keptKey`) once the
room's metadata said the server keeps it; the server never has it. Once the call has been downloaded to this phone —
here, or by Download saved calls — its **Save as file** button is gone from the player's top
bar (2026-11-24, hen; the downloaded ids are kept in `TalkSettings.downloadedCalls`).

- **Getting it**: "Getting the call from your server and opening it on this phone…" with a progress bar. The phone
  asks `callRecording` for the tracks it may read, downloads each one (`GET /blob/<id>`), decrypts the frames with the
  call's key (LiveKit's frame encryption, `LiveKitFrames`), and writes one Matroska file without re-encoding
  (`KeptCallFile`, `Matroska`): a video and an audio track per person, named after them, lined up by when each keeping
  began. It is only in the app's cache while the player is open, and goes when it closes (2026-11-22, hen: saved
  calls live in the folder chosen, not in the app); the decrypted pieces go as soon as the file is made.
- **Audio as RED:** the phones send call audio as RED (Opus with a copy of the frame before), encrypted whole, so the
  server keeps it whole (`audio/red`) and the phone takes each packet's primary Opus frame after decrypting it.
- **Rotation and crops in a kept call** (2026-11-22, hen): the picture goes as the camera captures it, with its
  rotation alongside, so while the server keeps a call each phone logs its camera's rotation and size, and how it
  shows each video (Fill or Fit, the tile's shape), sealed with the call's key (`logCallEvent`, `CallEvent`): once
  when keeping begins, then on every change. The file starts each video turned by its sender's first rotation
  (Matroska's ProjectionPoseRoll, which ffmpeg, VLC and the app's player honour), and has the logs as a text track,
  "Call events", one JSON line per event.
- **The player**: turns each picture by its sender's rotation as it changes; **As seen** / **Whole** (when the call
  has views logged) shows each picture cropped as the others saw it, or whole. Everyone's picture in a grid (one or two people one above the other, more two by two), each with
  their name, and an avatar for someone without video; every voice plays. One set of controls: play or pause, a slider
  to move through it, and the time.
- **Save as file** (in the player's top bar, or on the call's row, which opens the player and saves once it's ready):
  writes `<chat> <date>.mkv` into the folder chosen in Settings › Calls › Save calls to (any folder Android's picker
  offers: the phone, an SD card, a USB drive), or into Downloads › Talk when none is chosen; then "Saved in <folder>"
  with **Share**. The file stays there after the app is removed. A chosen folder that isn't there any more (a card
  taken out): "The folder … isn't there", with **Choose a folder**.
- Nothing kept that this user may open: "Your server has nothing of this call you can open." A failure: "The call
  couldn't be opened. Try again later."

## Ringing outside the app

Each call is a Telecom call (Core-Telecom): an incoming one rings like a phone call, with a full-screen notification
(Android's incoming-call style) with **Decline** and **Answer**; Answer opens the app on the call screen, over the
lock screen, and answers. A running call has an ongoing call notification with **Hang up**. A call that wasn't
answered leaves a "Missed voice call" / "Missed video call" notification that opens its chat. Channels: Incoming
calls (high), Ongoing call (low), Missed calls (Talk's sound on `calls_missed_chime`, or the phone's on `calls_missed`:
[notifications.md](notifications.md), "Sound").

**One Telecom registration, one audio owner** (refactor step 6). The app registers with Telecom once (`Telecom.kt`,
video calling included) and both calls and the talk session (talk.md, the woken burst's Telecom session) add their
Telecom calls through it (D17: each had its own registration, with different capabilities). Who may set the audio
mode is one shared value, `Messaging.audioOwner` (`AudioOwner`: CALL from a call's ring to its end, TALK while a talk
room, a press or a push is on, else NONE; P9): while a call has it, talk sets neither the mode nor the communication
device (the press's speakerphone tuning, the room's call speaker), a talk session in Telecom ends and none starts, and
no talk room is joined (`RoomPlan`'s `phoneCall`: every room None until the call is over, then the plan joins as
before). The call's host callbacks (ring, ongoing, ended, missed) are taken one at a time in the order they came, and
none for a call already over (`CallHostOrder`): a quick end can no longer leave a call ringing or its session open.

## In the chat

Each call is an entry in its chat, in a bubble on the caller's side: the call or video icon and "Voice call · 3:12",
"Missed video call" (red), "Voice call · Declined", "· No answer", "· Busy", "· Cancelled", "· On another phone",
"· Couldn't connect". A tap calls back the same way. A saved call adds "Saved · Share", which shares its MP4. Chats' preview line shows the same words.

**No Calls tab** (2026-12-02, hen: "remove call screen and chat screen. every contact will be in talk screen"): a
call's history is its entries in its chat, and a missed call of theirs, while it is the chat's last message, is that
chat's row's line on the [Talk screen](quick-talk.md), in red (`TalkList.missedCall`). `CallsList` (the tab's list,
until then: every call newest first, with call-back and Share buttons) is no longer shown.

## The call at the top, and its full screen (2026-12-09, hen)

The UI lab's design (ui-lab.md, `talk/live/CallCard.kt`) in the app: hen, "build this up for the real app after
ui-lab ready". `ui/live/CallTop.kt` draws it over every screen of the app (HomeApp), `talk/live/CallOfLive.kt` says who
is in it (`CallOfLiveTest`).

- **Who.** A chat's people as the call sees them (`CallOfLive.people`): each one talking to me, hands-free on voice,
  with their camera, or only holding Push; and me from my push there. Two or more hands-free are a call; one alone is
  a single pill with the call time already running (`CallCard.started`, the chat's `TalkUiState.callSince` first).
  Someone's renewal gap (2 to 3 s between two of their bursts, up to 7 s on a slow emulator) is held (`CallHold`, 8 s; the call itself too, while nobody is live that moment), so the pill doesn't shrink
  and grow back; mine and a hang up aren't.
- **Where.** Centred just under the header of the screen showing (the chat's header, the Talk screen's), the content
  making room under it (`CallTopRoom.room`: the chat's list, the Talk screen's stage and list), on every screen of the
  app: the chat it is in if anyone is hands-free there, else the call the app shows (`CallOfLive.shown`: the chat I am
  hands-free in, else the earliest call, else one person alone). Voice: the pill of faces with one time and the
  handset; any camera: the one-row card, a video tile per camera (their pictures through the talk room, mine the
  room's track or the camera's preview), a face tile for the others, the time on a chip on its edge. Push-only talkers
  are small round pills beside it (under it when there is no room). While someone is hands-free in the open chat its
  own live row draws nothing (the old pills and boxes are for pushes held with nobody hands-free).
- **Full screen.** A tap anywhere on the pill or card, its videos too, opens it (`Messaging.openFullScreen`); it replaced `LiveFullScreen` (the
  call screen's look; removed on 2026-12-09, with `FullScreen.view` and `keepsRun`): the card grows into the whole screen in one 300 ms move, the system bars hidden, any rotation.
  One solid bar: along the bottom in portrait, upright on the right in landscape: the chevron (`call-full-close`), the
  chat's name with the time under it (starting where the name starts, in Hebrew too, never on a button), Mute (`call-full-mute`), Camera (`call-full-camera`), Hang up (`call-full-hangup`, red, the
  only red). A tap on the videos (or the ground around them) hides or shows the bar. When the call ends under it (the other side hung up), full screen closes for good: it never grows back for my run left on.
  **How each video shows** (2026-12-12, hen chose Fable's A, mocks in project files `video-crop/`; `talk/live/VideoView`,
  `ui/live/CallVideo.kt`): each other person's video carries a chip at its bottom end (`call-view-<user>`, words on a
  big tile, the icon alone on a small one): **Face** (teal: it fills the tile and the crop follows their face, looked
  for here twice a second, up to 1.5x closer than filling), **Fill** (the middle of their picture) or **Fit** (their
  whole picture over a darkened blurred copy of it). A tap on the chip goes Face, Fill, Fit; a double tap on the video
  switches between Fit and the last of Face or Fill; a single tap still shows or hides the bar, and the chips go with
  it. Kept per person; a new one starts on Face. Outside full screen a video always fills.
  **What they see of me**: each phone tells the person whose video it shows the part it shows (`RoomView`, topic
  `view` in the talk room, sealed with their room key: shares of the picture as it goes out, and its shape; again
  every 2 s while shown, forgotten after 6 s; `RoomViews`). My small window draws one white line round what everybody
  sees of me, the rest dimmed. A tap grows it in place (`call-full-mine-grown`) with each one's line in their colour
  and their name, and who sees my whole picture said under; a tap or 6 s puts it back. The videos fill everything else edge to edge; voices and
  push-only talkers are the slim band beside the bar (smaller, no names, while it is hidden). My camera is always the
  small window, the card tile's size, dragged anywhere and left there (`call-full-mine`; its place kept while the app
  runs). No other camera: the faces big in the middle. Mute and Camera are my hands-free run there (`FullScreen.media`,
  as before); the chevron or Back shrinks it back to the pill, the call going on (`closeFullScreen(keepRun = true)`;
  before, it ended my sending when it came from the chat); from the floating window, the app goes to the back.
  Hang up is End call (`Talk.endCall`), as before.
- **Hang up outside full screen** is the chat's Hang up beside Push, as before.
- **The call-ended pill** (2026-12-09, hen: every screen on the new pill) is the call's own: when someone else ends a
  call I was in (`CallEnded.drawn`), the pill or card narrows to my face with a crossed microphone where the time was,
  the others leaving sideways (`CallCard.ended`, `EndedVideo.away`), stays `CallEnded.SHOW_MS` (2 s) from when it is
  first drawn (the end may reach a busy screen up to `CallEnded.LATE_MS` late), then leaves up past the top; a tap sends
  it up at once. The screen keeps the call drawn for it (`CallChatKeep.over`). My own Hang up shows none: the call goes.
- **With the floating bar docked at the top** (its merged card) the call over other apps hangs just under the card,
  not under the status bar, and the card shows no time of its own: one clock, the call's. When the card folds into the
  top edge or comes out of it, the call slides with it in the same move (FloatingMerged.shape → FloatingCall.followBar).
- **Each ring in that person's bubble colour, on every screen** (2026-12-10, hen: "my ring color should be my bubble
  color in chat, also for all other members in the chat or group"): the call at the top reads the chat's own colours
  and its group's member hues (`PillRings`, `callRings`), not the screen's palette, so on the Talk home and over
  other apps the rings are what they are in the chat (they fell back to the default green and teal there). The grey
  dashed states are unchanged.
- **The pill's faces are 34 dp** (2026-12-10, hen: "make the faces in the pill a little bigger"; were 30), the pill 44
  dp high and a push-only person's own round pill 44 (was 40): `CallCard.PILL_FACE`, `CallCard.PUSHER`.
- **The same moves as the UI lab** (2026-12-09, hen: "I don't think it is exactly animation logic as the ui-lab"):
  - A voice push alone is the call's round pill on every screen (CallOfLive.shown), not only in its chat, unless the
    floating bar draws it over that screen.
  - A call that is over (my Stop, their Stop, the last one leaving, a Hang up) stays drawn CallChatKeep.LEAVE_MS (350
    ms) so its people leave and its pill goes in the one move; before, it vanished.
  - Someone who said they really stopped (TalkBeat's "stopped", TalkUiState.stoppedAt) leaves at once, as Off does in
    the lab; only a floor that ends without that word is held through what may be a renewal's gap (CallHold, 8 s).
  - Checked by trace, not by eye: `adb shell am broadcast -n com.chencohen.ptt/.DebugTriggers -a call_trace` (the app)
    and `--ez trace true` on the UI lab's activity log every move's targets (CallTrace). Hold, lock, the other side's
    push and lock, their Stop, my Stop gave the same sequence in both, step for step, names aside.
- **Only the call draws hands-free.** The chat's live row (in the app, the floating chat's split card and its
  drawer) and the floating window's top row draw nothing of a chat in a call (CallOfLive.onTop) and no call-ended pill;
  the call over other apps shows wherever the floating window shows anything (the bar, the floating chat, or the top
  row alone after the bar was swiped away), never over the app, which draws its own (CallTop).
  Their drawing of hands-free is deleted (step 7): the filled ring, the joined pill and its clock, the joined videos,
  the row's call-ended pill (`Joined`, `VideoPill.joined`, `JoinedPill`, `UnionShell`, `EndedPillRow`, `FloatingRow`'s
  join and ended code, the `talk_hands_free_mark` string). What stays of the old row: push-to-video's box with a voice
  pill beside it, the other chats' pills, a group's row of pushes, and the merged card's videos; those are pushes, not calls.
- **The ear switch** (2026-12-31, hen; talk.md, "Listening at the ear in a hands-free call"): in a call I am in, a round
  icon at the pill's far end after a thin line (`call-ear`): the speaker, or a white ear on teal once a tap keeps the
  call at the ear. On the videos' card it stands beside the time's chip on the card's edge; in full screen it is a
  button of the bar before Mute (`call-full-ear`); in the floating chat's header between the faces and the expand
  button. Placed by `CallCard` (`ear`, `earLine`; `CallCardTest`), drawn by `CallItems`. Not there with headphones on.
- **On the lock view** (LockWake) no call pill: since 2026-12-21 (hen chose Fable's B of lock-screen-call) the view's
  own middle is a call screen with the faces big (talk.md, "The lock view"). From 2026-12-09 it was the same pill or
  card at the top centre as over other apps. The lock view's coming or going takes the pill down to come again in the
  right window.
- **Turning my camera on in the chat and the floating chat** (2026-12-21, hen; shared `PushHalves`): the camera half
  left of my teal microphone, a tap or a slide left onto it; the whole capsule is teal while my camera is on
  (conversation.md, "Push with two halves").
- **The floating chat** over other apps draws its chat's call itself (`CallInChat`, in QuickReplyWindow's drawer),
  **in the header, which is one grey pill** (2026-12-20: hen first chose C of docs/screens/mocks/floating-header-call,
  the pill beside the name, then "no, i changed my mind, i want A", the header is the pill; shared
  `CallCard.placeInHeader`, `headerContact`, `headerFaces`, `headerVideos`, `headerStatus`, tested in `CallCardTest`):
  - **Always a pill:** the call pill's grey across the drawer (8 dp from its sides, round ends), the face, the name,
    "· online" / "· typing…" and the unread pill at its start; 40 dp high with no call, the call pill's 44 dp in one,
    one 300 ms move between them.
  - **Voice:** at the far end the time, then the hands-free people's faces in their rings (others first, "+N" by the
    call pill's rule, mine last). The one-to-one contact is never drawn twice: hands-free on voice, their own face at
    the start takes their ring (growing from 24 to 34 dp). In a group the group's face stays plain and every member
    is at the far end. The status word is not shown while anyone is hands-free; a long name ends in "…" before the
    unread pill or the far end.
  - **Video:** the pill grows down into a card (corners 24 dp) in the call's 300 ms move: the same first line, and
    under it today's tiles in one row, centred (shrinking, then "+N"). Someone on camera shows by their tile only (no
    ring at the start, not at the far end); both on camera one to one: face, name, time. Cameras off: back to the
    one-line pill (`onRoom`; `quick-call-row`).
  - **Taps:** the far end (time and faces) and every tile open full screen in the app; the start (face, name) opens
    the chat as before. Kept through a renewal's gap and for the call-ended pill as in the app.
  - **The expand button** (2026-12-20, hen: "i want to make it clear how to open the call in full screen"; chose A
    of docs/screens/mocks/floating-full-screen, then "don't show the full screen button twice, only on the pill, not
    on the video"): while a call is on (anything hands-free, my run alone too) a round 30 dp button with the app's
    expand icon, a lighter grey than the pill, is the far end's last item, 8 dp after the time and the faces (shared
    `CallCard.placeInHeader`'s `expand`; `CallCardTest`); a tap opens full screen as the far end's tap does (48 dp to
    touch, `quick-header-expand`, "Full screen" / "מסך מלא"). It is not there with no call; the name ends in "…"
    before it, and many faces give way to "+N" first, the button stays. It comes and goes in the header's 300 ms
    move and fades in over the pill-to-drawer move's second half (out over the first half of closing); the pill over
    other apps has none. The mock's small icons on the video tiles were dropped on hen's word: a tap on a tile still
    opens full screen. It is not the "⤢ Full screen" row removed on 2026-12-01 (below): an icon inside the pill.
  - **Back from full screen** opened from the drawer is one Back to the floating window, the call on: the drawer
    goes at once as full screen opens (`QuickReplyWindow.forFullScreen`, not a dismissal), and the chat opened under
    full screen doesn't take Back before it (2026-12-20, emulator: three Backs were needed).
  - Before (the same day): C put today's pill at the header line's far end with the videos' card in its own row;
    earlier the call was centred in a row of its own under the header, and before that it floated over the messages. The call over other
  apps (FloatingCall) leaves that chat to the drawer, and the floating row draws none of it.
  - **Out of the pill and back into it** (2026-12-20, hen: "the entrance of the floating chat window is with transparent
    to indicate clicking below, it shouldn't, also i want transition between the pill and the floating chat window";
    shared `DrawerMorph`, tested in `DrawerMorphTest`): a tap on the call's pill, a voice pill or the chip opens the
    drawer solid and touchable from its first frame, and in one 300 ms move (the call's curve) the drawer grows out of
    the tapped pill's frame to its own, its corners going from the pill's round ends to the drawer's; the pill's
    faces, rings and time travel to their places in the header (`CallTop`'s `morph`, on the drawer's clock: the
    pill's looks, which FloatingCall publishes as `FloatingCall.rest`, to the header's); the name, the messages and
    the bottom row fade in over the move's second half. The call's window lets its pill go on the frame the drawer
    draws the call (`QuickReplyWindow.callDrawn`), so there is one pill on the screen, never two, never none. Closing
    (a tap outside, Back, a pull, blur) runs the same move backwards to the pill's resting frame, where the call's
    window takes the call back with those very looks (`handBack`), and the drawer goes a frame later. With nothing
    to go back to (the call ended, the chip gone) it goes up as before. Drawn by the row instead (its pill stays over
    the drawer), the drawer grows out of that pill's frame and shrinks back into it.
- **Outside the app** the floating window draws the same call under the status bar (`FloatingCall`; notifications.md,
  "A hands-free call at the top"). **Its tap opens the floating chat's drawer** (2026-12-20, hen: "i thought that no bar
  is with option to expand the pill into floating window with hangout and chat"; shared `FloatingView.callTap`): a call
  of two or more, one person alone hands-free, and my own hands-free run left in the back all open that chat's drawer,
  with its messages, the text box, Silence, Push (the teal microphone while I'm hands-free: a tap stops mine) and
  Hang up, even with Floating chat off and over a full-screen app. The call is drawn under the drawer's header
  (`CallInChat`, above), and a tap there opens full screen, one tap more than before. Closing the drawer leaves the
  call's pill at the top and ends nothing. In the app the call's tap is full screen as before; on the lock view it is
  only a touch; with the bar back (`BAR_SHOWN`) it would be full screen again.

The ordinary call screen (`CallScreen`, a dialled call, and `RoomCallScreen`) is unchanged: nothing of call
signalling moved, and its own layout stays until hen asks.

## Live talk full screen (2026-11-27, hen; replaced 2026-12-09 by the above)

"Make it a call" is gone from the chat and the floating window (hen: "it's not 'make it a call', because two people
speaking is already a call, just in a floating layout; I want to navigate to the call screen and out to the floating
layout at ease"; "'Full screen' is enough"). In its place a "⤢ Full screen" button showed while their video or both
of us were live, under the live panel in the chat and under the boxes in the floating window; **it is gone**
(2026-12-01, hen: "remove the full screen button"), and with it the only way into this screen from the chat and the
floating window (it stays what a call opens). It was a tap that opened the
same live talk full screen in the app (`LiveFullScreen`; opened in the store, `MessagingState.fullScreen`), on the call screen itself (2026-11-27, hen:
"the layout should be exactly as the call screen layout, with end call button"; "use the same screen"):
`CallScreen` draws the talk room's videos (`LiveVideos`, from `LiveTalkVideo`) with every layout, pill and button a
call has, the time from when it opened. It is a view of my hands-free run in the chat (refactor step 6,
`talk/live/FullScreen.kt`, `FullScreenTest`): the call it draws is worked out in shared code (`FullScreen.view`, no
call of its own made up by the screen), and what opening it, its buttons, leaving it and Hang up do are the store's
(`Messaging.openFullScreen`, `fullScreenMedia`, `closeFullScreen`, `hangUpFullScreen`). Nothing is dialled, nothing rings and the other phone isn't told anything.
Already live when I tap it (my push held, hands-free, or the floating window's), the same press goes on there, my
microphone and camera as they were (2026-11-27, hen: "when transmitting my camera or only voice and entering full
screen my camera or microphone should stay on"; `FullScreen.lockAtOpen`: a press still held goes on hands-free, video if it was). Otherwise I start muted, the
microphone button with its line through it, as in a call. Unmute holds a press for me (renewed every 55 s, so the
other side sees me live as for any push) until muted again; Camera does the same with my video (it unmutes too),
mine in the call's own window. There is no Flip (the talk camera has none). Hang up is the floating bar's End call
(D16, hen's decision 7 with 2026-11-30's "end call, no mute"; talk.md, "End call": `Talk.endCall` lets my press go,
the room is left, they are told, nobody muted), then it goes back to where it came from (`FullScreen.afterHangUp`):
opened from the floating window, the app goes to the back and the floating window shows the chat again (as the bar
leaves me where I was); from the chat, the chat. Before, it opened the chat whatever it came from.
While my microphone is on here it is hands-free, said to Talk as "full" (talk.md, "My hands-free said by each
screen"), so the other side sees my hands-free pill. The chevron at the top start, or Back, shrinks it: back to
the floating layout when it came from there (the app goes to the back and the floating window shows them again),
else back to the chat (my press ends first there). **Back to the floating window with the call still on**
(2026-11-29, hen: "when entering full screen and exiting, the floating window should appear with the call staying
on"): leaving full screen that came from the floating window (Back, the chevron, or Home) brings the floating window
back for the same chat (full screen said `Showing(FULL_SCREEN)` and leaving it is seen by the shared `FloatingStore`:
the bar for that chat, refactor step 3), its row coming over in place: my press, if my
microphone was on, goes on there as it is, locked as hands-free (my video box with the camera), the room never left;
muted, it stays muted and the bar and row show with nothing pressed. Its time is the chat's call time while a hands-free call is on
(talk.md, "One call time per chat"), the same as the pills', else from when it opened. Only Hang up ends it. Before, shrinking let go
of my press first and nothing brought the window back for it. Both live becomes a call after 10 s (the setting) still turns the room into a call as below.

## A push turned into a call (2026-11-26, hen)

Both live becomes a call (the chat's setting, after 10 s both live) turns the talk room into the call, with
no ringing, and both phones go straight to a full call screen (`RoomCallScreen`, "turn push to transmit into call
... should navigate to the call screen"): their camera in the middle, whole, or their face while they show none; mine
in a small rounded window at the top end while it's on; the chat's name and the time on top; Mute, Camera and Hang
up at the bottom, as on any call. Back does nothing during it. Hang up ends it on both phones and they're back in the
chat, where it is logged like any call. A video call taken at once because both were live also opens on the usual
call screen: one ringing from a chat where I'm hands-free (`BothLive.takesAtOnce`, refactor step 7; before, only
while that chat's screen had said so). Both live (`BothLive.of`) and its 10 s (`BothLive.AUTO_CALL_MS`) are shared;
the chat on screen still counts the 10 s. The room call is the store's (refactor step 6): `TalkUiState.roomCall`, read as the chat's `ChatLive.call`
(it was Messaging's own `MessagingState.roomCall`). The call inside the chat and its chip ("You're both live · Make it a call") are gone (refactor step 6,
hen's decision 9: they had no callers left); only Both live becomes a call (the setting) still starts one.
