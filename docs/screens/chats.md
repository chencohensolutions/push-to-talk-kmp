# Chats (home)

The app's home once this phone is enrolled (`ui/home/HomeApp.kt`), Signal's layout in Journal's look. It renders
`ConnectionController`'s state and `MessagingController`'s (`MessagingState`: keys, /ws, contacts, pair requests, the
conversations and how many texts of each aren't read). A contact opens their [conversation](conversation.md).

- **Top bar:** the profile circle (the account's first letter in ink, or a person icon before the server says who
  this is), which opens [Settings](settings.md); the tab's title, "Talk", "Chats" or "Calls", in ScreenTitle; and the
  **Offline** pill (orange cloud), only while the server can't be reached (`ServerHealth.OFFLINE`).
- **Cards** at the top (`HomeCard`), only when there is something to do:
  - **"Talk 1.2.0 is available"** with **Update**, when a newer release is out (also on the Talk tab; see
    [design.md](../design.md), "App updates").
  - **Register again** (warning mark), when the server refuses this phone's certificate or the phone has no identity
    (`ServerHealth.REJECTED`): **Register again** opens the [enrollment wizard](enrollment.md).
  - **"<user> wants to pair"**, one per pair request (someone scanned this phone's code): **Review** opens
    [Add contact](add-contact.md) on that request.
  - **"Finishing linking"**, no button, while this phone waits for the identity key from the phone whose Link a
    phone code it enrolled with (`KeysState.Linking`): "Open Talk on your other phone and keep it
    connected: it sends this phone your keys and contacts."
  - When the server has another identity key for this account (`KeysState.OtherIdentity`), two cards:
    **"Link this phone to your other one"**: "On your other phone open Settings, Linked devices, and scan the code
    it shows. …"; **Scan the code** opens the scanner (`linkWithScanned`; a code of another account says "That
    isn't a Link a phone code of this account."). Then **"Another phone of yours holds your keys"** (warning mark):
    **Start over** makes a new identity key (`replaceIdentityKey`); contacts then see a changed safety number.
    Until then this phone uploads no keys.
  - When the keys couldn't be uploaded (`KeysState.Failed`), a muted line says why; it is tried again at the next
    connection.
- **Chats** tab: the contacts (`ContactRow`): the letter in a Raised circle, the name, and one line: Blocked;
  "Safety number changed" in orange; "Waiting for them to confirm"; else the last message ("You: …" for one sent): its words, a call's
  line, "Talk · 0:04" or "Voice message · 0:12", "Message deleted", and for a picture, video or file without words its
  caption, else "Picture", "Video" or "File" (`MessagePreview.of`, both apps; the Talk tab's line too); else Paired. The count of unread texts in an ink pill, and a shield (amber) only for a contact whose safety number is not verified; a tap on it opens the safety number (2026-11-26, hen: "show only when not verified"). A contact who can't hear now has a badge on their face (see talk.md, "Who can hear you"). The latest text first,
  then the newest contacts. A tap opens the [conversation](conversation.md). With no contacts: a chat icon over "No chats yet. Add a contact by scanning their
  QR code."
- **Calls** tab: every call, newest first, with call-back buttons ([calls.md](calls.md)); before the first, a call
  icon over "No calls yet. Calls you make and get show here."
- **The pencil** (new chat), bottom right on Chats only, in ink: opens [New chat](contacts.md).
- **Tabs** at the bottom: Talk, Chats and Calls in one segmented pill (`SegmentedBar`), the selected one in ink. The
  app opens on [Talk](quick-talk.md), the Quick talk chats.

The pages over home (Settings, New chat, Add contact, a contact, a safety number) are a stack kept across rotations;
Back closes the top one. Messages (`MessageBar`) sit above the tabs on home and at the bottom of a page.

**Opening and leaving a chat is one move** (2026-11-29, hen: "the transition exit and enter the chat should feel
seamless"). The chat is a layer of its own over the page it was opened from (home, mostly), and the two are on screen
together while it comes and goes: the whole chat (header, messages and bottom as one) fades in while it comes up 28 dp,
and the page under it draws back to 96% of its size; 300 ms, eased, one clock (`ChatMove`). Leaving is the same move
backwards, whichever way Back is asked: the Back button, the header's arrow, or the Back swipe, which draws the move
back with the finger (half of it at most), runs on when let go and comes back up when the swipe is taken back; the
chat leaves the stack only when the move has ended, and the page under it is already drawn then, so nothing pops in.
Up and down only: Hebrew doesn't mirror it. The page that joins (the chat when opening, the page under it when
leaving) is built and drawn one frame before the clock starts, unseen, so the move never starts part of the way in
and the chat's messages are in place from its first frame. The page under a chat is built only while the move runs.
A chat opened from outside the app (a notification, the floating chat growing into the app) is there at once. From the
Talk tab the chat's parts start from the tab's ([quick-talk.md](quick-talk.md)). It was a swap of one page for the
other in one frame, after which the header and the messages moved by themselves over an empty page.

The connection is checked when the app comes to the front and again with backoff while offline
(`ConnectionController.connect`/`stop`). `MessagingController.start` (keys checked and uploaded, then /ws) and `stop`
are called beside them from `MainActivity`'s onStart and onStop, and `start` again right after enrolling.

Groups and group invitations show here too: see [groups.md](groups.md).
