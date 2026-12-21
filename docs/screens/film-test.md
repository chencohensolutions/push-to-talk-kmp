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

| Control | Tag |
|---|---|
| Film, Stop | `film-start`, `film-stop` |
| Lens (.6, 1, 2, 3, those the phone has) | `film-zoom-<n>` |
| The live film's bitrate, also while filming | `film-live-5000000`, `film-live-3000000`, `film-live-1500000` |
| HDR, the live film in HDR too, pictures a second (before filming) | `film-hdr`, `film-live-hdr`, `film-fps-30`, `film-fps-60` |
| The original's bitrate (before filming) | `film-original-10`, `film-original-30`, `film-original-50`, `film-original-80` |
| Focus (far to near), light (-2 to +2), colour (cool to warm), each with Auto; also while filming | `film-focus`, `film-light`, `film-warmth`, and `…-auto` |
| Colour lock (white balance), also while filming | `film-colour-lock` |
| Stabilizer, also while filming | `film-steady` |
| Take a picture while filming (Pictures › Talk camera test) | `film-picture` |
| What the camera agreed to; the numbers; what was saved | `film-camera`, `film-numbers`, `film-message` |

The log (`adb logcat -s FilmTest`) has what the camera offers, each way it refused, the numbers every 10 seconds, and
a summary line at the end.

## How it works

- **Two camera outputs running** (`Filmer`): the original's encoder, and one 1080p picture. Three and four stalled the S25's
  front camera in push-to-video. `LivePicture` draws that one picture with the GPU on the screen and into the live
  encoder, at most 30 a second. A third output, 4K JPEG, is used only by the request that takes a picture while
  filming; when the camera refuses it, filming goes without it and the screen says so.
- **HDR** is HLG (10 bits, BT.2020), which every phone with HDR for apps must offer. Both films
  are HDR: the camera gives both outputs in HLG, and `LivePicture` passes it into the live encoder as it is, 10 bits a
  colour; only the picture on the screen is made ordinary. With Live HDR off (or refused) the live film is ordinary,
  from the camera when it can give both kinds together, else made so by `LivePicture`'s shader.
- When the camera refuses something it is asked for less, in this order: without pictures while filming, without steadying, without HDR, 30 a second.
  The screen says what it got.
- **The stabilizer** is the camera's own. Turned while filming, the picture jumps (it crops to steady) and may stop for a
  moment: the numbers and the log say the longest gap between two pictures in the two seconds after, and how many were lost.
- **A picture while filming** asks for the camera's best noise reduction. It is still lit for one film picture's time
  only (1/30 s), so in a dark hall it has more grain than the phone's own camera app, which merges several.
- **The live film's bitrate is kept even** (constant bitrate, where the encoder has it): with a variable one the S25
  spent 6.5 Mbit/s for 5. The original's stays variable.
- **The sliders** (sharedLogic `film/HandScale.kt`, tested): a tap sets the value under the finger; a drag left or right,
  from anywhere on the scale, moves the value it has, 0.4 of the finger's way, for small changes; a buzz at the ends
  and at 0.
- **The colour slider** turns the camera's white balance off and changes its red and blue from where the camera last
  had them, so the original, the live film and a picture all get it, and the colours also stay steady while it is set.
- **Sound**: the microphone once, as a camcorder's (no noise suppression, which ruins music), encoded once (AAC 256
  kbit/s, stereo) into both files.
- The original is 10, 30, 50 (the default) or 80 Mbit/s: about 5, 14, 23 and 36 GB an hour. The server takes files up to
  `max_blob_mb`, 20 GB by default, so a long original needs that raised.
- The numbers also say how long the free space lasts at the chosen bitrates (and the battery, once a film has used 2%),
  and the sound's loudest moment in the last second, with how often it hit full level. Android gives apps no volume
  for the microphone, so whether a loud hall distorts has to be heard.
- It stops by itself when the phone has under 3 GB left, or an encoder, a file or the microphone fails.

## Wanted in Film live's camera (hen, 2026-12-22: "all suggestions are good ideas")

Sliders for focus, light and colour, and a tap on the picture for focus and light; a sound level; the time left; a colour lock; pausing
the live while filming goes on; marking a moment viewers can jump to; the chat's messages shown briefly while filming.
The original's bitrate is chosen before filming (10, 30, 50, 80 Mbit/s); the live one goes between 5, 3 and 1.5 by itself.
