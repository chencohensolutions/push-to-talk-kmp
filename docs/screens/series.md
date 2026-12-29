# The photo series

hen, 2026-12-28: "i want to be able to take series of images and each image to upload instantly to the same message". hen chose Fable's
design A (project files `photo-series/`), and added a button that streams: "while holding it will stream a film until i releases".

**+ › Series** (`chat-attach-series`) opens Talk's own camera (`SeriesActivity`, `SeriesScreen`; the camera is Film live's `Filmer`, set for
photos). The one-photo + › Camera stays as it was.

## The camera

- **A press takes the photo and it goes** (`series-shutter`). The first one sends the message, each one after joins it. There is no Send. Pressed
  faster than the camera takes them, each press still gets its photo.
- **The strip** over the shutter has every photo, the newest at the end: ✓ sent, a ring going round an arrow on its way, a clock waiting for a
  connection, ✕ given up. Over it "3 sent · 1 going", and "4 of 30": a message takes 30 (`MediaSharing.MAX_ITEMS`), and photo 31 starts another.
- **The ✕ on the newest takes it back** (`series-take-back`), also after it was sent: it goes for everyone. The last one of a message
  takes the message with it. A tap on any photo shows it large with what became of it, Keep and Remove for everyone.
- **Hold to stream** (`series-hold`, right of the shutter): held for 0.2 s it streams a film for as long as the finger stays down, wherever it
  wanders; a tap says how it works. The film joins the same message, or is its first. The shortest is a second. The shutter answers meanwhile.
  The screen keeps its turn until the film ended.
- **Its films are 4:3, all that the photos see** (hen, 2026-12-28: "is it possible to take the video 4/3?"; `WholeFilm`): the live film in
  1920x1440 (the front camera's 1440x1080) with as many bits to a pixel as Film live's, the original in the largest 4:3 the camera has at the film's rate, up to
  4096 wide (4080x3060 on the S25), else the smallest from 2880 wide up. The front camera goes straight to that one. A camera that refuses these films 16:9 as before, and what a photo has over that is dim
  while filming. Film live stays 16:9.
- **Message** writes the words that go with the photos, on Film live's writing screen: with the first photo, or put on the message that
  went. What was in the chat's box comes along, and goes back there when nothing was taken.
- **While it streams it is a live film's screen** (hen, 2026-12-28): who watches with their delay, the comments and who pushes are over the picture as in Film live
  ([film.md](film.md)), so nothing of them comes as a notification. Before, they did. Writing and the live card aren't there, as a finger holds the button; **Hear pushes aloud** is Film
  live's, and a tap on who pushes turns it.
- **Cleaning** (`series-clean`, in the stabilizer's place): one tap, on or off, remembered; on at first. Off, the photos keep the sensor's grain.
- Focus, Light, Colour, ISO, Shutter, the zooms and the other camera are Film live's own ([film.md](film.md)).
- **Offline** the shutter is orange with a clock, and the photos go when there is a connection.
- ✕, Back and Done go to the chat. Leaving waits for a photo the camera still has.

**The photo**: Ultra HDR (JPEG_R), the camera's HDR scene unless the light or colour is set by hand, quality 100, the camera's strongest noise cleaning or none,
and no sharpening asked for. A phone without Ultra HDR photos beside a film gives what Film live's Photo does. Every photo stays in the gallery.
How the choices were compared: [photo-test.md](photo-test.md).

**The camera is set up for photos until the film's button is held** (hen, 2026-12-29: "the images i take with series look blown out"). Until then it was
set up as for a film all the time, and the S25 then makes a photo of a single picture, even when its HDR scene is asked for, so the bright parts were
lost. Set up for photos it can join a picture with a darker one. Holding the button sets it up for films, so a film begins a moment later, and letting go sets it back.
A photo taken **while a film streams**, here and in Film live, is still a single picture. The camera's log line `picture taken as a photo` or `as a film's`
says which it was; Samsung's own `PhotoHdr: T` is two pictures joined, `S` a single one.

## In the chat

- **Mine is dashed only while a photo of it is on its way**, as every message (hen, 2026-12-28: a bubble that stayed dashed read as one that
  hadn't been sent). That it can still grow is said in words: "3 photos · 16:02 · more can come", with **Add photos** (`series-add`), which opens the camera on the same
  message. It closes two minutes after the camera was left, or once anything else is sent to the chat (`PhotoSeries`).
- **Theirs** has the look of a message being written, and "Hen is taking more photos…" (`series-coming`), while the camera is open.
- Any message with more than one picture or video says how many it has beside its time.
- **One notification**, for the first photo. The ones that join it change its line without a sound, if it is still there.

## How a photo joins

`Content.photos` (`PhotosContent`: the message, and the new item) goes to the chat as an ordinary message without a push; only the message's own
writer can add to it. An app from before this shows the first photo only, so both phones need the new version. The server knows nothing of it. Photos taken
while a film is streamed with Film live join the film's message the same way.

## JPEG XL

hen, 2026-12-28: "i want to reencoding losslessy from jpeg into jpegxl before sending". Every JPEG original (a series' and any other shared picture)
is packed into a JPEG XL just before it uploads (`PackedOriginal`): the same picture, smaller, that unpacks to the same file byte
for byte, the HDR gain map behind the picture included.

- The sending phone unpacks it once and compares; if anything differs, or it isn't smaller, the JPEG goes as it is. So does one over 48 MB.
- The receiving phone unpacks it as it comes, checks it against the original's SHA-256, and keeps the JPEG: what is opened, saved to the gallery
  or shared is the photo as it was taken.
- Only when every reader's app said it can unpack (`CAPS_UNPACKS`, remembered per user). Someone who went back to an older app and asks gets the
  JPEG, uploaded again from its file. iOS doesn't unpack yet and doesn't say it does.
- A connected Journal gets the packed file ("….jxl"): the server can't unpack it. Shown as a JPEG XL it has no HDR glow, and a preview Journal
  already has isn't replaced by it.
- The small preview in the chat is made as for every picture: JPEG XL, quality 95, with the HDR of a photo that has it ([viewer.md](viewer.md)).
- The time and sizes are in the log: `TalkMedia`, "Packed an original".
