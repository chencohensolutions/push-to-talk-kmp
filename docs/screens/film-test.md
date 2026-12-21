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
| The live film's bitrate, also while filming | `film-live-10000000`, `film-live-5000000`, `film-live-3000000`, `film-live-1500000` |
| HDR, the live film in HDR too, pictures a second (before filming) | `film-hdr`, `film-live-hdr`, `film-fps-30`, `film-fps-60` |
| The original's bitrate (before filming) | `film-original-10`, `film-original-30`, `film-original-50`, `film-original-80` |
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
- **Sound**: the microphone once, as a camcorder's (no noise suppression, which ruins music), encoded once (AAC 256
  kbit/s, stereo) into both files.
- The original is 10, 30, 50 (the default) or 80 Mbit/s: about 5, 14, 23 and 36 GB an hour. The server takes files up to
  `max_blob_mb`, 20 GB by default, so a long original needs that raised.
- It stops by itself when the phone has under 3 GB left, or an encoder, a file or the microphone fails.
