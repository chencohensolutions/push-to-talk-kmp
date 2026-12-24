# Comments as a small scroll of chat bubbles
hen, 2026-12-23: chat-like bubbles but more compact; a new one pushes the old up; scroll in them; a toggle that hides
them, with a sign when someone wrote; the scroll view "gradually transparent at top and bottom"; four messages.
Mocks only: `scroll/scroll.html` (`?only=1`…`10`), ten PNGs in `scroll/`. **This file is the newest. It replaces**: in
`bubbles-spec.md` "one at a time" and a viewer's two, the bubble's shape, the face inside it, "Clear", the tally's place;
in `type-spec.md` the two comment lines and the one corner button. Colours, opacity, solid words, typing, Sent stand.
## A compact chat bubble
- **The chat's shape, smaller**: 26 dp for one line (the chat's is 33), 14 sp semibold white, 18 sp lines, 4 x 10 dp
  inside, 12 dp corners (16 in the chat). Two lines at most (44 dp), then "…"; at most 232 dp wide.
- **Runs as in the chat**: one writer's bubbles in a row are 2 dp apart, others 4 dp; where two of a run meet, the
  corners on the writer's side are 4 dp. **Their face** (20 dp, no ring) outside the bubble, beside a run's first, at
  the start side. **Mine** at the end side, in my colour, no face. No name, no time: the face and the colour tell.
- Fill as `bubbles-spec.md` (55% on a dark picture, 75% on a bright one); the words solid, except in the edges' fade.
## The list
- **Filming sideways**: x 180 to 456, y 188 to 352, the newest ending at y 340, the same with and without pushes (x 48
  to 172). 116 dp clear of the camera's buttons, 232 of Stop. Four cover 7.0% (one bubble: 2.1%), so it leaves by itself.
- **Filming upright**: x 12 to 288, y 316 to 480, over the two buttons (y 484), above the camera's row (y 544).
- **A viewer, sideways**: x 82 to 346, y 184 to 344 on the film; the two buttons in the black room, x 11, y 240 and 296.
  **Upright**: in the black room over the film, x 12 to 244, y 120 to 284; the hide button (40 dp) left of the box.
- **The fades**: the top 28 dp always go from nothing to whole, bubble, face and words together. The bottom: at the
  newest end the list keeps 12 dp of empty room under the newest, so the fade touches nothing and the newest is whole;
  scrolled back, the bottom 24 dp fade the same way. At the oldest end the top fade is still there, over empty room.
- **A new one** rises 12 dp into the bottom while the rest move up, 200 ms, decelerating; several come 300 ms apart.
- **Scrolling**: a drag that starts on the list moves it; a tap on its empty parts goes to the picture and clears nothing.
  **Scrolled back**, or a finger on it: nothing moves; a sign at the bottom start (28 dp, 48 to touch: the newest
  writer's face, an arrow, the count), and a tap on it returns to the newest in 250 ms. So does 20 s untouched.
- **A tap on a bubble** answers its writer. While typing: the same list beside the small picture (x 284 to 650, y 2
  to 112), one line each, the answered bubble with a 1.5 dp white edge.
## Away, and hidden: two things, one button
- **Away (for now)**: the list fades out (400 ms) 15 s after the last comment or touch. **A tap on the picture** sends
  it away at once (120 ms) and still focuses or shows the controls; not if the newest is under 1 s old. After away,
  **the next comment brings the list back**, the earlier ones above it. Away has no sign: nothing was missed.
- **Hidden (until I say)**: the left button. Nothing shows on the picture; **a new comment only marks the button**: the
  newest writer's face (22 dp) on its corner, a count, and its edge blinks once in their colour (600 ms). No sound.
- **The button** (48 dp, x 48, y 296): list seen, a tap hides it; not seen (away or hidden), a tap shows it at the
  newest for 15 s. That is also how to scroll back after away.
- **Swipe down** on the list scrolls to older ones (the only way back). Only when nothing older is left does a further
  pull take the list away, as a sheet does.
- **Writing** keeps its own button, the pen beside it (x 104); hidden does not stop writing. "Comments on the picture"
  in LIVE's card is the same hidden state. The thumbs' tally has no place here (question 4).
- **Hebrew**: the camera does not mirror, so the list and buttons keep their place; inside the list the sides swap.
## Open questions for hen
1. Leave after 15 s of quiet, or stay until hidden? 2. After away, the next comment brings the whole list, or alone?
3. A name as in a group chat, or the face alone? 4. Thumbs: a line in the list, or gone? 5. Upright: three, not four?
