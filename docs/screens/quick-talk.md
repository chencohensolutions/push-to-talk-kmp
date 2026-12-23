# The Talk screen (home)

The app opens on **Talk**, its home (2026-11-22, hen: the main screen is push to talk). It is `ui/talk/QuickTalkHome.kt`;
the list and its order are `talk/TalkList` in sharedLogic.

## Everyone on one screen (2026-12-02, hen)

hen: "remove call screen and chat screen. every contact will be in talk screen", then picked option B of
`mockups/talk-all-contacts/talk-all.png` "and still pinned first, the pinned is when 'show in talk screen' enabled in
contact chat settings". The Chats and Calls tabs are gone, and so is the tab pill: Push sits lower, where it was
([chats.md](chats.md) says where each tab's parts went).

- **The stage:** the chosen chat, in a raised card fixed under the header (`talk-stage`): its face (72 dp) with its
  ring, its name (17 sp) and its line; its live voice and video are drawn in it as they were in the chosen row (below).
  A touch opens its chat (the chat rises out of the card, as it rose out of the row). Scrolling the list shrinks the
  stage to a slim card (the face 44 dp, no line; 250 ms), never away, so who Push talks to stays in sight; back at the
  list's top it grows again.
- **The list** under it, everyone but the chosen one (`TalkList.rows`): every other contact and group, the latest
  first (`ChatList.rows`' order; faces 80 dp, see "Bigger faces, no names" below). A row: its face and ring, its line (the Chats row's: Blocked, "Safety number changed" in orange,
  "Waiting for them to confirm", "You: …", a group's "author: …", Paired; a missed call of theirs in red; someone
  talking in teal), its unread count. One touch opens its chat (`talk-row-<chat>`; 2026-12-02, hen: "its weird that you need to tap twice on person to go to chat screen"; option A of mockups/talk-one-tap): the chat rises out of the row, and that chat is on the stage when you come back (Push talks to it), unless my push runs (then the stage stays). Back lands the chat on the stage. The stage and the list are one
  piece moved from chat to chat (`movableContentOf`) as the chosen one changes, so the stage's card fades in as the old
  one goes (300 ms) and the rows glide to their places (`animateItem`), together, and the list keeps its scroll.
- **Bigger faces, no names** (2026-12-15, hen: "suggest better ux with bigger faces in mind and names can be
  removed", then "b with bigger faces": option B of project files `chat-list-faces/`, in the repo at
  `docs/screens/mocks/chat-list-faces/`, its faces 80 dp rather than the mock's 60). A list row is its face (80 dp)
  with its ring and badges, its line as a bubble coming out of the face, and the time at the row's end (the clock
  today, the weekday this week, else the date: `TalkList.stamp`). No name: the face says who it is. A group, or a
  contact still without a face (a letter circle), keeps a small muted name over the bubble (`TalkList.nameShown`).
  Their last message is a plain bubble beside the face (its corner by the face pointed); mine is a teal-tinted bubble
  at the row's far side, without "You:" (`talk-bubble-<chat>`); a group's keeps "author:". Someone talking: the
  bubble is teal ("… is talking") and Silence and Hang up take the time's place. A missed call is red, a changed
  safety number orange, unread bold, and the unread count sits on the face's corner toward the bubble
  (`talk-unread-<chat>`). The stage keeps its name and line.
- **Two across, the stage centred** (2026-12-16, hen: "redesign talk list with bigger faces and more symmetry", then "A
  but the main face should be bigger than the others" and "when scrolling down the stage should become more compact";
  option A of project files `chat-list-archive/`, in the repo at `docs/screens/mocks/chat-list-archive/`). This
  replaces the rows above. The stage is centred: its face 140 dp with its ring, its name and line under it; scrolling
  down slims it to a card with the face (44 dp) at the start and the name beside it, the face gliding between the two
  places (`StageLayout`). It shrinks as a collapsing bar does, with the finger: a drag up goes to the stage first (170 dp
  of it), then to the list; a drag down goes to the list until its top, then grows the stage; let go half way, it goes to
  the nearer end. (The first build shrank it by the list's scroll position, which the list's own new height reset: the
  list snapped back to the top, hen: "i can't scroll down".) My face is beside theirs on the stage (or joined to it while we are both hands-free). The
  list is a grid of two equal cells (`TalkCell`; `TalkList.pairs`): the face 112 dp in the middle, its unread count on
  the corner, the last message as a centred bubble under it (theirs plain, mine teal-tinted in the same place), and a
  small line with the time, a group's or a face-less contact's name before it. Someone talking: the cell turns teal,
  the face glows, and Silence and Hang up sit on the face's lower corners; their video grows under the bubble.
- **Archive** (2026-12-16, hen: "i want to be able to archive users in talk list"; `messaging/ChatArchive`, this
  phone only, `TalkSettings.archived`). A long press on a cell's face opens a short menu: **Move to archive**
  (`talk-archive-move`) and the chat's page. The cell leaves, the others glide into place, and the message bar says
  "Dana moved to the archive" with **Undo**. At the list's end, only while the archive holds a chat, a pill
  "Archive · 3" with the small faces of the latest three (`talk-archive`) opens the **archive's page**: the same cells,
  two across, no stage and no Push, a line saying the rule, a touch opens the chat, a long press offers **Back to the
  list** (`talk-unarchive`) and the page. Search finds archived chats too. **The archive hides and never silences:** a
  new message, push or call in the chat, theirs or mine, brings it back to the list by itself (`ChatArchive.cameBack`
  when the store publishes, whatever the sender's clock), and someone starting to talk to me in an archived chat puts
  it on the stage and back on the list at once. The chat on the stage archived from elsewhere: the stage takes the
  latest chat left (`TalkTabChoice.chosen` with the archive).
- **No pinned chats** (2026-12-04, hen: "remove the 'show in talk screen' from contact settings"): the **Show on the
  Talk screen** switch is gone from a contact's and a group's page, on both apps, and with it the Pinned and Everyone
  parts of the list. Pins made before are no longer read (`talk_quick_chats` stays in the phone's settings, unused), so
  those chats take their place by their latest message. The widget's and the car's choices are by name.
- **The header:** "Talk" beside my profile circle, then the **magnifier** (`talk-search`) and **+** (`talk-add`), which
  opens [New chat](contacts.md). The magnifier puts a search field in place of the title (`talk-search-field`, with a
  cross, `talk-search-close`, that ends the search): the list keeps the chats whose name has the words in it (any
  case), "No one by that name" when none does; the stage stays.
- **The cards** (an update, register again, a pair request, linking) are at the top of the list.
- **Someone live to me in a chat that isn't on the stage** (my push runs elsewhere, so the stage stays): its row's face
  glows and its line says who talks, with **Silence** and **Hang up** at the row's end (as the guest rows had); a
  chat I silenced keeps its lit Silence there for the 5 minutes. The guest rows themselves are gone: every chat is on
  the list (`TalkTabGuests`, unused since, was removed on 2026-12-09).
- **Which one is on the stage** is as the chosen row was (`TalkTabChoice`): the chat someone just started talking to me
  in, unless my push runs; else the one touched, or the one on the stage last time (`TalkSettings.quickTalkPage`); else
  the latest.
- **No contact or group yet:** the cards, "No chats yet. Add a contact by scanning their QR code." and **New chat**.

- **The bottom is the chat's** (2026-12-23, hen: "in talk screen, make the bottom like the chat screen"): the chosen
  chat's writing line and Push row, drawn as in [the chat](conversation.md): the options button at the line's start (its
  drawer is that chat's), the wide box with + and the camera inside it, and under it Silence, Push with its camera and
  lock halves, and Hang up. The note about someone saving battery stands over the box as there. Two things differ: the
  box says "Message to Dana", and a touch on it opens the chat, writing; and Push is always here, whatever the chat's
  **Show talk button** says. Before, the box was narrow with + beside it, there was no options button, and Push had the
  slides up and left.

What follows is the screen as it was before, as the Talk tab of the Quick talk chats; the stage keeps what is said of
the chosen row.

- **Made simple** (2026-11-26, hen: "its too complicated", "only chats marked as quick chat should appear there, its
  not many", "the video and voice do not integrate nicely", "the chat ux and animation should resemble the chat
  screen"; option A of `docs/screens/mocks/talk-live-list-review.png`, in place of the live list tried the same day).
  Three rules: touch a name to open its chat (it is on the stage when you come back), hold Push to talk, touch the writing bubble to write.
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

## The call at the top (2026-12-09, hen)

While a hands-free call (or someone alone hands-free) is on, the Talk screen shows it centred just under its header,
as every screen of the app does (calls.md, "The call at the top"). The stage (which doesn't scroll) starts under it;
with no stage the list scrolls under it, its room only the list's top padding (2026-12-09, hen: no band behind it). A tap
opens its full screen. Push while I send hands-free is the teal live microphone (conversation.md).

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
away. It is never kept as the tab's chat for next time. The rule was shared (`TalkTabGuests`, removed on 2026-12-09 with the guest rows' last reader).

