# Quick talk (the Talk tab)

The app opens on **Talk**, the first home tab, before Chats and Calls (2026-11-22, hen: the main screen is push to
talk). It is `ui/talk/QuickTalkHome.kt`; the list and its order are `talk/QuickTalk` in sharedLogic.

- **Made simple** (2026-11-26, hen: "its too complicated", "only chats marked as quick chat should appear there, its
  not many", "the video and voice do not integrate nicely", "the chat ux and animation should resemble the chat
  screen"; option A of `docs/screens/mocks/talk-live-list-review.png`, in place of the live list tried the same day).
  Three rules: touch a name to choose it, hold Push to talk, touch the writing bubble to write.
- **The header:** "Talk" beside my profile circle, and **+** at the other end: every contact and group with a switch;
  on, it's a row here (the same Quick talk switch as on its page).
- **The rows:** only the Quick talk chats, in the order they were marked, never re-sorted. Each: the face (56 dp) with
  its presence ring (solid: on that chat's screen; dashed: in its talk room; none: away) and can't-hear badge, the
  name (16 sp), one line (13 sp, its last message or push; in ink while unread) and the unread count. The chosen one
  is a raised card (200 ms); touching it again opens its chat. Which one is chosen (shared, `TalkTabChoice`): the
  chat someone just started talking to me in, unless my push runs (then the chosen row stays, and a tap changes
  nothing); else the one tapped or opened on; else the first. The ring too (`TalkTabChoice.ring`).
- **The bottom is the chosen chat's own** (its screen is under the tab): its writing bubble, resting, reading "Message
  to testbot", which is the only "to whom" sign; a touch opens that chat with the bubble already writing. Under it
  the strip as in the chat: Push 60 dp and its slides, Voice message beside it, Stop while hands-free.
- **Live in the rows, not over them:** someone talking: their face's ring is whole and glows, their name and line turn
  teal ("testbot2 is talking"); nothing moves. Their video grows out of their face inside their row, top edge still,
  the rows under it moving down (one move, 300 ms), and the row scrolls whole into view; it shrinks back the same
  way. My push in the chosen row: my hands-free video's box at its end (one time for the whole run, kept over a
  renewal's gap); who can't hear me under the name. "Make it a call" and the chat's other chips stay at the bottom.
  The chosen row keeps its glow.
- **The pill is inside the row** (2026-11-30, hen's "row-pill" mock; it replaced the live row at the tab's bottom of
  earlier that day): no live row at the bottom any more; the chosen chat's row shows my voice push itself, as the
  shared `TalkRowLive` says (`RowLive`; `TalkRowLiveTest`). The row keeps its size.
  - **She talks and I don't:** her face's ring glows, as above.
  - **Only I'm hands-free, or a brief held push of mine (A):** her face stays the row's face, with its one ring (her
    colour, glowing while she talks, dashed grey while she can't hear me; conversation.md, "Dashed grey while they
    can't hear me"); my face (my own face picture, as in the chat's pills; my letter only while I have none) sits at the row's other end, in my colour's ring (red while urgent, grey dashes while my
    push connects), filled while hands-free. No timer.
  - **Both of us hands-free (C):** my face joins hers where the row's face is, one pill (the pills' grey behind both),
    her face then mine, both filled, each ring by the one-ring rule; the call clock (the chat's `callSince`, else the
    first of the two hands-free starts) in place of the last message's line under the name. One-to-one only: a
    group's row keeps its picture and shows A.
  - **One move between them** (300 ms): my face glides from the row's end into the pill (and back), the pill grows
    out of the face's place, and the line crossfades to the clock. My face is placed from the row's start side, so in
    Hebrew the row's face is on the right and mine joins on its left, as the chat's own pills put theirs at the
    language's start side.
  - My video push keeps its box at the row's end (no face of mine then).
- **No floating window over the tab** (2026-11-30, hen): while the Talk tab is in front, the floating bar and its row
  show for no chat, the chosen one or any other (`Front.chatScreen` counts the Talk tab's chat as a chat screen;
  `FloatingViewTest`). Another tab, or leaving the app,
  brings the bar back for whoever is still live; back on the tab it goes again. Another chosen chat (a touch, or
  someone starting to talk) is said straight away (`Here`), never "no chat" between, so the bar can't come up for a
  moment as the choice changes.
- **Whoever starts talking** is chosen (Push answers them), unless my push runs; not a muted chat's plain push, nor
  my other phone's (the live view, refactor step 1).
- **Opening the chat from here** (touching the chosen row, or its writing bubble): the chat comes up from the row, in
  the chat's one move over the tab ([chats.md](chats.md), "Opening and leaving a chat is one move"; 2026-11-29, hen:
  "the transition exit and enter the chat should feel seamless"): the tab stays drawn under the chat as it fades in,
  the chat's header starts where the row was and rises into place, the messages come up from 40 dp below, and the
  writing bubble and the buttons start where the tab's own are (above the tabs) and come down to their place; all by
  the same clock, 300 ms. Back (the button, the header's arrow or the swipe) is the same move backwards, onto the tab
  already drawn under it. (It was 380 ms on a clock of the chat's own, over an empty page, the tab showing only after.)
- **None marked yet:** one line ("No one here yet. Add the people and groups you talk with most.") and **Add**, which
  opens the same list as +. No Push and no writing bubble. Nothing is said before the chats have come (2 s at most).
- **The chat chosen last** is chosen next time (`TalkSettings.quickTalkPage`); else the first.
- **None yet:** "No quick talk chats yet. Turn on Quick talk on a contact’s or group’s page." with **Open Chats**.
- **Quick talk switch:** on a [contact's page](contacts.md) and a [group's page](groups.md), above When I’m away:
  "Quick talk", "A page on the Talk tab: swipe to it and hold to talk." Turning it on adds the chat as the last page;
  off takes it away.

The top bar is home's (the profile circle, "Talk", Offline); the cards (Register again, pair requests, linking) stay
on Chats. Talk mode from a conversation is unchanged.

## Before the faces row (until 2026-11-26)

The page as it was, kept for its history; the stage above replaced it.

- **Chat, Voice call, Video call** (2026-11-22, hen): three round buttons under the name: the conversation (back to it
  when the Talk screen came from it), and a voice or video call there.

- **Video** (push-to-video, 2026-11-22, hen; off by default): the first of the round buttons under the big button,
  "Video off" / "Video on" (asks for the camera the first time), then Chat, Voice call, Video call. Centred above the
  big button: this phone's front camera while Video is on (the camera stays open while the screen shows, so a press
  sends it with the voice at once), or someone's video burst while it plays, upright, in step with their voice.

## A chat that isn't on the tab, live to me (2026-12-01)

(hen: "when someone push to me and i am in talk screen and his not on the list, there is no indication who it is or how
to dismiss".) A chat that isn't one of the tab's gets a **guest row** at the end of the list while it is live to me:
its face and name, its line saying who talks, and at the row's end **Silence** (as beside every Push: the 5-minute
mute, lit teal while on, a tap turns it off; the chosen guest stays while silenced; its notification
with Undo) and **Hang up** while it is live to me, the same grey button as beside Push (talk.md, "End call": that chat only, nobody muted). The list scrolls
to it, and like any chat someone starts talking in, it is chosen (never while my push runs), so Push talks back to it.
The chosen guest stays after its push ended, for a reply, without the two buttons, until another row is chosen; one not
chosen goes with its push (a hands-free one after a renewal's gap, `LiveRun.GAP_MS`). Hang up (or silencing one that isn't chosen) takes the row
away. It is never kept as the tab's chat for next time. The rule is shared (`TalkTabGuests`, tested).

