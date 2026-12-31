# Talk

`ui/talk/TalkParts.kt`. Push-to-talk's screens and pieces; how talk works is in [design.md](../design.md),
"Phase 5a".

## Talk mode (removed)

Removed 2026-11-23 (hen): there is no per-contact Talk screen any more. Push-to-talk lives in the
[conversation](conversation.md)'s bottom row (hold the big button; Video sends the camera too, live in the chat).
What opened it now opens the conversation: a talk notification's tap and Talk back, the reply bubble's name and its
"allow the camera" step, Android Contacts' Talk action, and Open Talk when someone talks (in the app). A locked phone
woken by a push shows the lock view ("Woken by a push"), and opens the conversation once unlocked. Hardware buttons, the Talk tab's pages, the reply bubble and the talk
session (Telecom) work as before.

## Clips in the chat

`ClipContent`, inside a bubble in place of the text: a round Play (Pause while playing) button, a bar that fills as
it plays, and under it "Talk" with a small walkie-talkie for a burst, its length ("0:04"; "Live" while still being
said; none for a burst that ended before this phone had it whole, until it plays), and a teal dot on one of theirs not heard yet. A tap plays it (from this phone's copy, or the server's) or
stops it. Chats shows "Talk · 0:04" or "Voice message · 0:12" as the preview line, and so do notifications.

## Voice messages

`VoiceButton`, at the right of the line to write in while it is empty (Send takes its place once there is text).
Hold to record; let go to send; slide sideways (more than 100 dp) and let go to cancel. While recording, the button
grows and turns teal and a line beside it says "0:03 · slide away to cancel", or "Let go to cancel" (red) once slid.
A voice message waits in the outbox like a text when the phone isn't connected.

## When I'm away

`WhenAwayCard`, on a contact's page and a group's page: **Play aloud** (the default: a burst plays by itself, like a
walkie-talkie, the screen off too) or **Notify only** (a notification; it plays on Play). The chosen one has a teal
check.

## Notifications

"Dana is talking" (or "Dana is talking in Family"), "Tap Play to hear it", with **Play** (opens the chat and plays
the burst) and **Reply** (opens Talk mode there), on the Talk channel. A silent "Talk is ready"
notification (its own channel, least important, **Stop**) stays while the app isn't connected, and woken bursts play
out loud through it at media volume. Without it, a woken burst plays in a talk session, and Android shows its
call-style notification "Talk · Family" with **Leave**, gone 20 s after the last burst. Stay connected has its own ongoing
notification, "Talk is connected", with **Turn off**.

## Opened when someone talks

Settings › Talk › **Open Talk when someone talks to me** (off by default; turning it on asks Android for full-screen
notifications on Android 14+). When a push wakes the phone with the screen **off**, the screen turns on: a locked
phone shows the lock view ("Woken by a push" below), one not locked yet that conversation. With the screen on (another
app, or just the lock screen) only the heads-up notification shows. With Talk in front, someone's burst switches to
their Talk screen. Never in Do Not Disturb or for a muted or dismissed chat (an urgent push the user lets through Do
Not Disturb opens it while it plays, so it wakes). These rules, and the notification's quiet record or heads-up, are
shared (`PlayingNotice`).

The talk button grows (up to 1.25 times) and glows with the voice: the one playing, or the microphone's while talking
(`VoiceLevel`: -50 to -10 dBFS, 60 ms up and 200 ms down, read once a frame).

- **Chat, Voice call, Video call** (2026-11-22, hen): three round buttons under the name: the conversation (back to it
  when the Talk screen came from it), and a voice or video call there.

- **Follow face in push-to-video** (2026-11-23, hen; its own choice, off by default, in Settings › Talk too): a
  Follow face pill at the top of someone's video burst (kept for next time); framed by the clip's own clock, frame by
  frame between the sender's two-a-second positions (no lag), starting framed; never closer than filling the video box (it
  only slides the crop; a pinch still shows the whole picture), on the Talk screen, the woken full-screen video, the reply bubble and
  replays. The sender's phone looks for its face twice a second while sending and puts where it is inside the
  encrypted clip (with the pictures, so replays have it; apps before 1.4.14 skip it and play the clip as before); the
  picture glides to keep the face near the upper third, ignoring small moves. From a sender that puts none (an older
  app, an old clip), this phone looks at the picture itself, twice a second (not in the bubble). **Pinch to zoom** on
  the Talk screen's video and the full-screen video: from the whole picture up to the closest zoom, kept for next time.
- **Voice | Video** (push-to-video, 2026-11-22, hen; Voice by default; in the chat and the floating window it gave way
  on 2026-11-24 to hold for voice, slide up to the lock for hands-free video): a small switch just above the big button
  (it was a camera among the round buttons, beside the video call, and looked like it). Video asks for the camera the
  first time; the big button then shows a camera instead of the microphone. Kept per contact or group (2026-11-23,
  hen), shared with the reply bubble's switch; one never chosen starts on Voice. Under the button: Chat, Voice call, Video
  call. Centred above the
  big button: this phone's front camera while Video is on (the camera stays open while the screen shows, so a press
  sends it with the voice at once), or someone's video burst while it plays, upright, in step with their voice.
  When their video comes while Video is on, this phone's camera slides and shrinks into the top end corner over it
  (a third of the box, 280 ms), and grows back to its place when it ends (2026-11-22, hen); it is the same view
  throughout, so the camera isn't opened again.

## Woken by a push (2026-12-01, hen)

With Open Talk when someone talks to me on and the screen off, a **voice or video** push turns the screen on (from
2026-11-23 to 2026-12-01 only video did). **Don't turn the screen on when battery is low** (Settings › Talk, on by
default): under 20% and not charging, checked at the push, it plays with the screen dark. While it plays there is no
notification, sound or bubble: only the push's own sound; messages that come meanwhile are held.

**The lock view.** On the locked phone nothing of the app shows: a black screen with the floating window's own pieces
([notifications.md](notifications.md), "Floating window"), over the lock screen, so a push can be answered, dismissed
or hung up without unlocking. It needs neither "Display over other apps" nor the Reply bubble setting.

A call screen (2026-12-21, hen chose Fable's B of project files lock-screen-call; 2026-12-12, hen: "it should be
showing who is talking"; before, only a small pill at the top and the bar off-centre at the bottom):

- **Voice:** their face big in the middle (168 dp; two side by side 124 dp, three or more 92 dp, more as "+n") in its
  ring in their chat colour, glowing with their voice; their name (a group's name for several) large under it; a teal
  dot, what goes on and the time in the call's dark teal chip; one line on who hears whom (`LockWake.centre`):
  **Talking** while they hold Push ("They are holding Push. Hold yours to answer."), **Hands-free** while they are
  ("You hear them. They hear you only while you talk."), **Call** once I joined hands-free too: my face beside theirs,
  "testbot and you", "Everyone hears everyone.", and **You are hands-free** once only my sending goes on. The middle
  stays as it was through the moment after the push ends, while the view lingers. No pill in the row on the lock view
  (nor the call's pill, calls.md), only my camera's box while I send video.
- **Video:** their video fills the screen (cropped to fill), no box or pill of it; the middle fades into a small card at
  the top with their face, name, state and time. Until the first picture is there the middle stays, so the screen is
  never black with nothing on it.
- **It follows what is live:** voice that turns into video fills the screen as the picture comes.
- **The bar**, at the bottom whatever dock it has elsewhere, Push in the screen's middle, the buttons 36 dp apart on
  the black without the bar's card, each with its word under it (**Quiet 5 min**, **Hold to talk** or **Stop my mic**,
  **Hang up**), and "Slide up: hands-free video" over Push while it isn't held and I'm not sending (2026-12-21; before,
  the bar's Push sat 60 dp right of the middle, as on the bar elsewhere, and Hang up came half out of its card):
  **Dismiss · 5 min** ("Quiet 5 min") in Chat's place (the one dismiss,
  "Dismiss a push": they are told, urgent still comes through; my own sending ends too), **Push** (hold for voice, slide up for hands-free
  video, as on the bar; sliding to video does nothing while the camera isn't allowed, as Android can't ask over the
  lock screen; Stop sending in its place while I send hands-free, its slide switching the camera as on the bar,
  "Mute's slide", and doing nothing toward a camera not allowed) and the bar's one **Hang up** right of Push, as
  everywhere (notifications.md, "One Hang up": its menu with several chats live; the view closes with the last call
  ended, unless my own sending goes on in its chat: Stop stays). No Silence (Dismiss is that mute).
- **Slide to answer first** (2026-12-21, hen: "i think it is dangerous that the push button in lock screen is
  without some gesture", "maybe swipe to answer first?", "the hangup and silent buttons should be available without
  swiping first"): until answered the bar shows Quiet 5 min and Hang up but not Push, its word or its hint
  (`FloatingWindows.lockAnswered`), and over the bar a track with a teal microphone handle, "Slide to answer ›››"
  (left to right in both languages, let go past 80% of it, `LockWake.ANSWER_AT`; short of that it goes back;
  TalkBack: one Answer action). Answered, Push comes in its place. A lock view that comes while my own push already
  runs starts answered. While the proximity sensor is covered (a pocket) a press on Push is nothing at all, to its
  lift (`FloatingBar.pocket`).
- It isn't moved, folded or swiped away, a pill's tap doesn't open the chat, and nothing under it is touched or read
  (TalkBack included). Back goes to the lock screen. Unlocking opens the push's chat.

**It closes** (`LockWake`): at once on Dismiss or the last Hang up; and when the push ends with nothing else of talk going on
(a push beside it or waiting its turn, someone talking to me, my own push running or connecting:
`NoticeRules.wokenScreenStays`): at once after a video; after voice, 5 s later (`LockWake.lingerMs`, `LiveRun.GAP_MS`),
as voice that turns into video ends before the video starts (2026-12-01). Unless it was touched: then it stays until the screen goes off. A call ringing takes
over with the call screen. When it closes:

- With **Turn the screen off right after talk** (Settings › Talk, off by default; Android's device admin, force-lock
  only; turn it off before uninstalling Talk): the phone locks at once and the screen goes off.
- Otherwise a **black curtain** (2026-11-23, hen: "the screen should be blank on video end"): the moment it ends the
  woken screen is pure black, the bars hidden, the brightness at its lowest, over the lock screen, never the app's own
  screens; Android turns the panel off after its timeout and the app goes behind. A tap or the power button shows the
  normal lock screen; a new push, from a clip or through the talk room, brings the lock view back (not a muted or dismissed chat's).
- In the shade, quietly (a low channel, no sound or heads-up): the burst's record and the messages held meanwhile.

Each step from the push to the first decoded frame is logged as the "wake timeline", to see where the time goes.

## Save as file (2026-11-23, hen)

A long press on a burst or voice message (the chat's Talk bubble, or a row of Recent talk) saves it as an ordinary
file: opened on the phone (`Talk.clipContents`), its Opus voice and, for push-to-video, its video as sent (VP8, H.264
or H.265, not re-encoded) in Matroska (`BurstFile`, .mkv, the picture turned upright when played), named
"<name> <date>.mkv", where saved calls go (the folder chosen in Call settings › Saving calls, or Downloads › Talk).
"Saved to …" shows with **Share**.

**Faster push-to-video start** (2026-11-23, hen: "the delay is big"): the first segment of a burst goes after 60 ms of
voice instead of 200 ms; the video decoder stays set up between bursts (drawing to a hidden surface until a view
shows, then moved onto it), and is let go after a minute without a burst. It is
emptied for each burst, and what it had told of its buffers before that is ignored (2026-12-23: a burst's key frame given
to such a buffer was lost). The hidden surface asks for buffers a view can draw, since the decoder takes them along to the
view: without that a push's video was often black there, on the emulators.

**The floor is never stuck** (2026-11-23, hen: "something is blocking calling and sending"): a burst's segments
always go out in order, one sender at a time (a race once sent a new one ahead of those recorded before the grant;
the server refused the gap and the floor stayed held for 60 s); a refused burst lets go of the floor at once; and
someone's floor shows at most 75 s, so a lost end can't keep the button busy.

## Hands-free (2026-11-24, hen)

In a chat, the Talk button slid up to its lock keeps sending until Stop (docs/screens/conversation.md, "Live in the
chat"). Bursts aren't kept as messages unless the chat's In the chat switches say so.

## Push-to-video through LiveKit (2026-11-24, hen)

Nothing on screen changes: the same gestures, the same top video box and floating window, the same quiet line after.

**Where the live row rests** (2026-11-25, hen): the voice pills and video boxes of a push rest just below the slim
header in the chat (coming down from under its edge), and just below the status bar in the floating window and for the
floating chat (coming in from the screen's top edge). Both are the same row, placed and moved the same way: each change
one move for everything, theirs at the language's start side (conversation.md, "The live panel"; notifications.md,
"The row's places and moves").
Underneath, a video burst's picture also goes through the conversation's talk room while it is said, and the listener
shows it from there while it arrives (smaller and steadier on a weak link: simulcast), else the clip's pictures as
before. The clips still go with every burst (a sleeping phone, "Keep videos in chat", no room). The debug and fast
builds show a small readout on the received video: the path and how late the first picture came. See
[design.md](../design.md), "Push-to-video through LiveKit".

**Camera opens when the slide up starts** (2026-12-01, hen; it opened at finger-down before, under a "Get camera ready while
talking" switch that is now removed: a plain push (hold and release, or slide to hands-free voice) never opens the camera. It opens, unseen, when
the finger has slid more than 16 dp up toward the video target without heading sideways (`PushGesture`'s `Warm(true)`),
and the talk room's camera track reads it muted, so reaching the lock only unmutes it. Nothing is sent or shown until
the lock. Sliding back under 16 dp, turning to the hands-free target, letting go or swiping away closes it (`Warm(false)`):
the bar at once, the chat after 1.5 s (`COOL_AFTER_MS`). Reaching the video lock keeps it open. Settings › Talk › Get camera
ready while talking no longer changes this (the switch stays for now).
The talk room's camera track is published only from the slide up or while video is live, and closed again when
nothing wants it (sliding back, Stop, release); a Stop during a hands-free renewal, or a push let go before its floor was
asked for, leaves no push of mine and no "you" box (2026-12-01, hen: the camera was on while Push was idle).
The box grows open only once the camera has delivered its first picture (`AndroidTalkVideoCapture.firstFrame`, the first
completed capture; 2026-12-01, hen: "start the expanding animation only when camera is ready"): at the lock, my pill
(the chat's live panel and the floating row's) stays as it is until then, and then grows into the box in one move. A
camera that fails or is another app's never delivers one, so nothing grows and the push goes on as voice.
**My voice turning to video** (2026-12-01, hen: "smooth transition from chat voice pill into chat video pill"; the voice stopped for a
second and the pill left and came back): at the slide-up lock, a push that is live in the room keeps its burst (`Talk.upgradeVideo`):
the room's camera goes on beside the microphone, same clip and floor, and the listeners get the clip's start again with `video`. Only
a push not granted yet (and video back to voice, and the 55 s renewal) still renews into a new burst.
**Their voice turning to video** (2026-12-01, hen: "the animation should start only when video is ready, the avatar should fade
out with fixed position, the rectangle should grow with the video inside, all in one move"): their pill grows into the box
only once their first frame has come through the room (`LiveTalkVideo.arriving`; or the clip path's picture), not on the shape
they said with their key, which is known before any picture. The pill's face stays where it was on the screen while it fades
(the frame's centre can move as it widens beside another item), and no large face crosses the growing box. Chat and floating row.
**A second check against the screen** (2026-12-01, hen: transmit only while the UI shows live). The room's first audio
watchdog trusts the transport's own "live" flags, which a held-back mute leaves set. The second asks what the screens
draw (`micShownLive`: my push as `MyPush.live`, or the room call's microphone on): audio leaving more than 2.5 s after
they last showed that is muted at once and logged ("audio left while the screen shows nothing live"). The room's
statistics are looked at every 2 s, so such a leak lasts a few seconds at most. Android only: the iOS transport has no
audio watchdog.

**What hung the camera** (the S25 at 13:15:57, 2026-12-01): the app left the screen two seconds after a video push,
so the camera was being closed while the room was left. Leaving ended the track's frame thread, and the close then
asked that thread to stop (`SurfaceTextureHelper.stopListening`), which waits for it with no end. Stops of the
camera's capturer now go one at a time (`TalkCameraCapturer`), and an ended thread isn't asked.

**The voice never waits for the camera** (2026-12-01, hen: a hands-free video push closed as refused half a second
after the switch). The microphone is unmuted inside one lock (`LiveTalk.talking`); the room's camera is switched
outside it, on its own (`LiveTalk.camera`), and publishing its track is waited for 10 s at most
(`PUBLISH_CAMERA_MS`). On hen's S25 a camera publish never returned inside that lock: the microphone stayed live for
20 s through Stop, and from then until the app was stopped no push unmuted it: voice showed live with nothing sent,
and video ended as refused with its first pictures. A release still closing the camera did the same, once, to the
next press. A push's sound is checked against the room (and ends the press if nothing goes out) only once the room has
taken the push: the first sound can come before the unmute has.

**Voice through the room again, and the silent warm-up** (2026-11-25, hen). The voice goes through the chat's talk room
while it is said (the microphone's track waits there muted while the chat is on screen, so a press only unmutes it),
and the clip still records every burst on the talker's phone (its own copy in the chat; nothing of it is uploaded since
"LiveKit only": phones that weren't in the room get it from the server's buffer). Opening a chat quietly gets the other phone into the room (nothing on its screen), so the first words reach it
at once. See [design.md](../design.md), "Voice back in the talk room, and the silent warm-up".


## Video box labels (2026-11-25, hen)

A live video box's label (who: their name, or "● You") sits at the box's top centre, with no timer; voice pills keep
their time. Test builds' delay readout ("LiveKit · first …", off in Settings) sits at the box's bottom centre, so the two
never overlap. Both live (one to one, voice or video) shows "Make it a call" in the chat, the floating window and the
floating chat; it turns the room into the call, no ringing.

## Several talking at once in a group (2026-11-25, hen)

The server gives every talker a floor of their own, groups too, so several members may push at once. Talk keeps all
of them (`TalkUiState.talking`, by chat, in the order they started), and every screen reads them through the live
view (`ChatLive.talkers`, refactor step 1). The chat's overlay (`GroupLivePanel`), the floating window's row and
the floating chat's row (`FloatingRow.placeGroup`) show them all:

- **Videos** in one row under the header (or at the top of the screen), equal widths, 6 dp apart, each picture cropped
  to fill its box. The height is the usual 23.6% of the screen; three boxes get narrower (more of each picture cropped),
  and past 9:16 (four on a phone) the row gets lower too (`LiveGroupLayout.boxSize`).
- **Voices** are the slim pills, under the videos' row, or the top row when no one is on video. When their names don't
  fit side by side, every pill shows its face only (the frame covers the words; the face stays at the language's start
  side).
- **At most four in view**, the ones who spoke last (`LiveCast`). A fifth pushes out the one quiet longest; the others
  close up and the newcomer comes in after them. Mine counts as one of the four, always in view and always last.
- **"+N talking · Name"** under everything, for those live but not in view (Name: the newest of them). A tap brings
  that one into view in the place of the quietest.
- **Pictures** come through the room (each member's "user.device"); without them the box shows the face. The clip
  path's one decoder can't show several, so in groups it isn't used for the boxes.
- **One move** for every change (docs/screens/style.md, "Motion"): one joining or leaving, voice turning into video and
  back (a member's cell is kept 1 s after their push ends, so the next one grows out of it), the reorder when a fifth
  speaks, and the boxes narrowing from one to four. Placed by `LiveGroupLayout`, moved by `LiveMotion`, left to right
  whatever the language. One-to-one chats keep their row as before (`LiveLayout.place`: the pictures in their own shapes).
- Test builds: `adb shell am broadcast -a com.chencohen.ptt.TEST_BUBBLE -n com.chencohen.ptt/.TestBubble --es chat
  '#<group id>' --es members testbot2:video,testbot3:voice [--es where chat --es mine voice]` pretends members live at once.

## Who can hear you, and urgent pushes (2026-11-25, hen: "yes, make it all")

A push to someone who can't hear it now (Do Not Disturb: any interruption filter but "all", an unreadable one not
counted, `NoticeRules.doNotDisturb`, the one definition the message sound, the ringer, the woken screen and Talk volume
read too; the phone on silent (vibrate still plays, 2026-12-02, hen), the media volume at 0 with Talk
volume off, or in a phone call) isn't played: it is saved, a quiet "Missed push from X" notification shows, and the
talker is told why, end to end (TalkHeardContent; HeardStatus).

- **Urgent**: while holding Push, slide sideways onto the red bell (the chat's button, and the floating window's: the
  bell shows up and to the right of Push, on the screen in either language). The button turns red with a bell, my pill
  says "You · Urgent" in red (live row and floating window). A push made urgent while held is let through after all where
  it was saved at first.
- **Contact page › Urgent pushes › Let urgent pushes through Do Not Disturb**: off by default. Turned on the first time
  without Do Not Disturb access, it asks for it (Android's Do Not Disturb access page). Without access, the note says
  urgent pushes still arrive, silently. With it, an urgent push from them opens Do Not Disturb while it plays and puts it
  back after; on silent it plays anyway.
- **What shows of a contact** (the header's words, the face's badge) follows their phone's word as it changes, once a
  change held 2 s (`SteadyHear`), and the server's answer when this phone comes back or opens a chat: a call that ended
  while this phone was away stops showing (2026-12-23, hen: "why sharon seems at call and she isn't in call").
- **Settings › Privacy › Show when I can't hear**: on by default; off, contacts see nothing of it. It also
  covers what a sleeping phone answers to a contact who opens the chat (conversation.md, "How a push would play there").
- **Talker's bubble labels** (under my push): "Saved: Do Not Disturb", "Saved: silent", "Saved: in a call", "Saved:
  urgent not allowed", "Saved: phone asleep" (it reached their phone, which couldn't sound it: 2026-11-30), "URGENT ✓ Heard", "URGENT ✓ Heard through Do Not Disturb", "URGENT ✓ Heard through silent"; red
  for urgent. In a group, each with the member's name.
- **The volume it played at** (2026-12-13, hen: "i also want to be able to know which volume will i be played"): a
  listener whose phone heard my push tells the volume talk played on there, as a percent of its most, after the Talk
  volume or an urgent push raised it (`TalkHeardContent.volume`, read by `TalkVolume.playingShare`; saved and in-person
  pushes tell none, older apps none). It is kept per listener (`Clip.heardAt`) and shown under my push: "✓ Heard at
  40%", "URGENT ✓ Heard at 100%", or the label above with " · 100%". Nothing without a percent, as before.
- **Whisper** (2026-12-16, hen; mock `send-volume/`, "A"; [conversation.md](conversation.md), "Whisper"): a push sent as a
  whisper plays on the listener's phone at most at its level (10, 20 or 30%) of the phone's full loudness, turned down
  inside the app (`Whisper.gain`: `min(1, level / share)`, share being `TalkVolume.playingShare`), live in the room
  (`TalkTransport.soften`) and as its clip (`Playback.soften`), never louder than the phone already is; the phone's own
  volume is never touched, so the Talk volume and Urgent pushes at full volume raise nothing for it. The volume told back is
  the one after the gain, with `TalkHeardContent.whisper`: "✓ Heard as a whisper at 20%" (`Clip.heardWhisper`). An older
  app, or an iPhone until its Swift side turns voices down (`Talk.playsWhispers`), plays it as always and its label stays
  "✓ Heard at 40%". The listener's pill says "Hen · whisper". Do Not Disturb, silent and a muted chat save it as today.
- **Urgent pushes play at full volume** on the listener's phone unless they turned it down or off (Settings › Talk ›
  Urgent pushes at full volume; [settings.md](settings.md)).
- **Face badges** (chat header, Chats, a group header's faces): Do Not Disturb is Android's own sign, a red filled circle
  with a white bar (never a moon); silent a crossed bell; in a call a phone. Bottom right of the face on the screen in
  either direction; it comes and goes in one move (scale with fade).
- **Header line**: "Do Not Disturb", "Silent · hears it later", "In a call" (typing… comes first). A group: "2 of 4 can
  hear now" while someone can't.
- **While pushing** in a chat (2026-12-28, hen's B): no words; my face shows it and the header's line turns white
  ([conversation.md](conversation.md), "Can't hear me, on my own face").
- **While pushing on the Talk tab** (2026-11-26, hen: "show only when not hearing"): a grey chip in the row for each one who can't
  hear it now, "Sharon can't hear now · Do Not Disturb · saved" (a group: "testbot · Do Not Disturb · gets it later"),
  with one short buzz when the first shows. Nothing while everyone hears; no "is hearing you". One who stops hearing
  mid-push drops in, one who hears again leaves, each in one move. The labels on my bubbles stay as they are.
- **Heard, on my face** (2026-11-30, hen): while I hold Push my pill's face has a grey dashed ring until everyone who
  can hear plays it, then the dashes join into my live ring with one buzz; no other faces beside mine
  ([conversation.md](conversation.md), "Heard, on my own face while I hold Push"). The ring turns solid when they are in
  the talk room (2026-12-01: "if i see her in room, she can hear me"); a listener's phone that saves my push says so
  through the room at once (`RoomHeard`, a saved status, or a played one after it) as well as by chat message: a small
  crossed speaker on my face and one rejecting buzz.
- **Urgent lock** (2026-11-26, hen): let go on the bell and the push goes on hands-free, urgent voice, until Stop sending
  (since 2026-11-30 the calm grey crossed microphone, no red, as every hands-free; it was a red Stop with the bell),
  in the chat and the floating window; renewals stay urgent.

- **The side target is hands-free; the bell only when someone can't hear** (2026-11-26, hen: "the urgent indicator
  should be only if the user didn't hear; until then it should be a microphone icon, and sliding to it turns into
  hands-free voice transmission. And it should be on the other side: most people are right-handed and the thumb hides
  the icon"). In the chat (the floating window is handled apart):
  - While Push is held, the target shows on its **left on the screen, in Hebrew and in English**, where Voice message
    is; Voice message steps aside while the finger is down and comes back when it lifts. Slide left onto it (72 dp; one
    buzz on reaching it).
  - By default it is a **microphone, "Hands-free"**: let go on it and the voice push goes on, hands-free, until Stop
    sending (the grey crossed microphone, not red; renewed every 55 s as any hands-free push). Not urgent.
  - Only when someone in the chat can't hear now (their presence says Do Not Disturb, silent or in a call, or they
    already told that this push was saved: the same rule as the grey chip) it is the **red bell, "Urgent"**: on it the
    push turns urgent (red button with a bell, "You · Urgent"), and let go there it goes on hands-free and urgent until
    Stop sending (the grey crossed microphone; renewals urgent).
  - It changes while held: when someone stops hearing mid-push the microphone turns into the bell in one move (250 ms:
    one shrinks away as the other grows in, the pill's colour turning with them); with the thumb already on it, the
    push turns urgent at its next move or as it lifts.
  - Sliding up is still hands-free video; a thumb heading more sideways than up never reaches the video lock.

## Live for exactly as long as they transmit (2026-11-25, hen)

The listener shows a talker live for as long as the talker transmits, voice or video, held, hands-free or from the
floating window. While transmitting through the talk room, the sender sends a tiny "still pushing" beat once a second
over the room's data channel (TalkBeat, sealed with its own room key). Silence while held stays live: the beat isn't
audio. The listener ends their live state at once on any end signal: the floor's end (TalkState ENDED), their room
microphone muted or unpublished, or their leaving the room; or 3 s after their last beat. A beat (or a live segment)
again puts them back, in one move. Only bursts that beat are watched: an older app is left to its floor's end. After /ws
comes back from a drop, floors with no beat in the last 3 s go, and an end of mine that couldn't be sent goes then. The
server sends ENDED (DROPPED) to the listeners 3 s after a floor holder's connection closes, unless it connects again.

**A lock seen at once** (2026-12-09): a beat goes out at once when what it says changes (the lock to hands-free,
the camera on or off: `TalkBeat.Says`, `TalkBeat.due`), not with the next second's, and the beats of a push that
started before its room was there wait up to 30 s for the room instead of giving up for the whole push (before, the
other phone saw that lock only with the renewal, 25 s later on the emulators). With both phones in the room, the
other one shows the call pill within a moment of the lock (`FloatingCall` follows the talk state itself, not the
floating window's slower step). A listener not in the room yet sees it once it has joined: the beats go only through
the room, and the floor (/ws) carries no hands-free word (that would be a .proto change).

**A real stop and a renewal** (2026-12-01, hen: "sometimes her pill goes away and returns as not handsfree and the
video return without she done anything", then "i want the real stop will be seen instantly"). A hands-free push is
renewed every 55 s: its floor ends and the next starts under a second later, and the floor's end says the same as for a
Stop. So when a push really ends (the button up, Stop, a pause for a push elsewhere), the sender also says so through
the room, sealed like the beats (`TalkBeat.sealStopped`), and never on a renewal. On that message the listener ends
their live state at once, whether it comes before or after the floor's end. Without it (a renewal, a lost message, or
an older app), a hands-free or video talker whose floor was released stays on the live row for 1.5 s
(`Talk.RENEW_HOLD_MS`); their next floor takes its place in one step and keeps hands-free, its start and video. A
held-down voice push ends at once either way. So only a real Stop from an older app shows 1.5 s late. A renewal also
mutes the sender's room microphone, so for a hands-free or video talker that mute waits the same 1.5 s. A Stop pressed
between two renewed floors is said for the floor just let go.

**A stop before the start, and a floor given up on** (2026-12-13, hen: "it seems that she push voice but its false").
The room is often quicker than /ws, so a talker's stop can reach the listener before the floor's news: a floor that
starts after its talker already said it stopped isn't shown at all. And a press whose floor isn't answered within 3 s
is shown as failed and its microphone closes; when the server's answer comes after that, the floor it gives is let go
of at once and said stopped through the room (`Talk.lateGrant`). Before, nothing ever ended that floor but the server's
60 s limit, and the other phone showed the talker talking all that time.

**A woken push with nothing to play** (2026-12-14, hen: "sharon no longer pushing, it looks she is still pushing"). A
push that went into the room only leaves no clip. A phone off screen, woken for it after its floor ended, began playing
it and waited for its clip for ever, so Hang up stayed. A playback begun after its floor ended (or woken with no floor
seen) that gets nothing of it in 6 s (`Talk.END_STUCK_MS`) ends, and the server's copy read to its end is all of it,
even with no last segment (`Talk.start`, `follow`).

## H.265 only when everyone can play it (2026-11-26, hen: "if one phone can't play H.265, fall back both phones to VP8")

Settings › Calls › Video is "Prefer H.265". Each phone says, with everything it sends, whether it decodes H.265
(ContentCodec caps: a decoder for video/hevc, and it never failed here). Push-to-video and calls go as H.265 only when
the setting prefers it, this phone has an H.265 encoder, and every other phone in the chat said it decodes H.265;
otherwise VP8 for everyone. When a phone's H.265 decoder fails for real (no decoder, or a non-transient decoder
error), it stops saying so for good (remembered), so everyone sends it VP8 from their next push or call.

## A push that is still connecting (2026-11-27, hen)

A push goes through the chat's talk room and nowhere else ("livekit only"). Pressed before the room is ready, it waits
for the room: my pill shows it with my face's ring in still grey dashes (not the pill's outline, 2026-12-08), with
no time and no words, and turns solid coral, glowing, with
its time, the moment my voice is really going out (conversation.md, "Voice pills"). What is said before that isn't
sent. The Push button itself doesn't change. There is no upload beside the room, and no setting for one (decision 9:
"Send through the server when they're away" is gone); whoever isn't in the room gets the push from the server's
buffer. A room that can't be reached in 10 s, or is lost during a push, ends it
with one short buzz (`TalkApp`), no words.

## The floating bar (2026-11-26, hen: the floating-bar mock, "option A + button layout 1")

The floating window's bottom pill is a bar that stands out over any app, and is swiped away.

- **Surface**: fully solid (#191D1C), a light rim inside a dark hairline, a deep shadow: one of its edges shows over a
  light app, a dark one and a keyboard alike. The voice's teal ring is drawn on its face, in the rim's place.
- **Two buttons**: Chat (48 dp) at the left and Push (60 dp) at the right, 12 dp apart, in a bar 76 dp tall; Push sits
  right of the bar's middle, under a right thumb. No ✕. The same places in Hebrew and English.
- **Mute's slide** (2026-12-01, hen): while I send hands-free, holding the grey crossed microphone and sliding switches
  the camera on (voice, slide up) or off (video, slide left) on release there; a tap still stops (conversation.md and
  notifications.md, "Mute's slide"; design.md).
- **While Push is held**, the Chat button's own place is the slide target (nothing new pops up beside the bar): a teal
  microphone, "Hands-free": slid onto it and let go, the push goes on as hands-free **voice** until Stop sending (the
  grey crossed microphone since 2026-11-30, notifications.md; renewed as voice; no time on it since 2026-11-29). Only while someone in the chat can't hear now (their phone says Do Not Disturb,
  silent or in a call, or this push was saved there) it is the red bell, "Urgent", and the lock is the urgent one, as
  before. The two change places in one cross-fade (220 ms) if that changes while Push is held; with the thumb already
  on the microphone when someone stops hearing, it turns into the bell under it and the push turns urgent, as in the
  chat (since 2026-11-30, the shared gesture; it had stayed the microphone). The lock for hands-free video is above
  Push as before; sliding left never opens the camera. The side target and the lock are 72 dp away, as the chat's (the
  shared gesture, `PushGesture`, docs/design.md "One Push gesture"; they were 48 and 56 dp on the bar).
- **Swipe the bar down** to send it away, from anywhere on it (a small grab line at its top hints at it). It follows the
  finger, fading a little, and the live row at the top goes up with it. Let go past a third of the bar's height, or
  fling it down: the bar and the row leave together, one move of 200 ms. Let go earlier: both settle back. Started on
  Push, the swipe ends the push first (what was said is sent; a press shorter than a hold says nothing), and the
  microphone is off from there. While a call rings the bar shows Answer and Decline and can't be swiped.
- **After it**: that chat's text messages are notifications until the chat goes quiet
  ([notifications.md](notifications.md), "Dismissed until quiet"). Pushes play and show as always.
- **Chat grows into the chat**: a tap on Chat grows the bar itself, from its place, shape and colour, over the whole
  screen into the conversation ([conversation.md](conversation.md), "From floating to the chat, one move").
- Debug builds: `adb shell am broadcast -n com.chencohen.ptt/.DebugTriggers -a bubble --es chat <user>` shows the bar.

## Video pills (2026-12-01, hen, mock https://claude.ai/artifact/RpHGPuCyAwoS2QpU9z96PG)

One to one, a video is a **pill**, not a bare box: the same grey as the voice pill (no black), corners 28 dp, the picture
inset 6 dp (top and sides) with 22 dp corners, the same size as before, and under it a row for the call time (24 dp, 11.5 sp
semibold: its own hands-free time, or the push's while held). No name tag and no red dot (a group's boxes keep theirs).
- **Separate pills** while a push is only held: my hands-free video is one pill, her held voice another beside it, a
  thin ring in her bubble colour. When she lets go her pill goes and mine does not move (`LiveItem.guest`: the others are
  centred as if it weren't there; with no room beside, everything is centred together as before).
- **Both hands-free: one pill** (`Joined.kind`: VOICES, VIDEO_VOICE, VIDEOS): one grey pill round both, pictures 6 dp
  apart (the same 6 dp as at its edge), a voice only as a face with its circle filled in a slot as high as the picture,
  one clock at the centre of the whole pill, and between two videos a name under each picture, the clock between them
  ("You" for mine, ellipsized before the clock). The clock is the call time, from the first hands-free start (below). Both
  videos: their order is the language's, as always (`VideoPill.joined`, in `LiveLayout.kt`).
- **Joining and leaving is one move** (300 ms, the row's curve): the frames glide until they abut, their own shells and
  shadows fade as the one pill's comes in; one leaving goes up while the survivor re-centres. The merged card's videos
  (the floating window, docked at the top) have their own look (notifications.md) and are not joined.

## The hands-free timer (2026-11-29, hen picked "A")

A voice pill shows a timer under the face while that person is hands-free. Holding Push has no timer.

**One call time per chat** (2026-11-30, hen: "the timer is weird. It should respect the first timer that started,
that's the call time. It should be the same in the chat, on the floating window and on the call screen"): each chat
has one call start, the moment the first hands-free in it began, mine or theirs (`TalkUiState.callSince`,
`CallStarts`, kept up on every change of the talk state). Renewals never move it (each talker's start is kept by
"user.device", and the call start only ever takes the earlier), nor does someone joining or a pill splitting while
anyone stays hands-free, nor leaving the chat or opening Full screen. It ends when nobody in the chat is hands-free,
5 s after (a renewal's moment isn't an end). **Restart within 5 s** (2026-12-01, hen: "when I end the call and start
again within 5 seconds the timer should resume as if the call never ended"): a call that ends (Stop, Hang up, or the
5 s over) and begins again in the same chat within `CallStarts.RESUME_MS` (5 s) of ending goes on with its old start.
Each phone does it alone, no message: both read the first hands-free start, theirs from their beats; a hang-up from
before the restart no longer ends it. Every timer reads it: a single pill's, the joined pill's, the floating
window's pills (other chats' too) and the Full-screen call screen's time. Before, each counted on its own: a single
pill from that talker's start, the joined one from the later and then the first of two, the floating window from its
own burst times (reset after a gap), and Full screen from when it was opened; a talker whose hands-free beat came
late after a renewal fell back to that push's own start, so the timer jumped.

**Across a pause** (2026-11-30, refactor step 3): the sender's beats say how long ago their run went hands-free (a
third kind of beat beside the plain and the hands-free one, "burst|age in ms", sealed with the same room key under its
own label: `TalkBeat.sealSince`/`read`; an age, so the two clocks needn't agree; app-level LiveKit data, no server or
.proto change). The receiver takes it as that talker's hands-free start (`Talk.onBeat`'s `handsFreeAgeMs`), so a
talker who paused for a push in another chat (say 23 s) and came back keeps their first start, and the chat's call
time with it, in the chat, the floating window and full screen alike (`TalkTest.aTalkerWhoPausesAndResumesKeeps…`).
An older app sends no age: its return after the gap is a new start, as before; an older app receiving opens only the
two older kinds.

## Two chats talking to me at once (2026-11-29, hen, option 2: hear them all)

Pushes from different chats play together, mixed, each in its own playback (`TalkUiState.alsoPlaying` beside
`playing`; `BesidePlaying`): a chat's next push still waits its turn (`queued`), another chat's plays at once. Muting
one stops only its own (`stopOne`); urgent, Do Not Disturb, dismissals and the keeping settings apply to each as
before, and the dimmer counts each. Only `playing` shows pictures (the one decoder): one beside it is heard, its
pictures not; when `playing` ends, the one beside it takes its place, sound only. **A second room, only listening** (2026-11-29, hen: the second "isn't seconds late"): while this phone is in one chat's room, another chat's push is heard through that chat's own room, joined only to listen: no microphone, no camera, no key of mine sent there, nothing of the app-wide talk state touched (`LiveTalk.listen`, `listenTransport`; `LiveKitTalkTransport(listenOnly = true)`, a second LiveKit `Room`). Its push waits up to 3 s for that join (`awaitListening`), so the first words are heard live rather than from the buffer; the room is left 10 s after the chat's last push ended (`stopListening`, `LISTEN_LINGER`), at once on a mute or Hang up, and never joined for a muted chat. Hearing, silencing, recording and keys go to whichever room the chat is in (`inRoom`). Opening that chat (or a press of mine in it) makes it the room this phone is in: the listening room itself becomes the main one, with no new join. **Rooms by plan** (refactor step 4): which rooms this phone is in is one rule, `RoomPlan.of` (`talk/live/RoomPlan.kt`, `RoomPlanTest`): **Main** (the one room I publish in) is a call's chat, else my push's, else the chat on screen, else the chat the floating bar's Push shows for (below), else a warm chat, else the room this phone is in while it lingers, else the newest chat with a live talker; **Listening** is my paused hands-free runs' chats, every other chat with a live talker that isn't muted or hung up, the chat on screen and the floating bar's while my push is elsewhere, and a warm chat beside the main one; everything else is **None** (a muted chat unless it is on screen or I talk in it; a hung-up chat until a press of mine, their next push, a warm-up or the chat opened). Android holds up to four rooms at once (`LiveTalk.MAX_ROOMS`), iOS one (only Main; another chat by its clips, as before). `LiveTalk`'s reconciler follows the plan after each event: when the main room moves from A to B while A's talker is still live (or my run in A is paused), A's room is kept, demoted to listening (`TalkTransport.listenOnly`: its microphone and camera unpublished, the app-wide state let go), and another transport joins B; nothing is ever published in a listening room, and a call's room is never demoted or left by the plan. While a call of Calls' carries the media every room is None (`RoomInputs.phoneCall`, refactor step 6, P9: a chat shown, a warm-up or their push joined the room again under the call); when it ends the plan joins as before. Two rooms at once were seen working on the S25 (2026-11-30): hands-free into one room while hearing another steadily. **The floating bar's Push holds its chat's room** (2026-11-30, hen on the S25, the bar's ring grey seconds after his hands-free there: "why the grey circle, im in the room"). His log: hands-free from the chat, Home, Stop on the bar at 22:23:27.2; at 22:23:27.7 the room was left (the app in the back, so no linger, and the bar's Push was no reason to stay); at 22:23:33.4 a wake-up that ended closed /ws; the press on the bar at 22:23:34.7 was refused as offline, and the next one took 1.1 s to join the room again. So the ring was right, and the bar was wrong to leave. Now, while the bar's Push shows for a chat (`RoomInputs.pushShown`, from `LiveTalk.pushShowing`), its room is Main as a chat on screen's is, with the microphone ready, and /ws stays open in the back (`Messaging.pushShowing`, `idleInBack`): a press on the bar goes out at once and its ring is red. Not a muted chat's (the server keeps its pushes), not a hung-up one's, not under a call, and not without the right to sound in the back (`forOthers`): there the ring stays grey and my press joins for itself. Only while Push can be pressed: with the screen off or locked under the bar it lets go of the room and the connection (`FloatingWindows.watchScreen`), and has them back when the phone is unlocked, the ring grey for the moment the room takes (`RoomPlanTest`, `LiveTalkTest.theFloatingBarsPushHoldsItsChatsRoomAfterMyHandsFreeStopsThere`).

**My push's run, in shared code** (2026-11-30, refactor step 2; `talk/live/PushRun.kt`, `PushRunTest`). Every screen
and service sends events and draws what comes back: `PushDown(chat, video?)`, `PushUp`, `Lock(VOICE | URGENT | VIDEO)`,
`MarkUrgent`, `Stop(chat)`, `EndCall(chat)` go to `PushRuns` on Messaging's thread (`Talk.send`,
`MessagingController.pressTalk`/`lockTalk`/`stopTalk`/`handsFreeTalk`, Android's `talkBack`, `lockPush`, `stopPush`,
`endPush`); the state carries the runs (`TalkUiState.runs`, `MyRun`) and every screen reads my push as
`ChatLive.mine` (`MyPush`: state Connecting, Live, Renewing or Paused, mode Held or hands-free voice or video, urgent,
`since` the run's start, `handsFreeSince`). The store decides:
- **The tap** (decision 3a): the floor opens at the finger going down; a `PushUp` within 250 ms (`PushRuns.TAP_MS`, its
  own timer) lets it go unsent, nothing kept. iOS gets it too (its Push calls `pressTalk`/`releaseTalk`).
- **Hands-free** is the run's mode, set by `Lock`, ended by `Stop` (final: nothing of the run starts after it, even
  in a renewal's gap), End call, a hang-up that came, a refusal or a call starting. No screen keeps a flag or a
  holder name; the beats say hands-free from the run (`handsFreeIn`).
- **Renewals**: 55 s after each burst began (`RENEW_AT_MS`) it is let go and, once its floor is let go of and 0.8 s
  more for the camera (`RENEW_PAUSE_MS`), taken again; `since` and `handsFreeSince` are kept, and the run shows
  live through the moment between (Renewing). The slide up's switch to video (and full screen's camera on or off)
  is the same step. The chat's, the floating bar's and full screen's own loops are gone, and `TalkRun`.
  The next press waits at most 4 s (`FREE_WAIT_MS`) for the last one to be over. If it still isn't (its start stuck
  on its way to the server), the stuck one is dropped and the new one ends shown as failed, never dropped without a
  word with the screen still live; the log says "couldn't begin". Talk also logs any press it ignores.
- **Video per press**: the press says it (`PushDown(chat, video)`, `Lock(VIDEO)`); the chat no longer writes its
  Voice | Video setting and back for the lock (D13).
- **The background microphone** (decision 10): at the lock, still on screen, and at a press from outside the app,
  the store asks `TalkHost.keepMic(on, camera)`; Android's Talk is ready takes the microphone (and camera) types
  then, and lets them go when no run is left. The service no longer times a talk back (no 60 s cap: the server ends
  a floor at 60 s and the store follows) and adopts nothing.
- **One chat gets my microphone** (2026-11-30, hen): hands-free in chat A, then a push (held or hands-free) in chat
  B: A's run pauses (its burst ends, so A's members see me leave: my pill leaves their row, with no server change),
  B gets my mic. When my run in B ends (Stop, End call, or letting go of a plain hold), A comes back by itself (a new
  burst, the same run and start, and they see me return). The newest push wins and it chains (A, B, C: a stack,
  `pausedChats`). A's call time goes on while anyone there is hands-free (my hands-free start is kept while paused,
  so Stop sending shows in A and ends the paused run). My face in A's pill is not live while paused (live is
  sending). A's room stays joined, only listening, while B has my mic (RoomPlan: a paused run's chat is Listening),
  so I keep hearing A with no gap; when A resumes, that same room is the main one again, with no new join. A call (or the
  talk room turned into one) ends every run (`Talk.callStarted`) and no push touches its room after.

The one run-stitching gap is `LiveRun.GAP_MS` (5 s: their renewals, the bar's target, the call time's grace). The app's chat reads my hands-free start, the call time and who hung
up from its slice (`ChatSlice.talk` is the whole talk state, cut to the chat only where it is by chat; it had left
those out, so the app's chat counted my hands-free from the press and missed a hang-up).

## End call (2026-11-30, hen: "first hangup just end the call with her, not mutes her for 5 minutes")

Ending a call (the Hang up beside Push in the floating bar and the chat, or its menu's row for that chat, or Full screen's Hang up) ends it only: my push there
ends (my hands-free with it), what of theirs plays here stops, the chat's live room is left, and they are told end to
end (Content `talkHungUp`, field 38; older apps skip it): their own push and hands-free there end too, in the chat,
the floating bar and Full screen (`Talk.endCall`, `takeHungUp`,
`TalkUiState.hungUp`). Whoever was live then sees the call-ended pill (below), no words. Nobody is muted, no `talkDismissed` goes: their next push comes as any (tested). The Mute
toggle is the separate way to mute, for its 5 minutes. There is one Hang up beside Push for every chat live to me (`HangUps`;
notifications.md, "One Hang up"): with several, its menu ends one of them alone, or all. Every End call goes through `Talk.endCall` alone (the bar
through `endCall` in AndroidPtt, the screens through `MessagingController.endCall`): it lets my push go itself, so
neither the bar's service nor Full screen lets it go a second time.

### The call-ended pill (2026-12-01, hen picked "B": no text anywhere; it replaced the "hung up" toast)

When the other side ends the call while my push there is live (held or hands-free):

1. His face slides out its side and fades while the joined pill narrows around my face, in one move. With my own pill
   alone there is no such step.
2. My face stays, its ring in my bubble colour, dimmed (no glow). Where the clock was, under it, is a crossed-out
   microphone: white, in a filled circle of my bubble colour, 16 dp. No time, no words.
3. After 2 s, or at once on a tap, the whole pill slides up off the top edge of the screen, in one move, and is gone.

**With video** (2026-12-01, hen: "also the same for videos"): from a joined video pill (two videos, or a video and a
voice) it is one move too. The pill's one grey narrows from the whole joined pill to my frame; their tile slides out
the side it stood on, as far as it is wide, fading, its last picture on it; the names and the joined clock fade where
they are; my video shrinks into the pill (a voice face of mine comes up from half way down their video). Then the same
pill, crossed microphone and all. Their video is held about 1 s after their push ends, as their voice is, while we are
joined. With separate tiles (not joined) theirs leaves as it always did and my video shrinks into the pill
(`EndedVideo`, `LiveMotion.place`; `LiveLayoutTest`).

If I wasn't live (only listening), his pill leaves as it always did and nothing else shows. If I ended the call,
nothing shows. It ends early when anything is live there again: a new push of mine or theirs, or (in a group) someone
else still talking, in which case it doesn't show at all. In the chat's live row and the floating window's top row,
looking the same; the Talk tab's rows don't show it.

The rule is shared (`CallEnded`, `CallEndedTest`): whether I was live is kept with the call's end
(`HungUp.wasLive`, set by `takeHungUp` before my push is let go), `CallEnded.showing` says when the pill shows and
when it is over. Since 2026-12-09 (call refactor, step 7) only the call pill draws it (`CallCard`/`CallItems`, calls.md);
the old live row's `EndedPillRow`, `VoicePill.end` and joined pill were deleted. Before that: from the joined pill, my frame, which rested under the joined
one, takes over (`LiveMotion.drop` of the other) and draws his face leaving. Their push may end a moment before the
word that they hung up comes: what each row holds of it stays joined meanwhile (about 1 s), so the pill doesn't come
apart first. iOS draws it in the conversation's pills (`TalkPills`).

## A tap on Push is nothing (2026-11-29, hen: "tap shouldn't do anything")

A press of Push let go within 250 ms (`PushTap`), in the chat and in the floating bar, without sliding to a target or
the lock, is let go unsent: nothing is kept, its bubble goes, and nothing is shown live after it. Holding is
push-to-talk as before; sliding to the targets and up to the lock as before. Before, a tap on the floating bar's Push
started a push that stayed open (shown live, not held, not hands-free) until a second tap or the service let it go a
few seconds later, and a tap in the chat sent a scrap. Its microphone and floor are opened at the press, so a listener
may see a flash of it.

## Dismiss a push (2026-11-29, hen: "dismiss the incoming voice just like muting incoming phone calls", "i want to see that i was dismissed so i will not send more audio", "dismissing is for 5 minutes and allow to send urgent voices")

Mock: project files `mockups/dismiss-push/dismiss-push.png`.

- **Receiver, off screen**: while someone's push plays (locked, screen off, or in another app), the playing notification
  has **Dismiss · 5 min** (in Stop's place), and a volume key press dismisses it too, the way the volume keys silence a
  ringing call (`TalkDismiss`: a media session with a volume of its own takes the keys while the push plays; the app on
  screen keeps its own volume keys). The power key can't be caught by an app.
- What plays from that chat stops; its plain pushes are saved for 5 minutes (`Talk.dismiss`, `CanHearRules.DISMISS_MS`)
  as with Do Not Disturb: a silent "Missed push", and the talker told `SAVED_DISMISSED`. A quiet notification counts
  down, "testbot dismissed for 5 min", with **Undo** (`Talk.undismiss`). The dismissals are kept in the settings, so a
  phone woken from sleep by the next push still holds them.
- **Kept, not lost**: off screen, the dismissed chat's talk room is left at once and not joined again (no warm-up, no
  join on their next push) while the dismissal lasts (`LiveTalk.held`, `holdOff`). The server's recorder then counts
  this phone as away and keeps each push in its talk buffer, so the saved push has what was said and plays later.
  Silencing it in the room would have kept nothing, as the buffer is only for those not in the room. Since
  2026-11-29 (hen muted Sharon from the floating bar and the room stayed, then was joined again and again) this holds
  whatever is on screen but the chat itself: the floating window's Push showing for the chat no longer keeps the room
  (`holdOff`), and nothing but a press of mine or the chat on screen joins it while the mute lasts (`LiveTalk.enter`'s
  `held` check, for every way in: their pushes, a warm-up, the Talk tab). A press of mine still goes out to them.
- **A push muted partway through is saved whole** (2026-11-29, hen: "so I could hear the start of the message"): while
  someone's push is heard through the room, this phone keeps its voice as it comes, from its start (the room's
  decoded voice of that talker, with the second before it, encoded to Opus as this phone's own clips are; up to 60 s,
  so memory stays bounded: `LiveKitTalkTransport.VoiceTap`, `LiveTalk.recordVoice` / `takeVoice`). Muted partway
  through (Mute, Hang up, Dismiss, a volume key), the room is kept for that push only, its voice silent here, until it
  ends; then what was kept becomes its clip, whole, in the chat (unplayed, a silent missed push, "Saved: dismissed"),
  and the room is left as the mute wants (`Talk.keepWhole`, `saveRecorded`, `holdOffWhenKept`). Another push of theirs
  starting while the room is still kept for it is kept the same way. Not muted, what was kept is dropped when the push
  ends. Its pictures (a video push) aren't kept that way, only its voice. Undo meanwhile: heard again for the rest.
- **Urgent breaks through**: an urgent push plays despite a dismissal (`HEARD_URGENT_DISMISSED`); Do Not Disturb still
  needs the contact's "Let urgent pushes through", as before.
- **Talker**: told end to end (Content `talkDismissed`, seconds left; 0 on Undo). Their face shows a clock badge, the
  header says "Dismissed you · 4:12" counting down (white while pushing), the side target is the urgent bell, and on the
  Talk tab the grey chip says "hen can't hear now · Dismissed you · 4:12 · saved". Bubbles say "Saved: dismissed" or "URGENT ✓ Heard
  though dismissed". It ends by itself at the 5 minutes.
- **Groups**: per member. A dismissal quiets that group for the one who dismissed; every member's phone shows them as
  dismissed there; their one-to-one chats aren't touched.
- **Mute in the floating bar** (2026-11-29, hen) uses this same dismissal (notifications.md, "Mute"); its
  Hang up became End call, which mutes nobody (2026-11-30). The bar's Mute is a toggle: muted, a tap ends it as Undo
  does.
- **One mute with a duration** (refactor step 7, hen's decision 4: merge): the playing notification's **Mute <name>
  1 h** is this same dismissal for an hour (`Talk.dismiss(chat, MuteLength.HOUR.ms)`; `MuteLength`, `TalkTest`), so
  everything above holds for it too, for the hour: saved pushes, the talker told ("Dismissed you · 59:12"; a talker's
  word is taken for up to an hour, `MuteLength.heard`, it was cut at ten minutes), the room left, urgent through, the
  bar's toggle, and a countdown "<name> muted for 1 h" with Undo. Every kind is one state, `TalkUiState.dismissed`,
  read as `ChatLive.mutedUntil`. The chat on screen and the Talk tab still show nothing of my mute (the report's
  question 5, a muted chat's talker dimmed with a mute mark, is open); iOS has no mute yet.
- **Nothing of a muted chat shows as talking** (2026-11-29, hen: "I've silenced Sharon"): each new push of hers had
  shown as playing for the moment before it was known to be saved (its floor's start comes before the decision), so
  the volume keys were armed again for her, the notification and window shown, on every push. Now none of a muted
  chat's pushes counts as someone talking from its start (`TalkUiState.showsTalking`, `ChatLive.talkers`: the
notification, the floating window, the widget, the Talk tab and iOS alike), except an urgent one
  (its floor says so: `Talker.urgent`), and the volume keys aren't armed for a chat already muted. Her pushes were
  saved, not heard, all along (its talker silenced in the room and kept so until a push is heard again); the mute is
  only her pushes (messages and calls come as always), and it ends by itself at the 5 minutes.
- **Tell people when I mute them** (2026-11-29, hen: "the user should know he is being mute"; "'tell people I mute
  them' enabled by default"; "also in global settings"): a switch in Settings › Talk, on by default, and a chat's own
  choice on its contact's or group's page, "When I mute them": As in Settings (the default), Tell them when I mute
  them, Mute without telling them (`TalkSettings.tellMuted`, `tellMutedFor`, `tellsMuted`; kept on this phone in
  `PttSettings`). Off for a chat, Mute, Hang up, the notification's Dismiss and the volume key mute it here all the
  same (5 minutes, urgent still comes through) and send nothing: no `talkDismissed` (nor on Undo), no "Saved:
  dismissed" for its pushes, and an urgent one heard through it is told only that it was heard.

## Heard every time, and loud enough (2026-11-27, hen: "audio not always working and sometimes sound very low")

- A talker whose live audio was silenced for one push (it wasn't confirmed in time, so its clip played; or it was
  saved for Do Not Disturb) is heard again at their next push. It used to stay silenced for every later push in that
  room, until the room was joined again.
- A room joined as call audio (in the background, without the right to play media) plays on the built-in speaker
  (as the communication device) instead of the earpiece, unless a headset is on; the Talk tab's chosen chat counts as
  on screen, so coming back to the app there joins its room again as media.
- A press while someone else is live in the room keeps the normal audio mode (no speakerphone tuning), so what the
  room plays isn't lowered by communication mode.
- The log has the room's audio as numbers every 2 s while it flows (TalkAudioProbe): packets, level, energy,
  concealed samples and the volume set, per talker; packets and microphone level for this phone.
- Off screen, a push heard through the room asks for the talk session or Talk ready first, before its sound plays
  (2026-11-27: Android mutes an app's sound in the background without one, "AudioHardening background playback
  muted"; it used to be asked only once the room's sound was already playing). When Android mutes one of the app's
  players anyway, the log says so (TalkMuteWatch): which sound, why, and whether the app was on screen.

## Always loud, like a speaker (2026-11-27, hen: "sometimes i hear it as low as a phone call and sometimes loud as audio from the speaker. it suppose always to be loud as a speaker")

The rule (`TalkSound`, tested): incoming talk plays as media on the loudspeaker at the media volume (a headset when
one is on) in every state: on screen, in the back, the screen off, the Talk tab, the floating window, live through the
room or as a clip, hands-free, both talking. The one exception is by choice: a hands-free call listened to at the ear (the
next section).

- What made it sound like a phone call: a press switches the phone to communication mode for the speakerphone's
  microphone tuning, and the request stayed behind when the press ended (Android already read "normal" because the
  microphone had just stopped, so it wasn't taken back). From then on the phone went into communication mode at each
  later press, with no speaker chosen, and the room played on the earpiece. A press's end now always takes the request
  back, and joining or leaving a room does too.
- Communication mode is only for a press during which nothing is heard: not begun while someone is live in the room
  or a clip plays, and dropped the moment one starts (both talking, hands-free), for the rest of that press. The
  microphone then has the phone's normal tuning; the room's own gain control makes up for it.
- Off screen talk is media whenever Android lets it sound: under Talk is ready (with its rights) or Stay connected,
  for the room as for clips. Only with neither (after a restart or an update, until the app is opened once; or Talk
  is ready stopped) does it play in the talk session, as the call's voice, because nothing else may sound then. The
  session is kept on the loudspeaker for as long as it lasts and its voice is boosted in the app (Boost voice's gain,
  whatever the setting). The call volume is also raised to the Talk volume's share (the media volume's, with Talk
  volume off; never lowered) and put back at the end, where Android allows: Android 17 ignores it from off screen
  ("AudioHardening volume control ignored"), so there the call volume is the one last set with the volume keys
  during a session.
- Opening the app ends a talk session still waiting for a reply (after the clip playing in it), so what plays on
  screen is media again.

## Listening at the ear in a hands-free call (2026-12-31, hen: "when both hands free, i want to be able to talk without speaker while listening closely like a phone call")

hen chose C of `docs/screens/mocks/ear-listen/`: "Raise it, and a tap keeps it". Only in a call: I am hands-free and
someone else in the chat is. A push alone plays aloud as always. The rule is shared and tested (`talk/live/EarListen`,
`EarCall`; `EarListenTest`); Android's `EarWatch` gives it what the phone knows and does what it says.

- **Raise the phone to the ear** (the proximity sensor gets covered): the call goes from the loudspeaker to the earpiece,
  the screen goes dark, and the microphone has the handset's tuning. Lower it, and it is on the loudspeaker as before.
  Only if the screen was lit and the sensor uncovered within the last second (`MOMENT_MS`): a dark phone in a pocket
  stays on the speaker.
- **The switch** at the end of the call's pill, after a thin line: an icon alone (hen: "i think the words are
  redundant"). The speaker; a tap makes it a white ear on teal, and the call stays at the ear with the phone lowered,
  until the next tap or the call's end. The screen then stays on in the hand and goes dark only against the cheek. It
  is wherever the call is drawn (calls.md, "The ear switch"), and on the lock view after the state's time (`lock-ear`).
- **Headphones, Bluetooth, a car**, or a phone with no earpiece: no switch, and raising does nothing. A call kept at the
  ear goes to headphones as they are put on, and back to the ear when they go.
- **My camera** (hen: "i want on video call to be able to switch to audio while i listening closely to the earpiece"):
  raising pauses it, lowering brings it back if raising paused it. A tap on the switch leaves it alone.
- **Outside the app** it works the same: over other apps, on the lock view, with the screen locked. `EarWatch` belongs to
  the app and not to a screen, and the service that keeps the call going keeps it. The sensor is listened to once for
  it and the lock view (`Proximity`), and only during a call.
- **The sound** (`SpeakerphoneMic.ear`, `CallSpeaker.atEar`): communication mode with the earpiece as the communication
  device, off the main thread, the device changed back before the mode. Whoever holds the loudspeaker (the room, a clip)
  keeps holding it and gets it back. Not boosted at the ear (`TalkSound.boost`), and an urgent push doesn't raise the
  volume there. Never while a phone call or a Telecom talk session has the audio. Only call audio can go to the
  earpiece, so with Play voice on › Media volume or Assistant volume there is no switch. The log says each change once
  (`TalkMic`: "talk at the ear", "talk back on the speaker").
- **Contacts in our chat see it** where they see headphones (`TalkRoute.EARPIECE`, conversation.md, "Where it would play").

iOS doesn't have it yet.
