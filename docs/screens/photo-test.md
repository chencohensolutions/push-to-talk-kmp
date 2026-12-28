# Photo test (debug builds only)

"Talk photo test" on the phone's home screen, or
`adb shell am start -n com.chencohen.ptt/.phototest.PhotoTestActivity`. hen, 2026-12-28: "i want to be able to take instant hdr
images as galaxy camera does". It takes the same scene in every way the back camera gives an app a photo, so they can be
compared in the gallery with one from the phone's own camera. Nothing is sent. It runs in the UI lab's process, where the app
starts nothing.

- **Every way** takes one photo in each, one after the other. **Take a photo** takes one in the way chosen under it; several
  quick presses show how fast a series is.
- The photos go to Pictures › Talk photo test, each named by its way.
- Under the buttons, and in the log (`adb logcat -s PhotoTest`): which extensions the phone has, and for each photo whether it
  is really HDR (has a gain map), its size, the quality a JPEG was really compressed at (read from its own table), how long after the press its light was taken, and when it was here and saved.

| Way | What it is |
|---|---|
| Ultra HDR | The camera's own HDR JPEG (`JPEG_R`), from the pictures it already has where it can (zero shutter lag) |
| Ultra HDR, quality 100 | The same, compressed as little as a JPEG can be (the others ask for 95); hen, 2026-12-28: "as much details as possible" |
| Ultra HDR, HDR scene | The same with the camera's HDR scene mode |
| Ultra HDR, HDR scene, quality 100 | Both together: hen's choice for Talk's photos (2026-12-28) |
| Samsung HDR, Auto, Night | The phone maker's processing, as Android's camera extensions give it; only those the phone has. Not usable while filming |
| HEIC as Film live | One picture compressed here, as Film live's photos are; not HDR |

Read from the S25 (Android 17, One UI 9): `JPEG_R` to 4080x3060 on the main camera with an 80 ms stall, no HEIC from the camera,
nothing above 12 megapixels.

The first run on the S25 (2026-12-28): the Ultra HDR ways took their light about 150 ms after the press and were here after about
1.1 s; the file was as large at quality 95 as at 100 (2.7 MB), so the camera seems to ignore the asked quality.
