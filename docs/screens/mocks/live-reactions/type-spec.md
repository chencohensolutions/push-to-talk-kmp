# Typing while filming (direction A, on top of Whisper)
hen, 2026-12-23: "i don't like the common answers to pick from, can i open a keyboard and type?" Mocks only: `type.html`,
`type.png` (5 tiles). Nothing is built. **This file is the newest. It replaces**: the four ready answers everywhere (thumb,
heart, "One moment", "Can you hear?"), the rule "no keyboard while filming", Undo, and all of `choose-spec.md` but its
"Hide comments" (the switch "Comments on the picture" in the card a tap on LIVE opens) and its viewer. Whisper, the tally,
the flick, the pushes and the sound rules of `subtle-spec.md` stand.
## Opening
- **A tap on a comment** answers its writer. **The corner button** (x 48, y 296, as in `subtle.png`) writes to everyone.
  Both open the keyboard. **Filming and streaming never stop**: only my screen changes, viewers see the full film.
## Sideways (780 x 360, keyboard about 200 dp)
- **The picture**: the film's whole frame, live, 256 x 144 at x 12, y 8 (284 x 160 at most), 12 dp corners. On it only a
  small LIVE and the time (24 dp, no tap of its own) and a grow sign in its far corner. Its size follows the real keyboard.
- **No Stop here**: the film ends only by Hold to end on the full camera. A tap on the picture or Back only closes the keyboard.
- **Two comment lines** beside it, plain as Whisper (20 dp face, 14 sp, cut at 276 dp), x 284, y 8 and y 56, each 48 dp
  to touch. The one I answer sits on the lower line with Whisper's touched look (white edge), the other at 70%.
- **Choosing**: a tap on the other line moves the answer to it; a tap on the edged one makes it "everyone". It sends nothing.
- **Nothing jumps**: the line I answer never moves. A new comment takes the other line in place, by a 200 ms fade, no
  sooner than 3 s after the last. A tap counts for what was shown 300 ms before it.
- **The text box**: the viewer's box (x 284, y 110, 484 x 44, red edge): the answer arrow and the 20 dp face of the one
  answered, none for everyone; the new-line button at its end; three lines at most, growing upward over the comment lines.
- **Enter sends** (the key shows Send) as a comment on the video; the keyboard closes, the full picture returns.
- **Pushes** stay at the far end of the comment lines (picture 54 x 72, faces 32 dp in 48 dp boxes), with their taps.
## After
- **Sent**: my words in a teal pill beside the corner button for 4 s, with the arrow and face when it was an answer.
  **No Undo**: Enter is a deliberate act; a comment is deleted in the chat like any message.
- **Closed unsent**: the words and whom they are for are kept. The corner button shows a pen with a red dot; a tap opens
  the keyboard with them. When the film ends they become the chat's draft.
  **Comments off**: crossed, a teal dot when someone wrote; a tap still opens the keyboard, with the two lines.
## Upright (360 x 780, keyboard about 290 dp), and Hebrew
- The picture 166 x 296 at x 12, y 40; the pushes beside it at the far side (72 x 96 and two 32 dp); the two lines under
  it at y 340 and y 388, cut at 340 dp; the box at y 440, 336 wide.
- **Hebrew**: the picture stays top left (the camera does not mirror); the lines, the box, its arrow and the pushes mirror.
## Notes for building
- The field: `actionSend`, `flagNoExtractUi`, `flagNoFullscreen` (or the keyboard covers the whole screen sideways).
- **The keyboard's microphone key could take the film's microphone.** Ask it to hide the key: `privateImeOptions` "nm"
  (Gboard, AOSP); Samsung's keyboard needs its own option, to be checked on hen's phone. If a keyboard dictates anyway
  and the film's sound drops, say so on the small picture. Key clicks and the typing buzz reach the film's microphone.
## Open questions for hen
1. No Stop while typing? 2. No Undo? 3. Two lines, or three smaller (36 dp)? 4. Focus and zoom on the small picture?
