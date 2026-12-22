# Camera test (debug builds only)

The first step of **Film live** (2026-12-21, hen: "take a video in full quality and stream it as preview quality live,
like a concert or event ... and at the end to save the original video"). It answers what a phone manages before the
screens are built: 4K HDR and a 1080p preview at the same time, their colours, the heat and the battery. Nothing is
sent.

## What Film live will be (decided 2026-12-21)

- Talk's own camera, never the Galaxy camera app or a shared screen. The film is encoded twice at once: the original
  (4K HDR H.265) stays on the phone, the preview (1080p, as a sent video's: H.265 at 5 Mbit/s, in
  HDR too: 2026-12-22, hen) goes to the server.
- In the chat it is a video bubble. It downloads only while someone plays it, starts at the live moment, and can be
  played back from the start. When filming ends it is an ordinary video.
- The preview isn't sent through the talk room: it is an open file on the server (`Blob-Open`, `?follow=1`), which
  grows while it is filmed.
- It starts from "Film live" in the chat's + menu (hen chose C of Fable's mocks): slide to start, hold Stop to end.

## The test

"Talk camera test" on the phone's home screen, or
`adb shell am start -n com.chencohen.ptt/.filmtest.FilmTestActivity`. It runs in the UI lab's process, where the app
starts nothing. **Film** starts, **Stop** ends; leaving the screen ends it too, and what was filmed is kept. Both films
go to the gallery, Movies › Talk camera test: "… original 4K HDR.mp4" and "… live 1080p HDR.mp4".

The screen is hen's chosen design (A of Fable's camera mocks, 2026-12-22; drawing and spec in the project's files,
`camera-final/`), with what isn't built yet left out: who it goes to, who is watching, messages, sending a photo.

- **Below**, always in the same place: Focus, Light, Colour, ISO and Shutter, the zoom, and the slide that starts the film and turns
  into Stop (held for 0.4 seconds; a second felt slow). Beside Stop, Mark and Photo. Sideways they are three columns at the right.
- **The five buttons** are round, close together, with no names (hen, 2026-12-22; first drawn in the project's files,
  `camera-slide/`). Under each icon is the value there is now, also while the camera sets it: focus 0 near to 100 far, light in
  stops, colour -100 cool to +100 warm, ISO, and the shutter's time. White is set by hand; a padlock is locked.
- **Press a button and slide on** with the same finger: its slider opens and the value moves from where it was, 160 dp for the whole
  scale, right or up for more; resting at the screen's edge goes on. Lifting closes it. Pulling the finger to the slider
  gives Auto (further: Colour's Lock). The zoom's buttons do the same. A tap opens the slider and leaves it open. The
  rules are `film/HandSlide.kt`.
- **A ruler** opened by a tap lies above them, or stands beside them sideways, and leaves three seconds after the last touch: the zoom's dial too, by
  holding a zoom button half a second. Auto, or two taps on a white button, gives the control back to the camera.
- **On the picture**: a tap sets focus and light for that spot; a long press also locks both, until a tap; two fingers zoom.
  While a ruler is open a tap only puts it away and changes nothing (hen, 2026-12-22).
- **Above**: before filming, the pill with what is set for the whole film (a tap anywhere on a row turns its switch), and the room left. While filming, the time
  (a tap opens the live film's card), the sound's level, left and right (hen, 2026-12-22; orange once it distorts), and the time left when it is under 15
  minutes. After four seconds untouched it all dims; Stop, Photo, Mark and Resume still answer at once.
- The places are in sharedLogic, `film/FilmPlaces.kt`; the zoom's scale in `ZoomDial.kt`, a touch's place on the sensor
  in `FilmSpot.kt`, the room for filming in `FilmRoom.kt`, all tested. The screen (`FilmScreen.kt`, `FilmRuler.kt`,
  `FilmLook.kt`) knows nothing of Android's camera, only `FilmState` and `FilmActions`. English and left to right only.

| Control | Tag |
|---|---|
| The slide, Stop | `film-start`, `film-stop` |
| The picture | `film-view` |
| Zoom (.6, 1, 2, 3, those the phone has), its dial | `film-zoom-<n>`, `film-zoom-scale` |
| Focus, light (-2 to +2), colour, ISO, shutter: the button, the ruler, back to Auto; also while filming | `film-focus`, `film-light`, `film-warmth`, `film-iso`, `film-shutter`, and `…-scale`, `…-auto` |
| Colour lock (white balance), on its ruler | `film-warmth-lock` |
| Photo (Pictures › Talk camera test), Mark and its Undo | `film-picture`, `film-mark`, `film-mark-undo` |
| Before filming: the pill, stream live, the original's bitrate, HDR, pictures a second, the sound's quality, grid | `film-settings`, `film-live`, `film-original-10` / `-30` / `-50` / `-80`, `film-hdr`, `film-fps-30` / `-60`, `film-sound-128` / `-256` / `-best`, `film-grid` |
| Before filming and during it: stabilizer, natural sound, test numbers | `film-steady`, `film-natural`, `film-show-numbers` |
| While filming: the chip, Pause, Resume, the live film's bitrate | `film-live-chip`, `film-live-pause`, `film-live-resume`, `film-live-5000000` / `-3000000` / `-1500000` |
| The location: how exact, off or on | `film-place` |
| What is told: the camera, what was saved, the room, the time left, the sound | `film-camera`, `film-message`, `film-room`, `film-time-left`, `film-sound` |

The log (`adb logcat -s FilmTest`) has what the camera offers, each way it refused, the numbers every 10 seconds, and
a summary line at the end.

## How it works

- **Two camera outputs running** (`Filmer`): the original's encoder, and one 1080p picture. Three and four stalled the S25's
  front camera in push-to-video. `LivePicture` draws that one picture with the GPU on the screen and into the live
  encoder, at most 30 a second. A third output is used only by the request that takes a photo while
  filming: the largest the sensor gives, 4:3 (12 megapixels on the S25; hen, 2026-12-22: not a 4K one), else 4K, else none,
  and the screen says which.
- **HDR** is HLG (10 bits, BT.2020), which every phone with HDR for apps must offer. Both films
  are HDR: the camera gives both outputs in HLG, and `LivePicture` passes it into the live encoder as it is, 10 bits a
  colour; only the picture on the screen is made ordinary. With Live HDR off (or refused) the live film is ordinary,
  from the camera when it can give both kinds together, else made so by `LivePicture`'s shader.
- **A photo is HEIC, compressed once** (hen, 2026-12-22: "but do not reencode"). The S25's camera gives apps no HEIC, so `HeicPhoto`
  asks it for the picture before any compression and gives that to the phone's HEIC encoder; `film/PhotoExif.kt` writes its time, place
  and light. A photo is turned as the phone is held when it is taken, also when the film keeps another turn; that is said in both places a HEIC has for
  it, because the gallery goes by the photo's EXIF (it showed the first ones sideways). If the camera refuses that beside both films, or a photo fails, the camera's own JPEG is taken, as it comes.
- When the camera refuses something it is asked for less, in this order: a JPEG photo, a 4K photo, no photos, without steadying, without HDR, 30 a second.
  The screen says what it got.
- **The stabilizer** is the camera's own. Turned while filming, the picture jumps (it crops to steady) and may stop for a
  moment: the numbers and the log say the longest gap between two pictures in the two seconds after. The S25 stops for about 0.6 s
  each time, in both films (2026-12-22), so it is better chosen before filming.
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
  A film begins with a point that says "not known" when there is none yet. The map that follows the film comes with Film live.
- **The pin at the top** (hen, 2026-12-22: "i want to see the location accuracy on screen and toggle") says to within how many metres the place is
  known; a tap turns the location off or on for both films and the photos, also while filming. Off while filming, the track says "not known"
  from there on; the starting place already written stays.
- **The live film's file is Talk's own writing** (`film/LiveMp4.kt`): an MP4 in fragments of about a second, each starting with a key picture and
  saying for itself what is in it, so it can be sent and watched while it grows. The test writes those same bytes to its live file.
- **Natural's two sides**:
  The S25's natural source seems to give the same sound left and right, so turning Natural on before filming listens to each source for half
  a second (`SoundProbe`, kept nowhere, told in the log) and takes the unprocessed one when it has two true sides.
- **Without a live film** (hen, 2026-12-22: "i want to be able to record video without streaming"): Stream live, the first switch before
  filming, off. Then only the original is encoded and written.
- **Pausing the live** keeps its pictures and sound out of the live film; the original goes on whole. **Marks** are only
  listed in the film's summary for now.
- The original is 10, 30, 50 (the default) or 80 Mbit/s: about 5, 14, 23 and 36 GB an hour. The server takes files up to
  `max_blob_mb`, 20 GB by default, so a long original needs that raised.
- The numbers also say how long the free space lasts at the chosen bitrates (and the battery, once a film has used 2%),
  and the sound's loudest moment in the last second, left and right, with how often it hit full level. Android gives apps no volume
  for the microphone, so whether a loud hall distorts has to be heard.
- It stops by itself when the phone has under 3 GB left, or an encoder, a file or the microphone fails.

## Wanted in Film live's camera (hen, 2026-12-22: "all suggestions are good ideas")

Sliders for focus, light and colour, and a tap on the picture for focus and light; a sound level; the time left; a colour lock; pausing
the live while filming goes on; marking a moment viewers can jump to; the speed it is sent at and how many seconds the server is behind; the chat's messages shown briefly while filming.
The original's bitrate is chosen before filming (10, 30, 50, 80 Mbit/s); the live one goes between 5, 3 and 1.5 by itself.

Later (hen, 2026-12-22): lossless sound, only if it can be inside the film. Sound and picture are never saved as separate
files, so a phone is offered only the sound qualities its encoder can put in the film.
