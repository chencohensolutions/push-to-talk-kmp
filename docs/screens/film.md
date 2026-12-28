# Film live

hen, 2026-12-21: "take a video in full quality and stream it as preview quality live, like a concert or event ... and also to a
group ... and at the end to save the original video". Talk's own camera films twice at once: the original (4K HDR H.265) stays in this
phone's gallery, Movies › Talk, and a live film (1080p HDR H.265, at most 5 Mbit/s) goes to one chat while it is filmed. Never the Galaxy
camera app or a shared screen.

## Filming

**+ › Film live** in a chat (`chat-attach-film`) opens the camera, a screen of its own (`ui/film/FilmActivity` over `FilmCameraActivity`).
Slide to go live, hold Stop to end. Leaving the screen or locking the phone ends the film too; Back does nothing while filming, so a hand at the
edge can't end it. What was chosen is remembered (`FilmKept`), but never that the live film was off.

- **Whom it is streamed to** (hen, 2026-12-26: "when filming live i want to see which contact or group im streaming, it said only 'live'"): the contact's or
  group's name is in the teal pill with the time, "LIVE 12:40 · Family", which stays readable when the rest dims. A long name is cut there, and the pill's card has it whole. While the live is
  paused, "Live to Family" is under the time instead. Filming only the original, no name shows.
- **"4.8 Mbit/s · 0.6 s behind"** under the time (hen: "i want to be able to see the streaming speed, and how much seconds the server
  behind"): what goes up now, and how long ago the newest moment the server has was filmed. A fifth of a second is sent as soon as it
  is filmed, so about half a second is usual. Orange when it keeps falling behind.
- **"Battery 38.5°C · 72% of the heat limit"** under that, also when nothing is streamed (hen, 2026-12-22: "while recording live stream i want
  to see the temperature values"): Android lets an app read the battery's temperature only; for the rest of the phone it says how near it is
  to the heat where it slows the phone down hard (100%). Read every ten seconds, orange from 90% or once Android itself warns. What a phone
  doesn't say is left out. The rule is `film/FilmHeat.kt`, tested; the tag `film-heat`.
- **Who watches, and how far behind the stage** (hen, 2026-12-22: "i want to be able to see each user that viewing with the delay he watch"):
  under that, a small face for each, ringed in their colour, with the seconds on a solid tag under it, never dimmed (hen, 2026-12-28: "i want to see who connected with small face
  and the delay, and don't make this half transparent"; of Fable's designs hen chose B, project files `live-viewers/`): "1.8" in white, orange from 5 seconds, a grey clock "4:50" for
  who went back a minute or more, a pause sign for who paused. Six faces, upright four while someone pushes, who needs the other side; in the order they came,
  the rest are "+8". Who just came shows their name and a teal ring for 3 seconds, who just left their name struck (`media/live/WatchFaces.kt`, tested; `ui/film/FilmWatchers.kt`).
  A tap, also the first one on a dimmed screen, opens the card under the time, which has everyone by name, "1.8 s behind". A phone that watches says where in the film it is when that
  changes and every ten seconds (`WatchingContent`, end to end, live only; `media/live/LiveViewers.kt`), and one not heard of for 25 seconds is gone.
  Who hides being online isn't shown, nor who has an older app.
  Beside it is **how many MB of the film their phone hasn't downloaded** (hen, 2026-12-22: "i want also to know how much mb each user missed
  downloading"): what was filmed before they came, what they jumped over and what they are behind. Their phone counts what it read (a piece read
  twice counts once, for as long as the app runs) and says it with its place; this phone takes it from what the server had then. Under 1 MB nothing is said.
- **A push while filming** (hen, 2026-12-22: "i want to be able to receive video push while filming and streaming", then "Silent, tap to hear"; 2026-12-24: "i want to
  view it on the screen, not as a notification"): who pushes in the film's chat is drawn by the camera itself, so it needs no right to show over other apps, and
  neither the floating window nor a heads-up notification comes for them (`OnFilm`). One is large (72 by 96, with a ring in their colour and their time), two more are small
  beside it, the rest are counted. The first with a picture is the large one and stays until they stop; a tap on a small picture makes it the large one
  (`media/live/LivePushes.kt`, tested). A voice alone is a face. In a group a picture that comes only by the clips is a face until the talk room has it.
  **Hear pushes aloud** (`film-hear`; hen, 2026-12-28: "all the users should hear it on speakers, also the streamer ... it should enabled by default"; before that they were
  silent until a tap): who pushes in the chat the film goes to live plays on this phone's speaker at once. The speaker is beside the microphone, so their voice is in both films too,
  and who watches hears it again about two seconds later, through the film; the switch says so. It is before filming under **Stream live**, in the card under the time, and a tap on
  who pushes turns it, which their picture shows by a speaker or a crossed one. It stays as it was left. Off, a push never heard stays unheard in its chat, to play later, with a silent notice, and
  its talker sees what they see for a phone on silent. With wired or Bluetooth earphones pushes always play and there is nothing to turn (Android says a Bluetooth speaker the same way).
  **What a push said is a comment on the film** (hen, 2026-12-28: "it should sent as a reply"): its words, which the talker's phone sends, are a reply in the film's thread with a small microphone,
  so who films reads them on the picture and no notification comes for them. Any push that was said in the chat while the film was live, also by who doesn't watch it (`LiveComments.filmed`).
  While the camera is open talk plays as media, not on the call volume, so the phone's sound isn't turned to a call's under the film's microphone. The rules are `talk/FilmHush.kt`.
  A push in another chat, and any push while only the original is filmed, shows in the floating row over the camera as over any other app, silent until a tap unless earphones are on.
- **The live quality** goes between 5, 3 and 1.5 Mbit/s by itself (`LiveSpeed`): down as soon as the server falls behind, up after 20
  seconds with room for more; the card's choice is the most it may be.
- **A lost connection loses nothing.** The film is sealed into a file here and goes up from there, so the server falls behind and
  catches up. What is left when filming ends goes on in the back, with the sending notification. If the app dies while filming, the live film ends where the
  server has it, and the original, whose file is only whole at its end, is lost.
- **Stream live** off: only the original is filmed, and nothing is written in the chat, the message neither.

## A message with the film

hen, 2026-12-26: "suggest a ux to add a message to the stream, before streaming"; chosen of three: Fable's A
([sideways](mocks/live-message/a-box-sideways.png), [upright and live](mocks/live-message/a-box-upright-and-live.png)). Left empty, all is as without it.

- **The box** is the chat's resting one, dashed in my colour there, with a pen and "Message to Family…": sideways at the lower left, where the comments'
  buttons are once it is live, with the line that says how to start over it; upright just over the slide and as wide, in the place of "The original stays on
  this phone". Upright the round buttons and the zoom stand 20 dp higher for it, also while filming, so nothing moves under a thumb as the film starts.
  It is there while **Stream live** is on: with only the original filmed nothing is written in the chat. Turned on again, the words are still there.
- **Writing**: a tap opens the screen the comments have, the whole picture small over the keyboard, with "Goes to Family with the film" over the box. The slide isn't there, so nothing
  starts by mistake. Send on the keyboard only closes it, and nothing is sent yet; the arrow in the box begins a new line. Back, the keyboard put away or a tap on
  the small picture close it too, and the words stay.
- **Written**, it is my bubble, as small as a comment's: two lines at most, the rest cut with "…". A tap writes on, the ✕ beside it takes the message off. Sideways "Goes with the film ·
  tap to change" is under it, in plain words.
- **The slide sends it with the film.** It is the film's own words, as a picture's caption is (`MediaContent.caption`, so an older app shows it as one): in the film's bubble under the
  video's row, in the chat list, and in the live film's notification ([notifications.md](notifications.md)). It isn't a reply in the film's thread. Over the live film it is the first
  bubble among the comments, on the camera and on the full screen of who watches, and it leaves with them; a tap on it writes a comment to everyone.
- **What was in the chat's box comes along** (hen: "if text was already in the message before opening live screen fill that text in the message in the stream screen"): with **+ › Film
  live** the words leave the box and are the message, written already.
- **The chat's box is empty after** (hen: "don't forget to empty the textbox after stream ends and exit streaming screen"). Left without streaming, or with only the original filmed, the message
  as it is then goes back into the box; one taken off with ✕ doesn't. A comment not sent as the film ended is in the box as before, and a message written after that film comes under it.

What goes, and what comes back, is `film/FilmMessage.kt`, its places are `FilmPlaces.messages`, both tested; the screen is `ui/film/FilmCaption.kt`. The camera holds the words (`FilmState.caption`) until
its film begins, so a film that couldn't start doesn't lose them.

| Control | Tag |
|---|---|
| The resting box; written: the bubble, its ✕ | `film-caption-box`; `film-caption`, `film-caption-clear` |
| Writing: the box, its new line, the small picture | `film-caption-write-box`, `film-caption-write-line`, `film-write-back` |

## In the chat

A message with a video, sent once there is something to play. It plays by itself in silence while it is looked at, as every video in the chat (conversation.md, "Videos play by themselves"; until 2026-12-23 it waited for Play), with the same speaker in its row; nothing is downloaded but while it plays, and it stops when it
is scrolled away, when the chat is left and when the app is (hen: "when user exit the app he stopped downloading").

- **While it is filmed**: a teal "LIVE 12:40" in the bottom corner of its first picture (the top of an upright one is scrolled away as the chat opens), and the row every video has inside the bubble under it (`FilmRow` over `VideoRow`): Play, where it is, a bar whose right end is now, and Live.
  Play starts at the live moment, with sound. A finger on the bar goes anywhere since the start; Live is teal words while it is now, and a white button back to now once it isn't. On the full screen it stands in the deck ([viewer.md](viewer.md), "A video's controls").
- **Nothing new came**: the picture holds and says whose connection it waits for, or that they paused the live. It goes on by itself.
  After waits a live viewer is a little further behind, so it plays 5% faster until it is close again ("The delay", under).
- **Over**: the line over it, with the place and the time, ends with "Streamed live" ("Tel Aviv · Yesterday 18:40 · Streamed live"), so it is told from
  an ordinary video (hen, 2026-12-22: "i want some indication in the bubble that it was a live stream"; 2026-12-26: "in the header, near the location and
  time instead of a pill on the video"). Nothing is over its picture. Sent on among other pictures, the film has it in the strip right above itself. Its length is in the row under it, and it plays as any video. Its original can be asked for (Info) once it is whole.
- **Full screen** (`FilmPage`, `FilmBar`): the same film at the same moment, since there is one player in the app (`FilmPlays`).
  In the chat a film can stand twice, in its bubble and over its thread's latest part: the one tapped has the moving picture, or the one
  more on the screen once it shows over twice as much (`FilmSeats`; 2026-12-22, hen: "the video freezes i can hear audio"). The other shows its still picture.
  My own film opens as its original, by a player of its own: it goes on from where the bubble was, and closed, the bubble gets that player and plays on (hen, 2026-12-22; `VideoHandOver`).
  "Live · started 21:04", then "Dana finished filming".
- **Push over the live film** (hen, 2026-12-22: "maybe add push button when viewing live?", "i want to be able to see their expressions"): on the
  full screen the chat's own Push, with its camera and lock halves, is over the controls while someone else's film is live (`ui/contacts/FilmPush.kt`). It comes and goes with them,
  and stays while I push, with my own picture over it when I send video. The film plays softly here meanwhile. Who films sees and hears it as any push while
  filming. Only when the film was opened from its chat, which stays under it and keeps the push going. Upright with black under the film it stands beside the comment's box and stays when the controls go.
- **Marks** are yellow lines on the bar; a finger let go beside one lands on it.
- **The place** (hen, 2026-12-22) is a line over the controls, naming where the film is at this moment. A tap opens the way it was filmed along,
  north up, with a dot that moves with the film; a tap on the way goes to that moment. It is drawn by Talk (`FilmMap`), without streets: a map
  server would learn where it was. "Open in Maps" hands the one place to the phone's map app.

| Control | Tag |
|---|---|
| The live label, the row, Play, the bar, "Live", back to live | `film-live`, `film-row`, `film-play`, `film-seek`, `film-now`, `film-to-live` |
| Why it holds | `film-held` |
| Push on the full screen (its button is `chat-push`), my picture over it | `film-push`, `film-push-me` |
| The place, the way | `film-place-line`, `film-way` |

**How it goes** (sharedLogic `media/live/`): `LiveMp4`'s fragments are sealed as any clip and sent to an open blob; beside it an index blob of sealed lines
(`LiveEntry`) says where each second begins, how far the film is, marks, pauses and places. The message's item has `live` (`LiveContent`) and a clip that grows; an edit of the
item says when it ended, and later the original's hash. The server sees only two growing files. `LiveSend` sends, `LiveWatch` reads, `LiveFilms` is the
chat's side. The film has no table to seek by inside, so `FilmPlay` gives Media3 the index instead (`FilmExtractor`).

**The delay** (hen, 2026-12-24: "can you improve the latency of live streaming? it is 4 second delay minimum"). A whole second used to be filmed before any of it was
sent, and who watched began two to three seconds behind that. Now about two seconds are meant, from the stage to the other phone's screen:

- The film goes in fragments of a fifth of a second (`LiveMp4`). A picture to start from still comes once a second, and only those have a line of
  their own (`PART`); the others move the film's end on (`MORE`, which an older app passes over: it watches as before, but has no small pictures over its bar). A sealed chunk is 64 kB and goes once it
  is full, which adds up to 0.1 s at 5 Mbit/s and 0.3 s at 1.5.
- The film and its index go up side by side, neither waiting for the other's answer (`LiveSend`).
- Who watches starts 1.2 seconds behind what the server has, at that very moment and not at the second's beginning, and begins to play with 0.3 seconds in hand
  (`filmLoadControl`). The start's own time is caught up at 5% faster.
- Each time the picture had to wait, it stays 0.6 seconds further behind, 4.2 at most, and comes back closer after half a minute without waits (`LivePace`): a poor
  connection gets more delay, not a picture that keeps stopping. A film from an older app, which comes a second at a time, keeps the old distance.
- The index is read whole before the start (`LiveWatch.follow`), so a long film doesn't begin at where its first lines end.
- The film's start is when its first picture was filmed; it was when the file was made, a little before, and every "behind" said that much too much.

Not built: the chat's other messages while filming, a film exported with its way as GPX, and iOS (neither the camera nor watching; what it shows of such a message is untried).

## Comments on the picture

hen, 2026-12-24, after several rounds of Fable's mocks ([scroll-spec.md](mocks/live-reactions/scroll-spec.md), [type-spec.md](mocks/live-reactions/type-spec.md)): "the bubbles should
look similar to chat bubbles but more compact ... i want to be able to scroll in the comments ... toggle the scroll view to hide the messages, when hidden, i want to see some
indication that someone messaged". What is written on a live film shows over it, for who films and for who watches it on the full screen from its chat. A comment is a reply in the
film's own thread, so it stays in the chat after. The message that went with the film is the first of them. Only this film's comments show, only while it is live; the chat's other messages come as notifications as always.

- **The bubbles** are the chat's, small: one line or two, in the writer's colour in that chat (the dark page's grey where none was chosen), see-through, their words solid
  ("the text itself is not transparent, only the bubble"). The writer's face is beside the first of a run; mine are at the end without one. No name and no time.
  Over a bright picture a bubble is darker and more solid (`CommentShade`): the picture under them is looked at once a second, a few points of it.
- **The list** holds about four, three when filming upright. A new one pushes the others up. It fades out at the top, and at the bottom too while scrolled back. A
  drag on it scrolls; nothing moves by itself meanwhile, and a small sign with the newest writer's face and how many came goes to the newest. Left alone for 20 seconds it goes there by itself.
- **They go away for now** after 15 seconds with nothing new, with a tap on the picture (which still does its own: the camera focuses there, the viewer's controls turn), or pulled
  down past the oldest. The next comment brings them back. One that came within the last second isn't sent away by a tap: it wasn't read yet.
- **The button at the left hides them** until it is tapped again, also in the next film. Then nothing shows over the picture, and the button has the newest writer's face and how many wrote; its edge
  lights once for each. My own comment shows for four seconds. **Comments on the picture** in the card under the time is the same switch.
- **Writing**: the pen (upright on the full screen, the box under the film) writes to everyone, a tap on a comment answers it: the answer's bubble has a small arrow and that writer's face
  (`ReplyRef.comment`; an older app shows it as any reply in the thread). Send on the keyboard sends, the arrow in the box begins a new line. On a keyboard with keys, Enter sends and Shift+Enter breaks the line, as in the chat. With Settings › Talk › Enter sends the message off, it is the other way round and the box's button sends (`film-comment-send`); the message that goes with a film keeps its own way.
  While filming, the camera's whole picture stays in view, small, over the keyboard, with the comments and who pushes beside it, and filming goes on; Stop isn't there, so it can't be
  touched by mistake. A tap on another comment answers that one instead, on the same one everyone. Back, the keyboard put away or a tap on the small picture close it, and the words wait: the pen has a red dot.
  Not sent when the film ends or is left, they are in the chat's own box, under what is written there already.
- **Who pushes, for who watches**: with their picture (96 by 128 upright, 60 by 80 sideways, in the black beside the film), two more small, the rest counted. All are heard, the film is soft meanwhile, and they show also without the
  controls. They take no touches. The app's call at the top doesn't show that chat meanwhile (`OnFilm.watched`), so nobody is there twice; my own picture and my Stop are at Push.
- Upright nothing lies on the film when there is black over and under it: the comments are over it, the button, the box and Push in a row under it. Sideways the two buttons are in the black at the left.

When they are seen, what was missed and what a tap does are `media/live/LiveComments.kt` (`CommentView`), where everything is `film/FilmTalkPlaces.kt`, both tested. The
screens are `ui/film/FilmComments.kt` (`FilmTalk`), `ui/film/FilmPeople.kt` and `ui/media/FilmWatch.kt`. In Hebrew the list and its buttons keep their place, and the sides inside it turn.

| Control | Tag |
|---|---|
| The list, a comment, the sign to the newest | `film-comments`, `film-comment`, `film-comments-newest` |
| Hide or show, its switch in the card | `film-comments-hide`, `film-comments-switch` |
| The pen or the resting box, the box, its new line | `film-comment-write`, `film-comment-box`, `film-comment-line` |
| The small picture while writing | `film-write-back` |
| Who pushes: large, small | `film-push-large`, `film-push-small` |

## The camera

The screen is hen's chosen design (A of Fable's camera mocks, 2026-12-22; drawing and spec in the project's files,
`camera-final/`), with what isn't built yet left out: the chat's messages, sending a photo.

- **Below**, always in the same place: Focus, Light, Colour, ISO, Shutter and the stabilizer, the zoom, and the slide that starts the film and turns
  into Stop (held for 0.4 seconds; a second felt slow). Beside Stop, Mark and Photo. Sideways they are three columns at the right.
- **The buttons** are round, close together, with no names (hen, 2026-12-22; first drawn in the project's files,
  `camera-slide/`). Under each icon is the value there is now, also while the camera sets it: focus 0 near to 100 far, light in
  stops, colour -100 cool to +100 warm, ISO, and the shutter's time. White is set by hand; a padlock is locked.
- **Press a button and slide on** with the same finger: its slider opens and the value moves from where it was, 160 dp for the whole
  scale, right or up for more; resting at the screen's edge goes on. Lifting closes it. Pulling the finger to the slider
  gives Auto (further: Colour's Lock). The zoom's buttons do the same. A tap opens the slider and leaves it open. The
  rules are `film/HandSlide.kt`.
- **A ruler** opened by a tap lies above them, or stands beside them sideways, and leaves three seconds after the last touch: the zoom's dial too, by
  holding a zoom button half a second. Auto, or two taps on a white button, gives the control back to the camera.
- **On the picture**: a tap sets focus and light for that spot; a long press also locks both, until a tap; two fingers zoom.
  The light is measured by a third of the picture's width around the tap, the focus by a tenth, and once the phone points elsewhere (24 degrees
  at zoom 1, less zoomed in, for 0.7 s) both go by the whole picture again (hen, 2026-12-22: "over exposed or too dimmed": a tap's little spot
  had gone on deciding all the light until it was changed). The rule is `film/LookAway.kt`, tested.
  While a ruler is open a tap only puts it away and changes nothing (hen, 2026-12-22).
- **Above**: before filming, the pill with what is set for the whole film (a tap anywhere on a row turns its switch), the room left, and whom it goes to: a
  tap there turns Stream live off and on. While filming, the time
  (a tap opens the live film's card), the sound's level, left and right (hen, 2026-12-22; orange once it distorts), and the time left when it is under 15
  minutes. After four seconds untouched it all dims; Stop, Photo, Mark and Resume still answer at once.
- **A pill with an edge is a button; words with nothing round them only tell** (hen, 2026-12-22: "its misleading that the time and chat
  name is not clickable, it looks like other clickable pills"; Fable's A, the project's files, `camera-pills/`, with C's stabilizer by the thumb). Off, a button is grey
  on a thinner ground with its sign crossed. The room, the quality while filming and how it goes up are plain words, orange when they warn.
- **All of the film on the screen, or the screen filled** (hen, 2026-12-22: "add a way to toggle and show the full video"): the film is 16:9 and the
  phone longer, so a filled screen hides about 9% at each side (sideways above and below). The pill "Cropped" / "Full video" changes it, also while
  filming; the films never change. It is kept, and isn't there on a 16:9 screen.
- **Front or back camera** (hen, 2026-12-22: "is it possible to switch front and back camera while recording?"): the round button with two arrows at the
  end of the zoom's row, sideways under it, before filming and during it. The film goes on in the same files, and its sound without a break. The
  front camera is seen as in a mirror; the films and photos are not mirrored. Focus, light and the rest go back to Auto, and the zoom to 1.
- **The grid** is at the golden ratio (hen, 2026-12-22), 38.2% and 61.8% of the film's picture, not of the screen.
- The places are in sharedLogic, `film/FilmPlaces.kt`; the zoom's scale in `ZoomDial.kt`, a touch's place on the sensor
  in `FilmSpot.kt`, the room for filming in `FilmRoom.kt`, all tested. The screen (`FilmScreen.kt`, `FilmRuler.kt`,
  `FilmLook.kt`) knows nothing of Android's camera, only `FilmState` and `FilmActions`. It lies left to right in every language, as cameras do.

| Control | Tag |
|---|---|
| The slide, Stop | `film-start`, `film-stop` |
| The picture | `film-view` |
| Zoom (.6, 1, 2, 3, those the phone has), its dial | `film-zoom-<n>`, `film-zoom-scale` |
| Front or back camera | `film-flip` |
| Focus, light (-2 to +2), colour, ISO, shutter: the button, the ruler, back to Auto; also while filming | `film-focus`, `film-light`, `film-warmth`, `film-iso`, `film-shutter`, and `…-scale`, `…-auto` |
| Colour lock (white balance), on its ruler | `film-warmth-lock` |
| Photo (Pictures › Talk), Mark and its Undo | `film-picture`, `film-mark`, `film-mark-undo` |
| Before filming: the pill, stream live, the original's bitrate, HDR, pictures a second, the sound's quality, grid | `film-settings`, `film-live`, `film-original-10` / `-20` / `-40` / `-80`, `film-hdr`, `film-fps-30` / `-60`, `film-sound-128` / `-256` / `-best`, `film-grid` |
| The stabilizer: its button, and in the panels | `film-steady-button`, `film-steady-off` / `-optical` / `-digital` |
| Before filming and during it: natural sound, test numbers | `film-natural`, `film-show-numbers` |
| While filming: the chip, Pause, Resume, the live film's bitrate | `film-live-chip`, `film-live-pause`, `film-live-resume`, `film-live-5000000` / `-3000000` / `-1500000` |
| The location: how exact, off or on | `film-place` |
| Whom it goes to (turns the live film), its name while filming, how it goes up | `film-to`, `film-live-to`, `film-sending` |
| Who watches: on the picture, and in the live card | `film-viewers`, `film-viewer-<user>` |
| All of the film or a filled screen | `film-whole` |
| What is told: the camera (in the test), what was saved, the room, the time left, the sound | `film-camera`, `film-message`, `film-room`, `film-time-left`, `film-sound` |

The log (`adb logcat -s FilmTest`) has what the camera offers, each way it refused, the numbers every 10 seconds, and
a summary line at the end.

## How the camera works

- **Two camera outputs running** (`Filmer`): the original's encoder, and one 1080p picture. Three and four stalled the S25's
  front camera in push-to-video. `LivePicture` draws that one picture with the GPU on the screen and into the live
  encoder, at most 30 a second. A third output is used only by the request that takes a photo while
  filming: the largest the sensor gives, 4:3 (12 megapixels on the S25; hen, 2026-12-22: not a 4K one), else 4K, else none,
  and the screen says which.
- **HDR** is HLG (10 bits, BT.2020), which every phone with HDR for apps must offer. Both films
  are HDR: the camera gives both outputs in HLG, and `LivePicture` passes it into the live encoder as it is, 10 bits a
  colour. The screen shows the same HDR picture while filming (hen, 2026-12-22: "can the video displayed be accurate?") when the phone's screen
  has HDR; another screen, or Live HDR off, gets an ordinary one. With Live HDR off (or refused) the live film is ordinary,
  from the camera when it can give both kinds together, else made so by `LivePicture`'s shader.
- **A photo is Ultra HDR and joins the film's message** (2026-12-28; [series.md](series.md) has the photo itself), where the camera gives
  Ultra HDR beside both films; paused, or with only the original filmed, it goes to the gallery alone. Else:
- **A photo is HEIC, compressed once** (hen, 2026-12-22: "but do not reencode"). The S25's camera gives apps no HEIC, so `HeicPhoto`
  asks it for the picture before any compression and gives that to the phone's HEIC encoder; `film/PhotoExif.kt` writes its time, place
  and light. A photo is turned as the phone is held when it is taken, also when the film keeps another turn; that is said in both places a HEIC has for
  it, because the gallery goes by the photo's EXIF (it showed the first ones sideways). If the camera refuses that beside both films, or a photo fails, the camera's own JPEG is taken, as it comes.
- When the camera refuses something it is asked for less, in this order: a JPEG photo, a 4K photo, no photos, without the digital stabilizer, without HDR, 30 a second.
  The screen says what it got.
- **The stabilizer** (`film/FilmSteady.kt`) is Off, Optical or Digital (hen, 2026-12-22: "i want optical stabilizer also. add toggle
  button for stabilizer"). A tap on the round button after Shutter goes between Optical and off, before filming and during it (hen: "always toggle between
  optical and off, digital i can switch from menu"), also after Digital, and says what it did. Digital is chosen in the panels, which holding the button opens too. Digital asks for the steadying of every picture (`PREVIEW_STABILIZATION`), because the
  plain one is sure to steady only the original, not the live film and the screen; the plain one where the phone refuses it. It
  crops. Optical turns digital off and asks the lens to move. The S25 lists that for its main and zoom lenses but not for the
  camera that joins them, which Talk uses for the zoom, so the log says what the camera answers ("stabilizer
  asked …, the camera says …"). Its widest lens has none: the button is grey there and says None, and Optical is back with the next lens. On the S25 (2026-12-22) the lens listens: Off is neither, Optical the lens
  alone, Digital both together. Going to Digital stops the pictures for 0.7 s, Off to Optical for none; the numbers and
  the log say the longest gap. A camera without the one chosen uses the other.
- **From one camera to the other while filming** (`Filmer.flip`): one camera closes, then the other opens into the same films. A film's file
  has one turn for all its pictures, and the front camera lies otherwise than the back (on the S25 half a turn, held upright; none held sideways;
  `film/FilmTurn.kt`). Where they differ the original can't come straight from the camera: the one picture comes in 4K, and
  `LivePicture` draws it turned into the original's encoder, in 10 bits when the live film is HDR. An encoder takes only one kind of
  picture, the camera's own or drawn ones (the S25's dropped all the drawn ones that came after the camera's, and called it no error; 11 seconds of hen's second
  test film are missing in the original), so a new encoder goes on where the last one ended, in the same track, and when its heads differ it says them with each key picture.
  The encoder of drawn pictures says full range whatever it is asked, the camera's limited, so they are drawn squeezed into the limited range and the first heads stay true.
  When the original gets no pictures for 3 seconds the screen says so. With an HDR original and an ordinary live
  film it can't, and the button isn't there while filming. A camera that doesn't start gives the film back to the one before; when that fails
  too the film ends and what was filmed is kept. The log says the longest gap: 0.6 to 0.7 s on the S25, before the new encoder.
- **A picture while filming** asks for the camera's best noise reduction. It is still lit for one film picture's time
  only (1/30 s), so in a dark hall it has more grain than the phone's own camera app, which merges several.
  hen didn't want shots merged here (2026-12-22: "i think its ok now").
- **The live film's bitrate is kept even** (constant bitrate, where the encoder has it): with a variable one the S25
  spent 6.5 Mbit/s for 5. The original's stays variable.
- **The sliders** (sharedLogic `film/HandScale.kt`, tested): a tap sets the value under the finger; a drag left or right,
  from anywhere on the scale, moves the value it has as far as the finger goes; a buzz at the ends and at 0. They have no
  steps (hen, 2026-12-22: "the sliders should feel continuous", all the camera supports): focus, colour and zoom reach the
  camera as they are, light as the nearest of the camera's own (41 on the S25, 0.1 apart). The screen follows the finger at
  once; the camera is asked at most once a picture, with the last value.
- **ISO and the shutter's time** turn the camera's own light off (`CONTROL_AE_MODE_OFF`), which the camera only does for both
  together: taking one starts the other where the camera had it, Light waits, and Auto on either gives both back. The time is
  never longer than one picture's (1/30 s, or 1/60). The S25 has ISO 25 to 3200 and from 1/20000 s; its aperture is fixed on every lens.
- **The S25's widest lens (.6) can't focus**, so Focus is crossed out while the camera uses it.
- **The colour slider** turns the camera's white balance off and changes its red and blue from where the camera last
  had them, so the original, the live film and a picture all get it, and the colours also stay steady while it is set.
- **Sound**: the microphone once, stereo at 48 kHz, as a camcorder's (Talk adds no noise suppression, which ruins music),
  encoded for each film: AAC at 128, 256 or 512 kbit/s in the original, chosen before filming (hen, 2026-12-22; the best at
  first; the format's stereo limit is 576, the S25's encoder stops at 510, which it is offered), and at most 256 in the live one, which has to be sent. A microphone plugged in by USB is used before the phone's own.
- **Natural sound** (hen, 2026-12-22, before and during filming) takes Android's unprocessed microphone source, or where a
  phone has none (the S25) the voice recognition one, which should have no automatic level. A source can't be changed while it records, so
  the other one is opened beside it and takes over; what is missing between them is silence, and the log says how long.
- **The place** (hen, 2026-12-22) is written in both films and in the photos, where the gallery reads it; hen wants the
  live film to have it too, so the people it goes to can see where it was filmed. It is followed only while the camera is open. The one
  starting place, which the gallery shows, has to be known when filming starts (from the last five minutes); without the permission there is none.
- **The place as it changes** (hen, 2026-12-22: "suggest a way to store the location changing with time") is a third track in both films, beside
  the pictures and the sound: a point each second on the move, one in ten seconds standing still (`film/FilmPlace.kt`, `FilmPath`), under 1 MB an hour.
  Each has the time, the place, height, speed and accuracy, in Google's open camera motion format (CAMM, kind 6), so other programs can read it.
  A film begins with a point that says "not known" when there is none yet. Android's writer lets a track's last sample last as long as the one before it, so the gallery showed a film longer than it was;
  the last place is written twice more just before the end (`endPlaces`). Sent again as an ordinary video, its 1080p clip keeps the path too
  (2026-12-26, hen: "also the trace path location in video streams"; `Mp4Places`), unless Settings › Storage › Send where my pictures were taken is off.
- **The pin at the top** (hen, 2026-12-22: "i want to see the location accuracy on screen and toggle") says to within how many metres the place is
  known; a tap turns the location off or on for both films and the photos, also while filming. Off while filming, the track says "not known"
  from there on; the starting place already written stays.
- **The live film's file is Talk's own writing** (`film/LiveMp4.kt`): an MP4 in fragments of a fifth of a second, a key picture beginning one each second, each
  saying for itself what is in it, so it can be sent and watched while it grows. The camera test writes those same bytes to a file.
- **Natural's two sides**: the S25's recognition source gives the same sound left and right, and its unprocessed one, which it doesn't
  offer, two true sides (2026-12-22). So the first time the camera opens with Natural on, or it is turned on before filming, half a second of each source is listened to (`SoundProbe`);
  only the answer is kept (`FilmKept`), and the unprocessed one is taken where it has two sides.
- **Without a live film** (hen, 2026-12-22: "i want to be able to record video without streaming"): Stream live, the first switch before
  filming, off. Then only the original is encoded and written.
- **Pausing the live** keeps its pictures and sound out of the live film; the original goes on whole. **Marks** go to those
  who watch once Undo is gone (3.5 seconds).
- **What it starts with** is what hen had set (2026-12-22: "make optical as default, make all current camera as default"): 20 Mbit/s (10 until later that day, hen: "20 as default"), HDR
  in both films, 30 a second, the live film at 5 Mbit/s, Optical, Natural sound, the best sound quality, the place on. A phone
  keeps what was changed on it (`FilmKept`). Natural that nobody asked for goes off where it gives one sound on both sides.
- The original is 10, 20, 40 or 80 Mbit/s (hen, 2026-12-22; `FilmRoom.ORIGINALS`): about 5, 9, 18 and 36 GB an hour. A phone that
  kept 30 or 50 from before films at 40, one that kept 10, the default then, at 20. The server takes files up to
  `max_blob_mb`, 20 GB by default, so a long original needs that raised.
- The numbers also say how long the free space lasts at the chosen bitrates (and the battery, once a film has used 2%),
  and the sound's loudest moment in the last second, left and right, with how often it hit full level. Android gives apps no volume
  for the microphone, so whether a loud hall distorts has to be heard.
- It stops by itself when the phone has under 3 GB left, or an encoder, a file or the microphone fails.

Later (hen, 2026-12-22): lossless sound, only if it can be inside the film. Sound and picture are never saved as separate
files, so a phone is offered only the sound qualities its encoder can put in the film.
