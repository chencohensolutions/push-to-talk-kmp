# Home (the Talk screen) and its cards

Home is the [Talk screen](quick-talk.md) since 2026-12-02 (hen: "remove call screen and chat screen. every contact will
be in talk screen"): every contact and group is a row there, the latest first. **There are no tabs any more**: the
Chats and Calls tabs and their segmented pill at the bottom are gone, and Push sits where the pill was. It is
`ui/home/HomeApp.kt` (`HomeScreen`), rendering `ConnectionController`'s state and `MessagingController`'s
(`MessagingState`). What each old tab did is now:

- **Chats' list**: the Talk screen's list (everyone in Chats' order, the latest text first, then the
  newest contacts and groups: `ChatList.rows`). Each row says what Chats' row said (`ChatList.line`: Blocked; "Safety
  number changed" in orange; "Waiting for them to confirm"; "You: …"; a group's "author: …", the author named as their contact is here; Paired) and its unread
  count. A touch puts it on the stage; a touch on the stage opens the [conversation](conversation.md).
- **Calls' list**: a call's entries are in its chat ([calls.md](calls.md)); a missed call of theirs, while it is the
  chat's last message, is its row's line in red.
- **The pencil** (New chat): the **+** in the Talk screen's header opens [New chat](contacts.md) (add a contact, a new
  group, invite a friend).
- **The cards**: at the top of the Talk screen's list (`HomeCards`), only when there is something to do:
  - **Register again** (warning mark), when the server refuses this phone's certificate or the phone has no identity
    (`ServerHealth.REJECTED`): **Register again** opens the [enrollment wizard](enrollment.md).
  - **"Talk 1.2.0 is available"** with **Update**, when a newer release is out ([design.md](../design.md), "App updates").
  - **"Saving battery"** with **Don't save this time**, while this phone saves its battery ([contacts.md](contacts.md),
    "Saving battery").
  - How the app should refer to me, once ([settings.md](settings.md)).
  - **"Finishing linking"**, no button, while this phone waits for the identity key from the phone whose Link a
    phone code it enrolled with (`KeysState.Linking`).
  - When the server has another identity key for this account (`KeysState.OtherIdentity`), two cards:
    **"Link this phone to your other one"** with **Scan the code** (`linkWithScanned`; a code of another account says
    "That isn't a Link a phone code of this account."), then **"Another phone of yours holds your keys"** (warning
    mark) with **Start over** (`replaceIdentityKey`; the server signs out this account's other phones). Until then this phone uploads no keys.
  - When the keys couldn't be uploaded (`KeysState.Failed`), a muted line says why.
  - A group invitation: **"<owner> invited you to <group>"**, opening the group's page.
  - **"Invite your family"** (2026-12-06), while there is no contact yet: "Send a link to someone. They join in a tap
    and you can talk right away." with **Invite family**, which opens [Invite family](invite.md).
  - **"<user> wants to add you"** ("They asked by your email."), one per ask by email (2026-12-06): **Review** opens
    [Add contact](add-contact.md) on it, with Add and Ignore. ("<user> wants to pair" is a request by QR code from an
    older app, still answered there.)
- **No contact or group yet**: the header (Talk and +), the cards, then "No chats yet. Add a contact by scanning their
  QR code." and **New chat**.
- **The corner**: my profile circle (my own face, else my letter in ink), which opens [Settings](settings.md), and the
  **Offline** pill (orange cloud) beside it while the server can't be reached (`ServerHealth.OFFLINE`).

iOS's home (`HomeScreen.swift`) is its list in the same order, titled Talk (no pinned chats since 2026-12-04), a search
field, the cards above, the pencil for New chat; a touch opens the chat. The stage and Push come
to iOS with its Talk screen.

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
