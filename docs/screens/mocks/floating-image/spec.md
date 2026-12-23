# An incoming picture over the floating chat

**Built and changed 2026-12-23**, after hen tried the first version on the S25: "i want it to be at the upper area of the screen".
Of the two mocks in floating-image-top.png hen chose **B, "Alone, then the chat"**. This section wins over the rest of the
page, which describes the first version (the picture centred under the drawer) and whose other rules still hold.

1. 0 to 300 ms: the picture fades in (94% to 100% of its size) at the top, with no drawer and no dim. Across: the screen's
   middle. Its top is where the drawer's list begins (72 dp in the mock), 6 dp under a pill with the sender's face and
   name (32 dp high, at the start side, where the drawer's header will be; a group: the group's, with who sent it).
2. It rests 1 s (the slow download rules as before).
3. 400 ms: the drawer comes down as it always does, and on the same clock the picture shrinks in a straight line into its
   place in the list, and the name pill becomes the header. One move; the drawer's height is final from its first frame.
   The picture is drawn over the drawer the whole way, so neither covers the other's end.

- Size: whole, in 240 x 280 dp as before, never enlarged. The bubble as before.
- The full-screen check comes before anything is drawn: over a game or a film it is the notification, as before.
- The sound comes with the picture, not with the drawer. The notification rules are as if the drawer were open from then on.
- The picture takes no touches. The drawer takes none for its first 450 ms, as today, so Push can't be pressed by a finger that
  was already there. The drawer's 20 s start when the picture lands.
- Drawer already open: the picture rests over it, under the header, and small enough to stay clear of the bottom row (Silence,
  the text box, Push); then the 300 ms move home. The list makes its room as the picture comes.
- Another picture while the first is alone: the drawer comes at its time with both places in it, and the second shows as
  in an open drawer. A text meanwhile is in the drawer when it comes.
- The screen going off, or the chat being opened in the app, while it is alone: it goes, and the message is a notification
  or in the chat, as it would have been.

---

# The first version (A, "Chat and image together")

hen, 2026-12-22: "when someone send me and image i want to see it in floating chat window but with more thinking, i
want the image to shown centered fully visible, not to big, for a second and then the floating chat window will added
the image bubble." Of Fable's three mocks (this folder) hen chose **A** the same day. B and C are only for the record.

## What happens

1. 0 to 400 ms: the drawer comes down as it does today (`OverlayArrival`), its list already holding the picture's place:
   an empty rounded rectangle of the bubble's exact size in the received bubble's grey. On the same clock the picture
   fades in, 94% to 100% of its size, centred in the room under the drawer.
2. It rests 1 s. No dim, no countdown.
3. 300 ms, the app's ease: one straight move into its place. Place, size, corners (18 to 14 dp) and shadow (16 to 0 dp)
   change together. It is one element: it becomes the bubble with no flash, swap or jump at landing.
4. Nothing else moves after the drawer has arrived: its height is final from the first frame.

## Sizes

- Centre: whole, fitted in 240 x 280 dp, never enlarged past its own pixels; 18 dp corners, 1 dp light line, 16 dp
  shadow. Across: the screen's middle. Down: the middle between the drawer's bottom edge and the navigation bar, at least
  16 dp from both; a smaller room makes it smaller. Under 120 dp of room (videos, a tall drawer): no centre, only the bubble.
- Bubble (new; until now the word "Picture"): the picture itself, whole, fitted in 176 x 104 dp, 14 dp corners, on its
  sender's side. Mine too, on my side. A tap opens the chat, as the other bubbles. In a group, who sent it as today.
- The composition the sender chose (`drawnCrop`) is the picture; nothing more is ever cut from it.

## Rules

- Only a message that came in just now, and only where the drawer comes or is open: over a full-screen app, dismissed
  until quiet, Floating chat off, or the screen off or locked it is the notification, as today. A drawer opened by a tap
  shows bubbles only. The centre never shows before the drawer's full-screen probe says the screen is free.
- Drawer already open and idle: the list makes room and the picture comes in the same 300 ms, then the same rest and move.
- Something typed or being typed (the keyboard is up for the drawer), Push held, hands-free or a call live: no centre, the
  bubble is added by the list's usual move. If one of these starts while the picture rests, it goes home at once.
- Caption: an ordinary bubble directly under the picture (2 dp), there from the start. The centre has only the picture.
- Several pictures in one message: the first, with a "+2" chip in its corner that travels with it and stays on the bubble.
- Slow download: the ThumbHash in the true shape, centred, sharpening when the preview comes. The second counts from the
  later of landed and sharp; 3 s after landing at most it goes home blurry and sharpens there. Data and Wi-Fi rules
  for fetching previews stay as they are.
- A video: its first frame with a play mark, the same way; it doesn't play. A file or a live film: as today.
- Another picture while one rests waits for it to land; more than three waiting: the rest are bubbles only.
- The centre takes no touches. The drawer's 20 s start when it lands. An outside tap in that time doesn't close
  the drawer; a swipe up, Back or the screen going off closes it, and the picture leaves with it.
- The centre reads nothing. The bubble counts as revealed once the picture is in it, by `FloatingReads`' own rule.
- Geometry left to right as everywhere; in Hebrew only the bubble's side differs.
- A private message (covered, or open in its chat) is never drawn in the centre or the bubble.

## Building it

- The rules are shared and tested: the fit, the clock (arrive, rest, home, the 3 s cap), whether a message gets the
  centre, and the queue. Android only draws them.
- Android 12 and later drops touches that pass through another app's opaque overlay window. A see-through full-screen
  window would block the app behind for the whole second, so the resting picture's window must be only as large as the
  picture and its shadow. Decide on that basis how the flight into the drawer's window is drawn without a flash.
- Samsung stops an app's display frames 4 s after its last screen is left, overlays included: use `OverlayTime`
  (`keepsTime`, `startKept`). Emulators don't show this.
- `setCanPlayMoveAnimation(false)` on any new overlay window.
- Docs in the same change: notifications.md (the drawer's section), conversation.md if touched, CLAUDE.md's layout line.
