# Camera test (debug builds only)

"Talk camera test" on the phone's home screen, or
`adb shell am start -n com.chencohen.ptt/.filmtest.FilmTestActivity`: Film live's camera ([film.md](film.md)) with nothing sent. It was the first
step of Film live, to learn what a phone manages. It runs in the UI lab's process, where the app starts nothing.

What differs from the real one:

- Both films go to the gallery, Movies › Talk camera test: "… original 4K HDR.mp4" and "… live 1080p HDR.mp4", the very bytes that would be
  sent. Photos go to Pictures › Talk camera test.
- The live film's bitrate is the one chosen; nothing lowers it.
- The screen says what the camera agreed to, **Test numbers** (`film-show-numbers`) shows each second's, and a summary is told at the end.
