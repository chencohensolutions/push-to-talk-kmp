# Photo test (debug builds only)

"Talk photo test" on the phone's home screen, or
`adb shell am start -n com.chencohen.ptt/.phototest.PhotoTestActivity`. hen, 2026-12-28: "i want to be able to take instant hdr
images as galaxy camera does". It takes the same scene in every way the back camera gives an app a photo, so they can be
compared in the gallery with one from the phone's own camera. Nothing is sent. It runs in the UI lab's process, where the app
starts nothing.

- **Every way** takes one photo in each, one after the other. **Take a photo** takes one in the way chosen under it; several
  quick presses show how fast a series is.
- **Compare** (hen, 2026-12-28: "i want to compare between strong cleaning and no cleaning ... toggle between images while zooming on
  specific region") takes HDR scene, not sharpened, with strong, fast, light and no noise cleaning, in one press, each once the one before
  is saved and 1.5 seconds more, and shows them whole, in one place: two fingers zoom (to 800%), one moves, a tap or **Switch** shows the
  next while the zoom and place stay. Its name and how large its pixels are stand over it. **HDR on/off** shows them without their glow,
  **Look at the last ones again** opens them once more (`CompareView`). **Compare: strong cleaning twice** takes two of the same kind, to
  see how much two photos differ anyway (hen: "hdr is different between two samples, one is light blown": taken 0.1 to 0.25 s apart, one of a
  pair was at times half the other's size with the same light, and not always the same setting).
- The photos go to Pictures › Talk photo test, each named by its way.
- Under the buttons, and in the log (`adb logcat -s PhotoTest`): which extensions the phone has, and for each photo whether it
  is really HDR (has a gain map), its size, the quality a JPEG was really compressed at (read from its own table), how long after the press its light was taken, and when it was here and saved, how bright it is, how much of it is blown, and how much its gain map adds.

| Way | What it is |
|---|---|
| Ultra HDR | The camera's own HDR JPEG (`JPEG_R`), from the pictures it already has where it can (zero shutter lag) |
| Ultra HDR, HDR scene | The same with the camera's HDR scene mode |
| HDR scene, strong cleaning, not sharpened | hen's choice for Talk's photos (2026-12-28: "i want to clean noise without sharpening") |
| HDR scene, strong cleaning, sharpened | As above, asking for the camera's best noise cleaning and sharpening, as Film live's photos do |
| HDR scene, fast cleaning, not sharpened | Between strong and light: strong seems to sharpen by itself (hen: "i think the cleaning is also sharpening") |
| HDR scene, light cleaning, not sharpened; no cleaning, not sharpened | More of the fine texture, and more grain |
| Samsung HDR, Auto, Night | The phone maker's processing, as Android's camera extensions give it; only those the phone has. Not usable while filming |
| HEIC as Film live | One picture compressed here, as Film live's photos are; not HDR |

Read from the S25 (Android 17, One UI 9): `JPEG_R` to 4080x3060 on the main camera with an 80 ms stall, no HEIC from the camera,
nothing above 12 megapixels.

**What the S25 answered** (2026-12-28): the Ultra HDR ways take their light about 150 ms after the press and are here after about 1.1 s.
It compresses them at about 96 whether asked for 95 or 100, so there is nothing to set (hen: "i don't think 95 compression vs 100
compression changes anything in file size"). Of the extensions it gives apps only Night (and face retouch and background blur). Beside
both of Film live's films (the camera test) it gives them too, no picture of the film lost; those files were larger (4.7 MB, not 3.5),
which is why the cleaning and sharpening are compared here.
