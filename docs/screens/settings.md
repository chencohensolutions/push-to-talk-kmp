# Settings

Opened from the profile circle on [Chats](chats.md) (`ui/settings/SettingsScreen.kt`, `SettingsController`). Since
2026-12-06 (hen approved the mocks in the project's `settings-reorg/`) it is a short list of doors that fits one
screen, as Signal's Settings, each row saying what is behind it or what state it is in. No option was removed in the
reorganization; each moved to the page named below. It reads again on opening and each time the connection's state
changes.

- **Profile card** (`settings-profile`): your face, your name and email, "Your picture, email, how Talk refers to you".
  Opens **Your details** (`ProfileScreen.kt`): Your picture, Your email, How should the app refer to you? (below).
- **Talk and chats**: **Privacy** ("Online, live typing, read marks, status"; `PrivacySettingsScreen.kt`),
  **Notifications and sounds** ("Sounds, floating windows, the lock screen"; `NotificationSettingsScreen.kt`), **Talk**
  ("Hearing, talking, writing, pictures, buttons, voice as text"), **Calls** ("Video layout, saving calls"), **Chat colours** (the same
  card as a chat's, on its own page), **Storage**, **Backup** (2026-12-25, hen; [backup.md](backup.md)).
- **This phone**: **Your devices** (the phone's name · "Your phones on this account"), **Run in background**
  (2026-12-10, hen: "Unrestricted: messages arrive right away" or "Restricted: messages may come late. Tap to allow";
  a tap shows Android's dialog, or once allowed opens Talk's App info, where Battery is), **App updates** (its state:
  "Talk is up to date", "Talk 1.5.0 is available"…; its own page), **Your server** ("Connected · 203.0.113.7"; its own
  page), **Advanced** (`AdvancedSettingsScreen.kt`).
- **Register again** and **Delete my account** in red, then the app's version.

A list of choices is one row showing the chosen one; a tap opens a dialog with the choices (`PickRow`,
`SettingsParts.kt`), which closes on a choice.

## Advanced

- **Use recommended settings** (2026-12-06, hen): "Puts Talk's settings back to today's defaults", or "Your settings
  are the recommended ones" (no tap) when they are. Asks first ("Use recommended settings?"), then every switch and
  choice of Settings' pages goes back to its default (`RecommendedSettings`), and the settings kept only once chosen
  (`talk_catch_up_v2`, `talk_reply_bubble`, `call_video`, `keep_mic_ready_v2`) are forgotten
  (`PttSettings.followDefaults`), so a default changed later reaches this phone too: a changed default doesn't reach a
  phone that saved the old value, since `Messaging.setTalkSettings` writes most settings on any change. Each chat's own
  choices stay, and so do the home Wi-Fi, the chat buttons talk in, the chat colours, and the server-side Show when
  I'm online and Show when I can't hear.
- **For testing**: **Show video stats** (below, from Calls), **Call video format** (below, from Calls), and on a
  Snapdragon 8 Elite **Speech engine** (below, from Talk).

## Account (the profile card, This phone, the red rows)

- **Your devices:** this phone's name (the device number is an internal id, never shown) and "Your phones on this
  account". Opens [Your devices](devices.md).
- **Register again** (red): "Enroll this phone again with a new code, at this server or another." Opens the
  [enrollment wizard](enrollment.md). A new enrollment replaces the identity and forgets what was kept of the old
  server.
  server.
- **Delete my account** (red; 2026-11-30, hen, as Google Play asks): "Delete your account and everything the server
  keeps of it, then everything on this phone." A confirmation ("Delete your account?", what goes, "This can't be
  undone", a red Delete), then the server's `deleteAccount` removes the user as `ptt-server user remove` does (devices,
  keys, queued messages, contacts, groups, invites, and every encrypted file, clip and saved-call stream they made),
  and the phone takes Talk out of Android Contacts and clears all the app's data, which closes it
  (`AccountDeletion`). If the server doesn't confirm, nothing on the phone changes and the row says why.

## Privacy (its own page)

Two groups: **What contacts see** (the switches below, Show I've read in new chats, Tell people when I mute them, and
Status) and **On this phone** (Street maps, `privacy-street-maps`, on at first: whether the maps of a location ask OpenStreetMap
for their streets, [location.md](location.md#streets); Roads for meeting, `privacy-roads`: the streets' data on this phone, its size, Delete or Get, [location.md](location.md#roads); Show in Android Contacts, below).

- **Show I've read in new chats** (2026-12-06, hen; on by default; `settings-read-new`): the default for a chat
  without its own Show I've read. As Live typing's, turning it off doesn't change the chats there are: they are kept
  (`TalkSettings.readKnown`, `read_known_chats`) and go on showing; a chat whose own switch is turned on is kept there
  too (`ChatSwitches.withShowRead`). `TalkSettings.showsReadTo` decides, and the receipts follow it.

- **Show when I can't hear** (2026-11-25, hen; on by default): contacts see a badge when this phone is on Do Not
  Disturb, silent or in a call, and a push to it is saved instead of played. Off: hidden.

- **Live typing in new chats** (renamed 2026-12-06 from Live typing for new contacts; 2026-11-23, hen; on by default since 2026-12-04, hen: "set live typing as
  default", so every chat without its own choice follows it; each contact's and group's page has its own **Live typing
  to them** switch; turning this default on after it was off doesn't switch on the contacts there are, only new ones
  follow it): what you write in a chat (or the quick-reply window) goes to the
  contact as you write it, letter by letter, deletions too, before Send; they see it as an outlined bubble laid out like
  the message (their text, their caret, the time now) that turns into the message. End to end encrypted like a message, live only: an ephemeral Send (never stored on the
  server, never pushed, missed by a phone that isn't connected), about ten updates a second at most, and again every
  five seconds while the writing box has the focus and words in it, for up to 30 seconds after the last change. Off: the contact sees only "typing…".

- **Show when I’m online** (a switch since 2026-12-05, hen; `settings-presence`): "Contacts see when you’re online and
  when you were last seen" or "Nobody sees when you’re online, and you don’t see theirs. Read marks follow each chat’s
  Show I’ve read"; flipping it calls `setPresenceVisible`, "Couldn’t change it: the server didn’t answer." when it
  can't. Read receipts don't follow it (each chat's Show I've read does), and with it off the read circles still show
  (2026-12-05).

- **Status** (2026-12-05, hen): opens Settings › Status (below).

### Settings › Status (home and driving; contacts.md, "Home and driving")

- **Home Wi-Fi**: the chosen Wi-Fi's name, or "Not chosen", and **Remove**. **Use this Wi-Fi: <name>**
  (`status-use-wifi`) picks the one the phone is on now. The name is kept on this phone and only compared there.
- **Allow location to read the Wi-Fi's name** (`status-allow-location`), while location isn't allowed: Android names
  a Wi-Fi only to an app with location permission (`NetworkCallback` with `FLAG_INCLUDE_LOCATION_INFO`). Then **Allow
  all the time**, so Home starts when the phone joins the home Wi-Fi with Talk closed; without it the name is hidden
  in the background and Home stays as it was until Talk is opened (leaving the Wi-Fi is always seen). The note says
  that no location and no Wi-Fi name is ever sent.
- **Now**: "Driving · since …", "Home · since …" or "Not home and not driving".
- **Shared with**: the contacts for Home and for Driving; each is turned on on the contact's page or in the chat's
  options.

## Talk

Settings › Talk (`TalkSettingsScreen.kt`) is grouped by the moment since 2026-12-06 (hen): **When someone talks to me**
(Catch up to live, Play voice on, Talk volume (only on the media volume), Boost voice, Lower other audio, Follow face in video talk), **When I talk** (Keep the
microphone ready, Talk with a button, Buttons talk in, Stay connected), **When I write** (Enter sends the message), **In the chat** (Pictures and videos as squares), **Battery** (Save battery when it's low, Let contacts connect me
anyway; 2026-12-22, [contacts.md](contacts.md), "Saving battery") and **Voice as text** (Send my pushes as text, Write out voice bubbles,
Speech language, Speech models). Catch up to live, Buttons talk in, Speech language and Speech models are one row
each, showing the choice. What follows describes each; a few now live on other pages, as said at each.

## Notifications and sounds

Its own page since 2026-12-06 (hen): **Sounds** (Notification sound and Ringtone as rows, and **Android's settings for
Talk**, which opens Android's notification settings for the app), **While I use the phone** (Floating talk bar, Floating
chat) and **When the screen is off** (Open Talk when someone talks to me, and under it Don't turn the screen on when
battery is low and Turn the screen off right after talk). The two floating windows have the names the chat's menu uses.

## Each setting

- (No "Get camera ready while talking" row any more: 2026-12-01, hen, "it no longer needed". The camera opens only as
  the finger starts sliding up toward the video target, and the talk room publishes its track only from the slide up
  or live video.)
- (No "Send through the server when they're away" row any more: 2026-11-27, hen, decision 9, "push = LiveKit only, no
  upload fallback". A push goes into the talk room only; the server's buffer keeps it for whoever isn't there.)
- **Catch up to live**: Shorten pauses and speed up, Shorten pauses only (the default since 2026-12-06, hen; it was
  the first), or Off, with a line under each; the chosen one has a teal check. Kept only once chosen
  (`talk_catch_up_v2`), so a phone that never chose follows the default; the old key's Off or Shorten pauses only
  still counts.
- **Notifications and sounds › Notification sound** (2026-11-22, hen; renamed from Message sound 2026-12-02, hen): **Talk soft
  chime** (the default: `res/raw/message_tone.wav`) or **Phone's sound**. It covers messages (`messages_chime` or
  `messages`), missed pushes (`talk_chime` or `talk`) and missed calls (`calls_missed_chime` or `calls_missed`); urgent
  messages and app updates always play Talk's ([notifications.md](notifications.md), "Sound"). Each choice is its own
  channel because a channel's sound can't change once made; Android's own settings for each still apply.
- **Calls** ("Video layout, saving calls"; 2026-11-22, hen: not only recording): first a
  **Video call layout** row (2026-11-23, hen, from the approved mockup) opening its own screen (`VideoLayoutScreen`):
  a small call screen at the top that shows the choices as they change (their figure, your window, the face kept
  below your window when it is at the top), then **Layout** (Maximized | Normal), **Follow face**, **Face height**
  (Higher to Lower), **Zoom** (Whole to Close, for the layout chosen) and **Your video** (six places, three across and
  two down, drawn mirrored in Hebrew), and **In a call**: Tap, Pinch, Drag up or down, Drag your video. The values are
  the call screen's own, so a change in a call shows here and the other way round. Then a **Saving calls** row (showing Off, Ask each time or Always) that opens its own screen
  (`SavingCallsScreen`): Off, Ask, Always, with the note on who keeps a saved call, then Save calls to.
- **Notifications and sounds › Ringtone** (from Calls since 2026-12-06; 2026-11-22, hen): **Talk soft chime** (the default: a rising pentatonic chime in a 4-second
  loop, `res/raw/ring_soft.ogg`, made by `tools/ringtone/make_ring.py`) or **Phone's ringtone**. `CallRinger` loops it
  on the ringer's stream until the call is answered, declined or 45 seconds pass; silent in Do Not Disturb and silent
  mode, vibration only in vibrate mode. The ringing notification's channel (`calls_ringing_v2`) has no sound of its own.
- **Advanced › Call video format** (from Calls since 2026-12-06; 2026-11-22, hen): **H.265 (smaller, sharper)**, the default where the phone has a hardware H.265
  encoder (2026-11-22, hen; a phone without one sends VP8), or **Standard (VP8)**. With H.265 the phone also sends VP8 (LiveKit's backup codec), so a phone
  that can't decode H.265 still sees it. Calls stay encrypted end to end; it applies from the next call.
- Calls are 30 fps (LiveKit's 4:3 720p preset), push-to-video 640×480 at 30 fps and 700 kbit/s (it was 15 fps and
  350 kbit/s). A push-to-video burst sends at most `Talk.VIDEO_BUDGET` (7.4 MB, under the server's 8 MiB clip) of
  video, about 85 s, then goes on with the voice only. (A 60 fps switch was here from 2026-11-22; taken out
  2026-12-06, hen.)
- **Advanced › Show video stats** (from Calls since 2026-12-06) (off by default; 2026-11-22, hen): the Stats pill in video calls
  ([calls.md](calls.md)).
- **Calls › Save calls to** (2026-11-22, hen): **Choose a folder** opens Android's folder picker (the phone, an SD
  card or a USB drive), kept with a lasting permission; under it, the folder's name, or Downloads › Talk.
  **Use Downloads instead** goes back. Save as file on a kept call writes there.
- **Notifications and sounds › Open Talk when someone talks to me** (off by default): with the screen off a voice or video
  push turns it on, a locked phone showing the lock view (talk.md, "Woken by a push"). Android 14 and later ask for "full-screen notifications" first; while that
  isn't allowed, a row in the warning color, "Allow Talk to open over the lock screen", opens Android's page for it
  (2026-11-22: without it nothing opened). "Display over other apps" (the floating window's) does as well: with it the
  Talk screen is started straight away, which Android allows such apps from the background; else a new notification
  of its own carries the full-screen intent (one only fires when its notification is new, and the playing
  notification is updated in place, so it never fired; 2026-11-22, hen). 2026-11-23 (hen: "when the phone is sleeping I
  don't see the PTT screen"): the app's screen, on composing, set show-over-lock-screen and turn-the-screen-on back to
  false unless a call rang, undoing the wake-up; and Android 15+ starts an activity from the background for an app
  that may draw over others only while one of its windows shows: a tiny invisible one is shown for it. With
  full-screen notifications allowed, one is posted as well; the app asks once for them while this is on, and a row
  shows until they are. A video push that woke the phone fills the screen (cropped to fill) while it plays, the floating bar over it.
- **Notifications and sounds › Floating talk bar** (was Reply bubble over other apps) (on by default since 2026-11-22, hen; a phone that had it off
  before that, most likely never chosen, starts with it on once; since then only a changed setting is stored): the bar at the bottom of the screen with a
  Talk button while the phone is in use ([notifications.md](notifications.md), "Reply bubble"). Turning it on opens
  Android's "Display over other apps" for Talk; while that isn't allowed, "Allow Talk to display over other apps"
  shows under it. While it is on without that permission, the app asks once on opening ("Show Talk over other
  apps?", Allow or Not now) and then only shows that row.
- **Notifications and sounds › Floating chat** (was Quick reply window) (on by default; 2026-11-23, hen): a message shows its chat at the bottom
  of the screen over other apps, to reply or hold and talk ([notifications.md](notifications.md), "Quick reply window"). A chat's options can turn it
  the other way for that chat only (conversation.md, Floating chat).
- **Talk › Play voice on** (2026-12-08, hen; `TalkOutput`, key `talk_output`, written only when chosen): which volume
  incoming talk outside a Telecom talk session (clips, voice messages, the live room) follows. A woken burst in such a
  session always plays as that call's voice, as before. Talk's audio focus asks as media whatever the choice, so other
  apps are dimmed as before (Lower other audio).
  - **Assistant volume** (hen: Samsung's mixer has a "Digital assistant" slider, and talk should follow
    it): `USAGE_ASSISTANT` (`TalkAudio.outsideCallUsage`), heard where media is (the loudspeaker, Bluetooth, the car)
    but on the assistant's own volume, so music's volume is never the one changed.
  - **Media volume**: `USAGE_MEDIA`, as before, with Talk volume.
  - **Call volume, on the speaker** (the default; hen: "use call volume as speaker when push voice enters", and
    after trying the three on the S25, "make the call volume as default"): clips and the room
    play as call audio (`USAGE_VOICE_COMMUNICATION`; the room joins as call audio, `TalkAudio.playAsCall`), and the
    built-in speaker is made the communication device while they play (`CallSpeaker`, shared by the room and the
    clips) unless a wired or Bluetooth headset is on, and kept as each press's speakerphone tuning
    (`SpeakerphoneMic`) ends. It is chosen before the call audio starts and let go after it stops: otherwise the call
    audio opens the earpiece, and a Samsung S25 moved other apps' music there with it for about 2 s each time a chat
    was opened (2026-12-24, hen). It stays chosen 3 s after the last of it stops, as the phone closes its call output
    only about 2 s later; call audio is always boosted (`TalkSound.boost`).
  Talk volume sets only the media volume (Android gives apps no way to set the assistant's), so it shows only with
  Media volume; nor is "can't hear: media at 0" judged otherwise. The live room reads the choice when it is joined, so
  a change is heard from its next join (leaving the call volume makes it rejoin at once).
- **Talk › Talk volume** (on by default; 2026-11-25, hen: "turn up the volume when incoming voice", the
  switch that was Unmute for incoming talk): while someone else's push is heard (played, or live in the room), the media
  volume is set to the level of the slider under it ("80% of the media volume" by default, 10% to 100%;
  `TalkLoudness`), with Android's volume bar showing, and the volume from before comes back 2 s after the last push
  (with the dimming of other apps). The volume keys during a push change the media volume; the level found at the
  end becomes the new Talk volume. Android has no per-app volume in its mixer, so this is the app's own. Nothing
  changes in Do Not Disturb, on a fixed-volume phone or in a call, and the ringer is never touched. Nor while another
  app plays (2026-12-06, hen: Sharon's music went loud with each push, since the media volume is the music's too):
  then only Lower other audio makes room for the voice. Talk's own sound (clips, the live room) plays as speech, which
  is how it is told from other apps' media; an app that also plays as speech (an audiobook) is raised as before. Once
  raised, the volume from before always comes back, even when a talk session or Do Not Disturb began meanwhile.
- **Talk › Urgent pushes at full volume** (on by default, at 100%; 2026-12-13, hen: "push in urgent and it will raise
  the phone mixer volume to max", "the same mixer my voice will be playing", "urgent is playing at full volume by
  default and that i can tweak it"; keys `urgent_full_volume`, `urgent_volume`, written only when changed): while an
  urgent push from anyone is heard here, the volume talk plays on (Play voice on: the call volume, or media's) goes up
  to the slider's level under the switch (30% to 100%; `TalkLoudness.urgent`, `AndroidTalkVolume.urgentStream`), never
  down, with Android's volume bar showing, and comes back 2 s after the last push, before the Talk volume's own. Not on
  the assistant's volume (no app may set it), on a fixed-volume phone or in a phone call. Do Not Disturb and silent
  still need the contact's "Let urgent pushes through" first, as before. Shows whatever Play voice on says.
- **Talk › Contacts see my Talk volume** (on by default; 2026-12-13, hen; key `share_talk_volume`): a contact who
  enters our one-to-one chat sees in its header the volume their pushes play at on this phone
  ([conversation.md](conversation.md), "Their Talk volume in the header"). Off: it isn't told. It is also what their
  Whisper's line reads ("Sharon's phone is at 40% now"; 2026-12-16, hen; [conversation.md](conversation.md), "Whisper").
  A whisper from a contact plays at its level of this phone's full loudness, turned down inside the app: neither the Talk
  volume nor Urgent pushes at full volume raises anything for it.
- **Talk › Contacts see where Talk plays** (on by default; 2026-12-31, hen; key `share_talk_output`): a contact who opens
  our one-to-one chat sees in its header whether their pushes play here on headphones, Bluetooth or in the car
  ([conversation.md](conversation.md), "How a push would play there, before I push"). Off: it isn't told.
- **Talk › Boost voice** (off by default; 2026-11-25, hen): incoming talk made up to twice as loud in the
  app (`VoiceBoost`), without touching the system volume. Played clips go through a soft limiter (plain gain below 70%
  of full scale, the peaks bent smoothly under it, never clipped); the live room's voice through WebRTC's own gain.
- **Talk › Lower other audio while someone talks** (on by default; 2026-11-25, hen): while someone
  else's push is heard, music and videos in other apps go quieter (transient audio focus, "may duck"; `TalkDuck`) and
  come back 2 s after the last one ends. Off: no audio focus is taken for talk, other apps play at full volume. Some
  music apps pause instead of dimming.
- **Talk › Keep the microphone ready while Push shows** (off by default since 2026-12-06, hen, kept under its own key
  `keep_mic_ready_v2` so phones that never chose follow it; on by default before; 2026-11-30, hen: "every time the button is visible,
  open the mic to be able to push quickly"): on every surface (the chat, the Talk tab, the floating chat and bar,
  idle after Stop too) the recorder is prewarmed (LiveKit's `prewarmRecording`) while a Push button shows, and again
  after every push, the Mute button's and a hands-free stop included, so a press is live at once. Android's green
  microphone dot stays on while Push shows, and nothing is sent until the press (`LiveKitTalkTransport.quietNow` and its
  watchdog keep it so). LiveKit's warm recorder is the only one (2026-12-24, hen: "should use the warm feature of
  livekit"): the Talk screen had opened a second one of the app's own, whatever the switch said. Not while this phone
  saves its battery; with no room joined the microphone opens on the press. The dot goes when the button does,
  at the screen lock too. On the bar it also keeps the microphone service type after a run (`PushRuns.holdMic`). Turning the switch off closes the recorder at once, on
  turns it on at once. Off: the recorder opens only on a press, on every surface, and stays open, muted, for 10 s
  after the push while Talk is on the screen (2026-12-24, hen: "keep the microphone warm but muted for 10 seconds after
  push"), so a quick next push goes live at once; it closes sooner when the chat or the app is left. The ring
  still shows ready (the track is published muted).
- **Talk › Send my pushes as text** (on by default; 2026-12-10, hen: "it should be enabled on the sender", "and it on
  by default"): what I say while I hold Push is written out on this phone, fills my writing box, and goes to the chat
  as my live draft marked as voice (a teal mic for its caret), landing as a text with a voice chip on release. Not
  hands-free or video. A chat's own **My pushes as text** (its page, its options drawer) wins (design.md, "My pushes
  as live words").
- **Talk › Enter sends the message** (on by default; 2026-12-26, hen): the keyboard's Enter key sends and the button in
  the text box starts a new line. Off: Enter starts a new line and the button sends. The line under it says which it is
  now. This phone only, every chat ([conversation.md](conversation.md), "Enter sends").
- **Talk › Pictures and videos as squares** (`TalkSettings.squares`, on by default; 2026-12-31, hen: "everything should fallback to square by
  default"): this phone's chats cut tall and wide ones to their middle square. Off: each in its own shape. The line under it says that a
  sender's own Square, Whole or crop wins. This phone only, every chat ([conversation.md](conversation.md), "A square, unless chosen otherwise").
- **Talk › Write out voice bubbles** (on by default; 2026-11-30, hen; 2026-12-01: each phone for itself): a push that
  came without its talker's words (their Send my pushes as text off, or hands-free) as a fallback (2026-12-10, hen), the
  pushes I miss, the voice messages I send or get and my pushes kept for someone away are written out on this phone (in the Speech language below: Hebrew with ivrit.ai's Zipformer, English with icefall's;
  on the S25's NPU, on the CPU on any other phone), with Play to hear them. Nothing is sent: the talker's words and mine may
  differ a little. It needs the speech model of the language, below (design.md, "Pushes as text").
- **Talk › Speech language** (a row under Write out voice bubbles while it is on; 2026-12-01, hen: "the model
  language should be selected per chat, default as system language and allowed to change in global settings"): **Phone's
  language** (the default; it says which: Hebrew on a Hebrew phone, English on any other), **English** or **Hebrew**. A
  contact's or group's page can choose its own (contacts.md, groups.md). A language whose model isn't on the phone is greyed and can't be chosen (2026-12-01, hen: "it should be greyed with explanation"): under it, "Download the English model first (156 MB), under Speech models in Settings › Talk" (or that it is downloading, or Not available yet); one already chosen stays chosen with the same words if its model was removed. Phone's language stays selectable and, when its model isn't here, says there are no words until it downloads on Wi-Fi.
- **Talk › Speech models** (a row under it, "English, Hebrew on this phone", opening): one row for each language, **English model** and **Hebrew model** (so a model can be downloaded before its language is chosen): On this phone, Not on this phone yet (it downloads by itself on Wi-Fi)
  with **Download** (any network), Downloading with a bar and the MB so far, The download didn't finish with **Try
  again**, or Not available yet (a build for this phone's engine isn't published). A language whose model isn't here
  writes nothing yet: its bubbles show without words.
- **Advanced › Speech engine** (from Talk since 2026-12-06; on a Snapdragon 8 Elite only; 2026-12-01, hen): the
  NPU engine, **Qualcomm directly (QNN)** (the default) or **LiteRT on the NPU**, each with its own model and the last voice
  bubble it wrote out (the voice's length, the time, model load and memory), to compare them. A note says when the chosen
  engine didn't load and the CPU writes out; choosing it again, or installing the app again (an update), retries.
- **Privacy › Tell people when I mute them** (from Talk since 2026-12-06) (on by default; 2026-11-29, hen): Mute and Hang up in the
  floating bar, the notification's Dismiss and the volume key tell the muted talkers (talk.md, "Dismiss a push"); off,
  they are muted here all the same and told nothing. A contact's or group's page can choose its own (As in Settings,
  Tell them, Mute without telling them).
- **Talk › Stay connected** (a switch, off by default): a foreground service keeps the connection, so
  talk plays at once and buttons work with the screen off; a note says it uses a little more battery and that, off,
  the server wakes the phone when someone talks. After a restart it resumes when the app is opened (Android starts
  no microphone service at boot).
- **Talk › Talk with a button**: a held volume key (while the app is on screen; a short press still
  changes the volume), a headset's button or a Bluetooth talk button press and release talk.
- **Talk › Buttons talk in** (a row showing the choice): No conversation, or one of the contacts and groups.

## Calls

A row, "Save calls · Save calls on this phone", opens Settings › Calls (`CallSettingsScreen.kt`): **Save calls**, Off
(the default), Ask each time, or Always, with a line under each, and a note that a saved call stays in the app's own
storage and leaves it only through Share. **Automatic download** (off by default) fetches a call you saved to this
phone when it ends, optionally only on Wi-Fi and/or while charging.

## Storage

A row, "Storage · Cache size, low storage, streaming videos", opens Settings › Storage (`StorageSettingsScreen.kt`,
2026-11-28, hen):

- **Pictures and videos you got › Cache limit**: a slider stopping at 1, 2, 3, 5, 10 (the default), 20, 30, 50 and
  100 GB, with what the cache takes now under it. Over the limit, what was looked at longest ago goes first and comes
  again from the server when opened; what is open stays, and so does a copy that is the only one.
- **Clear when storage is low** (on by default): under 2 GB free on the phone, the cache is cleared.
- **Videos › Get original videos at once** (off by default; 2026-11-28, hen: "add option in settings to request the
  original video automatically"): off, a video someone sent opens playing its preview, and its original comes on the
  viewer's Original button; on, the original is asked for as the video opens, as before. A contact's or group's page
  overrides it under Original videos: As in Settings (the default, saying what that is now), Download at once, or Only
  when asked (`TalkSettings.originalVideosFor`; hen: "add download original video settings in contact settings screen,
  respect global, on, off").
- **Videos › Stream original videos** (off by default): an original video plays from the server and is never kept on
  the phone. A video bigger than the cache limit always streams.
- **My originals** (2026-12-06, hen: "the original will upload to server only when connected to charger and on wifi";
  "automatically upload original disabled by default"; `OriginalUploads.kt` in sharedLogic and androidApp):
  **Send where my pictures were taken** (in its own card, on by default, 2026-12-26, hen): the place, and a film's path,
  for everyone in the chat. Off, the originals go without them too. Only what is
  picked with + has its place; Android takes it out of what other apps share. Film live has its own pin.
  **Upload my original pictures** (on by default, 2026-12-11, hen: "images should upload the original by default"): a
  picture's original goes up at once, on any network, so it opens sharp for everyone. **Upload my original videos**
  (`uploadOriginals`, off by default): videos and files I share go up to the server by themselves; under it, while on, **Only on
  Wi-Fi while charging** (on by default; off, at once on any network). **When someone asks for an original**, a pick of
  four: On Wi-Fi or while charging (the default since 2026-12-22, hen: "when charging or on wifi", "without the need for
  user approval": it goes up by itself then, on mobile data when charging off Wi-Fi), On Wi-Fi while charging (both), At once (any network), or
  Ask me each time (a notification asks). **Waiting to upload · N** (its MB) opens `WaitingUploadsScreen.kt`: my
  originals not on the server yet, newest first, "Video · 280 MB · Dana", how much is on the server with a teal bar,
  why it waits (Wi-Fi or charging, Wi-Fi and charging, your answer, going up now), and Upload now (any network). An upload stops when the
  phone no longer has what it needs (Wi-Fi, the charger) and goes on later from what the server has. A note says the originals stay on the
  phone until they go up.
- **On your server**: a note that what you share is kept there, encrypted so only the chat can open it; originals go
  up when someone asks for them, or by themselves with Upload my originals on, so they open even when this phone is off; when the server's 1 TB fills, what was
  fetched longest ago goes first, never an only copy. Its row **On the server** (2026-11-30, hen: "media uploaded to
  the server encrypted forever, with ability to manage it from client") opens `ServerFilesScreen.kt`: what of mine the
  server keeps (the server's `myFiles`, named from this phone's messages by `MediaSharing.serverFiles`), the total and
  how many items in how many chats, then a card per chat, the biggest chat first, its items the biggest first (20,
  then Show all): "Picture · 12 MB", the date it went up, and "Only copy" for an original the server has the only copy
  of (a picture shared into Talk from another app, uploaded when asked for or with Upload my originals, and its temporary
  copy deleted; the server never
  deletes it to make room). A file no message here names (a voice message, or one from before a reinstall) is "Voice
  message or file", under its chat or Other. Tapping an item asks "Delete from the server?" (an only copy says it
  can't be opened in full quality again) and Delete takes its previews and original off the server; the message and
  the previews people already have stay, and an original this phone can still read goes up again when asked for.

## Your server

Its own page (its row on Settings says "Connected · <host>" or the trouble). One card, all selectable to copy:

- The address the app reaches it at now (`host:port`), or "No server yet".
- Its state: "Connected", "Can’t reach your server right now" or "The server doesn’t accept this phone" (orange), or
  "Loading…" while checking.
- "Server ID T6DNBAM-IJR6WLU-…" in monospace once `serverInfo` told it, else "Server ID not known yet".
- "Version …" once the server answered.
- "Knows N addresses to find it again" ([design.md](../design.md), "Finding the server").

Under the cards of Settings and of App updates, the app's version ("Talk 0.1").

## App updates

Its own page (its row on Settings shows the first line). Where the app's update stands ("Talk is up to date", "Checked at 15:40"; "Checking for an
update…"; "Talk 1.2.0 is available", tap to update; "Downloading Talk 1.2.0… 40%"; "Installing…"; "Allow Talk to
install updates" when Android's Install unknown apps is off; "Update failed: <why>", tap to try again),
**Install updates automatically** (a switch, on: "When nothing is going on: no call or talk, the app closed. Off: a
notification, and you tap to update."), and **Check now** (asks the server, which watches the releases). A test (debug) build shows the same rows, for CI's newest build of main (debug-latest) instead of the releases; a test build of a branch, not yet in main, always waits for the tap. How updates work: [design.md](../design.md),
"App updates".

The Play build (from Google Play) has no switch: "Talk 1.5.0 is available", "Tap to update through Google Play"
(Play's dialog, which downloads in the background, or Talk's page in the Play Store while Play doesn't show the build
yet); "Downloading the update… 40%", then it installs by itself and Talk restarts; while a call or talk goes on,
"Talk 1.5.0 is ready to install", "Tap to restart Talk and finish the update." (it installs by itself after);
or "Talk is up to date", "Google Play installs Talk's updates."; and **Check now**. The home screen's card shows the
same (Update; nothing while it downloads; Restart only while the install waits).


- **Privacy › Show in Android Contacts** (2026-11-22, hen; off by default; asks for Contacts): a "Talk" account in
  the phone's Contacts holds one entry per paired contact, by the name shown in Talk, with **Talk to**, **Message**,
  **Voice call** and **Video call**, which open Talk (their push-to-talk screen, the chat, or a call). The entries are
  written from the contacts this phone keeps (2026-11-22: written from the screens' state, a sync at start removed
  them all), and adding the "Talk" account in Android's Settings › Accounts turns this on (or opens Talk to allow
  Contacts first). Android joins it with a phone contact of the same name, or
  it can be linked by hand in Contacts. Only the names go to Contacts; renames, new and removed contacts follow.
  Turning it off removes the account and its entries (`AndroidContacts`).

**How should the app refer to you?** (2026-11-23, hen; on Your details, under the email): Male, Female or Not set
(the default: wording without a gendered verb, never a slash form: כתיבה…, הקלדה…; style.md). Shared with contacts end to end with the profile (ProfileContent.gender), so
their phones write about this user in the right Hebrew form (כותב / כותבת: typing, writing, talking, read up to here,
notifications, the widget and the car); several people at once take the plural. On Android 14+ the app's own words to
this user follow it too (values-iw-masculine / values-iw-feminine, GrammaticalInflectionManager). English is unchanged.
Asked once as a card at the top of the Talk screen's list (on Chats until 2026-12-02) for those who never chose (✕ dismisses it).
