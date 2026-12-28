# Notifications

`Notifications.kt` (androidApp), channel **Messages** ("Texts from your contacts", high importance). The phone is
woken by the server's push and reads the texts from its queue; nothing of a text goes through Google
([design.md](../design.md), "Phase 3").

- **One notification per conversation**, Android's messaging style: the contact's name and their unread texts (the
  last 7), the count, and a speech-bubble icon; a group's has the group's name on top and each line with its
  writer's name as a contact (`ChatNames.user`; it showed the user name). A tap opens the [conversation](conversation.md).
- A private message (2026-12-22; [conversation.md](conversation.md), "Private messages") is only "Private message" there.
- **Reply:** typed in the notification; the conversation is marked read and the reply sent (or kept in the outbox),
  over a short connection the action opens.
- **Mark as read:** a read receipt goes to them, and to this user's other phones.
- It goes away when the conversation is read here or on another of the user's phones.
- The app asks for the notifications permission at first start (after the local network one); the answer goes to
  the server with the push token, which sends high-priority pushes only to phones that show notifications.

- **Live film** (2026-12-22, hen: "when someone streaming live to me show me a special notification, not just a video
  icon"; `LiveNotices.kt`; [film.md](film.md)): **🔴 Dana is live**, "Filming now. Tap to watch." or the message that went with it
  (never a private one's, which would show on the lock screen), the
  film's first picture, how long it has been going, counting, and an icon of its own; a group's name in the top line. A
  tap or **Watch** opens the film live on the whole screen, over its chat; **Reply** and **Mark as read** as above. It is
  apart from the chat's messages, on a channel of its own (**Live films**, Talk's sound), always sounds (unless the chat
  is silenced: quietly) and never waits for the floating chat. When the film ends or is deleted it goes, and the film is
  listed silently with the chat's messages as "Streamed live" (`filmOver`; swiped away, it doesn't come back). A phone
  that gets the film only after its end is told of a finished one, as of any message (`liveFilmNotice`).
- **"<name> joined Talk"** (2026-12-06, onboarding; the messages channel): when someone joins with this phone's
  invite and the pairing is confirmed. "Joined with your invite as <user>.", **Say hi** (opens their chat) and **Not
  them? Remove** (`removeInvitedUser`; a message says it was done or why not). See [invite.md](invite.md).
- **"<user> wants to add you"** (2026-12-06, Add someone; the messages channel): someone asked by this user's email.
  "They asked by your email. Add them only if you know them.", **Add** and **Ignore**, answered with a short
  connection; a tap opens home, where the same ask is a card. It goes when answered here or on another phone.
- **"<user> added you"** (2026-12-06, one scan in person): someone scanned this phone's code. "They scanned your code in
  person: you’re contacts, verified.", **Message** and **Undo** (unpairs them).
- **"<owner> added you to <group>"** (2026-12-06): a contact's group this phone joined by itself. "With <names>",
  **Open** (the group's chat) and **Leave**. See [groups.md](groups.md) and [add-contact.md](add-contact.md).
- **"<name> has a new phone"** (2026-12-06, signing back in; `keyChanged`): a contact's safety number changed
  (they started over, or signed back in on a new phone). "OK it if you know it's them. Your chat goes over to the
  new phone after your OK.", **OK** (accepts the key without opening the app, `acceptKeyFromNotification`, and sends
  them the chat's history) and **Not them?** (their chat, where the safety number can be compared). It stays until
  the key is accepted, here or on another phone.
- **"<name> is back on Talk"** (`cameBack`): a contact signed back in with this phone's invite, so their new phone
  is OK'd without a tap. "Your link got them back on, on a new phone. Your chat is open again.", **Say hi**.
- **"Dana's phone is back"** and **"Dana read your messages"** (2026-12-17, hen: "i want to be notified somehow when
  the recipient read the messages or when the recipient becomes available if it phone was offline"; mock
  `notify-read/` in the project's files, "A"; `told`, `TellNotice`): the chat's one-time **Tell me when** asks
  (conversation.md, the options drawer). One notification per chat (tag `tell`, apart from its messages'), on the
  chat's own message sound (Talk's chime or the phone's, as Settings › Message sound says), a tap opens the chat; it
  is told once and the ask turns itself off. **It arrives**: title **Dana's phone is back** (הטלפון של Dana חזר), text
  **Your message arrived** / **Your 2 messages arrived** (ההודעה שלך הגיעה / שתי ההודעות שלך הגיעו), the count being
  my messages that were waiting; a group: the group's name, **Your 2 messages reached everyone**. **Dana reads**:
  title **Dana read your message(s)** (Dana קרא / קראה את ההודעות שלך by Dana's gender; neutral ההודעות שלך נקראו אצל
  Dana), text the last message's line as the chat list says it (`MessagePreview`); a group: the first member who read
  it named, the group's name in the top line. Both at once (it was read, so it arrived): only the reading is told.
  It comes promptly even with my phone asleep: It arrives is told by the server (2026-12-17: an `ARRIVED` with a
  `message` push for this phone alone, whatever app their phone has; a group once, when the last member's phone took
  them), and Dana reads by the receipt their phone sends with a `message` wake-up for me alone (conversation.md, "How
  it wakes my phone"); an older app there, or a server from before arrival watches, wakes no one, and it comes when
  my phone next connects. Such a wake-up brings only the `ARRIVED` or the receipt, and nothing but this notification
  shows.
  With the chat open and in view (its screen, or the floating chat) there is no notification, only a soft buzz
  (`EFFECT_TICK`). Android only for now; iOS has no notifier yet.

## Sound

Every incoming notification of Talk's plays Talk's own sound, `res/raw/message_tone.wav`, not the phone's default
(2026-12-02, hen). It was made 7 dB louder on 2026-12-05 (hen: "louder, as proper notification"): the same tone,
raised cleanly to a -1 dBFS peak (about -20 dBFS RMS), with no limiter (a limited one clipped, hen); the file's name stays, so every channel plays
the new one. A channel's sound can't change once made, so each kind has a channel of its own for it:

| Notification | Channel with Talk's sound | Follows Settings › Notifications › Notification sound |
| --- | --- | --- |
| Messages | `messages_chime` | yes: Phone's sound posts on `messages` |
| Urgent messages | `messages_urgent_chime` (`messages_urgent_dnd_chime`) | no, always Talk's |
| Missed push, Pushed to you | `talk_chime` | yes: Phone's sound posts on `talk` |
| Missed call | `calls_missed_chime` | yes: Phone's sound posts on `calls_missed` |
| App updates | `app_updates_chime` | no, always Talk's |

**A busy chat beeps once** (2026-12-15, hen: "message in groups shouldn't beep on every message, first message make
a beep, and silent until 5 minutes of group idle"; one-to-one chats too since 2026-12-16, hen: "i want that to one on
one chat also"; since 2026-12-18, hen: "the idea is to prevent many beeps until i take role in the chat", "until i
reply or 1 minute of no messages"; `ChatBeeps`): a chat's message beeps when the message before it in that chat is
mine (I replied), or came a minute or more before it, or there is none. Otherwise, while others write within a minute
of each other and I don't answer, it comes silently: the notification is updated, listed and counted, without sound or vibration, and the quick-reply window,
when it takes the message, plays no sound either. Urgent and quiet messages keep their own rules. A message its writer
sent with **Sound for the next message** (the chat's options drawer, conversation.md; `TextMessage.sound`) beeps even in
a busy chat. Pushes don't count (2026-12-16, hen: "push voice shouldn't trigger the silent mode"): a push and the
words written out from it neither start nor extend the minute (`ChatBeeps.counts`); a recorded voice message does.

The channel names the sound by name (`android.resource://<package>/raw/message_tone`), never by resource number:
numbers change between builds and a channel's sound can't, so the earlier channels (numbered) came to point at other
resources. Each channel above takes over importance, vibration, badge and lock-screen visibility from its earlier
one, which is then deleted: `messages_tone` (or `messages_calm`, `messages_soft`), `messages_urgent`,
`messages_urgent_dnd`, `talk_tone`, `calls_missed_tone`, `app_updates_tone` and `app_updates`. Where there was no
earlier one, missed pushes and missed calls take them from `talk` and `calls_missed`, which stay for Phone's sound.
The talk session's ongoing call notification is silent: the user started it. Quiet messages, ringing
and the Talk playing channels are as before.

## Requests for my originals

Someone asked for originals of mine that wait (2026-12-06, hen; `Notifications.originalsAsked`), one notification per
chat, replaced as requests come and go: "Dana asked for an original" (or "for 3 originals"), "280 MB · It goes up when
your phone is on Wi-Fi or charging" ("and charging" with that choice; "Your phone is saving battery. It goes up when it
charges"), quietly (the quiet channel) with Send now (any network) and Don't send. With
Settings › Storage › When someone asks for an original › Ask me each time it is on the messages channel and asks:
"280 MB · Send it?" with On Wi-Fi + charging, Send now and Don't send. It goes once they are sent, cancelled or answered.

## App updates

When the server pushes `app_update` and its release is newer than the app (release builds only): with Install updates
automatically (the default) the update installs by itself when nothing is going on, and this notification shows only
when Android wants the user to confirm (a tap opens Android's screen) or Install unknown apps is off. Otherwise, once
per version, "Talk 1.3.0 is available", "Tap to update.", on the App updates channel (Talk's sound); a
tap opens the app and starts the update ([design.md](../design.md), "App updates"). A test build of a branch always
gets this notification instead of updating by itself. While it still shows, a newer version only changes its words.

The Play build (from Google Play) says the same, "Talk 1.5.0 is available", "Tap to update.", on every `app_update`
push whose release is newer than the app, whether or not Play shows the build yet; the tap opens Play's update dialog
(one tap, and Play downloads in the background) or, while Play doesn't show it yet, Talk's page in the Play Store with
its Update. Once downloaded it installs by itself, after a call or talk that is going on; only when Play fails to
install it off screen, "Talk 1.5.0 is ready to install", "Tap to restart Talk and finish the update."

## Sending (2026-12-06, hen: "i want to be able to push send before everything uploaded and forget about it")

While my pictures and videos are being made ready and uploaded after Send, an ongoing notification on the Sending
channel (low importance, no sound) keeps the app running so leaving it doesn't stop them (`MediaSendService`, a
dataSync foreground service, started from Send): "Sending to Dana", "Preparing the video · 40%" while a clip is made,
then "Uploading · 60%", with a bar and **Stop**. Stop stops them: the messages turn failed (red time) and a tap on one
sends it again, going on from what is already on the server and making any clip that was cut off. Tapping the
notification opens the chat. Android shows it only after about 10 seconds, so a quick send never shows one. It goes
when the last message has gone.

## Saving battery (2026-12-22, hen)

`SaverNotices.kt`: no notification as this phone begins to save its battery (hen, the same day: "there should not be battery
saving notification, it is annoying"; there was a silent one), only home's card. "Sharon connected your phone" on the messages' channel, a heads-up with **Disconnect**, gone when she leaves
the chat ([contacts.md](contacts.md), "Saving battery").

## Talk (background)

Three channels, so each can be tuned or hidden on its own in Android's settings:

- **Talk is ready** (least important, silent, no badge): "Talk is ready", "Talk from others plays out loud. Not
  connected: no battery used.", **Stop** (until the next app open). It only keeps the service that lets woken bursts
  play loud; hiding the channel keeps the service working.
- **Talk playing** (high importance, no sound of its own: the burst is the sound): while a woken burst plays, the
  sender (and the group), "Talking… 0:04", "Hold your headset button to reply", with **Talk back**, **Stop** (what plays
  and what waits) and **Mute <name> 1 h**: the same mute as Dismiss · 5 min, for an hour (refactor step 7, one mute
  with a duration, `MuteLength`; talk.md, "Dismiss a push"): their plain pushes are saved as silent missed pushes,
  they are told, the countdown "<name> muted for 1 h" has Undo, the floating bar's Silence shows lit for the
  hour, and urgent pushes still come through. Before, it was an Android preference of its own the rest of the app
  didn't know. A tap opens that conversation's Talk screen. When it ends it goes at once, and the push stays as a
  **Heard push**.
- **Heard push** (2026-12-22, hen: "i want to be able to see notification like it was text, if i replied from the pill the
  notification dismissed"; it replaces 2026-11-25's "show notification only if i missed the stream"; shared
  `HeardPushes`, `HeardPushesTest`; `HeardNotices`): a push heard outside its chat stays in the shade as a text would, on
  the Messages channel but **silent** (its voice was the sound) and with no badge in the app (it was heard). One per
  chat, up to 7 lines: each push's words once they came, else "Talk · 0:06" or "Video · 0:06"; a hands-free push's
  renewals are one line. **Reply**, **Play** (the newest) and **Mark as read**; a tap opens the chat. It goes when I
  answer (Push from the pill or anywhere, once let go; a quick tap sends nothing and leaves it, a text from the floating chat, a typed reply), when the chat is opened or
  read, here or on another phone of mine, or with a swipe. None for a push heard with its chat or its floating chat
  open, or while I was talking there too (a call).
  While I film live, a push in the chat the film goes to leaves none (hen, 2026-12-28): the camera's screen showed who pushed ([film.md](film.md)).
- **Missed push** (the Talk channel, high importance, the chosen Notification sound): only for a push the user didn't hear: Notify only,
  muted for an hour, the phone couldn't play it, or it reached the phone too late to play (over 30 s old, the app
  not on screen). "Missed push from Sharon" ("Missed video push from Sharon", "… in Family" in a group), "Tap to open
  the chat"; a tap opens the chat, with **Play**, **Reply**, a typed reply and Mark as read. One per chat (the newest
  replaces it), and it goes when the chat is read, here or on another phone of the user.
  When this phone wrote the push out (nothing comes from the talker) (2026-11-30, hen), its words are the text instead of "Tap to open the
  chat"; words that come after the notification change it without a sound (design.md, "Pushes as text").
- **Pushed to you** (the Talk channel, the chosen Notification sound; 2026-11-30, hen): a push that reached the phone but couldn't sound,
  because Android muted it (Talk with no right to play from the background, after a restart, an update or the app
  closed; with the screen on such a push first plays late, by itself, in the call session, and this notice comes only
  if that is muted too): "testbot pushed to you" ("… in Family"; Hebrew "testbot דיבר", "דיבור מאת testbot" with no
  gender set), "Tap to play". A tap opens Talk and plays the push from its first word; Play, Reply, a typed reply and
  Mark as read as the missed push. The system sounds it, under Do Not Disturb's and the channel's own rules; a
  Notify only chat gets the plain missed push, as before. Its talker is told "Saved: phone asleep".
- **Talk back** (2026-11-22, hen: the Talk screen, not a voice message): opens that conversation's Talk screen, the
  big hold-to-talk button with the microphone already open; over the lock screen Android asks to unlock first.
- **Floating window** (the floating bar parts of this are **not shown since 2026-12-19**, "No floating bar" below; kept until deleted) (2026-11-24, hen picked "A, a small pill at the bottom"; voice "c, but remove the wave, make
  the green circle glow as the voice"). Settings › Notifications and sounds › Floating talk bar (was Settings › Talk › Reply bubble over other apps) (off by default; needs
  Android's "Display over other apps", asked for when it's turned on). While the phone is in use and unlocked and the
  app isn't on screen, someone talking shows two small floating pieces; the app beneath stays usable, and a touch
  outside closes nothing (only Close, or a swipe up on the top box).
  - **On the lock view** (2026-12-01, hen; talk.md, "Woken by a push") these same pieces are windows inside the app's
    own over the lock screen, where windows over other apps are hidden (`FloatingWindows.enterLock`): the bar fixed at
    the bottom with Dismiss in Chat's place and Hang up right of Push (as below), their voice pill at the top, no box of their video
    (it fills the screen behind).
  - **At the bottom**, right above the navigation bar or Android's gesture area (4 dp; "Above Android's gestures" below), one pill: Chat (34 dp) · Push-to-talk (46 dp) · Close
    (34 dp). Hold Push for voice push-to-talk and let go to send (a quick tap is nothing since 2026-11-29: talk.md); it glows while
    held. A camera-and-lock target shows above it while held: sliding up to it (72 dp, the chat's, from the shared `PushGesture` since 2026-11-30; it was 56 dp) sends the voice so far and
    switches to hands-free video (2026-11-24, hen: "sliding the button up open hands free video"; the camera opens as
    the finger starts to slide), and the button becomes a coral "■ Stop", no time (2026-11-29, hen: the pills at the top have it) (renewed at 55 s by my push's
    shared store, PushRuns, as the server ends a floor at 60 s; the bar's own renewal and tap timers went in refactor
    step 2, and the bar's presses, locks and Stop are events to it: a press through Talk is ready first, for the
    microphone's rights). No Voice | Video switch and no hands-free voice any more. The pill's rim is still (2026-12-01,
    hen: "dont change the border"; a ring round it pulsed with the voice before). A call ringing turns the pill into Answer (the push button, green) and Decline (Close, red).
    **One frame, one move** (2026-11-25, hen: "the bottom pill transition is juggling when morphing"): the pill is one
    frame that grows and shrinks about its centre in 300 ms with an ease, Chat at its left end and Close at its right
    gliding with it, and Stop widening out of the Push button's own circle; the same in Hebrew and English (each
    button is put by its left edge, `shapePill`). The timer's digits are all one width and Stop is as wide as its
    widest time, so the seconds don't nudge it. The room for the lock above the button is always there, unseen, so
    the window never changes size and the pill never moves when the lock shows; only the pill itself takes touches.
    **Push into Stop, one move** (2026-11-29, hen: "fix animations", from his recording: the held button's check
    snapped to the microphone, the targets vanished in one frame, and the button went dark for a moment as Stop
    cross-faded over it in the move's first third). The button keeps its check and its held glow at the lock; Stop
    comes in over it across the whole 300 ms while its shape grows out of the button's circle, the button whole under
    it until Stop is all there, so the red never thins on the way (and back the same way at Stop, the microphone
    showing through as Stop goes); the lock, the side target and its label fade out, and Chat's face back in, in
    the same 300 ms and curve (`shapePill`, `showLockHint`, `showMode`).
  - **A hands-free call at the top** (2026-12-09, hen: the floating window's top row draws the same pill or one-row
    card as the app's call at the top, calls.md "The call at the top"): while someone is hands-free in a chat of the
    bar or the row (one alone too), the call shows just under the status bar, centred, as the app draws it (the same
    `CallTop` from `CallCard`, `FloatingCall`): the pill of faces with one time and the handset on voice, the one-row
    card with a tile per camera (mine the camera's picture) and the time on a chip at its edge, push-only people as
    small round pills beside it. Its window holds only the call (growing at once for a change, shrinking once the
    300 ms move is done), so touches around it reach the app under it. A tap on a call opens full screen in the app,
    my run going on there; Back or the chevron there brings the floating window and the call back. While it shows,
    the row's own pills and boxes below stay away for every chat. A renewal's gap (nobody live a moment, up to 7 s on
    a slow emulator) keeps it 8 s (`CallHold`); a hang up takes it away at once. It follows the talk state itself (not the floating
    window's step, which reads the names first and could take seconds): someone going hands-free shows at once. On the lock view the row stays as below.
  - **Voice** (2026-11-24, hen, "B, a slim pill at the top"): a slim pill at the top centre, entering like the video
    box (from the top edge, resting just below the status bar): their face in a teal ring (still since 2026-12-01, hen:
    "dont change the border": one 2 dp width at full colour, whatever the voice does; it glowed with the voice before;
    no wave), "Sharon is talking" and the
    time. My own voice push the same with my face in a coral ring and one line, "You · 0:03". Both at once: two pills
    side by side; a pill beside a video box when one side is on video (top-aligned). A tap opens the chat, a swipe up
    puts it away. "The pill becomes the video": when voice turns into video (sliding up to hands-free video, or theirs),
    the pill itself grows into the box, one frame growing about its own centre with its top edge still, straight to
    the picture's known shape (300 ms), and back if video stops while the voice goes on. The bottom pill stays
    Chat · Push · Close (Stop while hands-free).
  - **Video pills** (2026-12-01, hen): one to one, a video is a grey pill (corners 28 dp) round its picture (inset 6 dp,
    22 dp corners, the same size) with its time under it: no name tag, no dot. A held push beside a hands-free video is its
    own pill and goes without moving it; both hands-free (video and voice, or two videos), one pill round both, the
    cells abutting, the one clock at its centre and a name under each of two pictures (`UnionShell`, `VideoPill`);
    one 300 ms move in and out. Not on the merged card at the top dock, whose videos are bare (below).
  - **Video**: a box at the top centre slides in from the very top edge of the screen and comes to rest just below
    the status bar (2026-11-24, hen: "enter from the edge of the screen and start just below the notification bar";
    250 ms; a swipe up sends it back out the same way): 23.6% of the screen high and as wide as
    the picture's own shape (no crop, no bars), rounded 18 dp with a thin teal outline, "Name · 0:04" inside its
    bottom-start corner. While I send video my camera shows the same way (coral outline, "● You · LIVE 0:03", one line),
    side by side with theirs when both are live. (From 2026-11-27 to 2026-12-01 a "⤢ Full screen" button under them
    opened the live talk full screen in the app, docs/screens/calls.md; hen: "remove the full screen button". Before
    that "You're both live · Make it a call" under them (a tap turns
    the talk room into the call, no ringing, and opens the chat with it; without a room to turn, a short word).) Drag moves it; a swipe up puts it away until their next burst; a tap opens the chat.
  - **The row's places and moves** (2026-11-25, hen: "every combined animation in one move"; his phone is in Hebrew,
    where items came in at the wrong side and moved in steps). The row's window is as wide as the screen and as tall
    as the tallest row, once: nothing that shows in it moves or resizes it, and only the items themselves take touches
    (the app beneath stays usable around them). Each side is one cell, a voice pill or a video box, put at a place
    counted in pixels from the screen's left edge (`LiveLayout`): alone it is centred on the screen; two are centred
    as a pair, 6 dp apart, theirs at the language's start side (the right in Hebrew) and mine at the other. The
    language picks only that order; nothing in the geometry is mirrored, and the row is centred on the screen wherever
    the system puts the window. Every change is one move of 300 ms with an ease for everything at once
    (`LiveMotion`; [style.md](style.md), "Motion"): a new item drops in from above the screen's top edge straight into
    its own place while the other glides aside; one that ends goes back up through the top edge while the other glides
    to the centre; a pill growing into a box keeps its centre and its top. A change in the middle of a move starts
    from wherever everything is. The system's animation speed counts (Remove animations: at once). When the last
    side ends, its item goes up at once (2026-11-25, hen: "stop transmitting, slide up immediately and then close the
    camera") with its last picture still in it, never black; only the emptied window waits a moment before it goes.
    My box keeps my face until my camera's picture really comes through the room, as theirs keeps their face until
    their first picture; mine stays a box from the lock to Stop, through a hands-free renewal. The both-live chip
    shows only while both items show.
    **Never over the app's own tab bar** (2026-12-01, hen): while the app is in front on a home page, the videos rest 8 dp
    above its Talk / Chats / Calls bar instead of at the screen's bottom (`FloatScreen.appBarTop`, the bar's measured top
    reported by `HomeApp` through `AppBottomBar`, and cleared when the page or the app goes; the rule is `FloatDock.videosAt`).
    **The window around them, and one clock for it** (2026-11-29, hen: "read the video from my phone, fix the
    animations"). Since 2026-11-27 the window is cut down to the items at rest (Android drops a touch that reaches
    another app through an overlay's frame), growing for a move and shrinking after it. Android slid the window
    itself each time its place changed (its own "move animation") while the items in it were already shifted for the
    new frame: in the recording a pill drifted in from the side, jumped 41 px as it settled and again as it left,
    and was cut along a straight line under the status bar, or lower, by the window's edge still on its way. That
    animation is off for this window (`setCanPlayMoveAnimation(false)`, as in the floating chat), and with it off
    Android puts a resized window in its new place together with the first picture drawn for it, so a change of the
    frame is never seen. The window's frame reaches up to the screen's very top edge during a move, wherever the
    videos rest (`cropTop`, `topAbove`), so what comes in or goes out through the top is cut by the screen's edge
    only, over the status bar. Where the window sits is read once, at its first layout (`topOrigin`; asked each time,
    its place lagged behind what had just been asked of it). When the videos' resting place changes with a move
    (beside the bar, at the bottom), the window glides there on the items' own curve, length and frames
    (`LiveGlide`, begun with the move: one move; it had its own 250 ms and curve); with nothing in the row yet it is
    there first, so what comes in drops straight into its place. A box's tag keeps under the frame's top edge while a pill
    grows into the box or the box shrinks back (the frame's edge had cut it off first).
    (2026-12-09, call refactor step 7: the hands-free fill, the joined pill and its timer below are gone from this row;
    the call pill draws hands-free, calls.md.)
    **Option A** (2026-11-29, hen): the pills as in the chat (conversation.md, "The pill, option A"): grey of their own
    (#24272B, #ECEAEF light), no coloured outline, the face's thin ring in that person's colour, a hands-free timer under
    the face (the pill growing down for it, the face staying at the pill's top), the joined pill's one timer from the
    first hands-free start. **Hands-free was part of the move** (before "A"; 2026-11-29, hen picked "B": no handset; briefly the handset came back, then
    hen: "keep the fill color circle, without handsfree icon"): locked hands-free, the face's ring fills into a disc of
    its colour under the face exactly as far as the row's move has it (`LiveRect.mark`, moved by `LiveMotion` like
    the frame), the pill keeping its width. A pill sent away keeps what it had: at Stop it goes up as it looked, filled
    and all. The pills are the chat's exactly (docs/screens/conversation.md, "Live in the chat"):
    the same sizes in dp, the page's raised colour in the theme, each ring and outline in its person's chat bubble
    colour (`PillRings`, worked out when the chat, the person, the settings or the theme change), and the joined
    pill's clock under the faces. A face whose person can't hear me has that same ring in still grey dashes, no glow
    (2026-11-30, hen; `ChatLive.ringOf`, read on each tick: `GlowRing.cantHear`; conversation.md, "Dashed grey while
    they can't hear me").
  - **Silence** (2026-12-01, hen: "on the recording button, it looks now as silent, tap it again to unsilent, add
    silent button near the record button so i can silent even when he didn't send audio"; it replaced the Mute toggle
    that showed only while they held Push): a round 48 dp button **right beside Push on its left, always** (above it, upright),
    a crossed-out bell, grey. It is the bar's chat's **5-minute mute** ("Dismiss a push",
    talk.md: urgent still comes through, what they push is saved as voice messages from its first word, they are told
    when "Tell people when I mute them" applies), whether or not anyone is live. It only stops me hearing that chat: it
    ends no call, leaves no room (Hang up is the other button) and leaves my own sending alone. **While it is on** it is
    lit teal and **Push is silenced**: grey with a crossed microphone, no ring. A tap on either turns it off at once, as
    the countdown's Undo (`TalkDismiss.undo`); that touch on Push sends nothing, however long it is held. It shows the
    same however the chat was muted (the notification's Dismiss or Mute 1 h, a volume key, the lock view's Dismiss), for
    as long as that lasts. Not on the lock view (its Dismiss is this mute). Only colours change (the bar's own move).
    The chat's screen, the Talk tab and the floating chat have the same button beside their Push (conversation.md). The
    rule is shared (`BarButtons.Silence`, `pushSilenced`, `press`; tested).
  - **Two or more chats talking to me** (2026-11-29, hen, option 2): the bar shows a face for each, in the order
    they started, where the chat button is (each in a ring of its bubble colour), a light capsule (#3A3940) behind
    the chosen one and the others dimmed to 0.7. Push and Silence are the chosen chat's (Hang up is for every live chat). The chosen one is the
    latest to START, until a face is tapped (a run of hands-free renewals is one start, kept through their moment's gap:
    2026-11-29, the S25's capsule had switched by itself every few seconds, each renewal taken for a new start;
    `TalkTarget`, tested), and the faces keep their places in that order; a tap sticks while two or more are live, and while I talk to one it stays
    (the floating window's shared store keeps it since refactor step 3: `FloatingStore`, its `TalkTarget` remembering,
    `LiveView.pick` deciding, `FloatingView.bar` read by the bar; `FloatingViewTest`). A tap on the chosen face opens its chat. The capsule slides to the tapped face, faces come
    and go and the bar's length changes in one 300 ms move together with anything else changing (Hang up coming or going):
    one animator (`morphPill`), the window sized once for the move to the longer of before and after and fitted to the
    bar when it ends (it had been refitted on every frame, and the faces ran on a second animator that kept starting
    over: 640 ms of sliding in the S25's recording). Upright on a side, the faces stack
    above Push. The row at the top shows every live chat: the chosen chat's pills as
    always (joined when both of us are hands-free), and each other chat talking to me as its own voice pill after them,
    in its own bubble colour, at 85% (`otherChatsLive`), coming and going in the row's one move. The chosen chat is
    never one of them (`OtherChatPills`, shared), and they keep a steady order.
    Only chats the floating view's row holds come as such a pill, and never a chat the call draws (2026-12-14, hen's
    S25: "why i see the old face in addition to the call pill": as the phone was unlocked in a hands-free call, the
    call's window closed with the app in front and no bar, and the row took the call's own chat for "another chat": her
    face in an old round pill at the top centre, over the app's call pill, and still there over other apps). A top
    row left with nothing floating goes at the next step.
  - **What I hear is always seen** (2026-12-01, hen: "when leaving app, i don't see the floating layout, i still hear
    him"): a chat floats while someone is talking to me there **or their live push still plays here** after they
    stopped talking (played from behind: `HangUps.liveToMe`), with their pill in the row. And a view that couldn't be
    drawn (the screen off or locked) is drawn on the next step, and at once when the screen
    comes on or is unlocked, though nothing else changed (before, the bar waited for the talk state to change). A push
    that woke the screen (`TalkPlaying.quiet`) no longer keeps the window away by itself (2026-12-14, hen: "why i don't
    see the call pill": it stayed on while they were heard, so a hands-free call whose renewal woke the screen had no
    bar and no call pill over other apps until it ended); the call's window follows the same rule as the bar (`allowed`). A bar
    swiped away stays away as before (until their next push).
  - **One Hang up** (2026-12-01, hen: `mockups/hang-up-redesign`, look B and menu E; it replaced the same day's button
    per live chat in its bubble colour, and 2026-11-30's one End call): right after Push (under it, upright), one round
    48 dp button while **any chat is live to me** (someone else there in a hands-free call or just holding Push), the
    bar's chat or another. It is Silence's grey disc with the flat handset of every phone's end call in a soft red
    (#E2686A); no bubble colour, no names on the bar. **One chat:** a tap ends the call with it at once (talk.md, "End
    call": its room left, my hands-free there stopped, they see I hung up, nobody muted). **Several** (several chats
    streaming to me at once): the button carries their number in a small red badge on its right corner (its size stays;
    only the badge fades in and out), and a tap opens the **menu**: a card with a row per chat (their face, or the
    name's first letter, on a circle in that chat's bubble colour, then the name) and **Hang up all** at the bottom. A
    tap on a row ends that call at once and the row folds away; the menu stays for the rest, even one, and closes when
    none is left. A tap on the button again, or anywhere else, closes it (that touch goes on to what it is on). It opens
    on the screen's inside of the bar: above it at the bottom, under it at the top, beside it on a side edge, level with
    Hang up. It is a window of its own (`FloatingHangMenu`, the chat's card `HangUpMenu`), so the bar's window stays as
    small as the bar; it closes when the bar is lifted, folds, or the screen goes off. Hang up comes and goes, and the
    badge fades, in the bar's one 300 ms move (`morphPill`). My own hands-free with nobody else live there has no Hang
    up (Stop sending ends it); a room that is a call, or ringing, has the call's own buttons; a muted chat isn't on it
    (its urgent push is). A call goes off it as my tap lands, though their side still has to hear of it. The list is
    shared (`HangUps`, tested: in the order they came, a chat last heard hands-free kept through a renewal's gap
    (`LiveRun.GAP_MS`), a held push gone as they let go), and so is what a tap does (`HangUpButton`, tested); the
    chat's screen draws the same.
  - **Push stays where it is** (2026-12-01, hen: Silence on the left of Push, Hang up on the right, Push in the middle):
    the bar is Chat (or the faces) · Silence · Push · Hang up, upright the same top to bottom. At the top and bottom
    the bar at rest (Chat, Silence, Push) is centred on the screen, and Push keeps that place as the bar grows around
    it: Hang up coming or going never moves Push (2026-12-02, hen: "why i can't center the bar at top?", "its a bug":
    Push itself had been put at the screen's middle, the rest of the bar hanging left of it). Only a bar that wouldn't fit the screen there moves over. On a side edge Push stays at the
    height the bar was put (`BarAnchor`, tested; the window holds one size for a move and the row is placed in it).
    Push's side target (hands-free, Urgent) and Mute's camera off take Silence's place, right beside Push, while they
    show; Silence steps aside for them.
  - **Stop sending and Mute** (2026-11-30, hen: "the red button is alarming"): in every dock, while I send hands-free,
    Push's place is a calm grey round button (`BarButtons.STOP_GREY`, #3A3940) with a crossed microphone: a tap stops
    my sending, and Silence and Hang up stay beside it. The rule is shared (`ChatLive.bar`, `BarButtons`:
    `pushShown`, `stopSendingShown`, `silence`). Each Hang up goes through `Talk.endCall` alone, the same call as Full
    screen's Hang up, which lets my push go itself; when it is the bar's own chat, the bar only puts its own press away
    (2026-11-30, refactor step 0: the bar's own let-go through the service had raced it).
  - **Mute's slide** (2026-12-01, hen; "Mute" is the grey Stop sending button here, not Silence): while I send
    hands-free, hold Stop sending and slide to switch the camera, sending on (design.md, "Mute's slide"). On voice, the
    camera shows at the lock's place (above Push at the bottom; toward the screen's inside in other docks; on the top
    and bottom cards where the lock is); on video, a crossed camera takes Chat's place with "Camera off" (left of Stop
    sending; above it on a bar standing upright), on the other side from Hang up, which stays where it is. They
    fill faintly as the thumb nears, turn full and swell only while on them, and switch only on release there: my pill
    grows into the box, or the box goes back into my face in the pill, in the row's one move. A tap still stops. While
    the slide offers something, a drag from Stop sending neither lifts nor swipes the bar. Without the camera allowed,
    the chat opens where Android asks, my hands-free going on (on the lock view the slide up does nothing then, as
    Push's: Android can't ask over the lock screen; its camera off covers Dismiss in Chat's place). View ids
    `float_camera_on`, `float_camera_off`.
  - **Docked at the top, the merged card** (hen 2026-12-02/03, over six rounds of mocks; shared layout `MergedCard`,
    `MergedCardTest`; drawn by `FloatingMerged`): one card centred on the screen's middle line, 8 dp under the status
    bar, with one row of Silence (40 dp, 50 dp left of the middle), **her face, which is Push** (48 dp in the middle,
    54 while held) and Hang up (40 dp, 50 dp right). The same in Hebrew and English, and the row never moves sideways.
    Quiet, it is a 160 by 64 dp capsule. No Chat button, Stop button, divider or faces of several chats (the chosen
    chat's face is on the card), and no voice pill of the bar's chat; other chats' pills rest 8 dp under the card.
    - **Her face's one circle** (`FaceCircle`): grey dashes while we aren't both in the room; none while we are; her
      bubble colour while she talks (glowing with her voice while she holds Push, steady hands-free); grey dashes and the
      face in grey while she can't hear me; red while my push is urgent. Silenced, her face is dimmed and Silence lit
      teal.
    - **Silence and Hang up never move sideways.** Hang up is always in its place: faint and deaf to touch unless she is
      hands-free (or two or more chats are live to me: it is their menu).
    - **Her hands-free side doesn't close between her pushes** (`HerHold`, `MergedTopTest`): her hands-free or video
      side stays while the chat's call goes on, at most the call's own grace (5 s), so a renewal never moves Hang up
      under a tap; a held push that just ended stays as long as its pill would.
    - **Touches**: hold her face to talk, with Push's slides: the hands-free target takes Silence's place while held
      (the urgent bell when she can't hear), the video lock hangs under her face; they light where they are drawn, 50 dp
      to the side and 52 dp down (`PushOffer.MERGED_TOP`). A tap opens or closes the chat in the card; while I send
      hands-free a tap stops it.
    - **My rim**: while my audio really goes out the card's edge is my bubble colour (2.5 dp, a soft glow).
    - **The timer**: one white clock in a dark pill above her face, while she, I or both are hands-free (hers, mine or
      the call's one time); a held push has none. With only voice it has its own line, and the row steps down 26 dp.
    - **Videos are the top of the card**: each 138 by 184 dp, 8 dp under the card's top, one centred, two side by side
      8 dp apart, hers on the left and mine on the right, the card widened to 300; the row 6 dp under them, the timer
      over their bottom edge (between the two). A video grows out of her face's 48 dp circle to its rectangle (corners
      16 dp) and shrinks back. It opens once there is a picture to show, the side being as hands-free voice until then.
      Her face until her first picture and her last picture frozen are as everywhere; mine is the camera mirrored. No
      video pill, name, face on its corner or clock under it. A tap on a video opens Full screen (docs/screens/calls.md).
      They are drawn in the row's window, put where the card is and above it, taking touches only on the videos
      (`FloatingRow.placeCardVideos`, `cardWindow`).
    - **The chat is inside the card** ("The chat inside the merged card", below).
    - **Motion**: every change is one 300 ms move of all parts, each in a straight line; the windows are sized once for
      the move and centred on the screen's middle.
    - A group's videos stay in the group's row. A ringing call and the lock view keep the bar.
    - Logcat (`TalkBubble`): `merged her=… me=… circle=… timer=… sending=… chat=open|closed videos=…`. View ids:
      `float_push` (her face), `float_mute`, `merged_hang`, `merged_handle`, `merged_timer`; in the chat `quick-messages`,
      `quick-bubble-<id>`, `quick-handle`, `chat-input`, `chat-send`.
  - **Docked at the bottom, one card only with the pills there** (2026-12-01, hen; `FloatDock.card`): the bar is one card
    that grows upward when the live pill is docked at the bottom too (the videos' place at the bottom); otherwise it
    is unchanged (the pills' own place, the lock above Push). The buttons are always the lowest level, so Push never
    moves and stays right above the gesture area. From the top: idle, the buttons only; holding, the hold level (68 dp:
    my face over the side target, the lock over Push, 72 dp above its centre), then the buttons; hands-free locked, or
    they're live, the pills, then the buttons; holding while they're live, the pills, the hold level, then the buttons
    (`BarCard.stack`). The lock is then in the bar's own view and its room beside the bar stays out of the window.
  - **Folded, only the handle** (2026-11-29, hen: "when the call ended, the bar went half way out"): a fold leaves
    20 dp of the bar (24 dp on the sides) showing, counted from the screen's own edge (`FloatDock.foldReach`); the
    system bar's height had been added to it, so over a gesture bar half the bar's body showed. Only over a system bar
    taller than that (three buttons) the handle shows 8 dp above it. **At the top only the handle** (2026-11-30, hen:
    folded at the top, about 160 px of the bar showed over the status bar, the handle kept 8 dp below it, and a tap
    there reached the status bar, not the bar): the bar goes up until its 20 dp handle hangs just below the status bar,
    and its window is cut at the status bar's lower edge while it folds, is folded and unfolds (`FloatDock.hidesUnderInset`,
    `underInset`), so nothing of it is drawn over the status bar and all that shows takes the tap that unfolds it (20 dp
    further down too). The other docks fold as before. Its content folds with it as it is (it had faded,
    leaving an empty half bar). Every way out (Close, swiped or flung away, nothing left live) slides it all the way
    off in one move that nothing stops half way (`slideOff`), and the window goes.
  - **One pose, one move** (2026-11-30, refactor step 5): the bar is in one pose at a time (`BarPose`, shared, with
    `BarPoseTest`: shown, folded, away, or following a finger's swipe), and one animator moves its place from one
    pose to the next (`FloatingWindows.glide`): arriving, folding and unfolding, settling back after a swipe, gliding
    into a new edge, going away, fading into the chat. A new move takes over from wherever the last one is; nothing
    moves a bar on its way away.
  - **A hands-free call ending keeps the bar** (2026-11-29, hen: "if there was a hands-free call and it ended, keep the
    bar on"): my Stop, their stop or Hang up morph the bar back to its idle state (the chat's face and Push, and the
    Silence lit while the chat is muted) in one move, ready to push again.
  - **Swiped away, it goes** (2026-11-29, hen: "when swiping down the floating bar it gets stuck half out of the
    screen, it shouldn't, it should go away"): let go after a swipe toward its edge, a fling (its speed over the
    swipe's last 100 ms, not only the last two touches, which a finger slowing as it lifts kept under the fling's) or a
    push most of the way out (two thirds of its depth) sends it all the way past the screen's edge in one 200 ms move,
    on the pose's one animator, which nothing else takes over while the bar is away, and the window goes; a slower push past a third folds it
    into its edge as before (`FloatDock.drop`, `swipeSpeed`).
  - **Who talks to me comes over** (2026-11-29, hen: "when both are hands-free in the chat and I exit the app to the
    home screen, I see only me in the floating pill"; "also when she sends voice without hands-free"): leaving the chat
    or the app while anyone talks to me there (held or hands-free, whether I talk too), their pill comes over to the
    floating window, joined with mine when both are hands-free, for as long as they talk. Who that is comes from
    everyone talking in the chat (the live view's `ChatLive.them`), not the chat's newest talker, which was mine once my
    push had been renewed after theirs. My other phone pushing is someone talking to me too, its own pill; but the
    one-to-one row shows them rather than it while both talk (P10). Who can't hear me (Push's side target, the bell)
    is the chat's own rule (`ChatLive.cantHear`: what they told of my push, else what their phone says as shown).
  - **The bar's window is the bar** (2026-11-29): its ends keep 8 dp for the shadow at rest and 24 dp only while the
    side target's label shows (`fitBar`, `hintsOn`), so taps just beside the bar reach the app beneath (InputDispatcher
    had said "partially obscured by Talk pill"). The bottom dock's padding down to the screen's edge stays: the bar
    comes in, folds and leaves through the very bottom edge, which a shorter window would cut.
    `adb shell setprop log.tag.TalkBubble VERBOSE` logs each frame of a move.
- **Where it rests, folding, and the videos' own place** (2026-11-27, hen: "drag the floating bar ... along the
  edges", "auto hide in a smart way", "make the videos stay at the top in original position, not attached to the bar
  unless they are at the same place; make the video also to be dragged"; mocks in the project's
  `mockups/floating-bar/`). Geometry in `FloatDock` (sharedLogic `talk/live/FloatDock.kt`, with `FloatDockTest` and `BarDropTest`), plain screen
  pixels, nothing mirrored in Hebrew.
  - **What shows is the shared FloatingView** (2026-11-30, refactor step 3): `FloatingStore.update(liveView, front)`
    (sharedLogic, `FloatingViewTest`) says what the floating window shows, and `FloatingWindows.follow` draws it on every
    change of the talk state, the front (`MessagingState.front`: the app in front, the chat each surface shows) or the
    pictures arriving. Nobody calls the window by hand any more (`show`, `burstEnded`, `liveRow`, `takeOver`,
    `handBack`, `backFromFull`, `chatOpened`, `leftApp`, `leftChat`, `cameToFront`, `windowClosed` are gone), and
    nothing waits for "the next screen to say what it shows" (the 300 and 400 ms sleeps went).
  - **My hands-free run going on from the floating chat** (2026-11-30: opening the full chat from the floating chat
    stopped it): the floating chat is part of the floating window, so closing it or opening it into the app's chat never
    ends my hands-free run (`HandsFreeLeave`, shared; `ConversationActions.floatingChat`). The bar's Chat hands my
    press to the chat and lets a held press go if no chat has taken it after 5 s (`PENDING_BACK_MS`); the floating chat
    showing it counts as taken, and a hands-free run is never let go by that wait: it goes on, drawn in the floating
    window again until a chat shows it (a slow emulator took 6 s to open the chat and stopped it).
  - **Leaving a live chat in the app** keeps them floating: leaving a chat (Back to the list, another page) while
    someone is pushing voice or video in it shows the floating window for them, as leaving the app does, in the same
    step (the chat isn't on screen any more). Opening that chat again takes it away; the app coming to the front keeps
    it while someone is live in a chat that isn't the one on screen, and puts away what only stayed for a reply.
    **A hands-free call between two pushes is still live** (2026-11-30, hen: back in the chat their run was handed to it,
    and going home while they were still hands-free showed no bar): a call's renewals leave a moment with no push live
    between them; leaving the chat (or the app) in that moment showed nothing, as nothing was live and nothing had shown
    to stay for a reply, the chat having been open. A chat with a hands-free call on (`TalkUiState.callSince`, kept
    through a renewal's grace, but not past my Stop or a Hang up: leaving right after one shows no bar, 2026-12-01) off screen has its bar through those gaps, and a call swiped away stays away through them
    rather than coming back at the first gap (`FloatingStore`; `FloatingViewTest`).
  - **Nothing over an open chat** (2026-11-30, hen: with hands-free in one chat and another chat open, the bar sat over
    its Talk button and took its touches): while a chat's screen (or full screen, or the Talk tab: hen's "A") is in
    front, the floating window shows nothing, for any chat; the open chat's live row shows the other chats as small
    pills instead (conversation.md, "The other chats' pills"; on the Talk tab, the rows: quick-talk.md). Back on the chat list (or another tab), the bar comes back for them. While a
    hands-free call is on anywhere, nothing floats over any screen of the app (2026-12-09): the call at the top of its
    screens draws it (calls.md, "The call at the top"); the floating window comes back when the app goes to the back.
    Hands-free, the bar's Push is the teal live microphone (`float_stop`; a tap stops my sending).
  - **The bar stays for a reply** after a push or a hands-free call ended off screen (`FloatingView.barStays`), until it
    is swiped away or closed, its chat comes on screen, a chat screen opens, or the app comes to the front with nothing
    live elsewhere. Swiped away, nothing of its chats shows until their next push or until its chat is opened in the app.
  - **They ended the call** (2026-12-01, hen: no words): if my push there was live, the top row shows the call-ended
    pill for 2 s or until it is tapped, as the chat does (talk.md, "The call-ended pill"; `FloatingView.ended`); the
    bar stays for a reply. No toast.
  - **Hands-free goes on** (2026-11-27, hen: "when I'm transmitting hands-free from the chat screen and exit to the
    home screen it should keep transmitting with the floating layout"): leaving the app, or the chat, while my push
    there is hands-free (voice, video or urgent), the floating window takes that same press over as it is, locked as
    if slid to hands-free in it (Stop; refactor step 2: the run is the shared store's, PushRuns, which renews it at
    55 s; the bar only draws it as the floating view shows my run there, and follows the store, `followRun`). The microphone and camera
    go on in the background because the store asked for them at the lock, still on screen (`TalkHost.keepMic`, Talk
    is ready's types). Nothing is pressed anew and the camera never closes (2026-11-27, hen: "the video should stay
    as a floating window ... without remounting the camera view"): a screen letting go of the camera closes it only
    1.5 s later, and not while my video burst goes on (`Messaging.COOL_AFTER_MS`). When the floating
    window can't show (setting off, no permission, the screen off or locked) leaving the app changes nothing (it goes
    on as before) and leaving the chat ends it.
    My box or pill is in the floating row from the moment the chat lets go, so it stays through the gap, and the new
    press waits for the chat's last one to let go of its floor first (each talker has one floor per chat: asked
    sooner, the server answered BUSY with my own floor and the bar said "Waiting for testbot…"; 2026-11-27).
  - **Stays put** (2026-11-27, hen: "when moving out to home screen the videos or voices should stay put, not exit
    and enter"): for 1.5 s after its chat left the app's screen (a drawing matter keyed by the chat, `FloatingRow.inPlace`:
    the window sees the chat leave the front; no call says so), what comes into the top row is
    simply there in its place instead of dropping in from the screen's top edge (`LiveMotion.target`'s `inPlace`); an
    item the chat's row showed glides from where it was there to its floating place, never leaving the screen
    (`LiveHandoff.chat`, kept by the chat's `LiveStage`; 2026-11-27, hen).
  - **Back in the chat** (2026-11-27, hen: "if I have the floating layout and I enter the same user's chat screen,
    the floating layout should close"; "the video should move to the in-chat position, at the moment I see two
    camera videos"): that chat coming on screen (opened, or the app back in front on it) closes the floating window
    at once (the floating view has nothing for it); its items are handed to the chat's row from where they were
    (`LiveHandoff.floating`), and my hands-free run goes on in the chat as it is (it is the store's: nothing is handed).
  - **Out of the floating chat's way** (2026-11-27, hen: "when using the floating chat, don't show the bar"): while the
    floating chat (`QuickReplyWindow`) is open the bar is out of sight and takes no touches (`FloatingWindows.sheetOpen`);
    it comes back as it closes. The chat has its own Push.
  - **Touches around it reach the screen** (2026-11-27, hen: "on floating layout I can't touch anywhere the same
    height on the screen"): Android drops a touch that reaches another app through an overlay window's frame, even
    outside the part that takes touches, so the videos' window is cut down to its items with room for their shadows
    (`FloatingRow.cropTop`): it only grows while they move and shrinks to them once they rest.
  - **Above Android's gestures** (2026-11-27, hen: "when floating layout on bottom it is hard to drag it or to close
    it"): at the bottom the bar rests above the navigation bar and Android's own home and back swipe area together
    (`navGestureInsets`, `mandatorySystemGestures`), since a touch starting there goes to the system. The rule is
    shared (`FloatDock.bottomInset`, `bottomRoom`, `bottomEdge`: the taller of the two, then the bar
    `BOTTOM_GAP_DP`, 4 dp, above it; `FloatDockTest.aBottomBarRestsRightAboveTheGestureArea`). **Right above it**
    (2026-11-30, hen on the S25: "make the button right above the gesture area, i think its too far"): the gap was
    24 dp, the old room above a navigation bar, kept on top of the taller gesture area; it is 4 dp now and nothing
    else is under the bar. On the S25 (gesture area 90 px, 2.8125 px to the dp) the bar's bottom edge is 11 px above
    the gesture area (it was 67 px) and Push's lower edge, 8 dp inside the bar, 34 px above it (it was 107 px: the
    48 dp Push sat 14 dp inside the bar). The bar's own window checks it again with the insets it
    gets (2026-11-30, hen on the S25, gesture navigation: touches on Push's lower part went to the home swipe; its
    navigation bar is 42 px, the gesture area 90 px): when they say the area is taller than the bar was made for, it
    goes up above it ("bottom inset … the bar goes up" in the log; "bottom: navigation bar …, gesture area …" when it
    is made). Android doesn't let an app exclude the bottom gesture area, so going up is the only way.
  - **Push the size of Mute** (2026-11-30, hen on the S25: "the mute button is ok size. the push button is much
    smaller, fix it, the push button should be the size as the mute button, across all app"): Mute is the grey
    crossed microphone in Push's place while I send hands-free (Stop sending), 60 dp, and Push is exactly that
    everywhere it shows: here, in the chat, on the Talk tab, in the floating chat and on iOS. One shared size,
    `PushRing.SIZE_DP`, which Push, its ring and Mute all read (`FloatingLook.PUSH_DP` on the bar), so they can't
    drift apart; Hang up, Silence, Chat and the faces stay 48 dp. Out of the chat's room the grey dashed ring
    is those 60 dp and the red sits inside it, 50 dp (the ring's 2 dp and a 3 dp gap each side); joining the room
    grows the red over the ring in the ring's one 300 ms move until it is the whole 60 dp, leaving shrinks it back
    (`PushRing.red`, `redShare`; `LiveViewTest`). It never grows past Mute's size but with my voice while I talk: that
    pulse (up to 15%) stays, inside the bar's 76 dp. (Earlier that day "the same size as the mute button" was read as
    the 48 dp toggle: the red was 48 dp, and 38 dp in the ring.)
  - **Push holds its chat's room** (2026-11-30, hen on the S25, a grey ring on the bar seconds after his hands-free
    there: "why the grey circle, im in the room"): the phone had left the room 0.4 s after his Stop, as it does when
    the app goes to the back, and then closed its connection, so the ring was right and his next press was refused.
    While the bar's Push shows for a chat, the phone now stays in that chat's room with the microphone ready and the
    connection open, as while the chat is on screen: a press goes out at once and the ring is red. The ring is grey
    only when a press wouldn't go out at once: a chat muted here, one I hung up, Talk without the right to sound from
    the background, a call on, or the moment after the phone is unlocked (with the screen off or locked the bar lets
    go of the room, so a bar left there doesn't keep the phone in a room all night). The rule is shared (`RoomPlan`,
    `RoomInputs.pushShown`; talk.md, "The floating bar's Push holds its chat's room").
  - **The chat's face:** Chat's button is the other person's picture (else the chat name's first letter; a group's
    letter), 2026-11-27, hen: "replace the chat icon with the recipient avatar".
  - **Through their own edge** (2026-11-27, hen: "if the video is docked to any edge it should exit and enter from
    that edge"): videos resting at the bottom come in and go out through the bottom edge, ones dropped against a side
    partway down through that side, the rest through the top (`FloatingRow.awayEdge`).
  - **No grip** (2026-12-10, hen: "remove the gripper"; until then a handle on the bar's inside edge and an unseen
    18 dp strip past it moved the bar at the first move): nothing is drawn there and touches beside the open bar go to
    the app beneath. What is under a finger is the shared `BarSpot.at`: Push (its circle), a button ("···", Silence,
    Chat, Hang up), or the bar's empty part; the log says which (`touch down on the bar: PUSH / BUTTON / EMPTY`).
  - **Moving the bar: a long press, then drag** (2026-12-10, hen: "the bar drag to move should be on long press"):
    400 ms on anything but Push lifts it: its empty part, "···", the menu's background or a menu button (the button
    then gets a cancel, never its click); it grows a little with a haptic tick, and follows the finger. A plain drag no
    longer moves it (before, any drag past the touch slop from anywhere but Push lifted it, 2026-11-30); a swipe toward
    its edge still folds it or sends it away. Lifted and let go without moving, its window goes back to exactly where it
    was, no new window and no glide (`DropMove(cancelled)`; 2026-12-09, hen: a button pressed a little long moved the
    bar slightly). A long press on Push is Push's (talking). These touches are one shared rule, `BarTouch` (`BarTouchTest`; beside
    Push's `PushGesture`; docs/design.md, "One Push gesture").
    It moves while I talk hands-free too, Stop kept (hen: "when transmitting, I can't drag
    the bar"); not while Push is held or a call rings. Drag it, and the four places light up,
    dashed teal: the top, the bottom, and anywhere along the left or right edge (filled where it would go now). Let go
    and it glides from there into the nearest place (250 ms); it is kept for next time. On a side edge it stands
    upright, Chat above Push, and Stop is "■" over "0:42"; the lock (hands-free video) is then on the screen's inside
    of Push (slide toward the middle), the side target is Chat's place (slide up). At the top the lock is below Push,
    on the card's lower level; at the bottom with the pills there, on its hold level. Lifting the bar closes its card.
  - **No folding when quiet** (2026-11-30, hen: "remove this auto hide feature"; it sat half hidden at the bottom):
    the bar no longer folds after 8 s with nobody talking, and no longer comes out by itself when talk starts. It
    stays whole where it was docked (`FloatDockTest.theBarStaysShownAfterALongQuietSpell`).
  - **Folding:** when the keyboard comes up, or when an app goes full screen, the bar slides into its edge until only a slim handle (20 dp; a tab of 24 dp on the sides; either takes touches 20 dp further in than it shows, and a side tab is kept from Android's back gesture, `systemGestureExclusionRects`: 2026-11-27, hen, "hard to interact with because of the Android gesture") with its
    grab line shows, its buttons fading in the same move (250 ms). Never while Push is held or hands-free, video is
    live, or a call rings. A tap on the handle or tab, or a swipe in from the edge, brings it out (the tab's rim
    glows with a voice as before). A slow swipe toward
    its edge (past a third of its depth) folds it by hand. Whether an overlay is told about the keyboard and full
    screen depends on the phone: the log says "keyboard up/down, full screen/status bar shows" when it is.
  - **Sending it away:** a fast fling toward its edge sends the bar off the screen (and the videos up), nothing left
    behind; it comes back when someone talks to you again.
  - **The videos** (and voice pills) rest at the top centre, just below the status bar, wherever the bar is. Drag them
    (both together) and let go: near the top they go back there, near the bottom they rest at the bottom, else where
    they were let go; leaning to the side they're nearer, or centred; kept for next time. They join the bar only at the
    same place: under it when the bar is at the top and they are too, above it at the bottom, and beside it (level
    with it) when it is on a side edge and they are dropped on that side across from it. A flick up at the top, or a
    drag up past the screen's top, still puts them away until their next burst.
    With the bar at the bottom and the pills resting there too, the voice pills are the card's levels above the buttons
    (`FloatDock.card`; "Docked at the bottom, one card" above), not beside it.
- **From the floating video to the chat** (2026-11-24, hen: "open the chat with the video stay connected"): a tap on
  the top box, or on the pill's Chat, opens the chat; their video goes on in the chat's live
  panel without a break (the same decoder moves to the chat's picture), and the top box grows a little and fades into
  it (200 ms) instead of sliding away. Leaving the app while their video plays live puts it back in the floating
  window, the same way.
- **Picture-in-picture**: an answered video call goes on in Android's small floating window when the app is left
  (dragged and resized by Android), the other's video filling it and this phone's in a corner, with Hang up.
- **Video in the reply bubble** (on by default; 2026-11-22, hen: a received video plays): a video burst's picture
  plays above the sender's name, in the picture's own shape, in step with the voice; the bar's "Video on" switch turns
  it off (and on again) for later bursts.
- **Reply window:** for 30 s after a woken burst, a headset's or Bluetooth talk button (held) talks back to its sender
  instead of Buttons talk in; while Talk is ready runs, those buttons work with the screen off.

## No floating bar (2026-12-19, hen chose C of docs/screens/mocks/floating-bar-rethink)

hen asked to rethink the floating bar ("i want to rethink the floating bar, suggest ux") and chose **C, no bar**: the
bar is removed; replies go through the top pill and the floating chat's drawer. The bar had grown into a second chat
screen over every app, with its own dock, fold, menu and gestures, and still sat over the app beneath when nothing was
said. Now only what is said floats, at the top, and a tap is a way into the reply.

- **Off by one switch** (`FloatingView.BAR_SHOWN`, false). `FloatingStore` (the default) leaves `bar` null over other
  apps; the bar's code (`FloatingBar`, `FloatingFace`, `FloatingMoon`, `FloatingMerged`, `FloatDock`'s bar places, `FaceBar`)
  stays until it is deleted, and its sections below are **not shown, kept until deleted**. The **lock view** is as it
  was: its bar with Dismiss, Push and Hang up over the lock screen (`FloatingWindows.enterLock`).
- **Their voice is the pill at the top** (the call's push pill, `FloatingCall`/`CallTop`, or the row's `VoicePill`)
  with **Silence** at its end (the chat's 5 minutes, lit while on, a second tap undoes: the same rule as
  `BarButtons.Silence`; `call-pill-silence`, `float_pill_silence`). A muted chat's talker keeps the pill, Silence lit,
  so it can be undone there. Silence sits beside the pill in the language's order (the right in English, the left in
  Hebrew), moving with it (`FloatingPush.targets`).
- **A tap on the pill opens the floating chat's drawer** for that chat (`QuickReplyWindow.ask`, shared
  `QuickReply.asked`): even with Floating chat off in settings and over a full-screen app, since I asked for it; it
  ends "Dismissed until quiet" for that chat. Arrivals keep the full-screen rule (no drawer over a full-screen app).
  A swipe up on the pill still puts it away. Another chat's pill opens its own chat, as before.
- **The call in the drawer, and Hang up there always** (2026-12-20, hen: "the pill should feel embedded in the ui,
  also there should be a way to end the call"): the call is laid out in the drawer, the messages under it (calls.md,
  "The floating chat"). **Since 2026-12-20 the header is the call's pill** (hen chose C of
  docs/screens/mocks/floating-header-call, then "no, i changed my mind, i want A"): one grey pill with the face and
  name at its start and, while anything is hands-free, the time and the ringed faces at its far end, the contact's
  own face taking their ring; with a camera on it grows down into a card holding the tiles (shared
  `CallCard.placeInHeader`, `headerContact`, `headerFaces`, `headerVideos`, `headerStatus`). The bottom row has Hang up whenever anything hands-free is
  live in the chat, my own run alone included, where it ends my run as Stop sending does (shared
  `HangUps.inDrawer`, `mineAlone`, tested in `LiveViewTest`; a hang up from before this run doesn't hide it). Only
  the drawer: the chat's own screen keeps the rule that my run alone has no Hang up (its Push is the Stop).
- **Enter sends** (2026-12-20, hen: "i want on floating chat, that enter on the keyboard will send the message"): the
  floating chat's text box (the drawer's line and the merged card's) asks the keyboard for its Send key, and a
  hardware Enter sends too; a blank box sends nothing; after it the box clears and the keyboard stays, as with the
  Send button (`ComposeBubble`, while `LocalDraftBorder` marks the floating chat). The app's own chat does
  the same since 2026-12-22 (conversation.md, "Enter sends, and a new-line button in Send's place").
  With Settings › Talk › Enter sends the message off (2026-12-26, hen), Enter breaks the line here too, and ↑ sends.
- **No new-line button** (2026-12-21, hen: "remove the breakline button"): the ↵ that broke a line at the caret
  (2026-12-20, hen's A) is gone. The keyboard's Send key and a hardware Enter send; a pasted message keeps its line
  breaks, and Shift+Enter on a hardware keyboard still breaks the line. (The app's own chat has one since 2026-12-22.)
- **The drawer's bottom row** stays Silence · text box · Push · Hang up, with **Push at its full 60 dp** (it was
  0.8 of it). Its Push now holds its chat's room while it shows (`Messaging.pushShowing`), as the bar's did, so a press
  goes live at once.
- **Their pill stays 10 s after they stop, with Push to answer** (2026-12-22, hen: "when someone sends me audio or
  video, i want that his pill will stay for 10 seconds after it end so i can reply to his easily", "some indication that
  he stopped transmitting", "tapping on his face will open the floating window"; Fable's A of
  docs/screens/mocks/pill-reply; shared `FloatChip`, `FloatChipTest`; `ui/live/ChipParts.kt`). Before (2026-12-19) it
  shrank at once to a 28 dp face for 30 s that only opened the drawer.
  - **They stopped**: the face stays where it is (44 dp). Its ring stops moving and goes from their colour to grey,
    and a grey ■ sits on the face's lower right. Nothing shows how much of the 10 s (`FloatChip.SHOW_MS`) is left
    (2026-12-22, hen: "i don't want the countdown Indication"; the mock's emptying arc is gone) (`call-chip`, `call-chip-stopped`; the chat's unread count above it, `call-chip-unread`). Never teal, never red.
  - **The app's Push in Silence's place** (2026-12-22, hen: "we need to think about the push button"; B of
    docs/screens/mocks/pill-push; the shared `PillPush`, `PillPushTest`; drawn by the chat's own `TwoHalves`): a 48 dp
    coral Push (`call-chip-push`) with the camera on its left and the lock on its right, in either language, the
    capsule after their face (its left in Hebrew). Held it talks to them, let go it sends; a tap sends nothing, a tap on
    a half only says how ("Hold the microphone and slide here", under it, at the capsule's end away from the
    face in both languages, clear of the screen's edge). While held it glows with my voice, my time is
    under it (`call-chip-time`), the 10 s stand still, and no pill of mine comes beside theirs. In a chat I silenced the
    lit Silence stays there instead, so it can be undone. (First, the same day, a Push alone with no slides.)
  - **Let go on a half: hands-free from the pill** (`PillRun`): on the lock hands-free voice (urgent on the bell, while
    someone can't hear), on the camera hands-free video. The capsule stays under the thumb as the chat's does: the teal
    microphone, a tap stops, the camera half turns my camera on or off. My call's pill stands before it in the same row;
    a videos' card, or a pill too wide for the row, under it. Once I stop, all of it leaves: no fresh 10 s. Hands-free
    started elsewhere has only the call's pill, as before.
  - **After my answer** a coral ✓ takes the ■'s place for 1.5 s (`call-chip-sent`) and a fresh 10 s starts.
  - **A tap on the face opens the floating chat's drawer**, a swipe up puts the pill away, a new voice of theirs makes it
    the live pill again (a Push held then goes on).
  - **Hands-free and video**: their video's tile, or their hands-free pill, moves into the ended pill in the call's one
    300 ms move. It comes as they stop, or once the call is over, not in a gap between two of their pushes, and not after a Hang up.
  - **A push that played late** (it reached the phone asleep, so it plays after they stopped) has the same pill while it
    plays, and the 10 s start when its sound ends (`CallOfLive.withPlaying`; before, the old row's capsule, which went
    and the ended pill came elsewhere). When its time is over the pill leaves grey, as it was.
  - **It turns ended in the same change their voice ends** (2026-12-28, hen: "the pill fade out and comes back again and
    exit"): the call's pill works the view out as the talk state changes (`FloatingWindows.look`), and goes by it until
    the window has drawn it (`FloatingCall.ahead`). Before, it could go by the view drawn last, with no ended pill yet,
    and begin to leave before it stayed.
  - One at a time, the newest; none while the drawer is open, while another chat's voice floats, or in the app itself.
- **The call's pill opens the drawer too** (2026-12-20, hen, on the S25 with only the hands-free pill at the top: "i
  thought that no bar is with option to expand the pill into floating window with hangout and chat"; shared
  `FloatingView.callTap`, calls.md "The call at the top"): a tap on the hands-free call's pill or card over other apps
  (a call, one person alone hands-free, my own run) opens the floating chat's drawer for that chat, with chat, Push
  (a tap stops my hands-free) and Hang up; the call is drawn under its header and a tap there is full screen. Closing
  the drawer leaves the pill. (On 2026-12-19 this tap opened full screen; before that my run alone could not be tapped.)
- **Voice at the top, wherever videos were left**: the row's voice pills and the chip rest at the top centre even when
  videos were last left at the bottom (a place often set beside the bar's bottom dock); videos keep their place
  (`FloatingRow.placeFor`).
- **Held while it floats** (2026-12-20): while anything floats for a chat over other apps (the drawer first, then the
  row's pill, the call, the chip) its room and /ws are held as the bar's Push held them (`FloatingWindows.holdWhileFloating`,
  `Messaging.pushShowing`), and let go when nothing floats; the drawer no longer holds them on its own.
- What leaned on the bar: `RoomInputs.pushShown` is now what floats (the drawer's Push to press); `FloatDock.videosAt` and
  `FloatingCall.followBar` see no bar and keep the top places; full-screen detection is the drawer's.

## The floating bar as one round face (2026-12-09, hen chose mock B3: docs/screens/mocks/floating-layout)

**Not shown since 2026-12-19 (No floating bar, above); kept until deleted.**

hen: "implement just the bar and how the merged bar with calls at the top"; the call's pill, video card and voice-push
pills over other apps stay as they were. The rules are `FaceBar` (sharedLogic talk/live, tested); the drawing is
`FaceBarCapsule` / `FaceBarMergedTop` (ui/live/FaceBarItems.kt), the same in the UI lab's "Outside the app".

- **The face is Push and only Push:** the chat's face (a group's face for a group). Hold = talk (PushGesture, slides to
  hands-free or video as ever), a long press elsewhere on the bar then a drag = move it, a short tap does nothing. While I'm hands-free it wears the teal
  microphone and a tap stops my hands-free. Ring: coral at rest, teal in a call, grey dashed when nobody can hear.
- **A push reads the chat** (2026-12-10, hen: Yaakov pushed from the bar and his face stayed up the chat): a hold on
  the face reads what the floating chat revealed of it (`Messaging.pushedIn`; nothing when it isn't open there; "Only
  what it showed is read" under the drawer below). Only sending reads, from the bar or the floating chat (hen: "only
  if the user will interact and send message from the floating"): a reaction, playing, or starting to write there
  doesn't. **The face's other top corner counts the chat's unread messages** (coral, hidden at 0; `FloatingFace.unread`;
  not on the merged capsule at the top).
- **The menu button is a half moon** (2026-12-10, hen: "make the menu button a bit slimmer with rounded edges";
  `FaceBar.Moon`, `FloatingMoon`, `drawMoon`): the folded bar is a plain capsule 2 (r + 4) dp across, r the face's
  outer radius with its ring; the face sits in one round end, 4 dp from its edge, and the far end's centre is 18 dp
  from the face's. The moon's outer edge is the circle of r round the far end's centre (4 dp from the capsule's edge),
  its inner edge the circle of r + 4 round the face's (4 dp from the face's ring), so it is 14 dp thick on the axis;
  its tips are rounded (3 dp), it is the menu buttons' grey with three dots 14 degrees apart on its middle arc. Its
  touch is the far end beyond the face's circle (a long press there still moves the bar); inside the face's circle it
  is Push. The face's badge moves to the face's far side from the moon (upper right on an edge, upper left at the
  top). At the top the capsule lies sideways, her face in its round end (4 dp round it), and the moon is the last
  thing at its far end, after the call's faces and time. The menu buttons replace it while the menu is open.
- **"···" opens the menu:** Silence, Chat, Hang up (faint when there is nobody to hang up on), and Close ("Closing it", below). The menu grows away from
  the face (down from it on the side; up near the screen's bottom and on the bottom edge), so the face never moves
  or resizes when it opens, closes, or when Push is pressed.
- **It opens by itself** while a voice comes in and stays `FaceBar.AFTER_VOICE_MS` (3 s) after it ends; it stays out
  during a call. "···" is there only while it is folded: the open menu takes its place (2026-12-10, hen: "remove the
  menu button when expanded, it was better before"; for a day "···" had stayed for a second tap to fold it). It folds
  on a tap elsewhere (hen: "onblur is good for collapsing"), or when what opened it ends. Opened by hand, it folds by itself after `FaceBar.HAND_MS` (5 s) with no
  finger on the bar and no voice coming in (a touch on the bar waits again). Folded by hand while a voice still comes
  in, it stays folded until the next voice. A tap outside the bar reaches the bar's window as an outside touch
  (`FLAG_WATCH_OUTSIDE_TOUCH`; checked on the emulator) and folds it, the tap still going to the app beneath.
- **The window never moves for a hold** (2026-12-10, hen's video on the S25: the face jumped about 40 px up and back
  on every hold): Android shows a window's old drawing at its new place for a few frames when its start moves, so the
  face bar's window always holds the hold's slot before the face (`FaceBar.heldBefore`), the label's room round it and
  the hold targets' room beside it. A hold only grows the bar inside the window. The cost: taps just before the bar
  (the slot's room, about 60 dp) go to the bar's window, not the app beneath.
- **Centred at the bottom** (2026-12-12, hen: "i can't dock it down in the middle, it seems on the right"): docked
  at the bottom, the folded capsule (the face and its half moon) is centred on the screen; its face had taken the old
  bar's Push place, 60 dp right of the middle (`FloatingWindows.barStart`).
- **It arrives as it is** (2026-12-12, hen: "when floating bar is on or moved there is unwanted transition between
  expanded to collapsed, it should appear as collapsed"): a new window (shown, or moved to another place) starts with
  the menu as it is now, folded unless a voice or a call holds it out; it had started open and folded by itself.
  Its slide in (or its glide from where a drag let it go) starts before the window's first frame: started a frame
  late, the bar had shown once at rest, jumped to the move's start and slid back (hen the same evening: "a small
  glitch on appears"; the S25's pose log). Its look (the chat's face, its size, hands-free) is put before that frame
  too: a coral microphone had shown for a frame where the face then came.
- **Silenced** (today's 5 minutes): the face dims and its badge is an amber crossed bell.
- **Closing it** (2026-12-12, hen: "it is difficult to exit the floating bar" and "it many times send push
  accidently"; Fable's mocks in docs/screens/mocks/floating-bar-exit, A and B; the only way out had been a swipe that
  had to start on the 14 dp half moon, so swipes started on the face and sent). Closed is what swiped away was: gone
  until that chat's next push, its texts as notifications until it goes quiet.
  - **Close in the menu** (`FaceBar.Item.CLOSE`, `FloatingFace.close`): a grey ✕ ends the menu, after Hang up, past a
    hairline in an extra `FaceBar.CLOSE_GAP_DP` (12 dp), the farthest item from Push. ··· then ✕, or one tap while the
    menu is out by itself after a voice. The bar shrinks and fades where it is (`swipedAway(intoClose)`). Only on an
    edge: the menu row at the top keeps its three (`FaceBar.TOP_ITEMS`). During a call it only puts the bar away; the
    call goes on (its pill at the top).
  - **Drop it on ✕** (`FloatDock.closeAt`, `overClose`): while the bar is lifted (the 400 ms long press off the face),
    the dock guide also shows a round ✕ at the bottom centre, 20 dp above the bottom edge's zone, "Drop here to
    close" under it. With the bar's centre within 64 dp of it the ✕ turns red and grows, the phone ticks once and the
    bar shrinks a little; let go there and the bar shrinks into it and is closed instead of docking.
  - **A grab from the face sends nothing** (`PushGesture.Step.Up.grab`, only where Push has a bar's edge): a finger
    that leaves the face (past 30 dp, `GRAB_DP`) within 600 ms of going down (`GRAB_MS`) and is let go off every
    target within 1.5 s (`GRAB_LET_GO_MS`), or that swipes the bar within 600 ms, was reaching for the bar: the press
    is cancelled, nothing sent. A push held longer, or whose thumb drifts later, sends as before.
- **At the top: one capsule** (2026-12-10, hen: "isn't it supposed to be merged?"; `FaceBarMergedTop`, MergedCard's
  face bar mode): her face (Push) in the top centre, then the call's other faces (34 dp, each in their ring colour: me
  while I'm hands-free, anyone else hands-free), the call's time and "⋮" (22 by 42 dp, upright), all in one row; the
  menu a row under her face; videos above the row in the same capsule. A push-only talker's pill stays beside it.
  There is never a separate call pill at the top. Folded it hugs what it holds (8 dp round, no handle); it grows over
  300 ms round a face that never moves. Too many faces for the room left to the screen's edge overlap (down to 20 dp
  apart), and past that the last are left out (the time still says a call is on). A call doesn't keep the menu out
  here: "⋮" opens it.

**In the app over other apps** (2026-12-10; `FloatingFace`, hooked into `FloatingBar` and `FloatingMerged`):

- **On a side or the bottom** the bar is the face (Push, 60 dp: the chat's picture or its letter; coral, teal while I'm
  hands-free; Push's ring as before) with "···" (42 by 22 dp, lying flat on every edge) after it. Opened, Silence ·
  Chat · Hang up follow the face, or come before it near the screen's bottom (on the bottom edge, near its end): the
  window's place is kept by Push's own position (`FloatingWindows.barStart`), so the face doesn't move. Push keeps its
  one size: it no longer shrinks while their voice plays. A tap on the teal face stops my hands-free (as Stop did).
  The Stop pill, the faces of several chats and Chat's face are not on the bar any more.
- **Their voice** is a clip of theirs playing in the chat or anyone pushing in it now (the live view's talkers): the
  menu comes out, and folds 3 s after. When the bar itself came only for their push, it goes with it, as before.
- **A tap elsewhere** folds the menu (the window watches outside touches; they still reach the app beneath).
- **The face never moves** (2026-12-10, hen: "the bar is still jumping when tapping"; shared `FaceBar.along`,
  `FaceBarTest`): a press on the face (a tap is a short push) had switched the window to the old bar's layout while
  held, and the face jumped 82 px along the edge and back. Now the bar keeps the face's layout while Push is held: the
  menu goes away, the slide target's slot grows before the face (Chat's place on the old bar, 12 dp from it) with the
  hold targets' fade, and "···" fades. Every length, the face's place in the bar and the window's place follow
  `FaceBar.along`, in whole pixels rounded half up, so the face is on the same pixel through a tap, a hold, a slide
  to hands-free, "···" opening and closing and the menu's own moves (checked with the debug log line
  `TalkBubble: pose`). Held on a side, the "Hands-free" label is as wide as its text, flush with the bar's inside edge.
- **At the top**, the merged card is that one capsule (`MergedInput.faceMenu`, `callFaces`, `clock`; `MergedCardTest`):
  x 0 is her face's centre, on the screen's middle to the pixel (the row's margins are whole pixels; her face takes up
  the rest). The call's pill (`FloatingCall`) isn't drawn for the bar's chat while the merged card shows it; my face and
  the other hands-free faces join the row, the time after them. Held, the menu and "⋮" are away and the hands-free
  target is where Silence was on the row (`PushOffer.MERGED_TOP` unchanged); with the chat open in the card the menu is
  away too. Chat in the menu opens the chat in the card there; a tap on her face still does.
- **Several chats** (the minimal choice): the face is the bar's own chat, the one it already follows; other chats'
  faces are not on the bar, their voice pills stay at the top as before, and Hang up in the menu keeps its menu of
  calls when two or more are live.

## Quick reply window

**Since 2026-12-01 it is one drawer from the top** ("The floating chat as a drawer from the top", below); what this
section and the next say about its bottom window, header, message list and card is history.

- **2026-11-23 (hen):** only the message that opens the window sounds; the ones that come while it shows are
  quiet (until it closes). A new message glides into view and slides in. "typing…" shows as three rising dots at the
  bottom while the contact types, or their draft as they write it when they use Live typing. Typing in the window's
  line tells the contact "typing" (and, with Live typing on, the draft).

`QuickReplyWindow` (Android), `QuickReply` (shared; 2026-11-23, hen; Settings › Notifications and sounds › Floating chat, was Settings › Talk › Quick reply window; on by
default; needs "Display over other apps"). A message (or a voice message) that comes in while the phone is in use, its
screen on, shows its conversation in a window at the bottom of the screen, full width, 40% of its height, over other
apps, sliding up from the bottom edge (250 ms) and down off it when it closes; a swipe down follows the finger. While it
shows a message there is no notification, only the chosen notification sound (`MessageAlert`); if it closes unanswered (×, swipe,
Back, by itself, or switching away) the notification is posted then, silently, so the message stays unread. Not for
the conversation open in the app while it is in front; skipped (off, not allowed, screen off) the notification shows as
always. What is held and when a chat counts as answered are shared (`QuickReplyHold`, `QuickReplyAnswer`). Every
decision is logged (QuickReply). 2026-11-23: it crashed the app as it attached (Compose found no
lifecycle on the window's root view), so it never showed; fixed.

- **2026-12-12 (hen): a push's words never open it** ("when i push to sharon voice, it opens the chat floating window,
  it shouldn't"). The text a push's talker sends with its words (`TextMessage.voice`) comes read where the push was
  heard, so nothing is notified (but only a delivered receipt goes: it is told read when the chat is read, 2026-12-16); where it wasn't (silenced, missed) it goes to the shade, not the window, unless the
  window is already open on that chat.

- **2026-11-25 (hen): live pills and videos are not in this window** ("the video and pills should appear from the
  top of the screen, not in the chat floating window"). While the window is open on a chat, whoever is live in it
  (their push, or mine from the window's own button) shows in the floating window's row at the top of the screen, just
  below the status bar, entering from the top edge, exactly as when only the floating window shows; the window draws
  no pill or box and no live bubble in its list (a burst lands in the list once it is said, if the chat keeps it).
  The window says which chat it shows (`Showing(FLOATING_CHAT)`), and the floating window draws that chat's items from
  the shared view (`FloatingView.rowChat`, refactor step 3); opening or closing it doesn't
  move or re-create a row already showing, and a push that comes while it is open adds no bottom pill over it (the
  window has its own buttons). If the window closes while they are still live, the floating window takes over with
  its pill. With the keyboard up the window stays below the row's bottom edge.
- **2026-11-24 (hen): the chat itself.** Under its own header the window shows the conversation screen
  (`ConversationScreen` with `embeddedHeader`), the same design and ways: the whole conversation, teal bubbles, the
  pinned draft, status and read circles, live drafts morphing into their messages, video and voice bursts, the live
  video bubble, the waiting press, and the button row (Video call, hold to talk or video by the chat's Voice | Video,
  Voice call, Voice message). Hidden while writing. From the window, the calls and Voice message open the app (a
  voice message needs the chat), and so does anything that would ask for a permission. The header says "typing…" or
  "online" under the name. The items below that differ from this are earlier.
- **Arrival** (2026-11-24, hen: "too sudden, people tap it by accident"; OverlayArrival, the reply bubble too): it
  slides up gently (400 ms, decelerating) and for its first second a tap passes through to the app under it
  (FLAG_NOT_TOUCHABLE); meanwhile all but an incoming video is see-through (50%), the video solid; then all comes to
  full in 200 ms and it takes touches. Not again for a message while it shows. The keyboard waits for a tap.
- **The keyboard** (2026-11-24): a trace showed the window relaid out on every frame of the keyboard's animation
  (about 6 ms each). Now it takes the keyboard's room once as it starts and gives it back once it has closed; the chat
  inside rides with the keyboard frame by frame, a clear space above filling the rest.
- **Header**: a grab bar; the letter circle and the name (a group's name for a group); a tap opens the chat and
  closes the window; **×** closes it. A swipe down closes it too, and so does Back.
- **The last messages** (up to 12), newest at the bottom, in bubbles like the chat's (a group's with who wrote each).
- **A field** ("Reply") and, while it is empty, a round **hold-to-talk** button: hold to talk to them (or the group),
  let go to send, slide away to cancel (the button shows ×), as the chat's microphone. With text typed it is **Send**:
  the text goes end to end like any other.
- **The keyboard**: while it is open the window sits right above it, moving with it (its frame keeps clear of
  it); with too little room the window gets shorter and the message list gives way.
- **Closing by itself**: untouched for 20 s with nothing typed and nobody talking. A new message from them keeps it.
- **Someone else writes**: the window switches to them, unless you are typing or talking, then they wait and show when
  the window closes (once each, in order; one opened in the app meanwhile is skipped).

## The floating chat, calmer (2026-11-26, hen's recording and notes)

- **It doesn't take the keyboard**: it comes without taking the keys, so the app in use keeps its keyboard and what is
  being typed there goes on; the window sits above that keyboard. A touch on the window gives it the keys (its field can
  be written in, Back closes it).
- **No jump with the keyboard**: the chat is placed from the window's bottom edge at its own height, and Android's own
  sliding of a window whose place changed is off, so opening and closing the keyboard is the keyboard's one move.
  Android's own fade of a window that comes or goes is off too: the window slides in by itself.
- **Taller**: 47% of the screen's height (was 40%): two or three more messages, the app behind still over half the
  screen; with a keyboard it stays clear of the status bar.
- **Arriving**: 90% solid (was 50%) until it has landed, 450 ms (was a second), then full in 150 ms; it can't be
  touched for those 450 ms, as before. The floating bar arrives the same way.

## The chat inside the merged card (2026-12-03)

At the top dock the floating chat is the lower part of the merged card, not a drawer of its own:

- **Opening**: a tap on her face, a tap or a pull down on the card's handle, or a text coming in for the chat on the card
  (as the drawer comes in by itself). In one 300 ms move the card widens to the screen's width less 8 dp each side and
  grows down from the row; the videos and the row don't move. The messages stay where they are on the screen as the
  card's edge passes over them.
- **Inside**, under the row: the messages as the drawer lists them (below), a hairline, the writing line across the card
  with Send at its end while something is written, and a handle. No header, and no Push, Silence or Hang up of its own:
  they are the card's. In the card's dark whatever the phone's theme is. As tall as its content up to 55% of the screen
  (what is left of it with videos), clear of the keyboard.
- **Closing**: a tap on her face again, a pull up on the handle past 40 dp, Back, a tap on the app below, the keys lost,
  the screen off, 20 s left alone. Never while something is written or Push is held. A tap on her face closes it without
  the 5 minutes' hold; the rest are as the drawer's. It also goes when the card does (lifted to be moved, a call ringing,
  the bar leaving) or changes to another chat.
- **Into the chat**: a tap on the messages' empty part or on a bubble: the card grows into the app's chat.
- The bar stays in view and keeps the chat with its videos (the store isn't told of a floating chat), and doesn't fold
  under this keyboard.
- A text for another chat than the card's, or with no card on the screen, comes in as the drawer.
- Code: `QuickReplyWindow` (`openInCard`, `closeInCard`, `fitCard`, `clipCard`: the drawer's window, without shape or
  header, put on the card's chat area) and `FloatingMerged` (`chatWindow`, `clipChat`: the card is drawn by the bar's
  window and the chat is clipped to what the card covers).

## The floating chat as a drawer from the top (2026-12-01, hen: "make drawer move from top with the messages from last 15 minutes with textbox below it with talk button, without bottom floating bar")

Where the bar is not the merged card (docked at the bottom or a side, no bar on the screen, or a text for another chat
than the card's). The messages' rules below are the card's too.

hen picked **A** of `mockups/floating-drawer/drawer.png` (project files, also in the shots folder) and added "make it
close on blur". It replaces the floating chat in two parts of 2026-11-29 (a card at the top and a bar at the bottom) and
the short-lived name pill with separate bubbles of the same day (PR #168). Gone with them: the bottom window and its
border, the card's 36% of the screen, scrolling back through the whole chat, live typing drafts (only "typing…" under the
name), selecting, threads, and the header's × (hen, 2026-11-29: "remove the x button").

- **One window, a drawer**, full width, coming down from the top edge in one move (the arrival of 2026-11-24: 400 ms,
  decelerating, untouchable and 90% solid for its first 450 ms) and going back up through it in one (250 ms). Under the
  live row (`FloatingRow.topRoom`) when there is one, 8 dp below it with round top corners; else against the screen's edge
  with its content under the status bar. Page colour, bottom corners round (26 dp), a 0.5 dp line.
- **Inside it**, top to bottom: the sender (their face and name, "typing…" or "online" under it; a tap opens the chat), the
  messages, a hairline, the writing line with Push (the conversation screen's own: the writing bubble with its faint
  grey dashed outline, then Push with its slides, and Send in Push's place while something is written, as in the chat),
  and a handle.
- **The messages** (`FloatingBubbles.shown`, shared, tested): everything from the last **15 minutes**, mine and theirs,
  in the chat's own solid bubbles, mine on the other side (the chat's direction picks the sides; nothing in the geometry
  is mirrored), oldest at the top, the newest at the bottom, at most 30. None 15 minutes old or older: one that turns
  15 minutes old while the drawer shows drops out (it fades and the rest close up). No deleted ones, no calls' lines, no
  push still being said (the live row has it), a push only where the chat keeps it as a bubble. A long text is cut at 8
  lines; shared media is a bubble of one line ("Picture", or its caption). A tap on a bubble opens the chat; a voice
  message's play button plays it there.
  Since 2026-12-26 (hen: "tapping on the chat itself will open the chat screen, not only the header") so does a tap
  anywhere else on the messages' part: beside the bubbles, between them, on the faces. A scroll there still scrolls,
  and the writing row is as it was: a tap in the text box writes, Send sends, and the floating chat stays. With none left only the sender and the writing line show.
- **Only what it showed is read** (2026-12-10, hen: "mark only the revealed messages on screen as read so that if
  there are many messages that opt out up of the window that somehow he know that he missed messages"; Fable's option A,
  project files `floating-read/`). Looking reads nothing; sending does (a text, Push, the bar's face, the live typing
  going out), and then only the bubbles the drawer **revealed**: at least half of one inside its list for half a second,
  the window landed and the screen on (`FloatingReads`, `QuickReplyWindow.Revealing`, `Messaging.floatingRevealed`).
  The rest stays unread everywhere (the home list, the bar's face, the chat's unread line). The receipt names only what
  was read, so on the writers' phones the reader's ringed face sits after the last one read and their dashed circle
  stays under the last one they passed over (`ReadMarks`' skipped: messages left out of their last reading, after the
  one they had read before it). **"↑ N unread"** (in the sender row since the compact drawer, below) counts theirs still unread that it
  hasn't revealed; a tap glides up to the first of them, or opens the chat (at its unread line) when the drawer doesn't
  list it. The chat opened in the app, or a notification's Mark as read, reads it all (`Messaging.markAllRead`).
- **Compact** (2026-12-12, hen: "the chat window should be more compact", then "implement B" of Fable's mocks, project
  files `floating-chat-compact/`, also in the repo's docs/screens/mocks/floating-chat-compact/). Closed, the drawer lists
  only the **newest 3** of the messages below (`FloatingBubbles.listed`, `CLOSED`), each cut at 3 lines; resizing it
  on the handle or the sender row (below, "Resized by its grabber"; a pull down past 24 dp until then), or a tap on the pill, opens it to all it holds (the 15 minutes, cut at 8
  lines, up to the height below), until it closes or switches chat. What it doesn't list was never revealed, so it
  stays unread. Tighter everywhere: the sender in one 28 dp row (face 24 dp, the name 14 sp, "· typing…" or "· online"
  beside it, the pill at its end), the content from the status bar + 2 dp, bubbles 11 x 5 dp inside (`Bubble`'s `dense`)
  4 dp apart with 12 dp sides, no hairline, the writing line with less padding and Push at 48 dp (`LocalPushScale`
  0.8, Mute in its place the same), a 28 x 3 dp handle in a 12 dp strip. **The pill** in the sender row: "↑ 2 unread" in
  teal while theirs unread aren't revealed, else a quiet "↑ 3 earlier" while the closed drawer leaves some out; a tap
  opens the drawer and glides to the first unseen one (or opens the chat when it is older than the drawer holds). In the
  merged card (no sender row) the same newest three, and the pill stays over the top of the list.
- **No flicker when it is pulled open** (2026-12-21, hen: "on floating chat, when resizing from the grabber it
  flicker"): a pull down on the handle that opens the drawer is that pull's whole job. As the list opened the handle
  moved down under the finger, so the rest of the same pull read as a pull up: the drawer went up and away through the
  top and came back. Now the rest of that finger is ignored. And the drawer's height no longer resizes its window: while
  floating, the window reaches to the screen's bottom once and the drawer is drawn its own height at its top
  (`cardHeight`, the 300 ms move inside the window), taking touches only there (`setTouchableRegion`). Below it a touch
  still reaches the clear window that closes it. The window had shown its old picture at the new size for a frame on
  every step of the move. **Dragging the handle follows the finger** (2026-12-21, hen's recording after that: "read last
  video from my phone and see the Flicker"): a pull on the handle moves the drawer's window, and the finger's place was
  worked out from the window's place read back while it moved, which lags; the drawer jumped between two places about 25
  times a second under the finger. Now the pull goes by the finger's own place on the screen.
- **Their faces under my messages** (2026-12-21, hen: "i don't see the face", "i don't see the dashed face", "and no
  animation"): the drawer draws the chat's own faces rows (`MarkGap`, `ChatRows.marks`): ringed who read up to there,
  dashed whose phone has it, gliding between rows, a row taking room only while a face is in it (`FaceRows`),
  `quick-faces-<id>`.
- **Resized by its grabber** (2026-12-21, hen: "in floating chat window i want to be able to resize the window with the
  grabber"): a pull on the handle or the sender row now sizes the drawer, 1:1 with the finger by the screen's own
  coordinates (the slop behind it, so it doesn't jump), with no snapping. Down it grows, up it shrinks, between its
  **least** (the header and the writing row, and the videos' row while a camera is on: no messages) and its **most**
  (the keyboard's top, or above the navigation bar, less 8 dp). Its height moves inside its one window with the
  touchable part, in the same frame (no window resize). Sized by hand it lists all it holds (the 15 minutes; no "↑ N
  earlier"), its newest at its foot by the writing row, the list keeping its end in view as it changes. Pulled up past
  its least by 48 dp, or flicked up once at its least, it closes as a pull up did before (a quick pull that only makes
  it smaller doesn't close it); short of that it comes back. The height is kept as a share of the screen, for every
  chat and across restarts, for the next time it is **opened by a tap** (the pill, a notification's Open); one that came
  by itself for a new message keeps its compact three until it is resized. The keyboard coming up clamps it to the
  keyboard's top (it grows back when the keyboard goes). This takes the place of the pull down that opened it and of
  the pull up that moved the whole drawer up (`DrawerResize`, tests in `DrawerResizeTest`; the handle stays
  `quick-handle`). In the merged card its own pull stays: up past 40 dp closes.
- **Push with two halves** (2026-12-21; first one half, hen chose A of docs/screens/mocks/floating-video-switch,
  "microphone with a camera half"; hen: "when window is small height while handsfree, swiping the mic up it is not clear
  where the camera icon is, its behind the ui"; then the chat's screen the same, hen: "left side of the button will be
  video, right side of the button will be hands free voice", and smaller, "the button sliding area should be smaller"):
  the chat's screen's Push, the camera half left and the lock half right, shared `PushHalves` (conversation.md, "Push
  with two halves"). No targets above or to the left of Push in the floating chat: nothing lands behind the header.
- **Its row on one line** (2026-12-21, hen: "the bottom row is not aligned, the textbox is lower"): the writing box was
  16 dp lower than Silence, Push and Hang up on the emulator (about 15 dp on the S25). Since the drawer's window reaches
  the screen's bottom (above, "No flicker when it is pulled open"), the navigation bar's inset was added under the
  buttons, and the line centres the box on the taller buttons. The floating chat's buttons take no such inset now.
- **While I film** (2026-12-22) the row's pushes are silent, and a tap on them turns their sound on instead of opening the chat
  ([film.md](film.md)). While I film live, those of the film's own chat aren't in the row: the camera shows them, and the comments on
  the film too, so neither has a notification (`OnFilm`, 2026-12-24).
- **Not over a full-screen app** (2026-12-12, hen: "if the user is playing a game or something full screen then the
  floating chat should fallback to normal notification"): while a game, a video or any app hiding the status bar has the
  screen, a message is a normal notification (heads-up, its sound, Reply) and the floating chat doesn't come. With the
  floating bar showing, its window already knows (`FloatingWindows.fullScreen`) and the window isn't asked; without it, the
  drawer's window is added unseen above the screen and its first insets decide (`QuickReplyWindow.fullScreenProbe`): the
  status bar hidden, it goes before it is seen and `Notifications.fullScreen` posts the held messages as they would have
  been. The opening message's sound waits for that answer (`alertWhenShown`), so it never sounds twice. The floating bar,
  the pills and videos are not changed by it.
- **Its height follows what it holds** up to about **55%** of the screen (`FloatingBubbles.mostHeight`), then the messages
  scroll; a new one scrolls into view. The window changes height in one 300 ms move (the first height at once).
  **The keyboard doesn't move it**: the keyboard comes up at the bottom; only a drawer too tall for what is left gives
  way.
- **Closing**: a pull up on the handle or the sender past 40 dp sends it away (it follows the finger); Back does too (with
  the keyboard up, the first Back hides it). **Close on blur** (hen: "make it close on blur"): it closes when the user
  moves on from it: a tap on the app below (it goes through; **since 2026-12-20 it is taken**, see the next bullet), the notification shade or another app taking the keys
  (`QuickReplyWindow.focused`), the screen going off. It doesn't take the keys as it comes (2026-11-26: the app in use
  keeps its keyboard); a touch on it gives it them. **Never while something is written in the line or Push is held**
  (`QuickReply.closesOnBlur`, tested), and not as the keyboard alone closes. While the keyboard is up (the writing line
  in use) a tap on the app below does not close it: a window with the keys keeps them when the app below is tapped, and
  Android says nothing of where a touch outside was (0,0), so a tap on the keyboard can't be told from one on the app.
  Closing unanswered posts the silent notification, and a dismissal (a tap outside, a loss of the keys, a pull, Back)
  holds the chat back for 5 minutes ("Dismissed until quiet", below); the screen going off and the 20 s of being left
  alone don't count as a dismissal.
- **A tap outside is taken** (2026-12-20, hen: "i want that tapping outside the chat will hide the chat without
  passing the tap"): under the open drawer a clear window covers the whole screen (`QuickReplyWindow.addCatcher`,
  added before the drawer so it lies under it, never taking the keys). A touch on it (a tap, or the start of a drag)
  closes the drawer with its usual move, as a dismissal, and goes no further: nothing below is tapped or scrolled; a
  second tap reaches the app. It takes touches only while a touch outside would close the drawer (shared
  `QuickReply.outsideEats`, as `closesOnBlur`: nothing written, Push not held, not growing into the chat); otherwise
  touches pass as before. Back and the system's gestures are unchanged; with the drawer closed nothing catches
  touches. The pills over other apps that were up before the drawer lie under it too, so a tap there only closes the
  drawer. The UI lab's pretend drawer does the same (`lab-drawer-outside`).
- **Full screen from the drawer** (2026-12-20, hen chose A of docs/screens/mocks/floating-full-screen): an expand
  button at the header pill's far end while a call is on, only there, not on the videos (calls.md "The floating
  chat"); full screen takes the drawer away at once, and one Back returns to the floating window.
- **Solid when tapped, out of the pill and back** (2026-12-20, hen: "the entrance of the floating chat window is with
  transparent to indicate clicking below, it shouldn't, also i want transition between the pill and the floating chat
  window"; shared `DrawerMorph`, tested in `DrawerMorphTest`): opened by a tap (the call's pill, a voice pill, the
  chip: `ask`), the drawer is solid and takes touches from its first frame, with the outside catcher under it: no
  see-through, untouchable arrival (`DrawerMorph.solid`). With the tapped pill on screen it is added unseen, draws
  itself once, then grows out of the pill's frame in 300 ms (`DrawerMorph.surface`, `corner`, the app's
  FastOutSlowIn `ease`), the call's items travelling from the pill to the header and its own contents fading in over
  the second half (`DrawerMorph.content`); with no pill it comes down from the top, solid. Closing goes back into the
  pill the same way when the pill comes back (`DrawerMorph.morphsBack`), else up through the top edge as before. A
  close in the middle of the move starts from where it is. A drawer that comes by itself with a message keeps the
  short see-through arrival (`OverlayArrival`). No window animations: the move is drawn inside the drawer's window
  (a clip of its surface), with "Remove animations" its time is 0, so it is there at once.
- **Its own time** (2026-12-22, hen heard Sharon push with Talk in the background and saw no pill): Samsung stops an
  app's display frames about 4 s after its last screen is left (the S25's log: "stop animation in background states"),
  though its windows over other apps still show, so the pill stood still on its entrance's first frame. Everything that
  moves there (the pill, the floating chat, the live row) takes its frames from `OverlayTime` (shared `OwnTime`, tested
  in `OwnTimeTest`): the display's while they come, our own once none came for 40 ms, the display's again when they are
  back. With the screen off they wait. A new window over other apps calls `keepsTime` on its ComposeView, and an animator
  there `startKept`, never plain `start`. Only a Samsung shows the problem: the emulators' frames never stop.
- **Into the chat** (the sender, a bubble, or the floating bar's Chat button): the conversation screen shows and grows out
  of the drawer's place in one move, its top to the screen's top, its corners away, its bottom down to the screen's, as the
  drawer fades away; the chat has its own writing line and Push at the bottom then, and any keyboard goes down. Then the
  app's chat takes over as before. Back from that chat to the floating chat is the same move the other way. Out of the
  floating bar's pill it is still one window growing over the screen.
- **The conversation screen** is still composed once, in a window over the whole screen, wholly clear (alpha 0) and
  untouchable while the chat floats, so every touch goes through it; it hands the writing line and Push to the drawer
  (`SplitBottom`, with the chat's direction and colours carried along), says which messages the drawer lists (`Feed`) and
  is what grows. It never takes the keys.
- **A picture comes in: alone at the top, then the floating chat opens around it** (2026-12-23: hen chose A of
  docs/screens/mocks/floating-image, "the image shown centered fully visible, not to big, for a second and then the
  floating chat window will add the image bubble", then after trying it "i want it to be at the upper area of the
  screen" and chose B of floating-image-top.png; its spec.md's first section; shared `FloatingPicture`, tested in
  `FloatingPictureTest`; Android `FloatingPictures`). A message of theirs whose first item is a picture or a video (not
  a file, not a live film, never a private message, covered or open: it stays its line of words) that came just now,
  where the drawer comes for it or is open.
  - With no drawer yet: once the full-screen probe says the screen is free (over a full-screen app it is the
    notification, as before, and nothing is drawn), the picture fades and grows in (0.94 → 1, 300 ms) alone at the
    top, whole (fit, never enlarged, at most 240 × 280 dp, even over where Push will be; clear of the navigation bar),
    centred across, its top where the drawer's list will begin, with 18 dp corners, a soft shadow and a thin light
    line; over it, centred on where the header will be, a 32 dp pill with the sender's face and name at the start
    side (a group: the group's name and who sent it). No drawer, no dim; the sound comes now. After a second the
    drawer comes down as always (`OverlayArrival`, 400 ms, untouchable for 450 ms) and the picture shrinks in a
    straight line into its bubble exactly as far as the drawer has come each frame, place, size, corners and shadow
    together, while the pill fades as the header lands under it; the drawer's height is final from its first frame.
  - Into an open drawer: it rests over the list, under the header, small enough to stay clear of the bottom row
    (Silence, the text box, Push: 8 dp; under 120 dp of room, the bubble only), 300 ms in as the list makes its room,
    then home in 300 ms on the app's ease.
  - Its bubble is in the list from the start, kept empty (the bubble's colour) in the picture's true shape (at most
    176 × 104 dp, 14 dp corners; a caption is an ordinary bubble 2 dp under it); it is the bubble on landing, and the
    drawer's 20 s start then. Several items: the first, with a "+N" chip that travels and stays; a video: its first
    frame with a play mark, not playing. A slow preview: the bubble's grey in the true shape, crossfading when it comes
    (no ThumbHash is made anywhere yet); the second counts from the later of "in" and "sharp", 3 s after it is in at
    most. Another picture while one shows waits for it to land, then shows as in an open drawer (three at most; more
    are bubbles only); a text meanwhile is in the drawer when it comes. Something typed or the keyboard up, Push held,
    hands-free or a call live: a bubble only; one of these starting, or a touch on the drawer, while it rests sends it
    home at once. A drawer opened by a tap and a picture already shown once: never. A swipe up, Back, the screen going
    off, another chat or into the chat: it goes with the drawer (alone, the message is the notification it would have
    been). The picture takes no touches and an outside tap doesn't close the drawer while it shows.
  - Windows: it rests in its own small window ("Talk picture", the picture and its shadow only, touchable with an
    empty touchable region: a `FLAG_NOT_TOUCHABLE` overlay is drawn at 80 % by the system), its first frame starting
    its clock; the pill in another ("Talk picture name"). Android 12 and later drops a touch under another app's
    opaque window by the window's frame, so while it is alone the drawer's window, laid out off the screen, has alpha 0
    and is untouchable (`pictureAlone`), and the outside catcher is see-through: a tap on the app beside the picture
    reaches it. Over an open drawer, the drawer's window is cut to the drawer (and 24 dp for its shadow,
    `pictureRests`) while it rests. Its way home is drawn in a third window ("Talk picture home", from where it rests to
    its bubble), which shows it where it rests first: three frames later the resting window goes and the move starts
    (a window resized instead was seen a frame out of place); at home the bubble shows the picture and the window goes
    three frames after the drawer has drawn it (`OverlayTime`'s frames). Alone, the drawer's arrival starts on the
    move's first frame, and the move follows the drawer's slide (`drawerCame`).
  - Debug log `FloatingPicture` (`came`, `alone at the top`, `over the drawer`, `comes in`, `sharp`, `home (why)`,
    `landed`, `dropped`, `a bubble only`, `no room`; `QuickReply`: `waits unseen while a picture is alone`); test tags
    `quick-picture-centre` (resting), `quick-picture-name` (the pill), `quick-picture-flying` (on its way home),
    `quick-picture-<id>` (the bubble), `quick-picture-place-<id>` (its empty place), `quick-picture-more`; debug builds:
    `picture_add`, `quick_close` (docs/emulator-driving.md).
- Test tags: `quick-header`, `quick-messages`, `quick-bubble-<id>`, `quick-handle`; debug builds: `bubble_add`
  (docs/emulator-driving.md).
- `QuickReplyWindow` (`addDrawer`, `Drawer`, `DrawerBubble`, `PictureBubble`, `Feed`, `fitDrawer`, `dragDrawer`,
  `outside`, `focused`, `pictureRoom`, `pictureRests`, `pictureAlone`, `drawerCame`), `FloatingPictures`, `FloatingBubbles`, `FloatingPicture` and
  `QuickReply` (shared), `ConversationScreen` (`split`, `SplitBottom`, `DraftLine`, `Bubble`'s `fit`
  and `maxLines`), `ChatButtons` (`oneLine`), `ComposeBubble` (`LocalDraftFills`, `LocalDraftBorder`).

## Dismissed until quiet (2026-11-26, hen: "after dismissing, new text messages should appear as notifications until the chat goes quiet")

Sending the floating chat away (a tap outside it, a swipe, Back) or swiping the floating bar down says "not now" for that
conversation: its next text messages don't bring the floating chat back. They are normal message notifications (grouped
by chat, with Reply). It lasts while the conversation goes on: until no message has come or gone in it for **5
minutes** (a reply from the notification counts, and starts the 5 minutes again), or until the chat is opened in the
app. Then the floating chat may come again. Each conversation by itself; a window that closed by itself, untouched,
isn't a dismissal. Pushes (voice, video, urgent) play and show as always. `QuickReplyQuiet` (shared, tested),
`QuickReplyWindow.arrive`.

## Quiet and urgent texts (2026-12-01, hen: "use recommendations"; docs/screens/conversation.md, Options button)

A text carries `tone` inside its encrypted content: 1 sent quietly, 2 urgent. The notification follows the newest unread:

- **Quiet**: the channel **Silent messages** (`messages_quiet`, importance low, no sound, no vibration, no heads-up, so no wake of
  the screen) with the notification itself silent, "🌙 silent" in its top line, and **no quick-reply window and no message sound**.
  It still counts as unread (the number, the chat list, Mark as read).
- **Urgent**: Talk's message sound on the channel **Urgent messages**, which breaks through Do Not Disturb only where the receiver
  let urgent ones through from that contact (the contact's page: "Let urgent pushes through Do Not Disturb", needing the Do Not
  Disturb access the app asks for there); otherwise it is an ordinary message, and the sender sees no difference.
- **Urgent, ringing loudly** (2026-12-05, hen: "when i send urgent messages she will hear the notification sound loud"):
  where the receiver also turned on **Ring loudly for urgent messages** for that contact (contacts.md; in a group, for
  the writer), the notification is posted silent on the same channel with "🔔 ringing" in its top line and **Stop**
  first, and `UrgentRinger` plays its own ring (`res/raw/urgent_ring.wav`, two bright two-note chirps, about a second, about
  15 dB louder than the soft message tone, which hen found not loud: 2026-12-05) once (hen: "only once", not repeated) on
  the **alarm** stream (`USAGE_ALARM`), which silent and vibrate
  don't mute, nor Samsung's mute while a watch is worn (that mutes notification sounds). The alarm volume is set to the
  chosen loudness and put back after; with Do Not Disturb access, Do Not Disturb is opened while it rings (as for an
  urgent push) so one that blocks alarms doesn't stop it. It plays once (`UrgentRing.RING_MS` is only a backstop);
  Stop, swiping the notification away or reading the chat (opened, Mark as read, Reply) cut it short. The sender sees
  nothing different. iOS doesn't ring loudly yet (it needs Apple's Critical Alerts entitlement).
- A quiet push is saved as a voice message with a silent "🌙 testbot sent you a voice message" notification with Play, never played out loud
  off the chat's screen.

An older app skips `tone` and shows an ordinary message.

**Their messages silenced** (2026-12-02, hen: Fable's menu; conversation.md, the options drawer's "When Dana sends to me"):
while a chat's **Messages** tile is on (until its 5 minutes, hour, or until turned off), every text from it is notified as a
quiet one, whatever it was sent with: the Silent messages channel, silent, "🌙 silent" in its top line, no quick-reply
window, still counted as unread. An **urgent** text from them is not quieted: it sounds as urgent (through Do Not Disturb
where the contact is let through) or as an ordinary message. The rule is shared: `ChatSilences.noticeTone`, read by
`Notifications.toneOf`. The silence is this phone's only; the sender isn't told about it.

**Their voice silenced** (2026-12-10, hen: "when hadar set me on silent for 5 minutes she still see my messages as
notifications, i want that to be silent notification also"): while a chat's voice is muted here (Silence beside Push,
Dismiss · 5 min, Mute 1 h, the options card's Voice tile; `Talk.dismiss`), its texts are notified the same quiet way as
above, until the mute ends; urgent ones still sound. `Messaging.noticeTone` passes the mute's end to
`ChatSilences.noticeTone`.
