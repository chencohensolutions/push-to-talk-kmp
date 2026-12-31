# Conversation

`ui/contacts/ConversationScreen.kt`; opened from [Chats](chats.md), New chat, or a [notification](notifications.md).
Signal's conversation in the library's look. How texts, receipts, typing and presence work is in
[design.md](../design.md), "Phase 3".

- **Header:** slim (2026-11-25, hen: "shrink the header height"): 56 dp under the status bar, with a 44 dp face (2026-12-15, hen: bigger faces; it was 48 dp with a 32 dp face, and a group's picture is 40 dp); back
  and the name's row keep 48 dp touch targets. Back; the contact's letter circle, their name (the display name when they gave one) and a shield (amber) only while
  their safety number is not verified, a tap on it opening the safety number (2026-11-26, hen); under it "typing…" or "online" (teal), or "last seen <time>" (muted; a date before today), or nothing when
  it isn't known or hidden. A tap on the name opens the [contact's page](contacts.md) (safety number, block, remove).
  At the right, **Video call** and **Voice call** ([calls.md](calls.md)), then the **Talk button** (a walkie-talkie) opens [Talk mode](talk.md); it shows only where one can talk
  (paired and not blocked, or a member of the group). While someone talks there (or this phone does), a teal line
  under the header says so ("Dana is talking", "Live"); a tap opens Talk mode.
- **Safety number changed** (a warning card on top), when `Contact.changedKey` is set: "They may have a new phone (they
  started over), or someone may be pretending to be them. Nothing goes either way until you accept. To be sure, compare
  safety numbers on their page." **Accept** takes the new key here, in the chat (2026-12-04, hen: "the approval step in
  chat with a notification so no one misses it"; it was **Review**, which opened their page). A notification comes with
  it ("<user>'s safety number changed", `MessageNotifier.keyChanged`) and opens the chat; accepting takes it down.
  Until it is accepted the writing box and Talk give way to "Accept <name>'s new safety number above to write".
- **Waiting for approval** (a warning card on top, on the phone that started over), while `Contact.waitingApproval`:
  "<name> hasn't approved your new phone yet. Nothing goes either way until they do." **Send approval link** shares
  the link (`ApproveLink`) through the system's share sheet, with "I started over in Talk on a new phone. Open this
  link to approve my new key"; the writing box gives way to "Waiting for <name> to approve your new phone". Opening the
  link on their phone approves (when it matches the announced key), says so in the message bar and opens the chat.
- **Texts**, newest at the bottom: theirs in Raised bubbles on the left, ours in Ink on the right; under each the time,
  and for ours how far it got: "Waiting to send" (the outbox), "Sent", "Delivered", "Read", or "Not sent · tap to try
  again" (orange; a tap retries). At the bottom, a new message scrolls into view; scrolled up, the list stays put.
- **Bursts and voice messages** are bubbles with a Play button, a bar and their length ([talk.md](talk.md)).
- **A push written out** (2026-11-30, hen, mock A): a voice bubble this phone wrote out (each phone writes its own; nothing is sent) shows as its words, with a small
  Play line over them (Play or Pause, the length, "Talk", the unheard dot). Playing, the line says "0:03 / 0:07", the
  word being said is marked, the words said are in ink and those to come muted. A tap plays or stops the voice; a long
  press saves it as a file. My own pushes show their words the same way (design.md, "Pushes as text").
- **The line:** "Message", up to 5 lines, and **Send** (ink) once there is text; while it is empty, the microphone
  instead: hold it to record a voice message ([talk.md](talk.md)). Typing is told to them while the line has text.
  Instead of it: "You blocked <user>. Unblock them on their page to write again.", "Waiting for them to confirm the
  pair", or "This contact isn’t in your list anymore."

While it is on screen, texts that come in are read at once (no notification), and a read receipt goes back.

With its full map open the chat is the drawer under it, folded to its newest message and Push, or pulled up without its header; what comes while it is folded stays unread
([location.md](location.md), "The chat under the map").

While someone shares their location live, their face in the header wears a teal pin and a row lies under the header
(`location-banner`, 48 dp) with the faces of all who share, Open map, and Stop or Start sharing; the header's own line stays as it is without a share. While I share, the options button wears the pin and its drawer's first row says so, with Stop:
[location.md](location.md).

A group's chat uses this screen with a group header and authors on the bubbles: see [groups.md](groups.md).

**Runs** (2026-12-07, hen, the project's `group-bubbles/` mocks; "it will also look the same in one on one chat but
without the face"): messages one writer sends one after another (mine with mine) are a run: 2 dp apart instead of 6,
and where two meet, their corners on the writer's side (the end for mine, the start for theirs) are 5 dp instead of 16
(`ChatRuns`, `ChatRow.Bubble.joinsAbove`/`joinsBelow`; `bubbleShape`, `myBubble`). Read faces, reactions or a thread
under a bubble, a day line or any row between, a picture message or a sent face end a run. In a group a run of theirs
shows the writer's face beside its first bubble ([groups.md](groups.md)). Their live draft, and the message it became
(which keeps the draft's row while the chat stays open), go on runs the same way: no name inside, the face only when it
starts a run (2026-12-19, hen: a live-typed message showed its writer's name and stood apart until the chat was opened
again; `ChatRow.LiveDraft`/`Landed` `joinsAbove`/`joinsBelow`/`face`).

- **New messages at the bottom** (2026-11-22, hen): at the bottom of the conversation (or one message from it), a new
  message or clip scrolls into view, also one that comes with several rows (a video with a time line over it; 2026-12-23,
  `ChatRows.atEnd`: before, only the arrow showed); scrolled up, a "New message ↓" chip shows at the bottom, which scrolls down. What
  this phone sends always scrolls down.

- **The microphone by the text field is push-to-talk** (2026-11-22, hen): hold it to talk live to them, as on the Talk
  screen (the floor, the burst in the chat); slide away to cancel. It no longer records a voice message.

**Pushes as live words** (2026-12-10, hen picked B, "just like typing, mic caret"; design.md, "My pushes as live
words"): while I hold Push with Send my pushes as text on, my words fill my writing box with a breathing teal mic at
their end (`chat-input-said`), and over there they are my live draft as below, with the teal mic where the caret is
and the push's seconds in teal before the time. On release they land as a text with a small voice chip under it
(`voice-chip`: mic, Play or Pause, length) that plays the push; the push itself isn't shown again.
While it goes its push has no bubble on either phone (2026-12-12, hen: "when pushing voice i see a bubble being
visible, it shouldn't"; "also on the other end, it should feel as live typing and sending"; `TalkUiState.wordsHidden`):
my words stay in my box until they are written out whole after I let go, then fly from the box into their text as a
typed message does on Send; over there the live draft becomes the text. Going hands-free, cancelling or nothing
heard shows it as a push again; a listener whose text doesn't come within 15 s of its end sees the push.

**Live drafts** (2026-11-23, hen): when the contact uses Live typing (Settings › Privacy), what they are writing shows
at the bottom as an outlined bubble laid out exactly like the message it will be (2026-11-30, hen picked option A; no
"Writing…" any more): in a group their name on top, their text with their caret blinking where it is (at the end when
their phone doesn't say), and under it the time where a message's is, in its style: the clock's time now, which moves
on as the minute turns while it shows (`ChatRow.LiveDraft.time`, from `ChatWords.time` like a message's; the chat's
`ChatRowsController` works the rows out again at each `ChatRows.nextMinute` while a draft shows). With no letters yet it
is a one-word message's size: the caret and the time. A reply being written shows in its thread instead (see
Replies, "Writing in a thread, live"). Updated as they write, deletions
too; the message replaces it. It stays while their writing box has the focus and words in it
(2026-12-23, hen: "the live typing bubble should stay as long as the textbox is focused and have some text"; a pause
of 6 s took it away, and the next keep-alive brought it back), until 30 s pass with nothing written (hen the same
day: "a timeout of a minute of inactivity", then "or 30 seconds"; `WRITE_IDLE`; the next letter brings it back), and goes at once when they empty the box, leave it or the
chat, or their app goes to the back (back in front, it shows again). Android: `TellWriting`, for the chat's box and a
reply's; `Messaging.typing` tells it again every 5 s (`KEEP_WRITING`). When their phone goes silent both "typing…" (8 s after their last
signal) and the draft (20 s) end in the shared state itself, and at once when they go offline; neither is ever kept
on the phone (2026-11-30, hen: Sharon showed as typing while asleep: the chat's own clock stopped when "typing…" ended,
before the draft's 20 s, so her last draft stayed). Whatever
their phone says, or fails to, this phone too takes a draft away once its words and caret are the same for 30 s
(`Messaging.STALE_DRAFT_MS`), so none shows for good.
A growing draft stays in view when the list is at the bottom; when the message comes, the draft turns into it in place
(250 ms: the caret goes and the faint fill turns solid in one move; the text and the time stay exactly where they are,
the time now the message's own, written the same way, so at most its digits change), in the chat and the quick-reply
window alike.
2026-11-24 (hen): the draft and its message are one list item (one key, `LiveKeys`), so nothing is removed and added:
no jump, and nothing scrolls when it turns (it is in place already); if the message differs from the last draft its
text crossfades. Their draft counts as a new message for scrolling: appearing or growing at the bottom, the list glides
to it; erased, it shrinks away and the list glides back.
While my reply box is open or opening their draft (and a message of theirs) moves nothing: the list stays where the box has it, and a new message of theirs shows as unseen (2026-12-02, hen: "when someone is live typing i can't reply to any message until i leave the chat and return"). The box's own scrolls survive another scroll preempting them; the glide to a box whose row is out of view is asked again until the row shows, then jumped to, and a box whose row still doesn't show is given up, never left open unseen (2026-12-03, hen: "i still cant reply on old testbot message while he livetype or was live typing").

**Scrolling to new messages** (2026-11-24, hen): at the bottom, a new message (or one sent) glides the list to the new
end, eased over 300 ms, after the new item is laid out, landing exactly at the bottom (`glideToEnd`). Scrolled up, the
list stays and the "New message" chip shows.

**Send's flight** (2026-11-24, hen): the bubble written in becomes the sent message. A copy is drawn over the chat from
the draft's place to the message's slot (kept unseen at the end of the list, scrolled into view, wherever the keyboard
puts it), 300 ms on one easing: the coral outline gives way to the teal fill, it moves and resizes with the text at its
size, "Your message" fades out and the time and status circle fade in. At the end the message shows and the copy goes in
the same frame. As it leaves, a new empty draft pops up in the pinned place (from 0.85 with a fade, 200 ms), the keyboard
still up and focused on it. The same in the quick-reply window.

**The keyboard** (2026-11-24, hen): the chat follows the keyboard's animation frame by frame (its insets, `imePadding`,
with the activity edge to edge and adjustResize); the list, upside down, stays anchored at its bottom and rides up and
down with it, with no scroll afterwards. The button row folds away by the same amount the keyboard is open (no
animation of its own), and the room under the list is the pinned draft and the row as measured, every frame. The
quick-reply window isn't fitted by the system any more: it grows upward by the keyboard's height as it animates.

**Right to left** (2026-11-24, hen's phone is in Hebrew): pivots are left-based, so a bubble grows from its own side
(`sideOrigin`: theirs from the start, the right in Hebrew; mine from the end); Send's flying copy covers the whole chat
and is placed at its window position with `place()` (not mirrored), so it flies to its slot rather than to the mirror
of it. Tested in RtlTransitionsTest.

**Voice | video** (2026-11-24, hen): gone (2026-11-24, later: "holding the button transmitting audio, sliding the
button up open hands free video"). The Talk button is always voice; video is hands-free, from sliding up to the lock
(see "Hold for voice, slide up for hands-free video" below). The camera opens only as the finger starts sliding up, and
while video is live.

**Writing in the chat** (2026-11-23, hen, from the approved mockup "chat-typing-in-chat"): there is no line to write in
at the bottom. The last thing in the chat is an empty dashed bubble on this phone's side, "Write a message…"; a tap
opens the keyboard and makes it the draft: an outlined bubble (coral outline, faint fill, "Writing…") edited in place,
with a round Send inside it at the bottom end. The chat keeps it in view as it grows; Live typing, when on for the
chat, sends this same text. Send fills it in place into the sent message (250 ms, the same turn as an incoming draft),
and a new empty draft comes under it with the keyboard still up. With the keyboard up nothing else shows under the
chat; Back or a tap on the chat puts the keyboard away. Under the chat, a row of round buttons, icons only (each with
its name for TalkBack): Video call, Push-to-talk (big, hold to talk), Voice call, Voice message. Voice message: a tap
starts recording; a strip at the end of the chat shows a red dot, the time (a running clock, `Elapsed.since`, as every
other: whole seconds gone), the voice's level and ✕ to throw it away,
and the button is Send meanwhile. The header keeps the name, presence and Talk mode; the call buttons moved down. The
old line had no attachments, so nothing else needed a new place.

**How far they read** (2026-11-23, hen, from the approved mockups; `ReadMarks`): no "Read" word. Beside the time of
each message of mine they haven't read, one small circle (hen picked "filling circle"; replaced by envelopes 2026-11-24, see Status marks below): a dashed ring turning slowly
while sending, an empty ring once the server has it, a solid dot once it is on their phone, nothing once read; each
change eases (the ring closes, then fills). Their small letter circle sits right after the last message of mine they
read, gliding down as they read; a tap shows when they read it ("read 20:44"). When they read everything it sits at the
very end, and when they start Live typing that circle grows into their live draft (and back if they clear it). When the chat's last message is theirs,
they read all of mine and I see them online, their circle sits under that last message, at the chat's end, not under
my last one (2026-12-05, hen; `ReadMarks.toEnd`, one to one).
One to one, as in a group (2026-12-06, hen: "make in one on one chat the same logic"): a message they wrote after
reading my last one counts as read and received up to it, so their circle moves under it; written before they read
mine, it moves nothing (`ReadMarks.progress`).
Receipts wake no one (2026-12-06, hen: "why the phone need to wake up for this?"): a received one goes with no
push, a read one wakes only the reader's own other phones (`push_user`), which take its notification down, in a group
as one to one. The others pick them up when they next connect and show the server's time, not the time picked up;
one that couldn't go waits for the connection, in a group too (`Messaging.sendReceipt`). The one exception: a receipt that answers my
"Tell me when" › reads ask goes again with a `message` wake-up for me alone (2026-12-17; "Tell me when" below; It
arrives is told by the server).
No circle when they turned Show I've read off for this chat: their phone sends no read receipts then (their marks
stop at the dot). Hiding one's presence doesn't hide reading; the reader's phone decides, not mine (2026-12-05: hiding
my own presence hides everyone's from me, and it used to hide every circle too). A delivered receipt that couldn't go
(a phone woken by a push that closed again) waits for the connection, as a read one does. In a group (2026-11-23, hen) each member's
phone sends one read receipt to the group (end to end, through the group Send, no push), and each member's circle
sits under the last message they read, whoever wrote it (2026-12-05, hen; their receipt already lists everyone's
messages, and the phones keep it now), and their dashed circle under the last message their phone has, whoever wrote
it (the delivered receipts too: a member whose phone missed others' messages shows it; a member's own message moves their dashed circle down to it when their phone had the one before it, 2026-12-07, hen: "the dashed face should be on the final line"): at most 3 in one place, then "+N"; a tap lists who read and when. A
member with Show I've read off for the group shows no circle; a message of mine counts as read once anyone read it or a later one.

**Transitions** (2026-11-23, hen: "everything with a transition, no sharp changes"): every item in the chat fades and
slides in and out and glides when it moves (200 ms); the marks cross-fade; the button row folds away and back with the
keyboard. The chat itself opens and leaves in one move over the page under it (2026-11-29, hen; see
[chats.md](chats.md), "Opening and leaving a chat is one move").

**Video bursts in the chat** (2026-11-23, hen: "every video a person sends will be in the chat"): a push-to-video burst,
sent or received, is a video bubble at its time: its first picture (decoded from the clip kept on the phone, in
memory only), its length ("live" while it is said), a play mark; a tap plays it full screen over the chat (Follow face
as set) with the controls every video has there ([viewer.md](viewer.md), "A video's controls"; `PushFullScreen`), Back or ✕ closes it; a long press saves it as a file. Voice bursts stay voice bubbles. **Its player row** (2026-12-20, hen: "i want
to see controls, like play and stop and seek", picked B of the mocks in project files `video-bubble-controls/`): under
the picture, inside the bubble, the row every video has (`VideoRow`; `VideoClipContent`, `VideoPlayerRow`; tags `video-play-<id>`, `video-seek-<id>`). Play plays it in the bubble with sound from where it was
paused (`Talk.play(id, fromMs)`: the voice from there, the pictures from the key frame at or before it); Pause stops it
and keeps the place (the first picture shows meanwhile); letting go of the bar plays from there while it plays, else
moves the paused place. Played to its end it is back at the start. A tap on the picture opens full screen, going on
from where it is when it plays. The floating chat's small bubbles (`compact`) have no row. A voice push turned video
on the way (Mute's slide, or the slide up to the camera while hands-free) is kept on the talker's phone with the
camera's pictures from the switch and its voice from the start (`Talk.upgradeVideo`, `Captured.VideoOn`; 2026-12-20,
hen: before, its copy here was the voice only, marked video, and the bubble stayed black).
Push-to-video from the chat (2026-11-23, hen; since 2026-11-24 only hands-free, from sliding up to the lock): holding Push-to-talk puts this phone's camera live in an outlined bubble at the end of the chat (no red dot, no name; the video pill below has its time under the picture); on release the same bubble stays and becomes the sent video (first picture, length, status circle). Their
push-to-video plays live in their bubble the same way, then stays as the video. No separate preview over the chat.

**Both pushing at once:** both are live at once; nothing waits for the other (2026-11-27, hen: "remove this logic").
Two video bursts that overlap
in time, one each side, sit side by side in one row (theirs on their side, mine on mine), the later one lower by how
much later it started, both a little smaller.

**The draft is pinned** (2026-11-23, hen): this phone's draft bubble (and a voice message's recording strip) is not
in the list: it sits fixed under the chat, above the keyboard or the buttons, and grows upwards; the chat is laid out
above it and scrolls behind nothing. On Send the message fills in at the end of the list and the pinned draft empties.


**The button row, on the screen itself** (2026-11-24, hen): laid out left to right the same in Hebrew and English, so
the thumb finds it in one place: the big push-to-talk button near the right edge, under the right thumb, with a
microphone on it (the bell while urgent). There is no Voice message button (2026-11-27, hen: "remove the microphone
button, keep only the push to transmit button, use the mic icon for the main button"): its place on Push's left stays
empty for the side target while Push is held. No call buttons in the chat (2026-11-25, hen: "in chat screen, remove the video and voice call buttons"),
in the full chat and the floating chat alike: voice and video calls start from Talk mode's actions and from a call's
entry in the chat ([calls.md](calls.md); the Calls tab is gone, 2026-12-02).

**The writing bubble** (2026-11-24, hen: "a bit wider"; in the chat screen a wide pill since 2026-12-21, see "The writing
pill and +'s tray"; these widths are still those of a reply's box and the edit box): the empty "Write a message" one is 38.2% of the row (1 − 0.618, the golden ratio); writing,
it starts at that width (nothing shrinks as the first letter goes in) and grows with the text, at once, up to 85%,
then wraps (`draftWidth`); anchored on my side (the left in Hebrew, `MySide`). Sent bubbles keep their 78% at most, and
Send's flight eases the width from one to the other. The edit box takes the same widths, never narrower than the
bubble was; the text wraps inside it, and past 6 lines it scrolls inside
with the caret in view. Their live draft follows its text at once too; only its turn into the message eases. Its
place, and the row's folding, come straight from the keyboard's animated insets, frame by frame.

**Typing reads** (2026-11-24, hen): typing or a live draft to them marks what they wrote read first, the receipt before
the draft (Messaging.sendTyping, draft). In the floating window only sending reads them, and only those it revealed
(notifications.md, "Only what it showed is read") (2026-12-10, hen: "only if
the user will interact and send message from the floating"): a text sent, a push from its Push or the floating bar's
face, or the live typing that goes out as they write; opening the draft, a reaction, playing or only showing the
window doesn't.


**Editing my voice's words** (2026-12-11, hen): a double tap on my voice bubble's words (not a video's) edits them the
same way, starting with the caret at their end; ✓ saves them on every phone in the chat, marked "edited" (design.md,
"Editing my words").

**Editing a sent text** (2026-11-24, hen): a double tap on one of my texts turns it in place (200 ms) into the writing
bubble's look, the caret where the finger was (the text's own layout, right to left too), the keyboard up. The box
keeps the bubble's bounds: the same width, place and lines; only its colour and outline turn (teal to coral, no
label), and ✓ takes the place of the time and its mark at the bottom, so the height doesn't change either. It widens
only when the typed text no longer fits, toward the middle (the right in Hebrew), up to 85% of the row, then wraps
(`editBoxWidth`, RtlTransitionsTest). A tap on (or focus in) the writing bubble ends the edit unchanged, the focus moving there with the keyboard staying up; a double tap on another of my texts ends the first and starts the new one (`EditSession`, EditSessionTest). ✓ saves; Back or a tap outside turn it back unchanged (no ✕). The edit goes end to end like
a text (`EditContent` in Content field 19, kept and pushed silently, also to my other phones; in a group through the
group's Send); every phone replaces the text and shows "edited" by the time. The caption of my sent pictures is edited the same way (2026-11-28, hen:
"double tap on message text to edit"): a double tap on their bottom half (or Edit with the message selected) turns
it to the writing look in place, the caret at the character tapped, ✓ where the time was; it may be emptied, and it
changes on every phone without a new notification (`CaptionEdit`; `Messaging.editText`). Only the author's edit of their own text
counts; an id a phone doesn't have is ignored; older apps skip the field. While I edit, live only like live typing
(ephemeral): with Live typing on for the chat they see that message's text change letter by letter in place, else
only that it is being edited; either way their bubble gets a soft outline and "Editing…", and its size eases. A cancel
puts it back; it also goes 20 s after the last word. No server change: live-only sends exist. Messaging.editText,
editLive; MessagingTest covers the edit, the author check, an unknown id, and the live view on cancel and timeout.


**Status marks** (2026-11-24, hen's pick "E2 · Flying, sent, sealed", replacing the filling circle): on my messages,
by the time, an envelope drawn on a 16-unit square in the time's colour at 75%: Sending flies (shifted ahead, two
speed lines trailing and drifting; mirrored in Hebrew so they trail behind); Sent rests; Delivered gets a round seal
on its flap, popping in; Read: no mark (their letter circle says it). Each change eases. Failed: the envelope in the
warning colour. `StatusMark`, the chat, the quick-reply window and groups.


**Neighbours follow in the same frame** (2026-11-24, hen: "don't make the surrounding objects move with delay"): while
a bubble changes its size in place (an edit, Send's flight, a live draft or live edit), the other items have no
placement animation of their own, so they move with it frame by frame; when one is added or removed they glide.


**Selecting messages** (2026-11-24, hen, Signal's way): a long press selects a message (a soft highlight); the header
turns into its actions: ✕ and how many on the start side, then Edit (one text of mine: the same in-place edit box,
the caret at the end), Info (one: a sheet with when it was sent or received, for mine when it was delivered and read,
and when it was edited; in a group, for any message, mine or not, each other member with "Read" and when, else
"Delivered" and when, else "Not yet", read ones first; 2026-12-06, hen: "for every message, not just mine") and Delete. A tap adds or removes others; with more than
one, only Delete. Back or a tap outside ends it. The edit box keeps only ✓ (18 dp, 48 dp touch area, 6 dp under the
text). The sheets are drawn in the screen (no dialog window, so the quick-reply window has them too).

**Delete** (2026-11-24, hen): Delete for everyone (all selected are mine) or Delete for me (anyone's, this phone only,
nothing sent). The messages leave the chat at once (they fade and the others close up), for the others too
(2026-11-28, hen: "delete them from other peer instantly, don't wait 5 seconds"), with "Message deleted · Undo · Delete now"
above the writing bubble for 5 s ("allow to undo deleted image or message in 5 seconds grace, allow dismiss the undo
message"; "add button delete now instead waiting 5 seconds"). Undo puts them back here and on the others' phones (`RestoreContent`, Content field 35: the message as it
is, its words and items; their phones fetch its previews again); Delete now ends the 5 s at once (what waited goes now)
and puts the pill away. What this phone and the server
keep of them (a clip's file, the pictures' previews and originals) goes only once the 5 s (`UNDO_MS`) have passed, so
an Undo finds them still there. A burst, voice message or call can't be put back on the others' phones, so its delete
is sent only after the 5 s. Taking one picture out of a sent message (the bin on it) works the same way: "Picture
removed · Undo · Delete now", gone for the others at once, back at its place on Undo.
For everyone It goes end to end (`DeleteContent`, Content field 20, kept and pushed silently, to my other phones and,
in a group, through its Send); older apps skip it. Their phones keep a faint "Message deleted" in its place (any live
edit view cleared, a burst's or voice message's file removed); my other phones drop it. Only the author's delete
counts; an unknown id is ignored (MessagingTest).


**Days** (2026-11-24, hen): a quiet divider where the day changes (Today, Yesterday, a weekday within the last 6 days,
a date this year, else the full date; calendar days in the phone's time zone), and a small pill floating under the
header with the day of the topmost message on screen when it isn't today, crossfading as the day changes and fading
away at today's messages (DaysTest).


**Scroll to the end** (2026-11-24, hen): scrolled up more than a screen (or with new messages below), a round ⌄
appears (scale and fade) above the writing bubble on their side (the right in Hebrew), clear of the buttons, with a
badge of how many came in meanwhile; a tap glides to the end and clears it; at the end it goes. It replaces the "New
message" chip.

**Unread lines, and jumping to them** (2026-12-07, hen; mock in project files `unread-jump/`, hen picked "open right at
the first unread"): what was unread as the chat opened (replies too) is taken before the chat is marked read and kept
until the chat is left (`ChatRowsInput.unread`). Each run of it gets a line over its oldest message, under its day line:
"9 unread messages", or "2 unread replies" when the run is only replies (`ChatRow.UnreadLine`, placed by
`UnreadLines`). What was read before (mine too) splits runs; a picture message, or a later part of a thread, is one
message for this. Later replies come down where they came (a later part), so unread replies make runs in time as
messages do. When the first line is off the screen as the chat opens, the chat opens with it near the top, a little of
what came before above it (older than the newest 200: those are shown first); when all of it fits, the chat opens at
the end as before. While an unread line is below the screen the ⌄ shows with "Next unread" beside it, its badge
counting what was unread down there (and what came in meanwhile); a tap glides to that line, near the top, and once
none is left below it goes to the end as before. Not in the floating chat or the Talk tab, which read the chat as it is.

**One order, and the time it was sent** (2026-12-07, hen: "is it possible that the order will be consistent over all
members?", "the time for all phones is relative to server time so it will feel consistent to everyone"; hen chose
"by arrival"): a chat is in the order the server got its messages, the same on every phone; my own message moves to
the server's time once the server takes it, and my other phones file their copies there too. A bubble's time is when
its phone sent it, on the server's clock (the phone's clock plus how far it is off, learned from each accepted Send),
so it reads the same everywhere even when a phone's clock is wrong; a message that reached the server a minute or more
after it was sent shows, as its time does (same colour and size), "· הגיעה 10:40" (arrived) beside it (`lateAt`; hen chose A in project
files `send-time/`), so its send time under later ones doesn't look like a wrong clock, and "wrote from here" marks it. A message's Info (long-press › Info) lists, on the server's clock: Sent,
Reached the server, and for theirs Reached this phone (`TextMessage.arrivedAt`, 2026-12-07, hen: "how can i see the
time the message arrived the device?"), then delivered and read as before. The iOS app still shows the filed time.

**Wrote from here** (2026-12-07, hen: "some kind of indication that a message was sent before receiving and reading the
previous messages", "for specific user that went offline also"; mock in project files `crossed-messages/`, hen chose
B): every text, picture message and voice message carries the newest message its writer's phone had in the chat as
they sent it (`TextMessage.seen`, taken at its first try, so the outbox's later tries keep it). The messages of others
between that one and it, here, are those the writer hadn't seen. When one of them is at least a minute older than the
message (people writing at the same moment cross by seconds all the time), a quiet row goes over the oldest of them: a
dotted line, "Avi wrote from here" (Hebrew in the writer's form: "אבי כתב מכאן", "שרון כתבה מכאן", several "כתבו"; mine
"כתבת מכאן", with others "אני ו… כתבנו מכאן"), and each writer's face dashed in their colour, as under what their phone
has (`ChatRow.WroteFrom`, placed by `WroteFrom`, right over its message and under an unread line there). Why the message
was late doesn't matter: the server down, or only the writer's phone offline. A writer's several messages from the same
place give one face; writers from one place share the row. Messages from older apps carry nothing and get no row. No
tap. Not in the floating chat, the Talk tab or the iOS app yet.

**Scrolled up, the list stays put** (2026-11-30, hen): a new message glides the list to the end only when it is already
at the end, or when I send a text. A push of mine (held, hands-free and its renewals, a voice message) made while
scrolled up leaves the list where it is; the ⌄ shows that something new is below.


**Their caret** (2026-11-24, hen): with Live typing on, the writer's caret (and selection) goes with the live text, a
caret move alone too, at most 10 a second (TypingContent and EditContent `selStart`/`selEnd`, optional, -1 when not
said; older apps skip them). In their live draft (a lighter shade of their bubble's outline colour) and in a message they are
editing (the accent colour), a thin blinking caret at that place, placed by the text's own layout (right to left and mixed text land right), gliding between
places; a selection gets a soft highlight. Gone with the draft or the edit (save, cancel, timeout). Without a caret said
(an older app), the draft shows a bar at its end as before (MessagingTest).


**The writing bubble, one element** (2026-11-24, hen; 1.4.19; the chat screen's own has the pill's rounded
ends since 2026-12-21, in these same colours): no "Your message" label. Resting ("Write a message…",
dashed) and writing (coral outline, caret, Send) are one element that morphs both ways in 250 ms on the keyboard's
easing: the dash fades into the coral outline, the fill deepens, the resting words fade and slide a little as the
caret fades in, Send scales in; empty on leaving, the exact reverse; with text in it, it stays writing. The same size
in both (no jump), anchored on my side at 38.2% of the row. A tap anywhere on it (not only on its words; 1.4.21) or its focus starts writing. Send's flight
has no label to fold either.


**Videos play by themselves, in silence** (2026-11-24, hen; for every kind of video since 2026-12-23, hen: "videos will
auto play with silent when scrolling in to and stop when scrolling out of the video", "and a mute toggle button"). Pushes,
shared videos and films of Film live, live ones too, are alike in this (`VideoTurns` in the shared logic, `VideoAutoplay`):
- One at a time. A video plays once 60% of it is on the screen (of one taller than the chat, of what fits), and keeps its
  turn until less is; of two that come together the upper one is first.
- Once, from its start or from where it was scrolled away. At its end its first picture is back and the next one there
  plays; scrolled away and back, it plays again.
- Its row says all of it: Pause, the bar, and the speaker, which turns this one's sound on or off. Play by hand is with
  sound. While one plays with its sound none plays by itself; that one stops when it leaves the screen.
- One whose video isn't on the phone yet, or a push kept with its voice only, doesn't keep the others waiting.
- Paused by hand it stays paused, and nothing else starts, until it is scrolled away.
- Not under a full screen, nor with the app left. In silence it leaves other apps' sound alone, and a push seen so doesn't
  count as heard. A film is downloaded only while it plays, from 250 ms after it stands there, so a fling downloads nothing.
- The floating chat's small bubbles have no row: a speaker-off mark in the corner, or a double tap, plays with sound.

While one is on the whole screen its bubble shows only its first picture: the one moving picture is there.


**Chat direction** (2026-11-24, hen; 1.4.22): each contact's and group's page has Chat direction: Follow the phone
(the default), Right to left or Left to right, this phone's only (TalkSettings.directionFor, never sent). The chat (and
its quick-reply window) is laid out that way: which side the bubbles, the writing bubble, the circles and the
animations take. Each message's words keep their own direction from their first strong letter (`LibraryType.Message`,
TextDirection.Content), so English is left to right and Hebrew right to left in either layout, and a live caret lands
by that (it showed at the start of an English line on a right-to-left phone).

**Their read circle as I send** (2026-11-24, hen; 1.4.22). Their phone says when it has the chat in view
(ViewingContent, live only, every 20 s, and when it leaves; only from those who show when they're online; the
quick-reply window once its user has answered there, when it starts reading at once). Sending at the end of the chat:
- they have it in view: the circle stays at the end and the new message comes in above it, the rest moving up in one
  glide; their receipt then moves nothing (no receipt in 3 s: the circle glides back above it);
- else: the new message comes in under the circle and all of it moves up in one glide; when they read it, the circle
  slides down past it (the circle is one item wherever it is, so it slides rather than fading).
In a group each member's circle follows the same rule. Send's flight goes straight to the message's own slot.

**Live edit's end** (1.4.22): saving sends an end to the live view too, and a live frame written before the save that
comes after it is ignored (each live frame carries when it was written), so "Editing…" never stays on their phone.

## Live in the chat (2026-11-24, hen)

- **Who is here.** No general "online" or "last seen" in the header (only typing is said there). Whether they are in
  this chat shows at its end: their face (or letter) where their reading reached, full size with a slow teal ring
  breathing around it while they have this chat open (the viewing signal), smaller and grey after. In a group each
  member's face has its own ring; those here come first in the at-most-3-then-+N row. Someone who hides their presence
  sends no viewing signal, so they never ring. A chat left open under a locked phone (a push's lock view, a call over
  the lock screen) is not "open": no viewing signal and nothing read there until the phone is unlocked (2026-12-17,
  hen: Sharon, asleep, showed in his chat and his pushes read; `Messaging.setLocked`, the keyguard in `MainActivity`).
- **The live panel** (2026-11-24, hen: "when two sides push to video show videos at top side by side; when I push
  show the video on the top, never on bottom"; then "the video should be the same size" as the floating window).
  Who is live here and on what comes from the chat's live view (`ChatLive`, refactor step 1): their push is video
  when its pictures arrive through the room or its message says so (it was the message alone here, so a voice push
  turned video by their slide up kept a voice pill until the pictures counted elsewhere); one to one, them rather
  than my other phone while both talk (P10); a muted chat's talker still shows here, silent (`onScreen`).
  Push-to-video shows only under the header, never at the bottom: a box 23.6% of the screen high and as wide as the
  picture's own shape (no crop, no bars), rounded 18 dp, centred. Both at once: two such boxes of the same height side
  by side, centred as a pair, theirs at the language's start side and mine at the other (the right and the left in
  Hebrew), shrunk together only if they'd be wider than the screen. The tags sit inside each video on one line, a red dot with the name in a group (or "You") and the time. The boxes and pills float
  over the chat (2026-11-25, hen: "floating, not inside black box"): only their own rounded shape and a soft shadow,
  nothing behind them; the chat keeps its full height under the header and scrolls on beneath.
  **Where they rest and how they move** (2026-11-25, hen: "every combined animation in one move"; "just below the
  header"): the row rests just below the slim header, 8 dp under its edge. Every change is one move of 300 ms with an
  ease, for everything at once ([style.md](style.md), "Motion"): a side that starts comes down from under the header's
  edge (cut there, so it comes out from under the header, not over it) straight into its own place, while a side
  already there glides aside; a side that ends goes back up under the header while the other glides to the centre; a
  side turning from voice to video is ONE frame that grows from the pill into the box about its own centre, its top
  edge still (the pair staying centred when there are two), straight to the picture's known shape, and back. A side
  never leaves and comes back for that. **Never a black box** (2026-11-25, hen: "the camera turns black and then
  slides up"; a black box while waiting for the floor): a box shows its picture only once pictures really come
  (theirs through the room or the clip, mine once the room's track carries my camera's frames) and the face, large,
  until then; a side that ends goes up at once and keeps its last picture while it does (its track stays in the box
  until the box is out), the camera closing after. "You're both live · Make it a call" shows only while both sides'
  items show here (not for a side that is only waiting for the floor). The places are worked out left to right from the screen's edge whatever the
  language, which only picks the order (`LiveLayout`, `LiveMotion`, shared with the floating window; `LiveStage` in
  the chat). `adb shell setprop log.tag.LiveRow VERBOSE` logs each frame of a move. While my camera
  shows there, the small preview on the Talk button's corner is hidden (one preview at a time). A voice-only press
  shows the voice bar instead.
- **Voice pills** (2026-11-24, hen: a voice push "isn't really showing"; then "B, a slim pill at the top" and "if we
  both voice pushing then it's side by side pills"). While someone pushes voice, a slim pill comes down from under
  the header, floating over the chat as the boxes do: their face in a teal ring that glows with their voice (brightness, glow
  and thickness; no wave), "Sharon is talking" (gendered) and the time. My own voice push: my face in a coral ring,
  one line "You · 0:03". Both at once: two pills side by side, centred, theirs at the start side. In a group it is the
  floor holder's face and name. When one side is on video and the other on voice, the pill sits beside the video box,
  top-aligned, and its time is the longer of the two (the box shows no time): one clock. Voice turning into video: the
  pill itself grows into the box (above), here and in the floating window.
  **The floating window's ring is still** (2026-12-01, hen: "dont change the border"): there the face's ring keeps one
  2 dp width at full colour; the glow with the voice described here is the chat's.
  **Face only** (2026-11-29, hen: "remove the text and time from pills"): since then a voice pill shows only the face in
  its glowing ring, no name, "is talking" or time, here and in the floating window. The words above describe it as it
  was. **The ring is the person's bubble colour** (2026-11-29, hen: "the circle around the avatar in the pill should
  be the same colour as in chat", "only the circle color"): mine my bubbles' colour in this chat, theirs their
  bubbles' (the chat's own, synced or chosen, else Settings'), a group member's their own hue, each in the theme's
  shade (`bubbleRings`; the floating window's `PillRings`, the same colours as ARGB). Their bubbles by default are the
  page's raised colour, so their ring is their outline's teal then. Mine is red while my push is urgent. Only the ring:
  the face and its letter circle are as they were. The pill's frame (its 1 dp outline) takes the same colour.
  **Dashed grey while they can't hear me** (2026-11-30, hen): one ring per face, only. Normally it is the person's
  colour, glowing while they talk; while they can't hear me (Do Not Disturb, silent, in a call, or they muted this
  chat: what they told of my push now, else their phone's state; offline isn't, it gets there later) that same ring
  turns to still grey dashes with no glow. The face isn't faded and there is no second ring; colour and dashes morph
  in place in one move (300 ms, the same morph as my pill's while my push connects). The model is shared
  (`ChatLive.ringOf`, `FaceRing`; `OtherChatPill.rings` for the other chats' pills; `LiveViewTest`), and the chat's
  row, the Talk tab's chosen row (`TalkRowLive.theirRing`), the other chats' pills and the floating window's pills (`GlowRing.cantHear`) only
  draw it.
  **Can't hear me, on my own face** (2026-12-28, hen: "why is there text behind the pill"; chose "B: No text, your face
  shows it", mocks push-hear-notice): the grey chip that stood under my pill is gone (the pill, drawn by the call at the
  top since 2026-12-09, covered it). While I push and they can't hear it, held or hands-free, in the room or not, my
  ring in the call at the top is still grey dashes with a crossed bell at my face's bottom right, with one rejecting buzz
  per held burst, and the header's reason ("Silent · hears it later") turns from grey to white; a reason only
  this push told of (asleep, low battery) shows there for as long as I push. In a group each one who can't hear is a small
  face in grey dashes under mine, with their reason's badge (Do Not Disturb, crossed bell, phone, clock; at most 4, then
  "+N"), the list starts under them, and the header's "2 of 4 can hear now" turns white; my ring there follows only those
  who can hear. In full screen, in the floating chat's header and in hands-free started from their pill, which have no room for the row, a group's crossed bell
  is on my face. My camera's picture has no badge: the header says it. On every surface the call at the top draws: the app,
  over other apps, the floating chat (`ChatLive.unheard`, `myRingDashed`, `CanHearRules.why`, `CallCard.unheardRow`).
  **Heard, on my own face while I hold Push** (2026-11-30, hen: the thumb covers Push, so the sign is in my pill; the
  listeners' faces beside mine, first tried, looked "like two people talking"): my pill shows only my face, its ring in
  grey dashes until the other end plays my voice: every one here who can hear now has
  told HEARING for this burst, which their phone sends only when it really sounds. At that moment the dashes grow until
  they meet into the solid ring of my usual live colour (300 ms, the header rings' move), with one short buzz under the
  finger, once per burst. The ring is grey dashes from the press, also while the push still connects (the clip id may
  not exist yet; `heardMe` is WAITING then, a test in `LiveViewTest`). No words in the pill, and no one else's face
  beside mine, on any surface. Hands-free, my face as before. The state is the live view's (`ChatLive.heardMe`,
  `heardBuzz`, `HeardFace`; `LiveViewTest`); the pill only draws it: the chat and the floating chat (`LocalMyHeard`),
  and the floating bar's live row (`paintRings`, the same `GlowRing.cantHear` morph). In a group the ring turns solid
  only when every member who can hear has played it; no row of member faces yet. Not yet iOS.
  **Grey dashes until my microphone sends** (2026-12-01, hen: "show my avatar with grey dashes circle until the
  microphone is on and livekit sending audio"; then "remove the grey circle when mic is ready, it is pointless": with
  Keep the microphone ready on, there is no such wait, `LiveInputs.micReady`): in the chat's room, with that switch off, my face's ring is grey dashes from
  the press until my microphone is live there and its audio goes out (`LiveState.sending`, set when `LiveTalk.talking`
  took); only then can it turn solid, by presence or a told status, and the buzz waits for it too (`LiveInputs.sending`,
  `LiveViewTest`). A push by its clip has no such moment.
  **Solid when they are in the room** (2026-12-01, hen: "if i see her in room, she can hear me"): the ring turns solid as
  soon as every one here who can hear is in the talk room (the header avatar's "in room"), or told it plays; no buzz for
  presence alone. **Not hearing me** (same day, hen: "i want to be able to know if she is not hearing me"): someone in
  the room who can't hear, or whose phone told my push was saved (Do Not Disturb, silent, in a call, dismissed, asleep),
  puts a small crossed speaker at my face's bottom right (scale and fade) with one rejecting buzz per burst, and the ring
  stays grey dashes, in a one-to-one chat. In a group (no chip, no words) my ring is solid once everyone who can hear is
  there, and each member who can't hear is a small face of their own, grey dashed ring and the crossed speaker at its
  bottom right, in a centred row below my face (below all the faces of a joined pill too). The floating window draws the
  same, in views: the badge on my face, and in a group the row of small faces (at most 4, then "+N") below my pill
  (`FloatingPills.UnheardRow`). The "saved" comes through the room at once (`RoomHeard`) and again
  by chat message (the record) (`ChatLive.unheardBy`, `cantHearBuzz`, `LiveViewTest`).
  **Push's ring before it is pressed** (2026-11-30, hen): while we aren't both in the chat's talk room, a grey dashed
  ring 3 dp round Push; it tells whether the other is there (2026-12-08, hen: "i want to be able to know if the other
  is in the room or not from the dashed grey circle around the push"; "without dashed grey circle if both of us in the
  room"): this phone in the room and the other in it too (`LiveInputs.present`, the header's ring's source; my own
  other phone doesn't count). In a group, anyone else there is enough, since a press then goes live to them at once.
  Once we both are, the red Push grows outward over the ring until it covers it, one continuous move
  (300 ms, not a crossfade), and leaving the room shrinks it back. While someone here can't hear a push now, Push is
  grey with a bell. One rule (`ChatLive.pushRing`, `PushRing`, from the live view's `LiveInputs.room` and `present`), drawn by the
  chat (the Talk tab and the floating chat with it), the floating bar (`PushRingView`) and iOS's Push. "In the room"
  is one answer (2026-11-30, hen: "every chat should be a room"; `LiveState.pushReadyIn`, `LiveTalkTest`): the chat's
  room joined and my microphone ready in it, so a press goes live at once, whoever holds Push (this screen or the
  floating bar). Joined with no microphone ready (off screen, no Push showing) is out of the room for the ring. The
  floating bar's Push holds its chat's room while it shows, as this screen does, so its ring is grey only when a press
  there wouldn't go out at once (a muted or hung-up chat, no right to sound in the back, the moment after unlocking:
  talk.md, "The floating bar's Push holds its chat's room").
  **Push the size of Mute** (2026-11-30, hen on the S25: "the push button should be the size as the mute button,
  across all app"): Push is 60 dp, the one size it has on every surface (`PushRing.SIZE_DP`: the floating bar, this
  screen, the Talk tab, the floating chat, iOS), and Mute (Stop sending, the grey crossed microphone in its place
  while I send hands-free) reads the same number. The dashed ring is those 60 dp, with the red inside it, 10 dp
  smaller (the ring's 2 dp and a 3 dp gap each side); in the room the red is the whole 60 dp and the ring is gone
  under it (`PushRing.red`, `LiveViewTest`, the floating bar's rule too). Never bigger; + and End call stay 48 dp.
  (Earlier that day it was + 's size, 48 dp in a 64 dp place.) **Right above the gesture area**: the buttons' row
  keeps clear of the navigation bar or Android's bottom gesture area, whichever is taller (`mandatorySystemGestures`;
  the S25's is 90 px, its navigation bar 42 px, and a touch on Push's lower part went to the home swipe), and Push's
  lower edge is 4 dp above it, the floating bar's own gap (`FloatDock.BOTTOM_GAP_DP`; 2026-11-30, hen: "make the
  button right above the gesture area, i think its too far"; it was 6 dp under a 64 dp place with the 48 dp red in
  its middle, 14 dp in all).
  **The day chip over a live pill** (2026-11-30, hen: "the pill is blending with the day pill behind it"; "only when
  scrolling, the day appears above the chat pill"): while a live pill or box (or a row of them) is at the top of the
  chat, the floating day chip is hidden. **Nothing overlaps** (2026-11-30, hen: "the day pill is on top of the chat
  pill, it shouldn't. The chat pill should move down and the day pill enter, with one move, also on exit"): as the
  chat starts scrolling, the live pills slide down by the chip's height plus a 4 dp gap and, in the same move, the
  chip comes into the room above them (in its usual place, fading in from 12 dp higher); 1 s after the scrolling
  stops (`DAY_OVER_PILL_MS`) the chip leaves and the pills slide back up, the same move backwards. One progress
  (`DayRoom`) drives the chip's fade and offset and the pills' offset: 300 ms, FastOutSlowIn, vertical only (no
  mirroring in Hebrew). Scrolling again while the chip leaves turns the move back from where it is. No room is made
  while the top day is today (the chip shows none then). With nothing live, the chip is as it was. The pill keeps its
  soft shadow. The rule is the whole row's: the other chats' pills (below) count as live at the top and move with it.
  **The other chats' pills** (2026-11-30, hen, "C as drawn"; refactor step 3): in the chat I'm in, beside this chat's
  live pill or box and centred together with it, a smaller pill for each other chat I'm still hearing (someone live to
  me there, or my push live or paused there): that chat's picture (a contact's face, a group's letter), the faces of
  who's live there each in a ring of their bubble colour, glowing (they are live), and that chat's call time (else the
  time since its push started). Not faded. A tap opens that chat. When this chat has nothing live, the other chats'
  pills show alone at the top centre. They come in and go out through the top in the row's one move (`LiveStage`, the
  same `LiveMotion`), left to right whatever the language (no mirroring in Hebrew), after this chat's items. Built only
  from the shared live view (`OtherChatPills.inChat`: `LiveView.order`, then the rest by name; `LiveViewTest`),
  given by the chat page (`ChatRoute`, `LocalOtherChats`). They replace the floating bar while a chat's screen is open
  (notifications.md, "Nothing over an open chat"). Not in the floating chat, nor on the Talk tab (its rows show the
  live chats; quick-talk.md, "The pill is inside the row").
  **A run of pushes' line** keeps its time range start to end in Hebrew (a left-to-right isolate
  round it, each name and count in its own: `talkSessionLine`, tested; "22:12–21:49" had read backwards).
  **The pill, option A** (2026-11-29, hen picked "A"; it replaces the filled ring below): the pill has no colour of
  its own, a neutral grey (#24272B dark, #ECEAEF light; `pillGrey`) with no coloured outline, and no grey dashes
  round it either, even while my push connects (2026-12-08, hen: "the chat pill shouldn't be with the bigger grey
  circle, only the smaller circle if the other side doesn't hear me"; the floating window's pill too, `PILL_DASHES`):
  only my face's ring shows it. Inside, only the face, its thin ring in that person's bubble colour,
  holding or hands-free: no filled disc (`HANDS_FREE_FILL` off), no handset. Hands-free, a timer (m:ss, 11.5 sp,
  semibold, digits all one width) sits just below the face, inside the pill, from that person's own hands-free start
  (`HandsFreeClock.single`); the pill grows down for it and it fades in, in the row's one move (the pill sits at its
  frame's top, which stays put). Hands-free ending, the timer fades out while the frame shrinks over it, in the same
  300 ms move: it stays drawn while it fades, its room no longer counted in the pill's size (it had gone at once,
  leaving the frame's bottom empty while it shrank). Holding Push: the face only. Both hands-free: the pills glide into one, both faces
  side by side (their rings apart) and one timer centred below, from the FIRST of the two hands-free starts, when the
  call began (`HandsFreeClock.joined`; it had been the later one). The floating window's pills are the same.
  **Video pills** (2026-12-01, hen): in the live row a video is a grey pill, 28 dp corners, round its picture (inset 6 dp,
  22 dp corners) with its time under it, no name and no dot; a held push beside it is its own pill (it comes and goes without
  moving the video); both hands-free, a video and a voice, or two videos, share ONE pill (the pictures 6 dp apart, the
  voice a filled face in a slot, one clock at the centre, a name under each picture between two videos), joined
  and parted in the row's one 300 ms move (see talk.md, "Video pills").
  **Since 2026-12-09 (call refactor, step 7) none of what follows on hands-free is drawn by the live row**: a hands-free
  push, or a held voice push, is the call pill's (calls.md); the row keeps only push-to-video's box and a voice pill
  beside it. The rest of this paragraph is history.
  **Hands-free fills the ring** (before "A"; 2026-11-29, hen picked "B": "on hands-free in the talk pill, the avatar circle should
  be filled with the user colour", "the face have transparent background, it should be on top the color"): a push
  locked until Stop shows its face on a disc of its ring's colour (the whole circle filled, the face drawn on it),
  mine and theirs; held, the thin ring. There is no handset any more and the pill keeps its width: the disc fills and
  empties in the row's own 300 ms move (`LiveRect.mark`, `HANDS_FREE_FILL`). Before (2026-11-29, earlier): a push
  locked until Stop showed a small teal handset before its time, mine and theirs. The
  other side learns it from the push's beats: beside each "still pushing" beat, a hands-free one sealed the same way
  (`TalkBeat`, its own AAD, so an older app ignores it and still sees the plain beat); a renewal within 5 s starts
  hands-free. **Both hands-free on voice: one pill** (2026-11-29, hen: "two clocks are redundant", "one pill with both
  avatars", "with nice animation that joins the pills", "avatars must not overlap"): the two pills glide together into
  one in one 300 ms move (`LiveStage`'s `joined`; whether they join is `Joined`, shared with the floating window): their frames meet in the joined pill's place, the outlines become one
  going from their colour at theirs to mine at mine, the old insides fade as the joined one comes in. Inside: both
  faces side by side, each on its filled disc glowing with its own voice, theirs at the start side, and under them,
  centred, one clock, the call's time (2026-11-29, hen: "add timer centered below the avatars, time starting from the
  last hands free, this is the call time"): m:ss from when the pill joined, the later of the hands-free starts
  (`Talker.handsFreeSince`, kept across their 55 s renewals; `TalkUiState.myHandsFreeSince`, my run's, PushRuns,
  kept across renewals and a pause; in a group the last member to go hands-free). The pill grows taller for it and
  the clock fades in, in the same join move; the single pills have no time. One of us stops (or turns to video): it
  comes apart the same way, backwards, and the clock goes; joined again, it counts from that newer moment.
  In a group, two or more hands-free voices in view join the same way: up to four faces, "+N".
  The floating window's row does the same (`FloatingPills.JoinedPill` in their cell, `FloatingRow.joinTop`): theirs grows into the
  joined pill while mine glides into it and fades; one to one only there. Its pills are the chat's exactly, in the
  same dp: 2 dp round a 52 dp face box (a 56 dp pill), the ring 18 dp out (in the chat 2 to 4.5 dp thick with a 7 dp glow; the floating window's a still 2 dp), a
  face as large as its circle lets it (2026-11-29, hen: "the face should be bigger"; it was 32 dp, the letter circle
  30): 34 dp held, filling the thin ring's inside, and 36 dp hands-free, the disc less 1 dp, so the colour shows only
  through the picture's clear parts (scaled with the fill, in the same move), a 1 dp outline, 32 dp corners, a 6 dp shadow, the page's raised colour in the
  theme, the joined faces' boxes 10 dp into each other (2026-11-29, hen: "the pills on floating and in chat should look
  the same"; the floating ones had a 60 dp face box, a 19.5 dp ring, a 36 dp photo, 8 dp of shadow and a fixed dark
  95% fill). Hang up is beside Push, not by the pill.
  **What comes with a hands-free change is in the move** (2026-11-29, hen: "fix animations"): the disc fills as far as
  the row's move has it (`LiveRect.mark`), and a pill that leaves goes up as it looked, filled and all. The same in the
  floating window ([notifications.md](notifications.md)). The chips under the row ("⤢ Full
  screen", "You're both live") come and go in the row's own 300 ms and curve too (they had 200 ms in and 150 out).
  **Still connecting** (2026-11-27, hen: "livekit only, show connection indication without words, only visual", in
  the pill, "not spinning, something with less movement"): a push pressed before the chat's room is ready (right
  after the chat opens, the floating window, the Talk tab) isn't live yet, and nothing is sent. My pill comes down at
  once all the same, but in still grey dashes: its outline (6 dp of every 11) and the ring round my face (twelve
  dashes), "You" greyed, no time. The moment my voice is really going out the dashes lengthen until they meet (300 ms,
  a morph like a message's dashed border, not a fade), take the coral colour, the ring glows with my voice and the
  time starts from 0:00. Nothing turns or runs. A video push shows this pill too while it connects, and grows into
  its box once live. Let go while connecting: the pill goes back up, nothing was sent. The room can't be reached
  (10 s), or is lost during a push: the pill goes back up and the phone gives one short buzz; no words
  (`OwnTalk.ROOM`). The same in the floating window's row and, as a small "You" chip in dashes, in the Talk tab's row
  (`LocalMyPushConnecting`, `joiningBorder`; `LiveCell.connecting`, `GlowRing.connecting`).
  It goes back up under the header when the talking ends. The header's "talking" line is gone (the bar or the panel says it); the
  line under the header is kept only for the rest (busy, refused, offline, recording a voice message, my other phone).
- **Not kept by default.** A push-to-talk burst stays in the chat as a voice or video message only when the chat's
  "Keep voice in chat" / "Keep videos in chat" is on (contact or group page, In the chat; both off by default), or it
  was written out (my own voice push held, not hands-free, 2026-12-08; a listener's phone writes out only a push it
  missed: design.md, "Pushes as text"). Off,
  nothing shows while it is live (the panel does), and once it ends a muted centred line stays: "hen sent live video ·
  0:07", "You talked · 0:03", not playable. Bursts back and forth from both sides with nothing else between (ten
  minutes apart at most) are one line per session: "Push-to-talk · hen ×5, you ×4 · 21:40–21:45". A tap lists each one
  under it (who, length, time); a tap again folds them. Voice messages from the microphone button always stay.
- **A tap on Push is nothing** (2026-11-29, hen: "tap shouldn't do anything"): let go within 250 ms without sliding,
  it is let go unsent, nothing kept (`PushTap`; talk.md, "A tap on Push is nothing").
- **Hold for voice, slide up for hands-free video** (2026-11-24, hen: "holding the button transmitting audio, sliding
  the button up open hands free video"). Holding the Talk button is voice push-to-talk for as long as it's held (the
  voice bar shows it). While holding, a target shows above the button, a camera over a lock; the camera opens as the
  finger starts sliding up (so the video starts fast), and reaching the target (72 dp) sends the voice so far and
  switches to hands-free video: my box shows at the top and it keeps sending after the finger lifts, until **Stop
  sending**, which takes the button's place: the floating bar's own (2026-11-30, hen: "the mute icon should be in the
  chat screen also, not a stop button"), a calm grey round button with the crossed microphone, no words, no red (an
  urgent hands-free too); a tap stops my sending. **One Hang up** (2026-12-01, hen:
  `mockups/hang-up-redesign`) stands on Push's right while any chat is live to me, this one or another (hands-free or
  just holding Push), also beside Stop sending: 48 dp (40 with the keyboard up), Silence's grey disc with the flat
  handset in a soft red. With one chat a tap ends that call at once ("hung up", nobody muted; talk.md, "End call").
  With several it carries their number, and a tap opens the menu above it: a row per chat (its face or letter on its
  bubble colour, its name) ending that call alone, and **Hang up all**; it stays while any row is left. In the floating
  chat a touch on the menu counts as one on the window. Nobody else live: no button. It comes and goes in one 300 ms
  move. **Silence** (2026-12-01, hen) stands right beside Push on its left (`chat-silence`), in the chat, on the Talk
  screen and in the floating chat: this chat's 5-minute mute, a crossed-out bell, grey, lit teal while on; a tap on it
  again turns it off. (From 2026-12-02 to 2026-12-23 the chat had it only in the options drawer; hen: "add silent button
  near the push button". The drawer's **Silence** is still there, the same silence with its lengths: one set there lights
  this button, and a tap here ends their voice's part of it.) In the chat and on the Talk screen Push stays red and
  pushes as always while they are silenced; in the floating chat Push is then grey with a crossed microphone, and a tap
  on it only turns the silence off, sending nothing. On the Talk screen it is the chosen chat's. Push stays in the middle: the two halves beside it
  are as wide as each other, laid out the same in either language; in the floating chat's one line (Silence · Push ·
  Hang up) the line grows for Hang up. The button, menu and rules are the floating bar's, shared (`HangUps`,
  `HangUpButton`, `BarButtons`; notifications.md, "One Hang up"). The server ends a floor at 60 s, so at 55 s it is let go and taken again at once
  (each part a burst of its own), by my push's shared store (talk.md, "My push's run, in shared code"; refactor step
  2): the chat sends PushDown, PushUp, Lock and Stop and draws `ChatLive.mine`, with no flag, loop or timer of its
  own. A hands-free run here pauses while I push in another chat and comes back after. Leaving the chat keeps it going (2026-11-27, hen), drawn in the floating window; closing the chat inside the app keeps it going too (2026-12-09, hen: the call at the top of every screen draws it, calls.md, "The call at the top"; before, closing the chat stopped it when the floating window couldn't show), and the floating chat never stops it, closed or opened into this chat (2026-11-30: opening the full chat from the floating chat stopped hands-free). The rule is shared (`HandsFreeLeave`). **Mute's slide** (2026-12-01, hen; the chat, the Talk tab and the
  floating chat; design.md, "Mute's slide"): while I send hands-free voice, hold Stop sending and slide up: a camera
  shows above it (`chat-mute-camera-on`), filling faintly as the thumb nears, full only on it, with one buzz; let go
  there and the push goes on as hands-free video. On hands-free video, slide left (in either language) onto the
  crossed camera (`chat-mute-camera-off`) and let go: the camera goes off, the voice keeps sending, the box goes back
  into my face. Sliding off puts the target out; letting go anywhere else changes nothing; a tap stops sending. The
  camera warms as the slide up starts; without it allowed, it is asked once per press. There is no Voice | Video switch any more, and no
  hands-free voice (it went with this gesture). Without the camera allowed, reaching the target asks for it (once per
  press since 2026-11-30; it asked again at every move past it). **The chat's screen and the floating chat differ**
  (2026-12-21; first the floating chat, hen chose A of docs/screens/mocks/floating-video-switch; then the chat's screen,
  hen: "i also want in chat screen to use the same push button ux, i want better swiping animation gesture. i want
  left side of the button will be video, right side of the button will be hands free voice"; then of the mock, "the
  button sliding area should be smaller"): there Push has two halves, below. The Talk screen has the halves too since 2026-12-23; the lock view keeps this slide.
- **Push with two halves** (2026-12-21, the chat's screen and the floating chat; since 2026-12-23 the Talk screen; shared `PushHalves`, tested in
  `PushHalvesTest`; hen: "i also want in chat screen to use the same push button ux, i want better swiping animation gesture. i want
  left side of the button will be video, right side of the button will be hands free voice"; then of the mock, "the
  button sliding area should be smaller"). Push (60 dp) sits in a compact capsule 4 dp lower than it above and below, each half 36 dp
  beside it, 20 dp glyphs, on the screen's left and right in either language (the row is laid out left to right):
  - **At rest:** the camera on the left (`chat-half-left`, glyph `chat-half-left-camera`), the lock on the right
    (`chat-half-right`, `chat-half-right-lock`; the red bell `chat-half-right-bell` while someone can't hear). Hold Push:
    a plain push. Slide right 30 dp onto the lock and let go: hands-free voice (urgent on the bell). Slide left onto the
    camera and let go: hands-free video (the camera asked for once if it isn't allowed). A tap on a half alone sends
    nothing: it nudges and "Hold the microphone and slide here" shows above it for 2 s (`chat-half-hint`).
  - **Hands-free voice:** the teal microphone in the middle (a tap stops). The left half is the camera: a tap, or a slide
    from the microphone onto it, turns my video on. The right half is the lock lit teal (`chat-half-right-on`); a tap
    there does nothing.
  - **Hands-free video:** the whole capsule teal, the left half the crossed camera (`chat-half-left-camera-off`): a tap
    or the same slide turns it off, the voice going on.
  - **Silenced, paused or refused:** both halves dimmed, doing nothing (`-dim`).
  - **The motion:** Push's circle goes with the thumb along the capsule, one to one up to the half's middle, then a
    rubber band (a quarter of the way, at most 12 dp); up and down are not followed. The glyph of the half it nears
    grows to 1.15 and whitens, a fill sweeps in from under Push, the other half fades to 40%. On the half: one buzz, the
    half its lit colour (teal, red for the bell), Push's circle docks there with its ring in that colour. Letting go
    there takes it and the circle springs back to the middle (a spring, about 250 ms, a little overshoot); letting go
    short of it springs back and the push ends plainly. Sliding back off before letting go puts it out, with a lighter
    tick. With the system's animations off, no travel: only the colours change. The finger's way is read from where it
    went down on Push's own place, which never moves: only what is drawn travels (2026-12-21, hen on the S25: "the
    sliding gesture is not good, probably right to left issues, it flicker when dragging": the finger was read on the
    moving circle, so each move took back part of the last and the circle shook under the thumb; on the emulator a
    slow 2.5 s swipe left moved it 1 px until the end, then jumped. Not a right-to-left issue: the same in English).
    Once on a half, the finger leaves it only 8 dp nearer (`PushHalves.LEAVE_DP`), so a thumb resting on the edge
    doesn't light it and put it out every frame; one tick per entry.
  - No targets above or to the left of Push here any more (`chat-mute-camera-on`/`-off` and the slide-up lock are the
    Talk tab's and the lock view's only).
- **My live microphone** (2026-12-09, hen chose "Teal microphone that stops": the grey Stop with its crossed
  microphone, and before it the coral "■ Stop", were "alarming with no reason"): while I send hands-free, Push's place
  is a teal circle with a white microphone and a soft ring breathing with my voice (`chat-stop-sending`); a tap stops
  my sending (I leave the call, it goes on without me), Mute's slides for the camera as below. Only Hang up is red. The
  Talk screen and the floating bar (`float_stop`, teal, no breathing ring there) show the same.
- **Someone hands-free here** (2026-12-09, hen): the call at the top (calls.md, "The call at the top") draws this
  chat's people centred just under the header; the chat's own live row draws nothing. **No band behind it**
  (2026-12-09, hen: "the background behind the chat pill"): the pill or card floats over the chat with only its own
  shape and shadow, the messages scrolling under it and seen round it up to the header; its room is only the list's
  top padding (`LiveRoom.topMore`), so the oldest message can be scrolled clear of it. Before, the list started under
  it, a band of the screen's ground cutting off a picture under it. The unread line the chat opens on sits under it.
- **Their pill leaves once** (2026-12-28, hen: "the pill fade out and comes back again and exit"): the chat's own row
  holds their voice pill a second after it ends (so a video right after grows out of it) only if that row drew it, not
  when the call at the top did; before, it came back in the row after leaving the top. A push of the open chat still
  playing after they stopped keeps the pill at the top until its sound ends (`CallOfLive.withPlaying`, as over other apps).
- **A held push is one round pill** (2026-12-09, hen: "there is still the legacy chat pill sometimes"): with nobody
  hands-free, a push held here (mine or theirs) is one small round pill at the same place under the header (its face,
  its ring in the person's colour, no clock), drawn by the call at the top, and locking grows it into the hands-free
  pill with the clock in one move; with someone hands-free it is the small pill beside theirs (`CallOfLive.onTop`,
  `CallOfLiveTest`). A push with its camera on stays the row's video box. Before, the row drew my pill while the call
  at the top still held the person who had been hands-free a moment ago (a renewal's gap, `CallHold`): two round
  shapes on top of each other. The row now steps aside for any chat the call at the top draws (`CallTopRoom.chat`).
- **One gesture everywhere** (2026-11-30, refactor step 8's B13): the chat's Push, the Talk tab's (the chat's own
  screen) and the floating chat's draw the shared `PushGesture` (`talk/live/PushGesture.kt`, `PushGestureTest`): the
  side target and the lock at 72 dp, the camera warming past 16 dp up, a thumb more sideways than up never reaching the
  lock, the targets lighting under the thumb and taking the press only when it lets go on them (2026-12-01, hen: dragging
  off the hands-free voice or video target before letting go aborts it; the bell is urgent on release), the tap
  rule (`PushRuns.TAP_MS`). The floating bar and iOS feed the same machine (notifications.md, ios.md).
- **Nothing waits** (2026-11-27, hen: "what is the waiting for? ... search all app and remove this logic"): there is
  no standby, no queued press and no "Waiting for …" anywhere. Every talker has a floor of their own, so a press is
  live at once. A Busy with my own floor (my last burst's end not yet taken) lets go of my recent bursts and asks
  again, unseen (`Talk.OWN_FLOOR_RETRIES`); a Busy from anyone else (an older server) ends the press as busy, nothing
  sent or kept.
- **Full screen** (2026-11-27, hen; docs/screens/calls.md, "Live talk full screen"): the "⤢ Full screen" button
  under the live panel is gone (2026-12-01, hen: "remove the full screen button"). It had ended my push and opened the
  live talk full screen, me muted, instead of "Make it a call". Before that:
- **Both live** (the chip "You're both live · Make it a call" and the call inside the chat are gone, refactor step 6:
  nothing called them any more). With "Both live becomes a call" on for the chat (off by default), 10 s of both live
  turns the talk room into the call, with no ringing (`startRoomCall`); when there is no shared room to turn, a short
  word ("Can't make this a call right now"), never a ringing call. Both phones go straight to the full call screen
  (docs/screens/calls.md, "A push turned into a call").

## Header edge (2026-11-25, hen: "A · Hairline")

The header (in the floating chat too) keeps the screen's own background, with one 1-px line under it in the palette's
outline variant. The live row rests just below that line.
Since 2026-11-26 the line shows only while messages are scrolled under the header (see "Solid behind the buttons, lines
only while scrolled under" below).

## Bottom buttons (2026-11-25, hen)

Push-to-talk sits in the middle of the screen, and the voice message button just to its left, the same in Hebrew and
English (not mirrored). No call buttons in the chat. With + at the start of the row, an empty space as wide as it at
the end keeps Push in the middle (2026-11-28, hen: "make the push to talk centered when possible").
Since 2026-11-26 they are smaller and rest on a solid strip (below): Push 64 dp, Voice message 48 dp (Push is 60 dp
since 2026-11-30, the size it has everywhere: "Push the size of Mute").
When hands-free gets no floor for 2.5 s it ends, and a press still on its way is let go too, so a late floor
never goes on with no Stop (2026-11-26).
While a hands-free voice or video push runs (until Stop), the voice message button shrinks and fades away in its
place, and comes back the same way when the push stops; nothing else moves (2026-11-26, hen).

## Their face's ring in the header (2026-11-25, hen: "ring only, no new words")

A solid teal ring around their face: they're on this chat's screen. A dashed one: they're in its talk room (ready to
hear, e.g. warmed in the background) without the chat on screen. No ring: neither. No words are added for it; the
header's line stays as it was (typing only).
In a one-to-one chat the read face at the chat's end no longer shows whether they're here (the header's ring does);
in a group it still does, as a group's header has no ring (2026-11-25, hen).

## Their Talk volume in the header (2026-12-13, hen: "i want to see the volume at sharon phone on the chat, before sending", "only when i enter the chat", "i don't want her to send me the volume when both of us in background")

In a one-to-one chat the header's line shows, after their battery, a small speaker and the volume my pushes play at on
their phone now ("🔈 40%", `VolumeLine`, test tag `header-volume`): Play voice on's volume there, or with Media volume
and the Talk volume on, the Talk volume (`TalkVolume.expectedShare`). Their phone tells it only when I enter the chat:
the "in this chat" news entering already sends (`ViewingContent`, every 20 s while I stay, gone 30 s after the last)
makes it answer with `VolumeContent`, and a change of its volume while I am there (Android's volume news, a Play voice
on or Talk volume change) is told once it rests 0.8 s. Nothing goes while I am not in our chat, nor when I hide being
online (no viewing news then). A level older than 30 minutes isn't shown (`PeerVolume.fresh`). Their Settings › Talk ›
Contacts see my Talk volume (on by default) turns it off ([settings.md](settings.md)). Code: `messaging/PeerVolume.kt`,
`Messaging.tellVolume`, `takeVolume`. While Whisper is on (2026-12-16, hen) it reads what I will be heard at instead, in
teal (see "Whisper").

## How a push would play there, before I push (2026-12-31, hen: "maybe volume or something? or silent mode? or everything helpful", then all three)

Opening a one-to-one chat already invites their phone into the talk room (`Content.warm`), and it answers the invite at
once, whether or not it joins: one message, live only (never queued, no push of its own), again with each refresh of the
invite, every 5 minutes. A phone that only woke for the invite never got to the ways above (presence, the volume told to
who is in the chat), which need it connected. The answer holds, each under its own switch on their phone:

- **Their battery** ([contacts.md](contacts.md), "Battery").
- **Their Talk volume**, as above (Contacts see my Talk volume).
- **Whether they can hear** (Settings › Privacy › Show when I can't hear, and Show when I'm online): Do Not Disturb,
  silent or in a call shows in the header and on their face as it does for a connected phone, also once theirs is asleep
  again (`MessagingState.hearOf`; a connected phone's presence wins).
- **Phone asleep · may play late** in the header's line (same switches): Android doesn't let Talk sound in the
  background there, and Talk can't open by itself for the push (`SoundRights.playsLate`, the same choice as
  `AndroidTalkHost.prepareToPlay`). The push then plays late in a call session, or waits for a tap. It isn't "can't
  hear": Push and its bell stay as they are.
- **Where it would play** (Settings › Talk › Contacts see where Talk plays, on by default): headphones, Bluetooth, a car or
  an ear (they listen to a hands-free call at the ear; talk.md) in place of the volume's speaker ("🎧 40%"; the icon alone
  when the volume isn't told); the plain speaker for their
  phone's own. Android doesn't say whether a Bluetooth sound device is headphones, a speaker or a car, so it shows
  Bluetooth's sign, and a car only with Android Auto connected. Headphones put on or off while I am in the chat are told
  once that rests 0.8 s.

It is forgotten after 6 minutes, or as their phone comes online anew. Groups are told nothing. Code:
`messaging/PeerPhone.kt`, `Messaging.answerInvite`, `phoneChanged`, `takePhone`, `talk/TalkRoute.kt`.

## A group's header: its members' faces (2026-11-25, hen chose "B")

The other members' faces (44 dp, about 8 dp apart; 2026-11-25, hen: a little bigger, a little room; 44 dp since 2026-12-15, it was 36) sit in a row at the
header's end, the group's name at its start. Each has its ring: solid,
on this chat's screen; dashed, in its talk room; none, away. Those here come first, then those in the room, then the
rest, each in a steady order; as many as fit, then "+N"; a tap opens the group's page with its members. When someone's
state changes, the faces move to their new places together, in one move. The small read faces at the chat's end show
no presence any more, in groups too (the header does).

While members save battery, the group's line counts them and their faces wear an amber battery; the note over the
writing box offers Connect anyway, in one-to-one chats too ([contacts.md](contacts.md), "Saving battery"; 2026-12-22).

## Live typing lands in place (2026-11-26, hen: "it's supposed to stay in place and transition to a message")

Their live draft and the message it becomes are one item (LiveKeys: the same key), so the draft fills into the message
where it is: no remove and insert, no scroll. When their draft's end comes before the message, the draft stays where it is
for up to 1.5 s, so the message lands in its place instead of the draft going and the message coming anew. Start and end
are the language's (the bubble at the start side, the grow origin at its bottom start corner, right in Hebrew).
The message it became has its gap of faces under it as any other (2026-12-06, hen's S25: in a group, a message written
with Live typing had none while the chat stayed open, so the faces that belonged under it, who has it and who read up
to it, waited in the gap above).
It answers as any other message does too (2026-12-14, hen: "when someone live typing i still can't response on the
previous message"): a swipe replies, a double tap opens the reply box and a long press selects it. It stays the draft's
row for as long as the chat is open, and that row used to have none of them, so a message that had landed from a draft
couldn't be answered until the chat was left and opened again.
Once a thread grows under it (a reply, the writing box opened on it, a draft written in its thread) it becomes a
message's own row for good (ChatRows drops it from `landedKey`), with the tray where the box and the replies stand.

## One way of writing (2026-12-22, hen)

hen: "there a bubble style in menu. i want to remove it, i don't want the alternative design, keep the normal style." The
writing box under the chat is the field I type in, the Push row under it: in the chat screen the wide pill with +, the
camera and the new-line button inside it (below); the floating chat keeps its faint dashed box, Silence and Push in its
one row. For a day (2026-12-21) the chat's options had **Bubble**, which put everything on one bar and my draft as a
bubble at the chat's end while I wrote; it and its code are gone (mocks kept in docs/screens/mocks/one-bar/ and
typing-less-movement/), and a phone that had it on is back to the box, what was written there kept.

## Enter sends, and a new-line button in Send's place (2026-12-22, hen)

hen: "i want that the keyboard enter key will send the message and to replace the send button with break line button".
The chat screen's writing box and a reply's box in a thread or on the message page (the
same `ComposeBubble`).

- **Enter sends**: the keyboard's own key is Send (`ImeAction.Send`), and a hardware Enter sends too. It does exactly what
  ↑ did (the words leave for their message; the keyboard stays). With only spaces, or
  nothing, it does nothing. Shift+Enter on a hardware keyboard breaks the line.
  What the keyboard still says about the sent words just after (the space at their end taken away) doesn't bring them back (`MessageBar.sentAgain`).
- **A new-line button where Send was**, ↵ (`LibraryIcons.NewLine`, turned over in Hebrew; "New line" / "שורה חדשה"), there
  when Send was: in the box (`chat-newline`). A tap puts a line break at
  the caret, over what is selected, the caret after it, the focus and the keyboard kept (`MessageBar.newLine`, tests in
  `MessageBarTest`). It is a plain icon like the camera, not a filled circle: it isn't the main action.
- **The chat's tone** (Quiet, Urgent), which Send wore: the wide pill's button shows none, the options button beside it
  does. In a reply's box the options button is away, so a small `ToneBadge` is on ↵'s corner.
- **The other way round** (2026-12-26, hen: "when enabled, the enter button on the keyboard is sent and in the textbox is
  breakline. when disabled is other way"): Settings › Talk › **Enter sends the message** (`TalkSettings.enterSends`, on
  by default). Off, the keyboard's Enter is its own new-line key, and the button in the box is Send (↑ on a filled
  circle, `chat-send`), coming with words as ↵ does; on a hardware keyboard Shift+Enter sends then. The same in a
  reply's box, the floating chat (its ↑ is there either way) and a comment on a live film (`rememberEnterSends`).
- **Not changed**: the floating chat (Enter already sent there; it keeps its ↑, and hen took a new-line button off it on
  2026-12-21), editing a sent message (Enter is a new line, ✓ saves) and captions.

## The writing pill and +'s tray (2026-12-21, hen)

hen: "i want to redesign the textbox and plus and menu buttons. suggest new ux, take reference from WhatsApp", then
picked "A. One pill, menu stays put" (mock: docs/screens/mocks/message-bar/, row A, drawn in Hebrew). The chat
screen only.
After trying it on the phone, a solid pill in the round buttons' surface with no outline, hen said the same day: "i want
the textbox to look like a bubble as before", "the colors". So the pill is now only its shape and layout; its colours are
the writing bubble's from before.

- **One wide pill** (`ComposeBubble`'s `pill` and `plus`; `chat-box`): the writing box has the writing bubble's shape and colours again (2026-12-21, hen, after trying the pill: "the colors and shape of the current textbox should look like a bubble"): its 16 dp corners
  (`WRITE_PILL_CORNER`), 48 dp tall with one line. Its colours are the writing bubble's: filled with the page's
  background (`Background`; a message passing behind it doesn't show through), a dashed outline in my bubble's colour
  while resting (a muted one with the default coral), and while writing the solid outline with the light tint (8%) of my colour.
  It is exactly as wide as a full bubble (`bubbleMaxWidth`; 2026-12-22, hen), so its edges are the bubbles'. It is the field I type in and grows upward by
  lines, up to 6, then scrolls inside. It is the same width empty or written in.
- **+ is inside it at its start** (`chat-attach`; the left in English, the right in Hebrew), a plain icon, 48 dp to
  touch. As the pill grows, +, new line and the options button stay at its bottom.
- **The camera is inside it at its end** (`chat-camera`) until there are words: it opens the phone's camera, as +'s
  Camera does. **With words it turns into the new-line button** (`chat-newline`, 180 ms; since 2026-12-22, the section
  above; it was Send). Only spaces keep the camera. While my push's words fill the pill neither shows, unless
  something typed is waiting. Rule: `MessageBar.end`, tests in `MessageBarTest`.
- **The options button stays where it is** in every chat, outside the pill at the line's start (`chat-options`, 48 dp), in the
  middle between the pill and the screen's edge (2026-12-22, hen: "centered in the available space"; `besideFullBubble`),
  its badges as they were; with words in it, the pill gives way. Push's row under it isn't touched.
- **+ opens a tray over the writing line** (`AttachTray`, `chat-attach-tray`), in place of the small menu: a rounded card
  in two groups (hen, 2026-12-31, whose phone cut "Send one of your faces" at the end of one row of seven: "suggest better ux for the plus list", then of three mocks "C. Two groups: shoot now, send"), each under a
  small muted heading:
  - **Shoot now**, what opens a camera: **Camera, Series, Live** (`chat-attach-camera`, `-series` ([series.md](series.md)), `-film`), big buttons in a row, 64 dp high with 16 dp corners, each filled with its own colour, a white
    icon over its bold name. Live is Film live ([film.md](film.md)), which takes the words in the box along as the message that goes with the film, and gives them back when nothing was streamed.
  - **Send**, what sends something there already: **Photos, File, Location, Face** (`chat-attach-gallery`, `-file`, `-location` (sends where I am at once: [location.md](location.md)), `-face`), quiet tiles in a row, 48 dp high with
    14 dp corners, a shade off the card, only the icon in its colour; Face's icon is my own face. TalkBack says "Film live" and "Send one of your faces" whole.

  What can't be done in a chat isn't there and the rest of its row share the width; a group with nothing in it goes with its heading (`MessageBar.tray`). Shoot now's colours are the chat colours'
  pink and orange in the shade white reads on (`ChatHuesDeep`) and Series' teal, the same in both themes; Send's are violet, blue and Location's teal, deep in light and bright in dark. It shows wherever the chat's
  writing pill has its +: the chat, and the chat under the full map. The floating chat has no +. While it is open + is
  turned 45° into ✕ ("Close" to TalkBack). ✕, a touch on the chat, Back or a pick closes it. My faces open their own
  tray in its place; the two are never open together. Back closes the faces too (since 2026-12-31; it left the chat), and a pick sends one and closes them.
- **On Send** the words leave the pill for their message (`SendFlight.pill`: from its corners, its outline
  turning into my message's line on the way) and the pill stays where it is; it doesn't pop up again as the box did. The copy that
  flies starts on the pill's whole frame with only its words drawn, where the pill showed them, so +, new line turning into the
  camera and the outline are the pill's own; its page and outline come in over the first quarter of its way
  (`MessageBar.flown`), and in step the pill comes down from several
  lines to one and its caret or hint come back (2026-12-21, hen's recording: a second box, cut
  short of the +, stood inside the first). A reply's box still
  travels from it into the thread, its corners turning into the thread's box's corners on the way, and back.
- **Not changed**: the floating chat's box, a reply's box in a thread, editing a message, and the box with picked
  pictures or their caption.

## Fewer movements as I send (2026-12-21, hen)

hen: "i want less movements between editing and sending". The chat screen and the floating chat.

- **Faces rows** (`FaceRows`, shared; 2026-12-21, hen's S25: empty room under my last message): a row under a
  message has room only while a face or the "Tell me" chip is in it, never an empty hole (no more room kept under my
  newest message before anything is there). A face moving from one row to another closes the one
  it leaves on the same frames, with the same curve, as it opens the other, so only what is between them moves; a first
  face where there was no row opens it (250 ms) when it arrives, never as I send.
- **"Tell me"** (`TellWhen.chipOn`): a new message leaves the chip, and its row, under the one before while that one is
  still on its way, until the new one has waited its minute; then the chip moves in that one swap (measured: the new
  message rises 34 dp, everything above stays). A first message's chip comes after its minute, also with It arrives on.
- **The floating chat** draws the same faces rows as the chat screen (`MarkGap`, its own `MarkHomes`), dashed and
  ringed, gliding between rows as they do there (`quick-faces-<id>`).
- Rules and tests: `FaceRows`, `TellWhen`; `FaceRowsTest`, `TellWhenTest`.

## Their read face beside the bubble (2026-11-26, hen: "the little avatar is misplacing often and makes problems")

One to one, their small face is no longer an item of the list. It sits beside the last message of mine they read: on
the bubble's inner side (toward the middle of the chat), at its bottom, and takes no room of its own. When they read on,
it fades out there and in beside the newer message in the same 200 ms; nothing else in the chat moves. A tap still shows
when they read it, written over the chat beside the face (it takes no width, so the bubble never gets narrower).
Before, the face was a list item that changed places (in the middle, or at the very end sharing the draft's key), so each
change pushed the chat up or down by its height, and when it left the end the list followed it and showed older messages
under the writing bubble until their next draft.

Sent while they have the chat in view, a message is taken as read from the frame it comes in, and stays so for as long
as they keep the chat in view (at least 3 s, half a minute at most without their receipt); it shows no envelope either.
Before, it was held for 3 s only, so a receipt that came later made the face go back a message and forward again.

In a group the members' faces are still a row of their own under the message (unchanged).

## A live draft, calmer (2026-11-26, hen)

- A new line: the lines already there stay in view and ride up with the bubble's top (160 ms) while the new line shows
  under them. (They were hidden for three frames at every wrap, only the new line showing.) A line fewer: the same, back.
- Their caret is always drawn over the text, at its end when their phone doesn't say where (or the draft ended and waits
  for its message); it is never a character of the text, so it can't push a word onto a new line as the message lands.
- When I send while their draft is at the chat's end, my message's place opens over the flight's 300 ms, so the messages
  above rise with the flight instead of jumping up at its start.
- Only a draft grows in; the message it became, scrolled away and back, comes whole.

## My bubble says how far it got; their faces in the gaps (2026-11-26, hen)

hen: "Message should be dashed border until it arrives to server; when arrived to server it should be solid green
border, with smart transition not a crossfade; when message arrives to all participants it should be whole green. The
avatar bubbles look good but between the messages it should be less spacing. Only when there are avatars between
messages the space is bigger to make room for the avatars. Don't stack avatars on top of each other; they should be with
a little spacing between them." (The mock: `mocks/read-avatars-mock.png`.)

This replaces the envelope marks beside the time, the read face beside the bubble and the group's row of reader circles.

**My bubble** (green `#23774a`; its outline is the same green, brighter on the dark page so the thin line reads as the
fill does):

| Where it is | The bubble |
|---|---|
| On its way, not on the server yet | A dashed green outline, no fill |
| On the server, not on every participant's phone yet | A whole green outline, no fill |
| On every participant's phone (one to one: theirs; a group: every other member's) | Whole green |
| Not sent | The dashed outline, the time in red; a tap sends it again |

- Dashed to whole is the line itself moving, not a crossfade: every dash grows from its middle until the dashes meet
  (250 ms). Then the green fades in over the whole bubble at once (250 ms; 2026-11-26, hen: "fade into green, not
  filled into green"), and the text turns from the page's colour to the bubble's with it. The two steps never run at once, so each is seen even
  when both receipts come together. A bubble that comes on screen is simply as it is; only a change moves.
- Send's flying copy lands as the dashed outline (its coral outline turns green as it opens into dashes); what came
  while it flew shows once it has landed.
- What was read was received, and whoever has a later message has the ones before it (so an old message whose receipt
  never came fills when a newer one arrives).
- In a group each member's phone now tells the group, end to end and with no push, that it has a message (a delivered
  receipt, as one to one); the author keeps who and when (`TextMessage.deliveredTo`), and Message info lists them. A
  member on an older app sends none: for them the bubble fills when they read it.
- A screen reader hears the same as the bubble's state ("Waiting to send", "Sent", "Delivered", "Not sent · tap to try
  again").

**Their faces** (30 dp, 2026-12-15, hen: bigger; it was 22), in the gap under a message of mine, on my side (the bubbles' own edge; the left in Hebrew):

- A face in a whole green ring after the last message of mine they read (none comes with their Show I've read off); a faint
  face in a dashed circle under the last one their phone has. In the same gap only the ringed face shows.
- The gap between two messages is the chat's usual 6 dp. Only a gap with faces is taller (26 dp more), the faces in its
  middle, and the gap under my last message (a reply too, and the last of mine on a thread's page) always is, faces or
  not (2026-12-02, hen: "could you always keep space there for the last avatars?"): their face coming in as they read
  what I just sent only fades in there, and nothing moves at the end of a Send. The chat's end is 5 dp closer to the
  writing box than before (11 dp, the message page's 7 dp; hen: "make the last avatar line a bit closer to the main
  textbox"). While a reply is written in its thread's box the line of faces under my last message folds away (hen: "in
  writing a reply, don't show the avatars line"): its room and its faces go in the box's opening move, stay away while it is
  open, and come back with the move that ends it, going back or Send's one move, never a step of their own
  (`ReplyBoxMotion.facesShown`). Which message is my last is taken from the same rows as the gaps (`ChatRows.lastMine`):
  taken from the messages, a reply just sent made the gap under the one before it lose its room for the frames until the
  rows caught up, and the chat jumped by a faces' room at the start of Send (hen's recording of 17:42, "the first frame
  seems jumping"). Closing the box after Send leaves the rows' input as it is (the box is out of it from Send on), so
  the move's last frame doesn't work the rows out again (17:44, "janky on the last frame"). The gap is part of its message's own list item, not a row of its own, so nothing is added to or taken from the
  list as faces come and go.
- When someone reads or receives further, their face glides from its gap to the new one (250 ms), over the bubbles
  between, while the gap it leaves closes and the one it comes to opens, all in one move; the bubbles follow in the same
  frame and the chat stays anchored at its end. A face whose new gap is not on screen yet (a message just sent, still
  coming in) stays where it is until it is, then glides.
- **In threads** (2026-12-06, hen, after two faces stacked under a picture: read for the picture, received for a reply on
  it): the chat's messages and the replies are one line in time, so each person still has one ringed face and one
  dashed circle, at the same 30 dp, where they stop (`ReadMarks.inThreads`). Stopped at the message itself, before
  its replies: inside the tray, over its first reply. Stopped at a reply: inside the tray, after that reply. Stopped at
  the last reply of a place a thread shows (the replies under the message, or a later part): outside the thread, in the
  gap after it; so once someone has, or read, all of a thread, its tray has no faces. Every reply is such a place, in a
  group too. A message's tray also lists its later replies; their faces show only in their later part, where they came.
  Mocks: project files `thread-receipts/`.
- Several people in one gap stand side by side, 4 dp apart, from my side inward, never over one another: ringed faces
  first, then dashed circles, each by name (so nothing shuffles as others move on). "+N" only when the row is full (13
  faces on a 360 dp wide phone).
- A tap on the faces opens a small card under them: each person, and "read 01:53" or "received 01:54".
- In a group a member's own message counts as read by them, and so all before it, when they had read the last one
  before it that isn't theirs; otherwise their faces stay where their receipts put them (2026-12-06, hen: a message can
  be sent before someone else's reached them). "The last one" is the last the chat shows: a push-to-talk burst it doesn't
  keep doesn't count (2026-12-06, hen's S25: one heard with the chat closed only gets a delivered receipt, and kept the
  writer's face, and with it everyone's, up above their own new message). The same one to one: their face then sits
  under their own message, and stays there after I send the next one, until they read it (2026-12-14, hen: "why i don't
  see sharon face after i sent a message": one to one only my messages and the chat's last had a gap, so the face
  under their message went the moment mine followed it). Sending from a chat (its screen or the floating window) sends the read
  receipt for what came before first.
- A face moves only when their receipt comes (2026-12-06, hen). Before, a message sent while they had the chat in view
  was taken as read at once, so a ring showed read while the bubble still waited for their phone to say it had it.
  In a group the member's phone tells the group it read a message as it came, as one to one does (2026-12-06: it only
  marked it read for itself, and their ring stayed on an older message).
- Places are counted from my side inward and positions come from the layout (start and end), so it is the same in
  Hebrew and in English, mirrored.

**Rings around faces in the header** (hen: "should emerge from no border to dashed border with a continuous animation,
not a crossfade; also when transforming from dashed to solid border"): the ring is drawn with the same line as my
bubble's outline. None to dashed: the dashes grow out of nothing; dashed to whole: they grow until they meet; and back
the same way (250 ms, one move). The contact's face in the chat header and the members' faces in a group's header.


## From floating to the chat, one move (2026-11-26, hen: "should feel seamless, an expanding transformation")

A tap on the floating chat's header (or on the floating bar's Chat button) doesn't close one thing and open another: the
floating window itself grows into the chat.

- (2026-12-01: the floating chat is a drawer from the top; the chat now grows out of its place as it fades,
  [notifications.md](notifications.md), "The floating chat as a drawer from the top". The next bullet is the older look.)
- **The floating chat**: its top edge rises to the top of the screen, its round corners flatten, and its header becomes
  the chat's in the same move (it rises under the status bar; the grab bar and × go; Back comes in before the face; the
  face and the name land where the chat has them). The draft and the buttons at the bottom don't move at all, the
  messages stay where they are and the older ones show above them. 380 ms, eased. An open keyboard goes down in the same
  move, and what was written stays in the draft.
- **The floating bar**: a frame in the bar's exact place, shape and colour grows to the whole screen, its corners
  flattening and its colour turning into the chat's, the chat (laid out for the whole screen, not moving) showing
  through as it grows.
- **Then the app**: only when the window covers the whole screen, showing the chat exactly as the app does, the app
  opens under it, unseen. When the app's chat is drawn (at its end, the keyboard away, the same draft), the window goes
  (120 ms). Nothing of Android's own way in is seen, and no empty frame.
- **Back**, in a chat opened this way over another app: the same backwards. The window covers the screen, the app
  leaves under it, and the window shrinks to the floating chat over the app that was in use. After going elsewhere in
  the app, or when the window floated over this app, Back is the app's own.
- `QuickReplyWindow` (expand, growFrom, shrinkFrom), `ChatHandover`, `MainActivity` (landSoon, leaveToWindow). Debug
  builds: `-a morph_hold --es chat x --ef at 0.4` stops the move part of the way, to look at it (`--ef at -1`: off).


## Solid behind the buttons, lines only while scrolled under (2026-11-26, hen)

hen: "in chat screen the transparent layout is disorienting when scrolling"; of the mocked ways hen picked "D · Strip for
the buttons only", and "make the banner smaller, the red button smaller".

- **The strip**: behind the button row only (Voice message and Push), a solid strip in the page's own colour, light and
  dark, as tall as the row. Messages never show behind the buttons. With the keyboard up the row folds away and the
  strip with it, in the same move. The notes that stand in the row's place (blocked, waiting to pair, a group's note)
  rest on the same strip.
- **Its line**: one 1-px line in the outline variant on the strip's top edge, only while messages are scrolled under
  the strip (the newest message has passed the writing bubble on its way down); it fades in and out over 200 ms. At the
  chat's end there is no line.
- **The writing bubble** has a solid fill in the page's colour (it was 92%), and floats above the strip with my face,
  as before; messages pass beside them, never readable through the bubble. **Behind Push's controls** (2026-11-30,
  hen: "make the textbox behind the push button interface"; the lock pill above a held Push was drawn under the
  bubble, only its edge showing): Push, the lock pill, the side target and their slides are drawn over the bubble,
  and where they meet it the touches are theirs (the buttons' row is above it, zIndex 2). The strip behind the
  buttons is drawn by the line itself, under the bubble, so the bubble's shadow still falls on it. Nothing moved.
- **The header's line** shows only while messages are scrolled under the header (the list isn't at its oldest end),
  fading in and out over 200 ms; none at the chat's oldest end. The header itself is solid as it was, and the list
  stops exactly at its bottom edge. The line is drawn at the top of the list, so it is the same under the header, the
  selection bar and the floating chat's header.
- **Smaller buttons**: Push 64 dp (it was 84; 60 dp since 2026-11-30, "Push the size of Mute"), Voice message 48 dp
  (it was 52), 6 dp above and below them (it was 12; 4 dp below since 2026-11-30),
  so the strip is 76 dp tall above the system's navigation bar (the row was 108; 70 dp now). Touch targets stay 48 dp or more. The
  hands-free and video targets keep their places beside and above Push.
- Still floating, as they were: the live pills and video boxes, the day pill, the faces in the gaps, the ⌄ button, the
  Undo pill.
- Geometry is the same in Hebrew and in English (full-width strip and lines; the buttons were already unmirrored).
- `ConversationScreen` (HeaderHairline, `strip`, `underStrip`), `ChatComposer` (ChatButtons, the draft's fill).

## Chat colours (2026-11-27, hen: "customize the two colors of a chat screen messages, from the contact settings screen")

On a contact's page and a group's page, **Chat colours**: two bubbles showing them as the chat will, then **My
messages** and **Their messages**, each Default (A) or one of six hues, in one row that scrolls sideways
(2026-11-27, hen: "spread the colors evenly", then "only 6 instead of 12"): orange, lime, green, blue, violet, pink.
Each shows by the theme (hen first: "in light theme white text on dark color, in dark theme black text on bright
color", then "reverse the colors of light and dark"): in the light theme its bright shade with black text (#FA7D00,
#6AD400, #00D86C, #48A4FF, #C284FF, #FF6BB5), in the dark theme its deep shade with white text at 4.6:1 (#B85C00,
#428500, #008744, #0073E5, #9E3DFF, #C30061; the pink darker than the others for white text, 6:1, 2026-11-27, hen: "the pink is a bit too bright for white text"); the picker's circles too. Thin lines (outlines, the writing box, rings)
are the deep shade in both themes, so they stay seen on the light page. A pick stored from the earlier twelve shows as its hue; the chosen one ringed (200 ms). Kept on this phone only. In
the chat, the floating window and the Talk tab's chat: the whole way, in its colour (2026-11-27, hen: "respect the sending
rectangle border colors and also the new message textbox border colors"): my bubble's outline while sending (dashed,
then whole), its fill once every phone has it, the read faces' rings, and the writing bubble (its dashed outline at
rest, its outline, caret and Send while writing, my draft as it flies); their bubbles and their live draft's outline
and label in theirs. The motion is the same. Default keeps green, coral and teal as before. Text on a bubble is
near-white or near-black by the colour.

For every chat (2026-11-27, hen: "add this as global settings for all contacts chat color bubbles"): the same card in
**Settings**, above Talk, with Default (A) as the current look. On a contact's or group's page A is now **Like
everyone**, the default: that chat takes Settings' colours; a colour chosen there overrides them, each of the two on
its own.

The header's face takes their colour too (2026-11-27, hen: "respect colors also in the avatar in the header"): a
letter circle (theirs, or a group's) filled with it and its letter light or dark by it, and the presence ring (dashed,
then whole) in it; so do the other faces in the chat. A photo face keeps its picture, its ring in their colour.

In a group every member has a colour (2026-11-27, hen: "in group chat there should be color for every contact"): their
bubbles, their name over them, their faces and their live drafts, and their pills' rings in the floating window. A
member is the same colour on every member's phone, and each member a different one (2026-12-04, hen: "doesn't all
members are with different colors? and that it synced with all members?"), with nothing more to sync
(`TalkSettings.memberHues`, over everyone in the group, me too): what a member chose for their own messages in the group
(synced to it); else one of the five hues besides my green, dealt out in the order of the members' names from a place
the group's id picks, skipping the ones members chose. Six or more members without a choice of their own share hues
again. Mine keep my colour. A colour chosen on a contact's page, or the group's "their messages", isn't a member's
colour in the group: one would differ from phone to phone, the other make everyone alike. The same light and dark
shades as in a one-to-one chat.

The small faces between messages take their person's colour too (2026-11-27, hen: "the small avatar between messages
should respect the colors"): the dashed circle (their phone has it) and the whole ring (read) in their colour, a letter
face filled with it once read; in a group each member's own. Without chosen colours they stay green as before. A photo face is in its own colours either way
(2026-12-10, hen: "make the faces normal color, not grayscale"; not read yet had been drained to near grey): not read
yet is told by the dashed circle instead of the whole ring, and the face at 60% (a little faint).

**Bubble brightness** (2026-11-27, hen: "set the brightness of the bubble", then "make it from white to black slider,
the brightness, default at center"): on Settings' chat colours card, under the two rows, "Bubble brightness" for the
theme on screen (each theme keeps its own): its track goes from white through the colour to black, the colour as it
is in the middle (the default). The hue stays; the text on a bubble (and its time and name) turns white or black,
whichever reads; thin outlines stay the deep shade so they're seen on the page. The preview above follows it.

**The same on every phone** (2026-12-22, hen: "i want it to be default and also to sync the background brightness of the
bubble, so every chat screen of every user will look the same"): on by default, everything on these cards goes to
whoever is in the chat, end to end: the chat's own colours and brightness, and what Settings has for every chat. Each
is stamped when chosen, and every phone works out the same look: the newest choice made for this chat, by anyone in it;
what that leaves as Like everyone, the newest in anyone's Settings; else the default look. Colours and brightness are
separate, and so are the light and the dark theme's brightness: a phone in the dark theme shows the dark one's. Told
once after the update, then when something changes, and again to a group whose members changed
(`Messaging.shareColors`, `TalkSettings.colorsSaid`). With nothing chosen by anyone, my bubbles stay green on my phone.

**Synced with them** (2026-11-27, hen: "when choosing colors on contact screen sync it with other person phone so same
person will be as the same color on both phone"): colours chosen on a contact's page go to that contact end to end
(`ColorsContent` in the content the phones already exchange, PUSH_NONE; older apps skip it), "Like everyone" too (as
cleared). On their phone the pair arrives swapped, so each person shows in the same colour on both phones: what I
chose for "their messages" is their "my messages" in our chat, and my "my messages" their "their messages". The
newer choice wins (each side's time of choosing); what I chose stays kept under theirs.

Groups too (2026-11-27, hen: "it also should be working in groups"): a group's colours go to its members through the
group's Send (sender keys, PUSH_NONE). What a member chose for their own messages there is their colour in that group
on every member's phone, else the one dealt to them (above). A group's colour card has no "Their messages" row
(2026-12-04, hen: "with synced colors there is no 'theirs' color set"); one chosen there before, or synced by an older
app, only colours what no member is known for. Its Respect synced colours switch, off, shows every member in the colour
dealt to them on this phone only, which other phones may not share. The page's note says so
for a contact: "Shared with them, so each of you shows in the same colour on both phones".

**Same look for everyone** ("Respect synced colours" until 2026-12-22; hen: "add option to respect synced colors, enabled by default"; Hebrew "כבד צבעים
מסונכרנים"; then "i thought the respect colors is per contact setting"): a switch on each contact's colour card, on by
default (`TalkSettings.ignoreSyncedFrom` keeps the ones turned off), and on each group's. Off for a contact, the
colours they synced with me don't show here and my own choices for them stay; off for a group, what its members
synced there doesn't; mine still go. On again, theirs show again where they chose last. Not on Settings' card.

**A chat's own brightness** (hen: "add the slider for brightness also in the contact settings screen"): the same
"Bubble brightness" slider on a contact's and a group's colour card, for the theme on screen, with **Like everyone**
beside its title, chosen by default (Settings' brightness). Moving it gives the chat its own; the preview follows; Like
everyone goes back. It goes to the others in the chat (above; until 2026-12-22 it stayed on this phone).

In a group the sender's name is inside their bubble, at its top, and only on the first of their messages in a row,
until someone else's comes; the bubble's time is in the same colour as the name (2026-11-27, hen). The name is the one this
phone gave their contact (Rename), else the name they gave themselves, else their user name (2026-12-04, hen: "in
group chat, i need to see the names that i set for each contact"); so is the name in a reply's "Reply to …", the
new-replies pill, a live draft and a burst's line.

## Shared pictures, videos and files (2026-11-28, hen; being built)

`ui/media/MediaInChat.kt`. Each picture or video is as wide as the screen (out through the chat's side padding), in
its shape there ("A square, unless chosen otherwise", below), drawn from its JPEG XL preview made for this screen's width,
between two half bubbles a bubble's widest on the sender's side in their bubble's colour (2026-11-28, hen; mock
`mockups/share-media/picture-sender.png`, option A). It is lifted off the chat by a soft shadow (2026-12-22, hen: "add
shadow behind the image in chat screen so it will feel lifted above the chat"; `ui/media/PictureLift.kt`): 16 dp under it
(under a film's controls when it has them), 8 dp over it, across the screen, black in both themes and darker on the dark
page (hen tried white, dark gray and a light in the picture's colours there, and chose black). That page is WhatsApp's
dark background (#0A1014, `LibraryPalette.onChatPage`, in the chat and the floating chat; 2026-12-22, hen). The parts of the
bubble that touch the picture draw it, behind their words (`pictureShade`; `ChatRow.MediaItem.pictureAtTop`,
`pictureAtEnd`), as each is a row of its own; an opened card's picture and a later part's cast it themselves
(`castShade`). The line of a picture opened in place, a video's controls and
the replies have it too where a picture follows them (2026-12-22, hen: "i don't see shadow above the video here"). Where the first film's own strip ("Streamed live") is between the top line and it, only that strip has it (2026-12-31, hen: "the shadow is not when supposed to be": the top line drew one too, across the bubble's words). None between two pictures that touch, and none round a folded card's small picture. The pictures of the next eight messages in the scroll's direction
(three behind it) are read, decoded and made into GPU bitmaps on a background thread, two at a time, before they scroll
in, and the last ones drawn are kept (an eighth of the app's memory), and the chat composes and measures its rows a screen ahead of the scroll (half a
screen behind) between frames (`LazyLayoutCacheWindow`), so scrolling stays smooth. A long history: only the newest 200 messages are
rows, and 200 more join each time the scroll comes within 80 rows of the oldest shown (`ChatRowsController.showOlder`), worked out in the background before the scroll gets there; the store keeps each chat's
messages in order and hands out unchanged chats' lists again, so nothing sorts the whole history on a change (2026-11-28, hen:
"load images just before scroll reveals the image"; `PrefetchPictures`). The top one says who sent them, only in a group and only on
other members' pictures, and where and when they were taken ("Tel Aviv · Yesterday 18:40": the place named on each phone by Android's
Geocoder from the item's coordinates, the date from the EXIF or else the gallery's date taken). With several pictures
the top line holds all their places (each once, in order, three then "+2") and the span from the first taken to the last
("Yesterday 18:40 – 21:05"), said once (2026-11-28, hen: "show less redundancy about time and location", chose "once
on top, changes only", then "no chip, make the details above the image"): a picture whose place differs from the one
above it, or taken 5 minutes or more after it, has what changed ("Jaffa · 21:05", the day too when that changed) in a
strip of the bubble right above it, under the words written above it ("the date belongs to the lower image, it
should be below the text"; in the draft too); the others have none, and follow each other with a 2-dp gap. Words may be
written above any picture (`AttachmentContent.text`, field 20; "Aa" on the picture in the draft opens a field in a strip
above it), shown in a strip of the bubble above it; the caption stays under the last. After sending too (2026-11-28, hen:
"when i long tap of an image the text icon appears on all images and videos of that message"): a long press on my
picture message selects it and shows Aa on each of its pictures and videos; Aa ends the selection and opens the field
in a strip above that one, ✓ saves (a quiet edit: `MediaSharing.setText`, `EditContent.item` with only its words
changed, no notification), ✕ leaves it. The bottom one holds the caption
and the time sent. Mine move as my text bubbles do: dashed while it goes, the dashes growing towards a whole line as
the previews upload, whole on the server, filled once every phone has it; failed, the time turns red and a tap sends
it again. While a picture's preview goes up to the server (mine, in the writing colour) or comes down from it (theirs, in
the accent colour), a small cloud (the server) in its end corner, with an arrow up or down, fills with colour from the bottom (mock
`transfer-icon.png`, B) (hen, 2026-11-28: "i want to see upload progress and download
progress from server"; `MediaSharing.transfers`, previews uploaded in 64 KiB pieces). While a video of mine is made
into its clip, a film frame the same size sits beside the cloud in that corner, filling the same way, with its
percent in it (2026-12-06, hen: "the encoding progress should be where the cloud progress is, at the same corner, side
by side"; `EncodeBadge`); one waiting its turn shows 0%, and ▶ stays plain. Send never waits for either: the message
is in the chat at once, dashed, and the rest goes on with the app closed (docs/screens/notifications.md, "Sending").
Their phone fetches a message's pictures as it comes, and says it got the message (my received face) only once their
previews are on it, and its videos' previews too, unless the chat has Download videos at once turned off (its page;
on by default since 2026-12-04, hen), when a video's preview comes as the chat is opened (2026-11-28, hen). **A video** keeps the screen's width and its shadow, with nothing over
its picture but a live film's label, and has one row of controls inside the bubble right under it (hen, 2026-12-22: "one row one deck but keep the
video width full screen width with the shadow"; project files `video-player/`, A; `ClipRow` over `VideoRow`, 44 dp): Play or Pause, where it is, the
bar, its length, and its sound while it plays. The row is a strip of the bubble, so the picture's shadow falls on it. A tap on the picture opens the
full screen. A video with a clip (its 1080p HEVC preview) plays in place by itself as its turn comes ("Videos play by themselves, in silence"), once from start to end (no loop),
over its first frame from the clip's first drawn frame; the speaker turns its own sound on or off. Once it ended its
last picture fades into the first frame and the row is back at the start (2026-11-28, hen: "autoplay muted when on screen, no loop, unmute button";
`ClipInChat`). Play then plays it again, with its sound; another video with its sound on stops. The same where the video stands over its
comments (hen, 2026-12-22: "i want the controls to be also when it as comment, use the bubble background behind the controls, below the video as all
other cases"): a thread's latest part (`ThreadPiece`), a card opened in place (`FoldCard.controls`, coming in as the picture grows; folded, its 72 dp
picture only has ▶), and the message's page, where it plays only once asked to, as the chat under it has its own. A file is a row with its name and size in the same frame. A long press
selects it, as any message; a tap opens the viewer (docs/screens/viewer.md). Until the preview is there
(downloading, or fetched again after the cache was cleared), the picture's shape is held in the Raised colour, so
nothing moves when it comes. In a message of several, the same long press puts a bin in each one's top end corner (2026-11-28, hen:
"i want to be able to delete image from message"): it takes that one out for everyone (`EditContent.removedItem`, field
10, a quiet edit); its previews, clip and original leave this chat on the server and both phones, so the key their
phone had opens nothing any more ("can the peer download it again because he have the key"). A message's last one goes
by deleting the message.

**A square, unless chosen otherwise** (2026-12-31, hen: "i think image should be seen as cropped to square in the messages by
default unless its wider than square or it is manually cropped. sometimes when image or video is portrait mode it is too tall to
grasp in one screen", then "make the auto crop to square in the center of the image optional", "also make it for width images,
everything should fallback to square by default", "unless manualy setted full image or different crop"; mock
`picture-groups/square-optional.png`; `media/ChatShape.kt`, shared). What decides, the strongest first:

1. **A crop made by hand** in crop and focus, its 1:1 too: the shape it was given (no narrower than 0.4 to 1, no wider than 3 to 1).
2. **Its sender's choice**, Square or Whole, for everyone. Whole is its own shape, within the same limits.
3. **This phone's switch**, Settings › Talk › Pictures and videos as squares (`TalkSettings.squares`, on by default;
   [settings.md](settings.md)), where the sender chose nothing, so for messages from before too. On: a square, whether it is tall or wide. Off: whole.

The square is the largest there is (hen: "centered in the image or video as much bigger as can fit the image"), around the middle, or
as near as it can be to the point of interest its sender set in crop and focus; a point alone, with nothing trimmed, is no crop, and the app never sets one by
itself. Films of Film live always keep their own shape.

- *Where*: wherever the chat shows one at the screen's width: alone, in a group's frame, in a thread's latest part, in an opened
  card and on the message's page. A clip plays in the square cut as its first frame is, its controls right under it. Whole as
  before: the viewer, which grows out of the square and shrinks back into it ([viewer.md](viewer.md)), the draft, the floating chat's
  small picture, the strip's small ones and Group pictures.
- *Choosing before sending*: the pill on it in the draft ("Writing a caption first"). Nothing tapped is sent as nothing chosen, so each phone's switch decides.
- *After*: on my own message, the same button in the viewer's bar. A note says "Shown as a square for everyone" or "Shown whole
  for everyone", or that the shape didn't change without network. Not offered on one that is a square anyway, was cropped by hand, or is a live film.
- *On the wire*: `AttachmentContent.shape` (field 28: 0 nothing chosen, 1 square, 2 whole) and `shapeAt` (29, when it was chosen; the latest
  wins). They go with the message, and after it in a quiet edit of the item (`MediaSharing.setSquare`), only by the message's writer; an
  older app sees an edit that changes nothing, and its own edits take nothing back.
- *Sending one*: the picture in the flying box is cut on the way, not squashed (`DraftCut`): a tall one loses its top and bottom, a
  wide one grows to its square and loses its sides. Only a draft of one picture; several fly as they are.
- Test tags: `draft-square-<item>`, `viewer-square`, `talk-squares`.

**Pictures taken close together are one** (2026-12-31, hen: "i want to be able to group images in a message so i could swipe left
or right between images, images will be group automatically if they within 2 minutes each other, I want to be able to
choose the main image that will be shown", then "the group is if the images is taken 2 minutes apart"; mock
`picture-groups/`, "C2", the strip inside the bubble). The rule is shared (`media/PictureGroups.kt`): pictures next to
each other in one message, each taken within 2 minutes (`NEAR_MS`) of the one before it, so a run may be longer than that from end
to end. Taken, not sent. A picture that doesn't know when it was taken, a video, a live film and a file stay alone (a
video plays in its place with its own controls), and nothing groups across messages. Drawn by
`ui/media/PicturesTogether.kt`, inside `MediaItemPart`:

- **The big one.** A group takes one picture's place, in its main picture's shape in the chat (so a square, unless that one was cropped by hand or is whole); the others are cut to that frame
  around their point of interest, so nothing under it moves as it turns. A swipe turns to the next (mirrored in
  Hebrew), a tap opens the viewer. A swipe on it answers nothing: Reply is in the menu of its small picture. The words
  above the picture are the shown one's own.
- **The strip**, in the bubble under it: small pictures, all 52 dp high and each as wide as its own shape (not the chat's square), between half
  and 2.2 times that (`PictureGroups.smallShape`; 2026-12-31, hen: "the images thumbnails is fixed height with variable
  width to respect the image aspect ratio"; 9 dp corners). All in their full colours, the shown one with a 1.5 dp white ring 2 dp off it, nothing
  drawn over it (2026-12-31, hen: "don't show the thumbnail transparent, show them true colors, the rounded border that indicates it is the
  selected image should be slimmer. the thumbnail should be a little bigger. now the border is too pronounce even more than the image"; on a light
  bubble the ring is in its words' colour, as white wouldn't show). No shadow on them (2026-12-31, hen: "remove the shadow from thumbnails, it doesn't look like a shadow").
  A star on the main one, a small reply mark on those with replies; a video would have ▶ and its length, but a video is never in a group. Under it "3 photos · taken 16:02 – 16:04", so the time isn't said above the
  group again, only a place that changed.
- **It is a reel under the ring** (2026-12-31, hen: "makes the selected image at the middle of the screen and swiping will move the reel below the
  rectangle, when release the swipe the strip should snap as the selected image in the middle"; `media/PictureReel.kt`, `ReelPlace`). The ring stays in the
  strip's middle and the shown picture is under it, the first and the last too, and when there are few. The ring is as wide as what is under it,
  turning from one's width into the next one's between them. A finger that turns the big one moves the reel with it, in the same
  frame. A finger on the reel changes the big one with it, at once, to whatever is under the ring, with a tick each time (2026-12-31, hen: "the images should
  change while swiping the reel"; Journal's reel does the same); let go, or flung, the nearest one comes to the middle. Its words, its replies and
  everything else under the group change once the reel rests, not for each that passes (`ReelPlace.byHand`, `rests`). A
  tap glides one there in 200 ms and shows it. Mirrored in Hebrew. A sideways swipe that begins on the strip is always the
  reel's and never answers the message, also with few pictures (`Together.strip` tells the message's swipe where it lies); while messages are being selected the reel stays still, as the big one does.
- **Holding a small one**: Reply (that picture), and on my own message Show first and, on any but the first, Split here (a new group starts with it). While messages are being selected a hold or a tap
  selects.
- **Its replies.** Only the shown picture's thread is under the group, whole: a grouped picture's thread doesn't fold
  into a card of its own. A jump to a picture, to a reply under it, or to its thread turns the group to it.
- **The main picture** is the first until its sender chooses another (Show first, or the star in the viewer). It shows
  first for everyone, and the order stays. A quiet edit, as the words above a picture: `AttachmentContent.mainAt` (field 25), when it was
  chosen, the latest of the group wins (`MediaSharing.showFirst`); an older app sees an edit that changes nothing. A
  note says "Shown first for everyone", or that it didn't change without network.
- **Joined or split by hand** (2026-12-31, hen: "i want to be able to manually grouping more images in that massage or split
  group. i want to be able to set it also before sending the message"). Between two pictures next to each other is a seam, joined or
  apart. It starts as their times say, and the sender turns it either way: joined also far apart in time or with no time, apart
  also when taken together. The order never changes, and videos and files have no seam. A main picture chosen before stays the
  main one of the group it is in now; a group without one shows its first. The link on a seam (`SeamButton`) is teal with a chain's
  link while joined, an outline with a broken one while apart.
  - *Before sending*: on the seams of the draft ("Writing a caption first").
  - *After*: my message selected, Group pictures in the selection bar (a message with two pictures next to each other) opens
    a sheet with its pictures in their order, 72 dp high in their own shape, a link on each seam (`GroupPictures`). Done tells the chat what
    changed, nothing when nothing did; a note says "Groups changed for everyone", or that they didn't change without network. Not in the floating chat.
  - *On the wire*: `AttachmentContent.together` (field 26: 0 by time, 1 joined, 2 apart) and `togetherAt` (27, when it was chosen; the
    latest wins). They go with the message, and after it in one quiet edit, `EditContent.seams` (field 13; its `item` is one of
    those pictures, so an older app sees an edit that changes nothing; `MediaSharing.group`). Only the message's writer can.
  - *One taken out*: the pictures around it are together only if both its seams were joined, when either was chosen by
    hand; else their times say (`PictureGroups.without`, the same on every phone). Undo puts the seams back too.
- **While the chat is open** each group stays where it was turned (`TurnedPictures`, the viewer over it turns it too);
  left, it is back at its main picture.
- **In the list** a group is one row (`ChatRow.MediaItem.pictures`, its key the first picture's), with the reply rows of
  all its pictures under it, those not shown at no height. `ChatRows.index` finds every picture of it by its own key.
- Test tags: `group-picture`, `group-strip`, `group-small-<item>`, `group-main`, `group-replied-<item>`, `group-reply`,
  `group-show-first`, `group-split`, `group-seam-<item>` (the seam before that picture, in the draft and the sheet), `draft-first-<item>`,
  `chat-group-pictures`, `group-pictures`, `group-pictures-done`.

The draft shows every picture whole, one under the other, until sent. Not yet: a mark on pictures not seen, and iOS. A thread's own page shows its picture alone, as before.

**Getting them ready** (`MediaPreparingBox`, 2026-12-11, hen: "when i pick many images from gallery and share them
with the app it takes a long time to see in the ui the message with the images without any indication of what
happens"; then "it need to be seen immediately and the encoding process of images will be shown"): the moment
something is shared to the chat, the draft shows with every picture and video in it (the phone's own thumbnail), each
dimmed under a turning ring until its previews are made, and "Getting them ready · 7 of 20" with a filling ring where
the caption goes (test tag `media-preparing`). The shared-in copies are made first (`SharedSources`), then one is
made at a time (hen, 2026-12-06: "encode only one file at a time"), in their order (`MediaSharing.prepare`, `PREPARE_AT_ONCE`, each one's place told as it is ready); then
the real draft takes its place. The draft, its caption box and this one sit on the chat's own colour, so the messages
they rise over don't show through (hen: "the message bubble is transparent, it shouldn't").

**Writing a caption first** (`ui/media/MediaDraftBox.kt`; hen: "the image should be 100% width and the textbox
should be its max width of a bubble", mock `mockups/share-media/caption-in-box-v2.png`). What is picked (the +
button, or Talk in Android's Share menu) isn't sent at once: it is laid out as the message it will become, the
pictures edge to edge (taking the whole height when they need it, the caption box kept in view under them; more scroll;
2026-11-28, hen: "make it full height if needed so i could view all images before i send"; the box's top stops just under
the chat's header, measured, 2026-12-06, hen: "the textbox is clipped when too many photos in message") between two half bubbles outlined in the
writing colour on my side, a bubble's widest (78% of the screen, as the sent ones). The bottom one is the text box: a
bin (don't send), the caption and Send. What was already written in the chat's box when the pictures came is their
caption (2026-12-22, hen: "it should be added to the text"), no longer a draft shown live; the bin puts the caption
back in the box. The top half already says where and when they were taken. Sent with a caption, the whole box (a picture of it as
drawn) flies into the message's place in the chat, as a sent text does, and the message shows the frame it lands;
sent first, nothing moves: the message takes the pictures' place above the caption box. Send sends them as one message with the caption, and nothing moves sideways.
The previews start uploading as soon as they are picked (hen: "start sending the images to server before writing");
the message that names them reaches the others only on Send, which waits for whatever is still uploading. A picture
taken out, or the whole draft dropped, is deleted from the server too.

**One Send sends them** (2026-12-03, hen: "i need to tap send again and then its working. this is a bug"). Send
sends the pictures and the caption, if any, as one message that notifies, and the box flies into the chat; nothing is
left open under them. The caption can still be written before Send, or changed after it (double tap, a quiet edit).
Before this, Send with the box empty sent the pictures quietly first and left the caption box open under them for a
second Send (2026-11-28, "first send the pictures, then write the text"); the app no longer opens that box, but a box
another phone still has open, or one left from before, is shown and ended as below (`Messaging.sendPicturesFirst`,
`commitCaption`, `MediaCaptionBox`).

The box never stays open on their phones (2026-11-30, hen's S25: Sharon's pictures said "writing…" hours after she
sent them; her app had gone to the back, or was killed, with the box open, so nothing ever ended it):
- **Mine.** The app going to the back with the box empty sends the pictures alone at once (`Messaging.stop`); with
  words in it, the box waits for me. Killed with it open, the pictures go alone on the next start, once connected
  (`TextMessage.captionHere`, read by `Messaging.finishCaptions`); a caption committed while offline goes then too.
- **Theirs.** Open is exactly their live bubble (2026-11-30, hen: "exactly the same as live-typing a message"; the
  same model and drawing, `ChatRow.MediaBottom.caption` is a `ChatRow.LiveDraft`, `LiveWords` and `LiveTime`): no
  "writing" word, empty a caret and the clock's time now, their letters as they write them with their caret, the
  half bubbles' outline in their colour (the chat's, or the member's in a group; it was grey). Two minutes
  (`MediaSharing.CAPTION_IDLE_MS`) after the last sign of it (the pictures' time, their last word kept with its time,
  `TextMessage.captionAt`, or their live edit now) it counts as closed: a message like any other, with the words that
  came, else none (`MediaSharing.shownAt`, worked out in `ChatRows` from times only, so after a restart too; the rows
  are worked out again as it closes). Whether it came or closed, it turns solid in place in one move, as a live
  bubble turns into its message. A later word of theirs opens it again.


**The + button** (inside the writing pill at its start; its tray: "The writing pill and +'s tray"): Photos picks
pictures and videos in Android's photo picker, which asks "Include location info?" (it was Samsung's Gallery until
2026-12-26, whose pictures come without their place; design.md, "Where it was taken"), File picks files (Open
document, kept readable). What is picked is shared in this chat at once, and no permission is asked for.

Pictures in the writing bubble each have Aa (words above it), crop (teal once set) and ✕ (take it out) together in their
top end corner, held at the top of what shows of the picture while the draft scrolls (2026-11-28, hen: "keep the x and
crop and text button in view, at the same top corner"). Crop opens crop and focus (docs/screens/viewer.md, "Crop and focus") on the draft's pictures; their previews are made again before Send.
A picture trimmed there is drawn in the chat at the shape it was given; one with only a point of interest set, cut around it.

On the seam between two pictures of the draft is a small round link (2026-12-31, hen: "i want to be able to set it also before sending
the message"): teal while the two will be one group in the chat, an outline with a broken link while not; a tap turns it. It is in the middle, or at the
start side when words or a changed place stand between them. A picture in a group has a star before Aa too: the one that shows first
is filled, a tap chooses another ("Pictures taken close together are one"; `PictureChoice`, sent with the draft).

A picture or video that isn't square has a pill before its ✕ (`ShapePill`; 2026-12-31, hen: "make the auto crop to square in the center of the image
optional"): white with a small square, **Square**, when the chat will cut it to one, or dark with a small outline of its own way up, **Whole**. A tap turns it, for
everyone; until then it shows what this phone's switch gives ("A square, unless chosen otherwise"). The draft always shows all of the picture: while it is Square, what falls outside the
square is dimmed and the square has a thin dashed line round it. In a tall one the buttons sit inside the square; a wide one's square is too
narrow for them, so they stay in the picture's corner. One cropped by hand has no pill: its crop decides.

The composer's + has Camera too (2026-11-28, hen: "open the native camera app ... also saved on the device"): the
phone's own camera opens for one photo, and OK brings it into the draft (it opened again after each until Back, until
2026-12-22, hen: "forget about the multiple images"). No photo permission is asked (2026-11-30, hen); the camera's is,
once, as Android won't open the camera app for Talk without it. The camera writes into a file of Talk's (cache/shots,
through the FileProvider), and Talk puts the photo in DCIM/Camera: handed a gallery entry that was still pending, which
only its owner may open, Samsung's camera crashed on OK and the photo was lost (2026-12-22, hen: "the camera crashes
without handling the file"). It is an ordinary photo in the gallery, kept after it is sent
(`rememberCamera` in ui/media/MediaPickers.kt).

## Replies, under what they answer and in a sheet (2026-11-29, hen: "1 · Lift", then "Under")

hen: "i want to add a way to reply on a message or a specific image. i want to be able to see the comment as sub thread
somehow below the message", then "i want to be able to collapse the replies"; after inline sub-threads and a count chip
("i still don't like it"), "combine inside and sheet". Mocks: project files `mockups/replies/` (`fable-combined.png`, 1).

- **Starting one.** Swipe toward the end of the line (right; left in Hebrew), as in Signal (`SwipeToReply`): it follows
  the finger, heavier as it goes (at most 76 dp); the Reply arrow (a 30-dp raised circle) fades and grows in behind it;
  at 52 dp one haptic tick and the arrow turns teal; let go, it springs back and the thread's sheet opens with the
  keyboard. A swipe on a top or bottom half (or a text) slides the whole message and answers it; in a
  message of several pictures, a swipe on a picture slides that picture alone and answers it (2026-11-29, hen; pictures taken close together turn instead: "Pictures taken close together are one"); with one
  picture the whole message slides and answers the picture when the swipe started on it (a picture message is several rows of the list: one pull moves them all, `SwipeShare`, and the arrow shows in the row under the finger); on a reply, the same message (threads never nest). Long
  press › Reply in the selection bar answers the whole message.
- **Real-time order** (`Replies.timeline`, `ThreadPiece`, `MoreReplies`; 2026-11-29, hen: "suggest a smart way to sort
  the threads so it will reflect the real time of messages", picked Fable's C, "message stays, replies come down",
  `mockups/replies/v3/fable-order.png`). Nothing moves. A message shows all its replies, as before (hen: "i still want to be able to see all reactions in
  the original bubble"); each later run of replies (broken by anything else that came: the chat's messages and other
  threads' replies; not talk: a push, a hands-free run or a call never breaks a run of replies, and its row shows right
  after the piece it fell in, one row for the pushes there, as runs of pushes already are; 2026-11-30, hen: "I want
  somehow that voice calls will not split threads", `Replies.isTalk`; but a push that shows as a bubble (written out as
  text: missed here, one of mine the server kept for someone away, or kept by the chat's keep switch) breaks it as a
  message does, while a push that is only the information line doesn't, 2026-12-06, hen: "if voice message was sent as
  text, it should split. if the push is just information line, it shouldn't split") is a piece of its own where it came: a bubble in the message's colour on its side whose slim head names what it answers (thumbnail or first words,
  "yesterday 18:00 ↑"; a tap goes up to it) over the replies' tray. Under the message and under each piece but the last,
  "↓ 2 more replies · today 09:12" (how many are still to come, and when the next part came) goes down to the next
  part (hen: "let thread breaks on each message outside the thread with the bottom links to the next comment"). Each thread is one picture's or the whole message's, with
  its own pieces and links (a message with both has a link for each), and a tap on a tray or piece opens that thread's
  page only (hen: "there should be threads on image, or whole message"; a picture's tap showing the whole message's
  replies "is confusing"); a
  piece's head is one slim line, a pill's height: the words at message size, cut short with an ellipsis, and the time
  beside them (hen: "the blue header should be slimmer, just like a pill"). A picture thread's latest part shows the picture: the slim line (the words
  and the original time) on top, the picture across the whole screen as the message itself shows it (its kept part and shape, cut around its
  point of interest; hen: "the image aspect ratio and cropped should be respected as the original image in the message"; a tap opens the viewer), its line and replies as wide as the widest bubble (hen: "the bubble width should be as max width of a message bubble"), then the replies (2026-11-29, hen picked C of
  `mockups/replies/v4/picture-wide.png`, "the היי and original time above the image"). Its earlier parts, and a whole
  message's thread, show the picture at 72 dp beside the replies (2026-12-07, hen: "i want a better way to show part of threads with small image", picked Fable's E, project files `thread-parts/fable-options.png`): inside the bubble's one even line on the chat's background, what it answers (the picture's words, else "Your picture" / "Picture") with its time and ↑ (a tap goes up), the "↑ N earlier replies" link and the replies beside the picture, which a tap opens in the viewer (tag `part-picture-<id>-<item>`). A long part (its replies in several rows) keeps the earlier look: only the slim line with a 32 dp picture as a hint, flush in the bubble's corner inside its 1.5 dp frame, the
  frame's line under it too (hen: "wrapped with the bubble border, also from the bottom of the tiny image"), then the replies (hen: "show the image only
  on the last sub thread, previous thread pieces should only show the text with an hint", `picture-last.png`). Pictures
  keep their place before they load, so nothing grows while scrolling. A tap on a part's picture opens the viewer growing
  out of that very picture and shrinking back into it, as the message's own picture does (2026-11-29, hen: "it should
  transition exactly as original image is opened"; `pictureOwner`, the drawing last tapped). A picture's thread names only the picture's own words, never the message's (with none, only the time; hen: "if the
  thread is on an image ... don't show the message text"). The links to the rest of a thread are rows of its trays, nothing under them (2026-11-29, hen: "show previous thread link
  before the first message, less margin at the top and after the last message show link for the next thread segment,
  with total message counts", "remove the link below the thread"; picked Fable's A, `mockups/replies/v5/segment-links.png`):
  full width, small, muted and centred, the down row 30 dp high and the up row close under the head or picture (4 dp
  over its words; hen: "too much spacing between the link and the image"). The first row of a part, "↑ 2 earlier replies" ("↑ 2 תגובות קודמות"),
  counts the thread's replies before it and goes to the part before (or the message); the last row, "↓ 3 more replies ·
  today 13:31", counts all still to come and goes to the next part. The message's own tray, which shows all its replies, has no down row: a thin divider over each run of
  replies, a line with when it came ("today 00:32"), groups it, and its replies show no time of their own (hen: "show time only on deviders, non on messages in the main thread"); over a run that came later it reads "↓ today 01:58" and goes to where it shows (hen: the "more"
  link there "is misleading", "isn't it supposed to group messages in a row?"). The latest part has only the up row. A jump is instant, with no scroll to watch however old the part is (hen: "don't show
  full scroll animation because it can be very long if the message is years old"): a part that fits is centred, a
  taller one shows its end going up and its start going down, 72 dp from that edge; then it glows for 600 ms (held 200,
  fading 400): its tray tinted with its colour at 30% and a ring 3 dp round it at 50% (hen: "brief highlight indication
  that this is the thread"; `jump-highlight.png`). In Hebrew a reply is a תגובה (hen: "its not תשובות, its תגובות"). No frame is
  left open (hen: "its teared in several places"): under an edge-to-edge picture (in the message, and a part's) the
  replies are a window in the bubble's strip, its colour round their sides and bottom as wide as a bubble's 1.5 dp outline and none against the picture (hen:
  "border width should be as bubble border width"), so
  the strip runs on into the bubble's bottom half (hen: "Still teard, also remove the border below the image when image
  is edge to edge"), square and open below where a pink part with words or the message's next picture follows it (hen: "connected this
  two images because its two threads of the same message"), and rounded like the bubble's end where nothing does (hen: "square only if there is text in red below it"; the halves are filled to the full width, so the
  outline runs straight into them), and a message whose threads go on has one "↓ N more replies" link for all of
  them. Other pieces stand where the chat's bubbles do.
- **Where it shows** (`ReplyCard`; 2026-11-29, hen picked "chip tray" A, `mockups/replies/v3/chip-lines.png`). All
  the replies, readable in the chat, oldest first (hen: "show all the replies in the chat feed"), in a tray of the
  chat's background framed by the message's colour. Each reply is its own small bubble in its writer's colour (the
  member's hue in a group), one per line, its words at message size and its time beside them; mine flush on the left,
  theirs flush on the right, as the chat's bubbles; the message's colour the tray outlined like my bubble before it's received, one even 1.5 dp line on the bubble's edge; no faces (hen: "without avatars"). A picture's tray sits in a middle strip of the message
  joined under that picture, at its bubbles' width; a whole message's is in its bubble's foot (a picture message's:
  its bottom half's). No faces inside a tray (hen: "remove the avatar from inside the thread"): the faces of my last reply in a place sit
  under that place (the message, or the piece), in the chat's own gaps. Unread: bold. A reply of mine shows how far it got as my bubbles do (2026-12-03, hen: "i should see the messages in thread as color border as if it hasn't arrived to everyone"): its chip is a dashed outline until the server has it, a whole outline until every participant's phone has it (in a group, every other member), then filled; the words the page's on the outline (`ChatRows.reaches` through `ReplyCard`'s `reach`, `myBubble`). Nothing opens in place: a tap opens the thread page. Replies are never in the chat's own flow (`Replies`).
- **The thread's page** (`ThreadPage`; 2026-11-29, hen: "the sheet need to be the whole screen with the relevant image
  or bubble at the top", then "in sheet the messages should align to bottom, with scroll" and "like in fixed to top
  layout but hybrid"; `mockups/replies/thread-page.png`). A tap on the replies (or a swipe to reply) opens it over the
  whole chat, under the chat's header, rising a little as it fades in, one 260-ms move. The chat's header is its header
  (hen: one header, one back, `mockups/replies/thread-header.png` 1): "Replies" under the name, and its back (and the
  system Back) closes the thread first. At the top what it answers (that one picture at the screen's width as the chat shows it, a tap opens the viewer;
  or the message's bubble), and the replies at the bottom while they fit; once they don't, the page scrolls as one, what
  it answers going up with the oldest replies (hen: "on top only if there is space, otherwise it should scroll up").
  The replies as the chat shows them, opened at the end (the newest over the writing bubble), each on its own side with its time, a new
  one fading in as the others glide; their faces in the gaps under my replies as in the chat (its own `MarkHomes`;
  replies have no gaps in the chat). While it is up, the writing bubble and the Push answer this thread
  (`MessagingState.replying`, set again after each reply goes); opened by a tap, the keyboard waits for a tap on the
  writing bubble. A reply sent from it flies from the writing bubble into its place on the page and becomes the
  message, the chat's own Send flight (hen: "just like in chat"). Back closes it and ends the reply.
- **Writing in a thread, live** (2026-11-30, hen: "if someone live-types inside a thread, I want to see it live in the
  thread"). With Live typing on, a draft written while the composer answers a message (or one picture of it) carries
  what it answers (TypingContent 5, `reply_to`: the message's id and the picture's, as its reply's own will be; set
  again if the reply is given up or changed while the line stays; end to end like the rest, no server change). Their
  live draft then shows in that thread, where its reply will land (`ChatRows`: `ThreadDraft`, a row's `live`;
  `Replies.joinsLatest`). Nothing of the chat came after the thread's latest run (talk aside): at the end of the thread's
  latest later part (its last row), or, with no later part, where the replies are under the message (the bubble's foot,
  the picture's tray, a picture message's bottom half), a tray of only the draft before the first reply. Other messages
  came after it (2026-11-30, hen: "show where the reply will land"): at the chat's end as the start of the later part its
  reply will be, the part's slim head (what it answers, when it was sent, ↑; "N earlier replies" over it) and under it
  the draft; that part is the thread's latest while it shows (a picture thread's picture moves to it), as it will be;
  when the chat's newest is from an earlier day, today's line is over it already, the same row its reply's part will
  have.
  It is the reply chip it will be, on their side, outlined in their colour with a faint fill: their words (three lines
  at most, as a reply's) with their caret, and in a part's tray the clock's time now beside them (a message's own tray
  shows no times). With the thread's page open it is at the page's end, after the replies, as the chat's live draft
  (`ChatRows.draftsIn`). Where its place is out of view, a small pill at the chat's bottom end shows their face and ↑
  (spoken: "Dana is writing in a thread" / "דנה כותבת בשרשור"); a tap glides there (`ChatRows.threadHints`; not while
  its page is open). Sent, the draft becomes its reply in place (2026-11-30, hen): the reply's chip keeps the draft's key
  (`ChatRows.chipKey`) and a part the draft started keeps the draft's part row (`ChatRows.partKey`), so nothing is removed
  and added; the caret goes and the fill turns solid in one 250-ms move, the words and the time where they were (at most
  the time's digits change). A line over it that comes with the reply (when it came, over a message's tray's first reply)
  grows in over that same move. A reply that was their draft here, watched as it was written, is never bold as unread
  (`ChatRows.looksUnread`; only its look: it is read, and its receipt sent, as before), so it doesn't turn bold as it
  lands. On the page the draft turns into the reply's bubble the same way. A draft from an older
  app, or answering a message not in the chat (or kept under one not among the rows shown), is at the chat's end as
  before.
- **A tap on a part's head** (the slim line, or the words whole, over a later part) goes to what it answers with its
  glow: the picture's own row, or the message's head (a picture message's top half; a text message, its compact line
  when folded), a tall one shown from its start (2026-12-02, hen: "when tapping on replied message header it should scroll
  to that header"). However old it is: a message older than the ones shown (a chat opens with its newest 200, older ones
  join as the scroll nears them) has its history shown back to it first (`ChatRowsController.showThrough`,
  `ChatRows.windowFor`), then the same jump (2026-12-02, hen: "when i tap on the header of segments it should go to the
  original message, its not working": its row wasn't in the list, so the tap did nothing). The "↑ N earlier replies"
  link does the same.
- **The original is always minimized where its thread goes on** (`ReplyFold`; 2026-12-02, hen approved "P", mock
  `collapse-picture.png`; 20:25: "i want always that the original will look minimized"). A thread's latest later part shows
  its picture big (a text message's: its words whole). Wherever a thread has a later part, however far below it is (until
  20:25 only where it landed less than one screen below, by an estimate of heights, so the same thread was folded one day
  and whole the next; hen, 20:15: "i don't understand when the original message includes the thread, or the segment thread
  or minimized"), only the message's copy of that picture
  folds. **Since 2026-12-07 (hen picked "G", mock `original-options.png`) it folds to a card** (`FoldCard`, tag
  `fold-<id>-<item>`), drawn inside the bubble's 1.5 dp outline on the chat's background, as "E" was: the picture at
  72 dp with 10 dp corners (a tap opens the viewer, tag `…-picture`) beside its title (the caption, else "Your
  picture"/"Picture", two lines at most) and its time; under them the thread's FIRST part (the replies that came right
  after the message with nothing else of the chat between; hen 2026-12-02 22:21/22:26); then a foot with "↓ N more
  replies · time" (all the later ones and when the next part came; tag `…-more`), which jumps to the next part (instant,
  600 ms glow), and at its end the pill "All ⌄" (tag `…-pill`). The card is the picture's whole tray: a folded picture
  has no tray rows of its own (`ChatRow.FoldTray` on `ChatRow.MediaItem.card`: `first`, `rest`, the later parts' keys
  and times, `ChatRows.foldTray`). **Opened** (the pill), in one 300 ms FastOutSlowIn move driven by one progress
  (hen, 19:56: "every object should move from collapse to expand in straight line with ease"): the picture grows on
  straight lines to the message's own full-width picture (2026-12-07 21:00, hen: "when expanded the image is full width
  as the original thread"): the whole screen's width, the picture's shape in the chat (`pictureRatio`: mostly a square), the same crop, focus and
  drawn image, its corners 10→0 dp, its top where the card's top was; the title and time slide down under it (the
  picture is placed last, so the words pass under it, never over); the first replies slide down with them; the later replies, with a divider over
  each later part saying when it came (a tap goes down to that part), come out from under the foot, starting where the
  link was and fading in over the last 60 % while the link fades out over the first 40 %; the pill rides the card's
  bottom edge, its chevron turning 180° and its word changing to "Collapse ⌃" at the middle. A tap in the middle of the
  move turns it back from where it is. One `Layout` places every piece at its place between the two ends each frame,
  so the outline is never torn and nothing reflows; no `animateContentSize` or springs. Kept per phone
  (`ChatRowsInput.opened`). The card's top never moves: the row above it holds its place every frame of the move
  (`toggleCard`/`foldHold`, before each frame is laid out: scrolling from inside the list's measuring crashed the app,
  hen 18:07; the hold lasts longer when animations are slowed), so all that changes grows and shrinks below it. Until
  then (hen approved "P", 2026-12-02) a folded picture was a slim line, `CollapsedPicture`, with the thread in its own
  tray rows. The later parts further down are the same either way (the latest part's picture big, its
  words whole). Other pictures and the words are as they were; each picture with a thread gets its own card, in its own place,
  as wide as the bubble (2026-12-07 20:55, hen: "i want as now but with the new collapsed card, attached continuously
  without round borders"): its corners square, so pictures and cards run on as one column; two cards one under the
  other share ONE 1.5 dp line (the lower card draws a top line only when the row above it is a card or a tray,
  `topLine`; no double line, no 2 dp gap above a card); only the message's own top and bottom are round. This replaces
  the slim line with thumbnails for a picture's own fold. A reply to the WHOLE
  message: its latest part shows the picture big when the message has one (`ChatRows.widePicture`), unless the picture's own thread also goes on below: a picture shows big once, in the newest of those latest parts, and the other has the slim line with its 32 dp hint (2026-12-07, hen: a picture thread and a reply to its whole message showed it big twice, "I thought only the last reply show the full image"; `ChatRows.build`'s `showsBig`, `ChatRow.Piece.wide`), the whole message
  over its replies when it has several (`ChatRow.Piece.showMessage`; 2026-12-06, hen: the part had only a tiny hint
  while the picture was folded above); a message with SEVERAL pictures folds to the same card in its bottom half's place (2026-12-07, hen's brief:
  `ChatRow.MediaBottom.card`/`.fold`, tag `fold-<id>-`): its first picture at 72 dp, title "caption · N pictures", the
  time, the first part, the foot and "All ⌄"; square on top where it joins the pictures or trays above, round at the
  message's bottom. Its pictures above fold away to empty rows (`ChatRow.MediaItem.hidden`, `eases`), so opening is
  the pictures easing in above (each row's own 300 ms `animateContentSize`) while the card opens below with the whole
  thread; the card's own small picture fades (it does not travel, the full pictures are above). A message with ONE
  picture keeps the slim line with its thumbnail (`CollapsedPicture`, "our trip"), its words and its tray (by the
  same rule) under it. Decided when the rows are worked out
  (`ChatRows.folds`), never while scrolling. A TEXT message (2026-12-02, hen: "when replying on a message, can you make
  the original message compact and the last segment thread of that message with the full message and not ellipsis?"),
  by the same rule: folded to the same card with no picture, standing alone in the bubble's colour outline (tag
  `fold-<id>-`): its words clamped to two lines, its time at their end, its first part, the foot with the link and
  "All ⌄"; opened, the words unclamp (the two-line copy fading into the whole over the second half of the move) and
  the whole thread comes out from under the foot as a picture's does. A long press selects it. The
  latest part's head always has the message's words whole, wrapped, no ellipsis (`ChatRow.Piece.fullText`; hen's
  screenshot of 17:18, the message from Thursday cut to "Yes hen, all good. testbot typing…"). A voice message, a call
  or a face keeps its own head (`ReplyFold.foldsAsText`). A tap on a thread's tray, part or reply shows no press indication: a double tap replies in place, a single
  tap opens the message page (whose opening move is the feedback).
- **The message page** (`MessagePage`, `MessagePageView`; 2026-12-02, hen approved) replaces the thread's page as what
  a tap on a thread (its head, tray or part, or a long press on a dashed line) opens: over the chat under its header,
  rising in one move; back returns to the same place in the chat. Header: "our trip · 3 pictures · 7 replies". The
  whole message unfolded: its words on top as the top half of its bubble, joined to the first picture with no room
  between (a message of only text: its bubble), each picture full width with its replies under it (a time divider over
  each run), then the whole message's replies; it opens at its END, the newest replies at the bottom over the writing box, whichever thread was tapped, and nothing glows (2026-12-02, hen 15:07; the picture's own thread page opens at its end too). The bottom
  writing box answers the whole message. A tap on a thread's tray shows a writing box at the end of that thread's
  replies on my side, focused, keyboard up, the page scrolled so it sits above the keyboard (`PageReplyBox`, tag
  `page-box-<item>`; `MessagePage.slots`: exactly one box on the page, a tap where it is open only focuses it, and while it is open the bottom box is hidden, back after it closes); back or a tap outside closes an empty box, words stay as the draft. A ⤢ button (26 dp circle,
  top end corner, tag `page-expand-<item>`) on each picture that has replies opens that picture's thread page (the
  old `ThreadPage`: the picture, the replies with times, read faces, the box answering the picture); back goes to the
  message page, then the chat.
- **Replying in place** (`ChatRows.boxPlace` → `ReplyBoxPlace`, `DoubleTapRule`): the logic of where a reply written
  now lands is shared: under the message or picture when it joins the thread's latest run (`Replies.joinsLatest`), else
  at the chat's end as the start of a later part. Swipe-to-reply and a double tap (edit on my own words and sound on a
  video stay; everywhere else a reply, and a double tap on a thread's tray, part or reply) no longer open the sheet: a
  writing box stands IN THE CHAT'S LIST where the reply will land (`ChatRows.boxPlace`; the list item "reply-box",
  tags `chat-box-<item>`, `chat-box-send-<item>`): under the message or picture when it joins the latest run, else
  at the chat's end; focused, keyboard up, the list gliding to it. A message with no thread shows only the box
  there; back or a tap outside closes it (words stay as the draft). A single tap on a thread still opens the message
  page. On Send, the box itself becomes the reply (its words stay in place, dashed while it goes, until the reply lands in
  its tray; no clearing flash); both boxes (chat and page) send the live draft as they are written (`actions.draft`,
  the reply's `reply_to`). The selection bar has "Open" (a message with replies: its page) and "Open thread" (one
  picture with replies: its thread page). The fold line's dashes are in the thread's colour with light words.
  The box is a chip of its own inside its thread's tray, in the thread's frame, with room above it (`ChatRowsInput.box` →
  `ChatRow.LiveDraft.box`, the same place a live draft in a thread takes): after the last reply of the tray under the message
  or picture when the reply joins the latest run, in an empty tray when there is no thread yet, and at the chat's end inside
  the later part it will be (its slim head and the picture or message over it as the part will have them). The chat draws it
  (`LocalReplyBox`); its key stays through Send (`ChatRows.rowOfDraft`).
  Where the original is folded, its replies stay in the tray under the dashed line (a segment thread with the picture
  collapsed), and the latest part shows only its own run, as always. A long press on one picture of several selects the message and "Open thread" opens that picture's thread.
  **Opening, closing and Send** (2026-12-02, hen's own words; ease in-out, 300 ms). The box is one state machine in sharedLogic
  (`ReplyBox`: closed → opening → open → cancelling, or sending; one box for the chat and the message page, an ask for another
  thread while one is open sends that one back first), and each move is ONE eased progress that every part reads
  (`ReplyBoxMotion`), so the parts move in the same frame; the screen only draws (`ReplyBoxUi`). A double tap on a thread is two
  moves. One: the box's seat in the tray grows from nothing, so the tray's border grows down (`BoxSeat`; a tray of only the box,
  or the later part the box starts at the chat's end, grows as a whole, the part rising from the bottom edge), while the MAIN
  writing box itself travels from the composer to that seat (one box drawn over the chat, `ReplyBoxFlight`) and the composer
  gives up its room at the bottom by the same progress (`composerSeat`), so the chat above stays where it is. The keyboard
  comes first (hen, 15:26): once its seat is laid out the box, unseen in it, takes the focus and the keyboard rises, and the
  travel starts as the keyboard does (it is waited for up to 700 ms, nothing moving meanwhile; the S25 starts it about 165 ms after the tap), the list keeping the seat above it; the travelling box is the box
  being written in on its way (its outline and Send come as it travels), so it arrives as the box in its seat looks. Each move goes straight to its end, every part
  moving once, one way (hen, 18:33: "minimum movement, no slide down slide up"; the 18:27 recording had the chat going up
  with the keyboard and settling 30 px back as the composer gave up its room, and on going back following the keyboard
  540 px down, then pushed 190 px up by the composer's room): going back lays out its end at once (no keyboard room, the
  composer's room; `ReplyBoxMotion.composerRoom`, `ReplyBoxMotion.keyboardRoom`, `KeyboardRoom.pin`) and the list is drawn
  from where it was (`ReplyBoxMotion.listShift`, as on Send); the chat's opening keeps its START laid out until the box has
  arrived and the list is drawn going up to where the end will have it (below, "The chat's opening"); the progress is how
  far the keyboard has come or gone. Going back starts as the keyboard starts down (an empty box), and if the chat was
  at its end when the box opened it returns there in the same move. The box leaves from and lands on the main box's place at rest, where the main box is
  laid out through both moves (hen, 18:57: "the main textbox should move into the thread, it worked before": laid out at
  its end, the composer stood above the whole keyboard from the first frame and the box no longer travelled from the bottom). Going back starts in the frame the keyboard's move down starts
  (its target nothing), the button row is wholly folded as an opening ends, and as any of these moves ends nothing of
  the chat's eased following of the keyboard goes on after it (`KeyboardRoom.settle`; hen's recording of 18:48: a 26 px
  slide before going back, the bottom dipping 17 px after it, 3 px after a Send). Cancelling (Back, a tap outside, the keyboard going down when empty) is
  the reverse: the keyboard drops and the box loses its focus where it stands (the bubble's own focus transition), then it
  travels back while its seat shrinks and the composer takes its room again. Send is ONE move (hen, 15:44: "one move between the state
  with the keyboard open and the final state with the message in thread and the keyboard off and the main textbox"; the
  15:34 recording had the list coming down after the keyboard, then a jump when the composer stopped answering the thread, then
  the list going up again as the main box came up from below). The end is laid out at once: the reply's chip in the thread
  (hidden while the box turns into it), no keyboard room (`KeyboardRoom.off`), the main box at rest at its place with its
  buttons, answering nothing. One progress takes the screen from where it was to there, and it is the keyboard's own animation (hen, 16:31: "can you get
  the keyboard animation and adjust to it?"): the box stands exactly as it is, its new-line button too, until the keyboard starts
  to go (the system takes about 100 ms; at most 150 ms), then the progress is how far the keyboard has gone, read where each
  part is laid out and drawn (`ReplyBoxUi.drive`), so every part moves in the keyboard's own frames, with its length and its
  curve (the S25's, measured in hen's recording of 16:30: about 160 ms, a slow start, most of the way in the middle 40 ms, a
  soft landing). With no keyboard to follow (down already, another window's) the move eases on its own, 300 ms. On that one
  progress: the list is drawn from where its rows stood to where they stand now (`ReplyBoxMotion.listShift`,
  `ReplyBoxUi.listShift`: the chat's rows by their bottom edge, the message page's by its content's top; worked out as they are
  laid out, from what was just measured (`boxShift`), so the 2–3 layouts the end takes to settle are each drawn in place; hen's
  recording of 16:19 had the chat dropping by a keyboard's height and coming back halfway when it was worked out only as the
  progress changed), the box rides with the list and turns into the chip on top of that move (`ReplyBoxMotion.sendFrame`:
  where it was is carried with the list, and from there it goes to the chip, which moves with the list already; a plain line
  from its old place on the screen to the moving chip trailed the list by up to a quarter of the move, hen 16:35: "it feels
  like the box move slower than the feed"), its new-line button
  fades, and the keyboard uncovers the main box, which never moves. The chip's words are laid out apart from the box's own row (the time's room taken out of the box's width broke words that fill the box in two at the first frame, hen's recording of 16:54), as the chip lays them out
  from the start, the chip's width for them and its time's room beside them, and the time fades in in the same move, so
  nothing reflows when the chip takes over (`ReplyBoxUi.chipTime`); the words get exactly the width the chip itself gives
  them (`ReplyBoxUi.chipWordsWidth`, a pixel of slack): worked out from the chip's width less its time, they came out a
  pixel short, and "ma ma ma" broke in two, ran into the time and was cut to "ma ma …" (hen's recording of 16:38). The move
  is over in the frame the keyboard lands (its last pixels count as landed), and from then only the reply itself is drawn. The box turns into the chip as the chip looks in that very
  frame (`ReplyBoxUi.chipLook`): my words on their way (a faint fill, a thin line) or, once the server took the reply, my reply's look (`ReplyBoxUi.chipFill`: an outline until every phone has it, else solid),
  the chip's own eased change as it lands. The words go to the server at once (hen, 16:33: "update the status from server while
  the animation"): a reply that lands during the move is part of the move; one that lands after it changes the chip itself, as
  before (in the 16:30 recording it landed about 60 ms after the move and the chip went solid as a step of its own). Words written the other way from the screen (English in
  Hebrew) start on the field's far side, where the field had them, and travel to the chip's place in the same move (they
  jumped across the box at the tap in hen's recording of 16:30). The box is closed after a Send. Once sent, the box is never drawn beside its words again (the rows get no box while it is
  sending): it used to come back under its own chip for a few frames when the reply landed, which pushed the travelling box
  down by a chip's height (hen's recording of 15:03). The same reply shows in two places (the message's own tray and its later
  part): the box turns only into the chip that stands where it stood (`LocalBoxHome`). The box in a thread has no shadow
  (hen: "when textbox inside thread remove the shadow"); the travelling box loses it on the way in and has it again on the way
  home (`ComposeBubble.lift`). The box, the words it sent and the reply are one chip under one
  key (`ReplyBox.key`, new at every opening; `SentBox`, then `ChatRows.chipKey`), so the reply lands exactly where the box was.
  The travelling box is placed from the layout as it is in that very frame (the composer's bubble, the box's bubble in its seat,
  the chip: never a rectangle kept from an earlier frame), by its left and top in the screen's own pixels, so it follows the
  list as the keyboard moves it and nothing flips in Hebrew. The message page does the same with its bottom box. A tap on the
  thread (tray, part, reply) while its box is open only focuses the box (`ReplyBox.asks`). The list goes to the box in the opening's own move: the box's row comes to stand on
  the chat's end on a straight line by the one progress (each frame the list is scrolled by how far the row is from its
  place on that line as just laid out, so what the row gains meanwhile is taken up), and then scrolls freely. A box whose
  row is out of view (a reply to a message up in the chat lands at the chat's end; hen, 20:07: "when I'm trying to comment
  on a message up in the feed it doesn't scroll to bottom and I can't see the textbox") is glided to first, and the
  opening starts once its row is on the screen, taking the glide over from where it is: with the list's own glide gone
  into the opening's move, such a box was never laid out and was given up after 45 frames.
  **The chat's opening, from its start to its end** (2026-12-02, hen's recording of 19:05, frame by frame with the
  `SendMove` log; hen: "think from the start and end states of each move"). What was wrong, and why: (1) at the tap the main
  box jumped 182 px up over the thread, and going back the box flew to that same wrong place and jumped 182 px home in the last
  frame (its home was a rectangle kept apart from the layout); (2) 57 ms after the tap the whole chat stepped 14 px up, and
  66 ms after going back 14 px down, the tray above the picture creeping after it for 150 ms (the box's row brought the
  tray's 5 dp spacing whole the moment it came, and the rows glided to their new places); (3) 140 ms after the tap, before
  the keyboard moved, the end was laid out at once: the list was already as short as it ends, so the rows above it were
  not there to draw (a black band over the chat through the whole move, the thread itself gone for three frames), and the
  button row jumped to above where the keyboard would be and folded there, over the thread; (4) the box overshot its seat
  by 12 px and sank back while the chat was still going up; (5) the + vanished at the tap and popped back at the end, and
  the box's outline changed on a clock of its own (while it stood still as it opened, in one frame as it went back); (6)
  after going back the bottom lost 3 px for three frames and came back (the keyboard's last 2% folded the button row).
  Now: the START stays laid out through the move (`ReplyBoxMotion.opensHeld`: the list at its full height, the main box's
  seat and the button row at rest, the keyboard coming over them), and nothing at all moves until the keyboard does. Then
  ONE progress, the keyboard's own (`ReplyBoxMotion.openProgress`), read by every part where it is laid out and drawn: the
  rows are drawn going up by `ReplyBoxMotion.openRise` (the keyboard's room less the main box's seat and the button row:
  351 px on the S25), the box's seat grows and the tray's border with it, the room over the box's chip grows with the seat
  (`ChipGap`: each chip's own room, no longer the tray's spacing), the faces' line folds, the + fades
  (`ReplyBoxMotion.composerSide`), the travelling box turns from the resting dashed bubble into the box being written in
  (`ComposeBubble.openBy`) and travels. In the frame the move ends the end is laid out (the keyboard's whole room, no
  composer room, the button row folded) exactly where the rows were drawn, and the frame or two that layout takes to settle
  are drawn in place (`ReplyBoxUi.arrived`, `openSettled`). Where the move goes is fixed as it starts (`ReplyBoxUi.keepRise`);
  a keyboard that comes only after the box set off without it is followed as it comes. A keyboard already up (the main box
  was written in) keeps its room and the move eases on its own. The message page's box still lays its end out at once,
  as before (not reworked here).
  **Every row together** (hen, 19:23: "make sure all feed move together, without gaps and lag behind movements of the
  upper items"): while a box is out, and for half a second after it closed, no row glides to its place (the list's
  `morphing`: `animateItem` has no placement animation), so the rows above the thread move in the very frame the thread's
  seat grows or shrinks, by the same pixels; and the list is never shorter than what is drawn of it, so no row is missing.
  **Straight lines** (hen, 19:24: "all objects should move only in straight line, not jumping or curve movements"): the
  travelling box goes from where it leaves to where it lands on one straight line, every edge by the one progress
  (`ReplyBoxMotion.straight`). Where it lands is fixed through the move: as it opens, where the box in its seat WILL stand
  (as laid out now, less what is left of the rows' rise, the seat's growing, the faces' fold and the list's glide,
  `ReplyBoxMotion.ahead`, `ReplyBoxUi.ahead`); going back, the main box at rest, from where the box stood as it started
  back; on Send, where its reply's chip will stand. Going to where the seat or the chip was in each frame, itself on its
  way, bent the path (and x and y went by different curves where the two are not under one another, as in English). The
  rows themselves only go up or down, by the same progress. A move ended with the keyboard's last pixels still going gives
  them no room and folds nothing (`KeyboardRoom.landed`). The frame log (`SendMove`: `fly`, `open`, `open end`,
  `open settled`) has the box's place, the progress and the rows' edge per frame.
  **The chat follows the keyboard gently in the box's moves** (hen, 15:26: the keyboard's own speed is the system's, the
  screen's isn't): while a box is out (opening, open, cancelling; Send has its one move above) a keyboard move is followed through an eased move of the chat's
  own, 350 ms (`KeyboardRoom`, the column's `keyboardRoom` in place of `imePadding`, and the button row folding by the same),
  never lower than the keyboard itself: as it drops the chat comes down after it, slower, the chat's own background in the room
  it leaves for a moment; as it rises the chat is never under it. Elsewhere (the main box, the floating chat) it is frame by
  frame as before. A keyboard inset that jumps with no move of its own (opened a second time, the S25's keyboard
  stopped 114 px short and gave its last strip in one frame, hen's recording of 17:50) is followed by a short eased move,
  220 ms, everywhere. The button row folds by the keyboard's full height as last seen, so it doesn't vanish for the frames
  the chat still follows the keyboard eased after its own move is over (a reply box going back, 17:50).
  The floating bottom's height (it changes every frame while the box or the keyboard moves) is read where things are measured
  (`roomBelow`, `LiveRoom`: the list's bottom padding, the pills over it, the pages), not while the screen is composed, so a
  move lays the chat out again without composing the whole screen each frame.
  **A box's reply says what it answers** (`Messaging.sendReply`, `ConversationActions.sendReply`): the thread goes with the send
  itself. Before, Send relied on what the composer answered when the send ran on the work thread, and the box, which closes on
  Send, had cleared that first: the reply went out as a plain message (shown in the thread for a moment only as the sent words).
The page's sent chips are `MessagePage.Run.pending`. The page rises
  over the chat opaque, in one move, with no crossfade. The read face of my replies in one thread's tray doesn't walk from chip to chip when a new reply lands: it grows in at its new place in the same move (`MarkHomes.together`). **Not yet:** iOS's screens.
- **No banner, one look** (2026-12-02, hen: "the banner is useless"): the bar over the writing bubble that said what it answers
  (thumbnail, ×) is gone; a reply is written in a box in the chat or on the message page, which is the main writing bubble
  itself (`ComposeBubble`: dashed outline, fill, placeholder, the new-line button once it is written in, Enter sends), and while it is in the chat
  the main writing box is hidden. On the message page the caption is in its own bubble, and ⤢ has a 16 dp icon.
- **New replies out of view.** A calm pill over the bottom: "↑ Dana replied" / "↑ תשובה מדנה", or "↑ 3 new replies";
  a tap glides to the oldest one's message and opens its sheet. Replies go from the pill once their message is in view.
- **Elsewhere.** A reply whose message isn't in the chat (not loaded yet, or from before an install) shows in the flow as
  a plain message. On the wire it is a text with `reply_to` (Content 36: the message's id and the picture's); older apps
  show it as a plain message. Notifications and the chat list show it as any text.
- Not yet: pictures, a push or a voice message as a reply; landing on the oldest unread reply when the chat opens; "↩" in
  the chat list's line; flashing the reply the pill leads to.

## What builds the chat again (2026-11-29, hen: "I think it's architecture")

Nothing about how the chat looks or behaves; only what work a change costs.

- **Its own slice of the state** (`ChatSlice`, `ChatSlicer` in sharedLogic; `ChatRoute` in `ui/home/ChatRoute.kt`). The
  chat reads its chat's part of the messaging state and nothing else: its messages (the state's own list), its contact
  or group, who types, writes live, views and waits in it, its people's presence and whether they can hear, the live
  edits of its messages, the talk that concerns it, its call, and its own settings. A change anywhere else (another
  contact's presence, another chat's message or draft, a setting of another chat) leaves the slice the same instance,
  and the chat does nothing. Home held the whole state and built the open chat again at every change.
- **A clip playing.** How far a clip has played is not in the slice: a clip's own row reads it as it draws
  (`BubbleCalls.playing`), so each step builds that one row.
- **The same things handed down.** The chat's actions and its live side (`ConversationActions`, `ChatLive`) are made
  once per chat, their calls reaching home as it is when they are made (`ChatHost`); they are made again only when
  what they carry changed (what the writing bubble answers, pictures waiting in it, a call in the chat, the Keep
  switches). A thread's line and a jump to a part of a thread are made once per chat too. So a row whose message,
  marks and place didn't change is skipped when the list is built again.
- Who has the chat in view and who waits live are each until a time: looked at again when the nearest one is up.
- **The rows, worked out whole** (`ChatRows`, `ChatRow` in sharedLogic). One pure
  step, `ChatRows.build(input, words, previous)`, makes the chat's rows, newest first: day dividers, messages (with
  their sender's name in a group only on the first of a run, how far mine got, the faces of their gap and their
  threads), pairs of videos, runs of push-to-talk, the later parts of threads, live drafts and the message a draft
  became. Replies, how far each got, the faces, pairs, runs and names are found over the whole chat, and only then the
  rows of the newest messages shown are made: a row is the same however much history is shown, showing more only adds
  rows above, and a reply whose message is above what is shown is never a plain message in the flow. Keys stay: a run
  of pushes keeps its first burst's (`trace@…`) as it gets more, a draft's row is its message's. A row equal to the one
  there was is that very one, so a receipt changes the rows it touches and no other. `ChatWords` is what only the
  phone knows (where a day starts, a day's and a time's words).
- **The list draws the rows** (`ChatRowsController` in sharedLogic, one per open chat; the app's chat, the floating
  chat and the Talk tab's alike). The screen tells it what the chat is now (its messages, members, who shows no face,
  what is taken as read while they watch, the Keep switches, who talks, their live drafts) and it works the rows out
  on a background thread, only the latest when several changes came meanwhile, and hands them out whole
  (`StateFlow<ChatRows>`); the first rows are made at once, so a chat never opens empty. The list is
  `items(count, key, contentType)` over those rows, and each row only draws what it is given: the screen no longer
  sorts the chat, finds its threads, pairs, runs, names, reaches or faces, or keeps its own window. A jump, the
  new-reply pill and the day under the header find a row by its key in the rows' index; the pictures loaded ahead
  (`PrefetchPictures`) are the rows' own; an open push-to-talk run is remembered by its row's key (`trace@` its first
  burst), which stays as bursts join it. What the list and its effects read as "the chat" is the chat the rows were
  made from (`ChatRows.messages`), so a new message, its row, its scroll and Send's flight are of the same moment.
- **Big rows are split** (`ChatRow.MediaTop`, `MediaItem`, `MediaTray`, `MediaBottom`, `PieceTray`). A picture
  message is a row for its top half bubble, a row for each picture, video or file (one for pictures taken close together), the replies under a picture six
  to a row (`ChatRows.TRAY_CHUNK`), and a row for its bottom half bubble (the caption, the time, the whole message's
  replies in its foot; its key is the message's id). A thread's later part with more than six replies is its head with
  the first six, then rows of six. So a message of many pictures and replies is never made and measured whole, and a
  reply changes one row. The rows of one message go on from one another with no room between: the 6 dp between two
  rows is each row's own, over it (`ChatRow.spaceAbove`), not the list's. What is the whole message's goes by its
  rows' `group`: a swipe to reply pulls all its rows, a long press selects them all, Send's slot is all of them
  together, a jump lights every row of the part it lands on (the ring's top on its first row, its bottom on its last),
  and a reply's pill counts its message as seen when any of its rows is in view. A jump up from a picture's thread
  lands on that picture's row. The message whole, of the same parts (`MediaMessage`), is what a thread's page shows.
- **What is on screen stays where it is.** The list holds its place by the key of its first row in view (the lowest:
  it is upside down), and a row's key is its own for as long as it is in the chat. Older history joins above the rows
  there were; a reply to a message far up comes down as a row of its own under what is in view, or changes the one row
  of the tray it joins; a receipt changes what rows show and no key. As new messages come the controller shows as many
  more, so the oldest row shown stays and no row leaves at the far end. Only where the first row in view is itself gone
  (two videos just became a pair, a thread's part now starts with another reply) the next row in view that is still
  there is put back where it was, in the same frame. At the chat's end its own rules stand: a new message or their
  draft scrolls into view there, and my own always does.
  The thread's page still finds its own faces as before. The day under the header now also shows while a thread's
  later part is the topmost row.

## Options button, Send quietly and Send urgent (2026-12-01, hen: "use recommendations"; 2026-12-02: Fable's menu)

Placement (2026-12-04, hen, from the approved mock `hide-talk-button/hide-talk-button-mock.png` in the project's files:
"the textbox should be most right, its should hint a bubble, near it from left the plus button. same row on left the
menu"; "the menu should be always on the same row"; "in right to left it should be reversed"): the writing line holds
everything but Push. The **options button** (48 dp, test tag `chat-options`) is at the line's start, **+** (attach,
`chat-attach`) right beside the writing bubble, and the bubble at my side, the end. (Since 2026-12-21 the bubble is a
wide pill that reaches the options button, with + inside it at its start; the options button didn't move.) In Hebrew the line is the other way
round (the bubble at the left, + right of it, the options button at the right). The bubble itself is as it was (a
tail on it was tried and removed the same day, hen: "remove the bubble artifact, the text box should be like before"). The options button stays there whether Push shows or not, and with the keyboard up. The row under the
line has only **Push**, in the middle of the screen; Hang up stays right of Push in calls, and Silence is left of it
(since 2026-12-23; before, only in the drawer). +'s tray has the camera, photos, files and my faces (what my face's
button did: the faces tray above). Where there is no + (the floating chat) my face's button stands in its place. The
options button is the chat's own, on the Talk screen too since 2026-12-23, not in the floating chat. (2026-12-01 to
12-04 the options button was at the far left of Push's row and + at the start of the writing line.)

**The drawer** (2026-12-02, hen: "a bottom drawer, not a card"): a tap opens a sheet that slides up from the screen's bottom
edge, full width, with a drag handle (`chat-options-card` on its content); a swipe down or a tap on the dimmed chat above
closes it (**no long press anywhere**). It is one slide up, scrolls when its content is taller than the screen, and stays
above the navigation bar. Its words are the chat's language and direction (Hebrew right to left); "Dana" below is the
contact's name, or the group's. While my location goes out live here, its first row is that, with Stop, and the button
wears a teal pin at its bottom start (`location-strip`, `chat-options-location`; [location.md](location.md), 2026-12-31). Fable's menu (2026-12-02, hen approved it) has two halves named by who sends, a divider
between them.

**Compact** (2026-12-17, hen: "we need to rethink about the menu and make some of the features more compact"; Fable's
mock `quick-menu-compact/` in the project's files, hen chose "A, the same menu, tightened"): nothing is removed and
nothing changes place or meaning (`ChatOptions`' rules are as they were); only the layout tightens, so the drawer
normally fits without scrolling (about six rows with nothing chosen, instead of thirteen). A length is **one folded
pill** with what is chosen and a ▾ (`chat-options-len`, `chat-options-silence-len`); a tap opens the choices in place of
that line (the pills and tags below), and choosing one folds it again. Sentences shrink to a few words, the pill's own
words carrying the old "Quiet until 00:47" lines (TalkBack still says the whole line). The switches are **one line of
small buttons each**. Pills may look smaller than 48 dp but every one has a 48 dp tall touch target, and rows are at
least 48 dp. Teal is on or live, amber is the silence, red is urgent, as before.

**When I send to Dana** (כשאני שולח ל…, the feminine form for a woman user; a small teal **Me** chip, אני, before it):
- A three-way segment **Normal / Whisper / Quiet** (רגיל / בלחש / בשקט; `chat-options-tone-normal/-whisper/-quiet`; Whisper
  with the small **speaker with one wave** and Quiet with the **moon**, each filled teal when chosen, Normal neutral;
  Whisper since 2026-12-16, see "Whisper" below) and beside it, apart, a red-outlined **Urgent** button, the bell alone since Private is beside it (דחוף;
  `chat-options-tone-urgent`, filled red while on). It is one choice (`ChatTones.set`: Whisper, Quiet and Urgent exclude
  each other); tapping the chosen one again goes back to Normal.
- Under it, while Quiet, Whisper or Urgent is chosen, one line: its length as one folded pill (`chat-options-len`; the
  moon for Quiet, the bell for Urgent) saying **Until I turn it off**, **Next message** or until when (**Until 00:47**,
  עד 00:47; **Until 7:00**), opening and closing in one move. Tapped, it opens the durations in its place
  (`chat-options-len-off/-next/-hour/-8h/-7`; the pills wrap onto a second line where the drawer is too narrow,
  `FlowRow`, never cut): **Quiet**: **Until I turn it off** (עד שאכבה; first, and its start, 2026-12-02, hen), Next
  message, 1 hour, 8 hours (8 שעות). 8 hours is timed like the hour: it ends by itself and shows its end time.
  **Urgent**: only **Next message** (its start) and 1 hour, never until turned off (`ChatTones.lengths`; `setLength`
  refuses it), and its one line stays, **Will ring at Dana even in Do Not Disturb** (יצלצל אצל Dana גם ב״נא לא להפריע״).
  **Whisper**: its level pill first (below), then **Until I turn it off** (its start), Next message, 1 hour and **Until
  7:00** (עד 7:00; `chat-options-len-7`: ends at the next 7:00 on this phone's clock, `ChatTones.nextSeven`, tomorrow's
  after 7:00, the same night's after midnight). Until 2026-12-17 the durations were always open with a sentence under
  them ("Quiet until 00:47", "Whisper until 07:00. Texts ring as usual; only your voice is softer."); TalkBack still
  says those sentences on the pill and on Whisper's line.
- **Whether Dana allows urgent**: Dana's phone tells mine, inside the encrypted About (`urgentOk`, docs/design.md), whether
  it lets my urgent pushes through its Do Not Disturb (Dana's page, "urgent through Do Not Disturb"); it is told again
  whenever Dana changes that. Where Dana's phone said no, Urgent is greyed and does nothing, with the line **Dana hasn't
  allowed urgent** (Dana לא אישר / לא אישרה דחוף, by Dana's gender; neutral "אין אישור מ… לדחוף"). Not said yet (an
  older app) and groups: allowed (`ChatSilences.urgentAllowed`, `TalkSettings.urgentFrom`).
- **Arrives without sound** (2026-12-16, hen: "i want some indication that my additional message will sent silent";
  Fable's mocks in project files silent-repeat/, hen chose C): a chat beeps once and then comes silently until its
  reader replies or it has been quiet a minute (`ChatBeeps`, notifications.md; five minutes, and my reply didn't end it,
  until 2026-12-18). While what I send now would arrive silently and Normal is
  chosen (Quiet, Whisper and Urgent show their own signs), the options button carries a small **crossed bell** on its
  corner (`chat-options-busy`), and the drawer, under the segment, one muted line: **No sound until 14:36** (בלי צליל
  עד 14:36; `chat-options-busy-note`; TalkBack says the whole "Messages arrive without sound until 14:36: this chat was
  active in the last minute.", the note's words until 2026-12-17; the time is the newest message's, anyone's but
  pushes and their words, plus a minute, `ChatBeeps.quietUntil`, as this phone sees the chat; none in a one-to-one
  chat whose newest is theirs, since my answer beeps there) with the
  pill **Sound next** on the same line (הבאה עם צליל; TalkBack: "Sound for the next message"; `chat-options-sound-next`).
  On, it fills teal, the line says **Next message with sound**, the button's corner shows a bell on teal (`chat-options-busy-sound`), and the next text, face or
  pictures I send carry `sound` inside the encryption (`TextContent.sound`), which makes them beep on their phone
  (`MessagingState.soundNext`, `Messaging.setSoundNext`; used up by that send, this phone only). The note and the badge
  go by themselves when the minute passes. Android only for now.
- **Tell me when** (תודיעו לי כש־; 2026-12-17, see "Tell me when" below): one line, the label and two pills, **It
  arrives** (ההודעה מגיעה; `chat-options-tell-arrives`) and **Dana reads** (Dana קוראת / קורא by Dana's gender, neutral
  ההודעה נקראת אצל Dana; a group: **Someone reads**; `chat-options-tell-reads`), each filled teal while its ask is on; a tap on a
  lit one cancels it.

**When Dana sends to me** (since 2026-12-17 one line: Dana's small face and the label **Silence**, השתקה, which TalkBack
reads as "When Dana sends to me", כש… שולח / שולחת לי by Dana's gender, neutral "כשמגיע לי מ…"; then the two pills):
- Two amber pills (tiles until 2026-12-17; TalkBack still says what each does), either or both on, tinted amber and outlined while on: **Voice** (the crossed speaker; their pushes are saved to listen later: the chat's
  voice mute, `Talk.dismiss`, which tells them as any mute does, and their texts come silently while it lasts
  (2026-12-10, hen; notifications.md); `chat-options-silence-voice`) and **Messages** (the chat
  bubble; their notifications come without sound: the quiet notification path, notifications.md;
  `chat-options-silence-messages`).
- One duration for both, while either is on, on one more line as one folded amber pill (`chat-options-silence-len`:
  **Until I turn it off**, or until when, **Until 00:52**; TalkBack "Silenced until 00:52"), which opens in its place
  **Until I turn it off** (first, and its start, 2026-12-02, hen), 5 min,
  1 hour, 8 hours (`chat-options-silence-len-off/-5min/-hour/-8h`; a length an older app kept keeps its meaning). Turning on the second tile starts the time again for both; a new duration
  starts it again for the tiles that are on; one turned off leaves the other's time; both off ends it (`ChatSilences.change`,
  `Messaging.setSilence`). Until I turn it off is a year here; the talker's phone keeps what it is told to an hour
  (`MuteLength.heard`).
- Beside it the pill **Dana sees it** (Dana רואה; `chat-options-tell`; the switch **Dana will see I silenced** until
  2026-12-17, which TalkBack still says): the chat's own Tell them when I mute them (`tellMutedFor`), filled teal while
  on; set back to what Settings says, the chat's own choice is removed and it follows Settings again.
- Under them the short muted line **Urgent from Dana will still be heard** (דחוף מ… עדיין יישמע): an urgent push still
  plays, an urgent text still sounds.

A divider, then the switches in two groups (2026-12-06, hen: the settings reorganization, instead of
four dividers), named as the contact's page names its first two groups, so a switch is found in the same place in both.
Since 2026-12-17 each group is **one line** (the mock's "A"):

- **Dana sees** (Dana רואה; it was the heading What Dana sees): small icon-only buttons, filled teal when on: the
  pencil for **Live typing**, the eye for **That I've read**, the speech bubble for **My pushes as text**, and in
  one-to-one chats the house for **When I'm home** and the car for **When I'm driving** (the mock had four; My pushes
  as text was in the drawer too, so it is the fifth). Each keeps its tag and has its full name as its description
  (TalkBack, `tap text:`); on a tap a muted line under the row says it for 2.5 seconds, "Live typing · on" /
  "הקלדה חיה · פועל" (`chat-options-sees-said`), so a wordless icon is never a mystery.
- **This phone** (בטלפון הזה; it was the heading On this phone): two pills, **Talk button** (כפתור דיבור; Show talk
  button, `chat-options-show-push`) and **Floating** (צפה; Floating chat, `chat-options-floating`), each filled teal
  while on here. Floating shows what this chat does now (its messages open the floating chat or not); a tap flips that
  by the same rule as before (`ChatOption.FLOATING_OWN`): to the opposite of Settings, the chat's own choice is kept;
  back to what Settings says, it goes and the chat follows Settings again. TalkBack says which it is ("As in Settings ·
  On", "Off here") and what it does. (Until 2026-12-17 it was two choices in one pill, `chat-options-floating-settings`
  and `chat-options-floating-own`.)

What each switch does:

- **Live typing**: this chat's own switch, falling back to Settings › Privacy (`liveTypingFor`, `chat-options-live-typing`).
- **That I've read** (was Show I've read; on, or Settings › Privacy's Show I've read in new chats for a chat without its own; `chat-options-show-read`): off, my read receipts to this chat aren't sent (it is still read here).
- **Show talk button** (on; `chat-options-show-push`, `TalkSettings.hidePush`, this phone only; 2026-12-04, hen: "hide the push
  button from chat so i don't send my mistake audio"): off, this chat has no Push and no row under the writing line; the
  chat takes that room, and the writing line (options button, +, the box) stays where it was. The row comes back while
  something here needs it: my push going out (hands-free, started from Talk mode), a voice message recording, a Hang up.
  Talk mode, the floating bar and the floating chat keep their Push.
- **Floating chat** (צ׳אט צף; `TalkSettings.quickReplyFor`, this phone only; 2026-12-04, hen: "the first option is the
  global setting, the second option is the inverse option"; mock `floating-chat-per-chat/` in project files): one line under On this phone since 2026-12-06 (the mock; a row between
  two dividers with what it does under its title before; TalkBack still says it: "Messages open a floating window over other
  apps" or "Messages come as notifications only"), its name and at the end two choices in one pill like Normal / Quiet, the chosen one filled grey: **As in Settings · On/Off** (the
  default, Settings › Notifications and sounds › Floating chat) and the opposite for this chat only, **Off here** or **On here** (`ChatOption.FLOATING_OWN`); since 2026-12-17 the one **Floating** pill under This phone (above). Off: its
  messages come as normal notifications, never the floating chat (`QuickReplyWindow.arrive` reads
  `quickReplyIn(chat)`); pushes and the floating bar are not affected. A chat's own choice stays when Settings is
  flipped; once it is the same as Settings it reads as "As in Settings".
- **When I'm home** and **When I'm driving** (one-to-one chats; 2026-12-05, hen: "it could be disabled from quick menu in
  chat"), under What Dana sees with the house and the car (`chat-options-share-home`, `chat-options-share-driving`): the
  same switches as the contact's page (contacts.md, "Home and driving"; `ChatOption.SHARE_HOME`, `SHARE_DRIVING`).
- **My pushes as text** (`chat-options-push-words`): the chat's own switch of Settings › Talk › Send my pushes as text.
- **More about Dana ›** (עוד על …; `chat-options-more`): the contact's or group's page, with mute, colour, direction and
  search; it stays last.

Rows are at least 48 dp tall; each control says its words to TalkBack and has them as its description, so
`tools/emu.sh tap text:...` finds it in the sheet. The iPhone has no options drawer yet.

### Whisper (2026-12-16, hen: "choose how softly my push plays on the other phone before sending", late at night; the approved mock `send-volume/`, "A")

Whisper (בלחש) sits between Normal and Quiet: it plays, but softly. It needs no permission from Dana, since it can only
make me quieter than her phone already is. While it is chosen, under the segment:

- Its level as one folded pill, **🔉 20% ▾** (`chat-options-whisper-level`; since 2026-12-17, the compact drawer), which
  opens three chips **10% / 20% / 30%** in its place (`chat-options-whisper-10/-20/-30`; 20% by default, remembered per
  chat whether Whisper is on or not, `TalkSettings.whisperLevels`; TalkBack: "20% of Dana's phone"), and beside the
  length pill a short teal line (`chat-options-whisper-line`): with her volume known (the header's "🔈 40%",
  `VolumeContent`) **Dana hears you at 20%** (the lower of the two, `Whisper.heardAt`; Dana שומעת / שומע אותך ב־20% by
  Dana's gender, neutral "אצל Dana שומעים אותך ב־20%"), otherwise **Dana hears you at up to 20%**; in a group **Everyone
  hears you at up to 20%**. TalkBack adds "Texts ring as usual; only your voice is softer." (Until 2026-12-17: "How
  loud on Dana's phone" over the chips, and "Dana's phone is at 40% now. She will hear you at 20%.")
- Its durations (above).

**Only my voice**: pushes (live and their clips) and voice messages go with it; texts, faces, pictures and files go out as
Normal, with no stamp, and don't use up "Next message" (`ChatTones.forText`); the next push or voice message does. The
level travels end to end in the voice's clip start (`ClipContent.whisper`, docs/design.md); nothing is kept on the server.

**My signs**: the options button shows the teal speaker with one wave (as the moon for Quiet; `OptionChipKind.WHISPER`),
Push carries the same small badge (`chat-badge-whisper`; Send has none: texts go as Normal), my voice bubble shows **🔉**
before its time, on both phones (`ChatTones.stampOf`, `Clip.whisper`), and the header's volume reads what I will be heard
at, in teal with the speaker with one wave (`header-volume-whisper`): the lower of her volume and my level, my level alone
when hers isn't known.

**On Dana's phone** my voice plays softer inside her app; her phone's volume is never touched. The gain is
`min(1, level / share)` (`Whisper.gain`), where share is the share of its most the volume talk plays on is at now
(`TalkVolume.playingShare`; not known: taken as full), so I am heard at my level of her phone's full loudness and never
louder than her phone already is. It is put on the live room's voice (LiveKit's per-talker volume,
`TalkTransport.soften`) and on the clip and voice message players (`Playback.soften`, the AudioTrack's own volume, without
Boost voice); the Talk volume and Urgent pushes at full volume raise nothing for a whisper, and a Talk volume raised before
its clip start said whisper is put back (`TalkLoudness.soften`). Her pill for me says **Hen · whisper** with the speaker
with one wave (`live-pill-whisper`). Do Not Disturb, silent and a muted chat save it as today. In the room, a push's first
moments may come before its clip start says it is a whisper; the room keeps a talker turned down until a clip start of
theirs says otherwise, so a night of whispers isn't loud at each push's start. In a group every member hears me at up to my
level of their own phone.

**Heard**: Dana's phone tells the volume it played at after the gain, and that it was a whisper (`TalkHeardContent.whisper`):
the label under my push reads **✓ Heard as a whisper at 20%** ("✓ Heard as a whisper" without a percent;
`heardLine`). An older app ignores the field and plays it normally, and the label stays "✓ Heard at 40%".

Not built (the mock's other parts): the night nudge, the header's tap card (B), the slide target beside Push (C); Dana's
pill over other apps (the floating row) and a group's member pills don't say "whisper" yet. The iPhone has no options
drawer yet; its shared rules (`Whisper`, `ChatTones`) and the wire are ready. Its Swift side doesn't turn a voice down yet,
so an iPhone listener plays a whisper as an ordinary push and tells it so, as an older app does (`Talk.playsWhispers`,
on for Android only); its bubble still shows 🔉.

### Private messages (2026-12-22, hen: "a private message is hidden in chat and will be visible only after fingerprint or pin", "in menu, like silent and urgent"; Fable's mock B, mocks/private-message/)

**Private** (פרטי; `chat-options-private`, a crossed eye) sits at the end of the row of Normal / Whisper / Quiet and Urgent, and is
a switch of its own: whatever the tone, what I send can be private too. Urgent became its bell alone to make room. While on it is
filled in the page's ink (never teal, which is live), with one line under it: how long, as one folded pill
(`chat-options-private-len`: **Next message**, its start, 1 hour, Until I turn it off; `PrivateMessages.lengths`, kept in
`TalkSettings.privates`), and what it covers. The options button carries a small crossed eye on its start corner
(`chat-options-private-on`), and the writing box says it: faint stripes, a whole grey line in place of the dashes, the crossed eye
before its words and "Private message…" as its hint. The floating chat follows the switch too, but doesn't show it.

What goes privately: texts, replies, faces, pictures, videos, files and films. Not pushes, voice messages, a push's words, or calls.
Nothing of it is typed live, and an edit of it isn't shown live either.

**Covered** (`TextMessage.covered`), it is a bubble of one ordinary line whatever is under it: stripes, the crossed eye and "Private
message" (`chat-private-covered`), its time and how far it got. It is covered on my phone too, on every phone it is on. A tap asks
for the phone's own unlock (`askToOpenPrivate`: fingerprint or face, else the PIN, pattern or password; there is no code of Talk's
own), and all of that chat's private messages open together, each with a small crossed eye by its time. They are covered again
(`Messaging.coverPrivate`) when the chat is left, the app goes to the back or the screen turns off, a minute passes with no
touch or writing (`PrivateMessages.OPEN_MS`; looking at a private picture counts), or one of them is tapped. A phone with no
screen lock can't open them, and says so. While any are open the window can't be captured (`NoCaptures`). A long press still
selects a covered one (delete, reply, info), but it can't be edited until it is open.

What the screens get is the covered copy (`PrivateMessages.cover`, `PrivateCovers`), with no words, picture or face in it, so home,
notifications, quotes, the floating chat and a group's rows say only "Private message": the real one stays in the store. Home and
the notifications say so even while the chat is open. **Read** is told only once it is opened; until then the sender sees that it
arrived.

On the wire it is `Content.privately` (field 51), the whole content inside it and only a placeholder outside, so a phone with an
older Talk asks to update it and never shows the words. History given to a linked phone, and a restore, keep it private.
iOS shows it covered; opening it there isn't built yet. It guards against someone looking at the phone; the messages were
already encrypted end to end.

### Tell me when (2026-12-17, hen: "i want to be notified somehow when the recipient read the messages or when the recipient becomes available if it phone was offline ... maybe add the features in the quick menu"; the approved mock `notify-read/` in the project's files, "A + B": A, plus only B's "Tell me" chip)

Two **one-time asks** per chat (`TellWhen`; kept in `TalkSettings.tellArrives` and `tellReads`, `PttSettings`
`tell_arrives` / `tell_reads`, so they outlive a restart). They fire on the delivered and read receipts this phone
gets, and It arrives also on the server's word that my messages were taken (below).

**How it wakes my phone** (2026-12-17, hen: "how come the client know when message arrives or read? the server need
to notify no?"). Receipts wake no one (2026-12-06, hen: "why the phone need to wake up for this?"; `sendReceipt`), so
at first an ask fired only when my phone next connected.

**It arrives: the server tells** (2026-12-17, hen: "why bother danas phone? can't tge server handle this?", choosing
"Server handles It arrives"). The server knows when their phone took what was queued for it, so it watches for me and
their phone is told nothing (`Messaging.sendArrivalWatch`, the server's `watchArrival`; its docs/messaging.md, "Arrival
watches"). My phone sets the watch on the contact or the group when It arrives turns on and covers messages that all
reached the server, and after each message I send while it is on (an ask waiting for my next message sets it then);
turning the ask off, or a delivered receipt firing it first, cancels it. One the server couldn't be reached for is set
or cancelled once connected (`tell_watches_unsent`). The server's rule: some phone of the contact took the newest
message of mine queued for them (any of their phones, as a delivered receipt says); a group: every other member's.
Envelopes that expired or whose phone was revoked never count. Then it queues an `ARRIVED` envelope for this phone
alone with a `message` push, which wakes it at once (`sync` can wait long in Doze), and forgets the watch; told at
once when they took them already. My phone fires the ask on it (`takeArrived`), as a delivered receipt would, unless
a message of mine it covers went after the server looked, or is still on the phone: then the watch is set again
behind it. Whichever comes first, the `ARRIVED` or a delivered receipt, fires it, once. A group is told once, when
the last member's phone took them, not once per member. It works whatever app their phone has.
- **A server from before it** answers `watchArrival` with a GraphQL validation error: nothing is kept to try again,
  and the ask fires on the delivered receipt when my phone next connects (receipts wake no one).
- **Their phone, It arrives (the build before, PR 400)**: my phone used to tell the chat `TellAskContent.arrives`, and
  their phone answered with a delivered receipt sent with PUSH_MESSAGE and push_user = me (`sendTellWake`,
  `answerTellAsk`). This app always sends `arrives` false now; it still answers a `true` from a phone on that build.

**Dana reads: their phone tells.** My phone tells the chat, inside the encrypted message, a `TellAskContent`
(`reads`, the ids of my messages it covers; `arrives` always false; docs/design.md, "Inside an envelope"), queued with
`PushKind.NONE` (no push; their phone takes it when it next connects, behind what I sent before it). It goes when I
turn Dana reads on or off (off: their phone forgets it), after each message I send in a chat where it is on (naming
that one too), and in a group when "Someone reads" has told (the other members forget it); not when an ask turns
itself off after telling. One that couldn't go while offline goes once connected (`tell_asks_unsent`).
- **Their phone, Dana reads**: it keeps, per chat and per asker (a group: each member who asked), the newest of my
  messages the ask names (`PttSettings` `tell_wakes`, `TellWake`, so it outlives a restart). The next read receipt it
  sends that names it, or a later message of mine, goes as usual (waking only the reader's own other phones, `sync`,
  so they take its notification down) and then **a second Send of the same receipt** with PUSH_MESSAGE for me alone;
  then it forgets. A Send has one push kind and one push user, and this keeps both wake-ups as they should be (the
  copy to the reader's other phones and to me is a duplicate, which receipts don't mind). Already read when the ask
  comes: answered at once. With **That I've read** off for the chat nothing is kept and no receipt goes, as ever, so
  the ask reveals nothing. A reader's other phone that sees the read copy forgets the ask too.
- Their user is shown nothing. An ask from a blocked contact, a non-member, or naming ids their phone doesn't hold is
  ignored quietly.
- **An older app on their side** skips the field: Dana reads still fires, but only when my phone next connects, as
  before.
- My phone, woken by that `message` push (the read receipt's, or the server's `ARRIVED`), connects, takes it and tells
  (`Messaging.wakeForPush` holds the connection until the queue is in and a moment more; nothing else is notified for
  a push that brought only a receipt or an `ARRIVED`).

- **It arrives**: fires when my latest message in the chat has reached their phone (the server's `ARRIVED`, or its
  delivered receipt; arrival goes in order, so all mine before it have too). It covers what of mine was waiting when I turned it on; if nothing was
  waiting, the next message I send (`TellWhen.ask`). In a group: once it has reached every other member's phone
  (`ReadMarks.reaches`, the same rule as the filled bubble).
- **Dana reads**: fires when her read receipt covers my latest message. It covers my messages after the last one she
  read or her last message (a reply closes what came before it, so an old unread one isn't counted again). In a group
  ("Someone reads"): on the first member who reads my latest one, and the notification names them.
- It tells once for everything sent up to that moment, then turns itself off (both fired at once: only the reading is
  told). Turned on again, it starts over. A message that failed, a call's line and a deleted message don't count.
- **Whether Dana shows she reads can't be known on my phone**: That I've read off on her phone simply sends no read
  receipt (`Messaging.sendReceipt`), nothing says so. So **Dana reads** is never greyed (the mock's "Dana doesn't
  show when she reads" isn't built); with her That I've read off it waits until I turn it off.
- Where it tells: with the chat open and in view (its screen, or the floating chat), a soft buzz only; otherwise a
  notification in the chat's style with its message sound, which opens the chat (notifications.md, "Dana's phone is
  back"). Android only for now (`MessageNotifier.told`; iOS has no notifier yet).
- While an ask is on, the options button shows it (above, "The button shows the state by its icon").
- **Tell me** (B's chip, `TellWhen.chip`): under my latest message, beside the faces there, when it hasn't reached
  their phone a minute after I sent it (on the server, or still on this phone; not once it failed), a small chip
  **🔔 Tell me** (תודיעו לי; `chat-tell-me`). A tap turns on It arrives for the chat and the chip turns teal, **I'll tell
  you when it arrives** (אודיע כשתגיע; `chat-tell-me-on`), until it arrives; a tap again cancels. Not in the floating
  chat (no options there). Mock B's "tap her circle" card isn't built.

Quiet and Urgent apply to **everything sent from the chat while on** (2026-12-01, hen: faces went loud while Quiet was on): texts, faces, pictures, videos and files, voice messages and pushes, each with the same 🌙/🔔 by its time and the same silent or urgent notification at the receiver (a voice message carries it in its clip, `quiet` or `urgent`). "Next message" is used up by the first of them. The choice is local to this phone, per chat, and ends by itself (its hour or 8 hours pass, or the next message goes out). Nothing of
it is kept on the server; the receiver is told only inside the encrypted message (`tone`, see docs/design.md).

**The button shows the state by its icon** (2026-12-02, hen picked option B, a state pill; then "remove the time from the
menu button, only icon, show in menu the time it will went off"): round with the sliders at Normal, **never a dot** (Live
typing and Show I've read show only inside the drawer). While something is on, the sliders give way to its icon on a tinted
round button (`ChatOptions.chips`), with **no time on it**: the teal **moon** for Quiet, the teal **speaker with one wave**
for Whisper, the red **bell** for Urgent, the
amber **crossed speaker** for their silence. Two at once: my tone's icon and the silence as a small second icon, the button
widening into a short pill in one smooth move. It goes back to the sliders the moment the last thing ends. **Until when is
said in the drawer**, on the folded length pills since 2026-12-17 ("Until 00:47"; under the durations as "Quiet until
00:47", "Urgent until 00:47" and "Silenced until 00:52" before). A **Tell me when** ask shows last: alone, the teal bell
with **when it arrives** or **when read** (כשתגיע / כשתיקרא; `chat-options-pill-tell`, and the eye beside it when both
are on); with something else on, only as the small second icon (the bell, or the eye for reading), so the pill never
grows long (`OptionChipKind.TELL_ARRIVES`, `TELL_READS`, after the tone and the silence). There is **no line in the
header** for any of it any more (the old `chat-tone-line` is gone, in a group's header too). **Send**'s arrow gets a teal
outline and a small moon badge while quiet, and turns red with a bell badge while urgent; Push carries the same badge on its
corner. The bubble shows **🌙** or **🔔** before its time, on both sides (`ChatTones.stamp`).

**Pushes**: Send urgent makes a push urgent (the red bell, as sliding onto it) and Send quietly sends it as a **quiet push**:
no talk wake-up (a message push), `quiet` on its clip start. Its listeners never hear it out loud off that chat's screen: it
is saved as a voice message with a silent notice and Play (the Do Not Disturb path, `HeardStatus.SAVED_QUIET`, "Saved: sent
quietly" for the talker), written out as its words. The same where the chat is open (2026-12-08, hen: "it will be streamed
but not playing at the other end, the other end will transcribe it and be able to play it later"; it played live there
before): a phone in the room keeps it from what the room brings, silenced, as a muted chat's push is kept. A quiet push
heard by someone already in the room may leak its first moments before its clip start says it is quiet, then it is silenced.

The iPhone's conversation has no **+** and no options button yet; the shared rules (`ChatOptions`, `ChatTones`) are ready for it.

## Who's with me? (2026-12-10, hen: "maybe a quick way to set the people near me"; Fable's mock, near-silence/)

The options drawer's first row (after my live location's, while I share it), **Who's with me?**, with two linked rings and who is next to me now ("With Sharon",
or "Nobody next to me"), opens a sheet: the chat's other people as big faces to tick ("seems near" under any the echo
pointed at), **Until**: We leave this Wi-Fi (the default) / 2 hours / I turn it off, and **Done**. Ticked people's
phones don't play my voice and mine doesn't play theirs in our groups (docs/design.md, "Together"). Only a group's
drawer has the row: a one-to-one chat plays as always (2026-12-12, hen). A group header's faces carry the
rings (top left, white on ink; top right is a live location's pin) for them, and its line says "With Sharon". A note over the writing row for six seconds
says when it begins or ends: "Sharon is next to you · Not playing your voice on her phone · Undo" (the echo caught, or
set here), "hen is next to you · hen's voice isn't played here · Play here" (set by the other phone), "Sharon is no
longer with you" (a Wi-Fi left, the time up); an echo from one of several phones: "A phone near you echoed" with
**Who's with me?**. Test tags: `chat-options-together`, `together-sheet`, `together-pick-<user>`,
`together-until-wifi|hours|off`, `together-done`, `together-note`, `together-note-action`, `together-mark`.

## On iOS (2026-11-28; docs/ios.md, "Live talk")

The iPhone's conversation has push-to-talk, voice only, in the foreground:

- **Push** (60 pt, Android's size: the shared `PushRing.SIZE_DP`, which Stop sending in its place reads too; coral, a
  white microphone) sits in the middle of a strip of its own under the line to write, the
  same in Hebrew and English. Hold it to talk, let go to stop; a quick tap is nothing. The gesture is Android's, shared
  (`PushGesture` through `IosPush`; 2026-11-30): slide left onto the side target (72 pt, "Hands-free", or the red bell,
  "Urgent", while someone can't hear now; on it the push turns urgent and Push red with a bell) and let go, and the
  push goes on hands-free until **Stop sending**, a calm grey round button with the crossed microphone in Push's
  place. No slide up to video on iPhone yet. While my voice really goes out (`IosViews.push` says
  live) it turns teal with a teal ring; pressed before the chat's room is ready it is paler with still grey dashes
  round it, no words, nothing turning. Before it is pressed, Push's ring is Android's (`PushRing`): grey dashes the
  whole 60 pt with the button inside them, 50 pt, out of the chat's room, the button growing over them to the whole
  60 pt in it (`PushRing.redShare`), never bigger than Stop sending; only the pressed look goes past it (a little
  bigger under the finger, and the teal ring or the connecting dashes round it). A refused press (the microphone is a call's or another app's, or the room
  can't be reached) gives one short buzz and no words.
- **Read at once**: a message that comes while the conversation is on screen is read then (the chat is opened again
  whenever it has unread messages, as on Android), so they see it read.
- **The microphone permission** is asked on the first press (that press only asks), never when the app starts or a
  chat opens. Refused: the message bar says Talk needs the microphone.
- **Voice pills** come down from under the header in one move and go back up the same way: theirs with their face
  in a teal ring and "Dana is talking" (in their form in Hebrew), mine with a coral ring and "You · 0:03", counted
  from when my voice really started going out (my push's run's start, kept through renewals: `IosViews.pushSince`,
  and the one clock helper, `Elapsed`, as on Android; refactor step 7); while it connects, grey dashes and "You" without a time. Theirs
  first, mine after, centred. Not yet on iOS: the glow with the voice, the video target (slide up), the voice
  message button, the live panel's videos.

