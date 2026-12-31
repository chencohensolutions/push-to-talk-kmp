# Viewer

A shared picture, video or file full screen (2026-11-28, hen), opened by a tap on it in a chat
(`ui/media/MediaViewer.kt`, the page `view/<message>/<item>` in `HomeApp`).

- **Black, edge to edge.** At the top, over a dark fade: back, the sender's name ("You" for this phone's) and when it
  was sent; "2 / 5" when the message has several pictures or videos, which a swipe moves between.
- **Out of the chat and back into it.** The picture grows from where it sits in the chat to fill the screen while the
  black comes up behind it, in one move (300 ms); back shrinks it into the same place (the chat stays drawn under the
  viewer, so it is there to shrink into). One the chat cuts to a square (2026-12-31), tall or wide, opens out from that square to all of it, never
  squashed, a video too, and closes back into it. Opened from elsewhere, it simply fades in.
- **Pictures taken close together** ([conversation.md](conversation.md), "Pictures taken close together are one"; 2026-12-31, hen: "choose
  the main image that will be shown"). A swipe here turns the chat's group under it too, so back shrinks into the picture
  left. On my own message a star beside "3 / 5" (`viewer-show-first`) makes this one show first for everyone; on the one that does, it is filled.
- **A square in the chat, or whole** ([conversation.md](conversation.md), "A square, unless chosen otherwise"; 2026-12-31, hen: "make the auto
  crop to square in the center of the image optional"). On my own message, beside the star (`viewer-square`): the draft's pill without its word, white with a small square
  when the chat cuts it to one, dark with an outline of its own way up when it is whole. A tap turns it for everyone, and a note says so. Videos
  have it too; one that is square anyway, cropped by hand or a live film doesn't. The viewer itself always shows all of it.
- **All of the message, small** (2026-12-31, hen: "when opening an image in a message show the strip of every images or videos in the message";
  `ViewerStrip`). With two or more pictures and videos, a strip of all of them, in their order, whichever group they are in, is at the bottom of the bars
  over their shade, under a video's controls; the original's pill moves up clear of it. It hides and shows with the bars, and is faint while a finger is on the
  video's bar. Test tags: `viewer-strip`, `viewer-small-<item>`.
  - *It looks as Journal's reel* (2026-12-31, hen: "in image view show the thumbnails bigger. get the ui from journal, also show Indication which is
    video"; Journal's `SetReel`): 76 dp high, each as wide as its own shape between 0.4 and 2.5 times that, 3 dp apart, 4 dp corners, a white outline of 2 dp on the
    edge of the one shown. A video has ▶ and its length in its corner ("0:12"; only ▶ on a very narrow one, or when the length isn't known). Unlike Journal's, the others aren't faded (hen: "don't show
    the thumbnail transparent, show them true colors") and there is a dark shade behind it.
  - *The outline stays in the middle of the screen* and the reel moves under it (2026-12-31, hen: "makes the selected image at the middle of the screen and swiping
    will move the reel below the rectangle, when release the swipe the strip should snap as the selected image in the middle"; the chat's rules, [conversation.md](conversation.md),
    "It is a reel under the ring"). A swipe of the big picture moves it with the finger. A tap glides one to the middle and shows it.
  - *A finger on the reel changes the big picture as it goes* (2026-12-31, hen: "the images should change while swiping the reel"): the one under the outline is
    shown at once, with a tick, through the fling too, and it snaps to the nearest one at the end. Those that pass show their preview (the small one until that is
    read): no original is asked for or decoded, a video shows its first frame with no player, and the chat under it turns, once the reel rests.
    A video that was playing goes on until it is left.
  - *The big picture makes room for it* (Journal's): while the bars show, one that fits between the top bar and the reel is centred there, and it glides back to the middle of
    the screen as they hide. One that fills more, a zoomed one and a live film stay where they are.
  - *On its side*, the reel is a column at the screen's end (Journal's), 88 dp wide in a room of 100, dragged up and down; the picture, the top bar and a video's controls keep
    clear of it. A film being watched live has no reel there: its comments and Push have the place.
- **A film of Film live** plays from now or from anywhere since its start: [film.md](film.md).
- **The preview at once, then the original.** The preview this phone shows in the chat is drawn first. The untouched
  original is asked for quietly (`MessagingController.openOriginal`): on the phone that shared it, it is read from where
  it is; elsewhere it comes from the sharing phone through the server and is kept in the cache. A picture switches to
  the original (no bigger than 4096 on its long side); a video plays the original (streamed from the server, never kept, when it is bigger than the cache limit or Settings ›
  Storage › Stream original videos is on), fitted whole in the screen at its own shape, black around it (hen: "when i play
  video full screen i think it cropped"); a file opens in an app that reads it, except a video sent as a plain file,
  which plays here once it is here (in another app if it can't, 2026-12-01).
- **Leaving while it comes** (2026-12-01, hen). A download goes on with the app left, in a notification (Downloads
  channel, `OriginalDownloadService`): who sent it, how much came, Cancel. Android shows it after about 10 seconds, so
  a quick one never does. Done or given up with the app off screen, a second notification says which; a tap opens the
  chat. A video streamed from the server isn't downloaded, so it has none.
- **The whole screen.** Not zoomed, the picture is as large as the screen allows (fitted, edge to edge, under the
  system bars; the bars float over it). A tap hides the top bar, the pill and the system's bars, so nothing covers
  it; another tap brings them back.
- **Zoom, as Journal's** (`ui/media/ViewerZoom.kt`, copied from Journal's): a double tap on a fitted picture zooms
  in, around the tapped point, to exactly filling the screen, and a double tap on a zoomed one goes back to fitted
  (2026-11-28, hen: "why when she double taps it's not zoom to fit exactly the screen"; "double tap zooming almost to
  fit": the original's own pixels, 1:1, a level near filling, used to come first). 1:1 is a pinch snap. A pinch zooms around the fingers, from a little below fitted (it springs back) to twice the original's
  pixels, and let go within 15% of fitted, filling or 1:1 it snaps there. Zoomed, one finger pans and a flick glides
  on and slows down; the picture never moves past its edges, and a side smaller than the screen stays centred. While
  zoomed a swipe pans instead of changing pictures; a picture swiped away goes back to fitted. The original opens at
  4096 on its long side and, once zoomed in, is decoded again at its own pixels (at most 24 MP, 8192 a side).
- **The minimap and the sharp detail, as Journal's** (`ui/media/ViewerDetail.kt`): while zoomed and with the bars (part of
  them, a tap hides it with them; 2026-12-07, hen), and with the bars hidden for 1.2 s while it pans or zooms, the whole picture small at the top right with the part on screen outlined and the rest dimmed; grey until what is on screen is at the
  original's quality, its colour then fading in. Zoomed past what the decoded picture holds, the part on screen (and
  15% around it) is decoded from the original at the screen's detail each time the picture stops for 150 ms, and
  fades in over it (JPEG, PNG, WebP, HEIF; the EXIF turn kept). A picture always opens fitted: unlike Journal, the zoom
  it was left at isn't brought back (2026-11-28, hen, on Sharon's phone: "doesn't zoom to fit screen").
- **HDR glows** (hen, 2026-12-28: "does the images viewed in hdr?"; `HdrWindow`): while an Ultra HDR photo's original, or an HDR film, is on the
  screen, the window is an HDR one, as the gallery's; the chat's too, while such a photo is on it. The preview keeps the HDR (hen, same day: "i want the
  preview to keep the hdr, the previews should be jpeg-xl"; `PreviewPicture`): an Ultra HDR JPEG of the preview's size, packed losslessly into a JPEG XL,
  so an older Talk shows the same file as an ordinary picture. Previews sent before this have no HDR.
- **The original's pill**, at the bottom while it isn't here: "Asking for the original", then "Getting the original ·
  3 of 8 MB" with a thin red bar and ✕ (stops; what came is kept and opening it again goes on). If it can't come:
  "The original is no longer on their phone", "The file on their phone was changed since it was shared", or "The
  original didn't come" with Try again.
  On the phone that shared it, the file is checked to be readable first: when it isn't (a gallery's pass to a picked
  picture can end when Talk restarts), the pill says "Talk can't read your
  original on this phone now" (Talk asks for no photo permission, 2026-11-30, hen); once the file can be read again, it opens.

- **Videos** (2026-11-28, hen: "download the original video is disabled by default, add option in settings to request
  the original video automatically. play video preview in video screen, add button to force requesting the original"):
  a video someone sent plays its preview clip (1080p); the white "⤓ Get the original ·
  4K  280 MB" button (2026-12-06, hen: "its not clear if i am viewing the preview or the original file, how to
  download the original file") is in Info's "Shown now" box, not on the viewer (2026-12-11, hen: "move the get the
  original button into the info details"); the original comes only on that button, unless Settings › Storage › Get original videos at once (or the chat's own Original videos) is on (off
  by default). Mine opens its original as before. When the original arrives (or starts streaming) it takes over at the
  same second, playing or paused as the preview was.
  A video that plays in the chat goes on from there on the full screen (hen, 2026-12-22); one that had ended starts again. Until a
  player's first picture is there, the last one of the chat's or of the player before it shows, never black. Closed, the
  chat gets the full screen's own player, so sound and picture never stop (hen: "seamlessly like it was the same player",
  `ui/media/VideoHandOver.kt`): the full screen, shrunk onto the bubble, goes once the bubble has drawn a picture. It keeps the sound it had
  there. Paused, it stands in the chat; the row under it plays it on.
- **Playing, as Journal plays** (2026-12-11, hen: "play the video the same way journal app is playing ... also with
  the ui, take the player ui"; reading a whole clip into memory first ran the app out of it): the preview clip plays
  as it is read, from the server with a Range or from the sealed copy kept here, opened chunk by chunk
  (`MediaSharing.streamClip`, `StreamDataSource`), through a Media3 cache of what was played or buffered
  (`ui/media/ViewerVideos.kt`, cache/viewer-videos, 512 MB, least recently used first), so it starts at once and a
  seek back reads from the phone. When streaming fails (the clip gone from the server) it is kept here first (`fetchClip`, a chunk at a time),
  which asks the sharer again, and plays from the kept file. Only the page shown has a player (the ones beside it
  show their poster), and a player reads at most 15 s or 16 MB ahead in memory (Media3's default, up to about 130 MB a
  video, ran the app out of its 256 MB with two players alive).
- **A video's controls** (hen, 2026-12-22, project files `video-player/`, A "one row, one deck"; `ui/media/VideoControls.kt`): the same for a
  shared video, a push and a live film. At the bottom, part of the bars, the deck (`VideoDeck`): where it is, the bar and its length; under them a
  large Play, 15 seconds back and on (`TurnBack`, `TurnOn`), Live when a film still filmed is watched from before, and the sound (for every video in
  the viewer). On its side it is one row. They run from left to right in every language, here and in the chat (hen: "the seeker should be left to
  right always even in Hebrew"). A tap on the video hides and shows the bars; after 3 s of playing they hide by themselves, never while it stands,
  waits, a finger is on the bar, the film's way is open or TalkBack is on. No double tap to skip: it zooms. The shade behind them starts a little
  over them and is dark enough at the times and the bar for a white video too (`deckShade`).
- **A small picture while seeking** (hen, 2026-12-22: "in full screen i want to see a small thumbnail when seeking above the ticker"): while a finger
  is on the bar, the dot grows, the top bar goes (and Push, on a live film, unless I talk), the buttons dim, and a picture of that moment rides over the finger with its time
  (`SeekPicture`, shared: which moments, its size, how it stays on the screen; `ui/media/VideoFrames.kt`: where it is read). From the original when
  it is on this phone, else from the preview clip through the video cache, so only the bytes of those pictures are read; of a live film one second
  of it, made a file of its own with the film's beginning. It is the nearest picture that stands by itself in the video, so it can be a second off.
  Until there is one, the time alone.
- **Not on the server yet** (2026-12-06, hen: "there should a way to see that the original is not on server and a way
  to request it"): when this phone doesn't know the original to be on the server (`MediaSharing.onServer`: a READY
  reply named its blob), Info says "The original is only on Sharon's phone for now" over the button, which reads
  "Ask Sharon for the original". Their phone may send it later (Settings › Storage there): the chip says "Original
  asked" and a box "You asked for the original · Sharon's phone sends it on Wi-Fi or while charging · 280 MB" (or "on Wi-Fi while
  charging", "when it charges" from a phone saving battery, "asks
  them first") with Cancel request, which tells their phone. "The original won't be sent from Sharon's phone" when
  they choose Don't send. Pictures ask by themselves as they open, as before (hen: "the picture logic keep as is").
- **The quality chip** (2026-12-06, hen), under the sender and time on every picture and video
  (`media/ViewerQuality.kt`): a square label, not a button: grey "Preview" while the preview shows, teal outline "Original coming · 38%" while the
  original comes, solid teal "Original" once it plays or is drawn. No resolution (2026-12-07, hen: "don't mention the
  4k ... i just want to know thats the original"): Info has the size. It is part of the bars, so a tap hides it with
  them.
- **Share** (2026-11-28, hen: "add also share button, preferably the original"): sends the original to another app when
  it is here (my own from the Gallery; one that came as a copy named as sent, `GalleryCopy.kt` `shareItem`), else a
  picture's preview as a JPEG; a video without its original asks for it and says so.
- **Save to Gallery** (2026-12-24, hen: "add a button save to gallery near the share button"), an arrow into a tray
  between Share and ⓘ, on every picture and video. It copies the original, untouched, into Pictures/Talk or Movies/Talk,
  an entry Talk owns; an original still coming is waited for up to 10 s; without one it saves the preview (a picture's
  as a JPEG with its date, place and camera, a video's 1080p clip) and says "in preview quality". It turns while it saves, and goes on
  when the viewer closes; teal while the copy is there, and a tap again takes it out. A saved preview turns white again
  once the original is here: a tap puts the original in its place. Not on my own that came from the Gallery, nor on a
  film still filmed. The rules are shared (`media/GallerySave.kt`), the copying `GalleryCopy` (the "talk_gallery"
  preferences). Until then it was "Show in Gallery" (2026-11-28), only once a received original was here.
- **Info** (the ⓘ at the top right, `ui/media/MediaInfo.kt`): a sheet over the picture, 3/4 of the screen at most,
  scrolling; back or a tap above it closes it. First a box saying what shows now ("Shown now: the preview 1080p",
  "…the original 4K"), the original's resolution and size, and Get the original while it is offered (2026-12-06, hen; the
  only place it is since 2026-12-11). *The original*: its size, type, taken time and place as shared, then
  every EXIF tag the file has, once the original is on this phone; until then the ones the preview carries (2026-12-26,
  hen), or "Its details show once the original is on this phone" for one sent before that, or a video. *On this phone*: each preview (and a video's poster) made for it, with its size, type, bytes, whether
  it is kept here and which one is drawn here; then the original: the file shared from this phone, a copy fetched here
  (its size), or not here; and, once it went up to the server for someone, until when the server keeps it, from
  the message's own days (`MediaSharing.onServerUntil`: its days less one, an older app's 30 less one), or that it
  keeps it with no date for a message kept for good (every message shared since 2026-11-28). *On the server* (a HEAD on each blob, `MediaSharing.serverParts`; it marks nothing read): a row for the original
  (when it went up from here or a copy is known here), the video's 1080p clip and each preview, with its size on
  the server and a teal dot (for the original also "until <date>" or "kept for good"), or a hollow red dot and "gone"
  with the part's own size, or "?" while it is asked; the poster is never sent, so it isn't there. A muted line adds
  up what the server has. The original is never said to be "nowhere" while the server keeps it. *On this phone* also
  has the clip row, and says when its copy is kept as the only one known. *Who has what*: a block for the server
  (the parts it has), this phone and each other phone (a user's phones each, "Name (phone N)", and when it said so),
  with a chip for each part it keeps: the original in coral ("Original (shared from here)", "Original copy",
  "Original kept"; dashed when not held), the clip, each preview width (widest first) and, here, the poster, in
  teal. A part known not to be held isn't shown. A phone that hasn't said what it holds shows what is inferred (the
  one who shared it has the original; one that got the message has the preview made for its screen), else a dashed
  "hasn't said yet". Opening the sheet asks the chat's phones what they hold (`HoldingContent.previewWidths`,
  `clip`; an older app only says its widest preview), and a moment later each phone's own word replaces the guess.
  When the server has the original a muted line says it isn't lost even if no phone keeps it.
  *Asked for its original* (mine): every request for it, newest first: whose phone, when, and what came of it (sent,
  already on the server, gone, changed, or refused and why).

Still to come: Share and Save as icons (no menu), the thumbnail strip.

## Crop and focus

On every picture in the chat, anyone's (2026-11-29, hen: "every user in the chat can edit the crop image of a
message"), the top bar has a crop icon (teal once the picture has a composition): it opens the crop editor on the
message's pictures, and Done changes them quietly for everyone; on someone else's picture the sender's phone makes the
new previews, and until then the new crop is cut from the ones each phone has (docs/design.md, "Sharing media"). On a
cropped picture whose original isn't here yet, the icon says the whole picture is still coming (the viewer is fetching
it). The viewer always shows the whole original; until it is here, a cropped
preview is drawn where its part lies in the picture.

The editor (`ui/media/CropEditor.kt`, 2026-11-28, hen: "interact with no text, only icons") is black: Close and the
counter ("1 / N") on top; the picture with a frame across it (white lines and handles at its top and bottom, thirds
inside), the rest dimmed. Drag a line from anywhere near it to trim (the picture stays put), pinch to zoom in so the
sides are trimmed too (`CropContent.left`/`right`), drag with one finger to move the picture under the frame, tap to set
the point of interest (a ring with a dot) (hen: "i want to be able to move the lines"; "zoom the image so also part of
the sides will get cropped"). The frame sits in the middle of the screen; a line dragged moves over a still picture,
and on letting go frame and picture glide back so the frame is in the middle ("show the selected rectangle in center
of screen") and as wide as the screen whenever the kept part's shape fits in its height ("the width of the rectangle
should be full screen width if possible"). Under the frame, outside it, two pills in numbers only, left to right in any language: the kept part's
size in the original's pixels ("2412 × 1810") and the widest screen it fills without being enlarged ("2160p");
narrower than 1080 they read "960 × 720" and "< 1080p" in red, the frame turns red, with a tick ("show the
resolution outside the box"; "don't write עד, think about better solution"; "i want to know when i zooming pass of 1080p"; "see the dimensions of the cropped section and what is the
maximum resolution it is without scaling"). Under the picture, the reset icon brings the whole picture back (the
ratio shapes are gone: "remove the ratio buttons, add reset button"). Beside it is **1:1** (2026-12-31, hen: "in the cropping screen, add 1:1 ratio
square assistant to crop into square. the auto square crop should be centered in the image or video as much bigger as can fit the image";
`media/CropSquare.kt`, test tag `crop-square`): a tap makes the frame the largest square, in the picture's middle, and holds it square, teal while it does. Its
top and bottom lines then make the square smaller or larger, the other line still and the sides following; a pinch and a drag work as always. Another
tap frees the shape and the frame stays where it is; reset frees it too. A square crop opened again is held square. It is a
crop by hand like any other, so the chat shows it so. With several pictures, a filmstrip picks one
(a teal dot on those set) and the copy icon gives them all this one's crop (a square one: a square in each, as large and as far along in its own picture). The coral check applies the changes.


Opening a cropped picture (2026-11-28, hen: "the transition should be seamless", "make expanding animation when full
image arrives", "try to start the animation instantly while waiting to load the original image"): it moves at once, its
kept part starting exactly where the chat shows it and heading for filling the screen. As soon as the whole original is
decoded (for mine, usually during that move) it heads for the whole picture fitted to the screen instead, opening out
above and below, the two blending into one move; an original that comes later opens it out then (300 ms). Closing
folds it back into the crop.
