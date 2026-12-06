# Add someone and Add contact

## Add someone (2026-12-06, hen: one door to add someone)

`ui/contacts/AddSomeoneScreen.kt`, `PairingController.lookUp` / `ask`; opened from [New chat](contacts.md)'s first row,
and from a group member's page for one who isn't a contact. Mocks: the project's `pairing-groups/proposal-*.png`.

- **Their email**: once typing pauses on an address (or Search on the keyboard), the server is asked who has it
  (`userByEmail`). Under the field: "Looking…"; **someone on Talk**: their letter, their name, the address, and **Add**
  (or "Already your contact" and **Message**); **nobody**: "<email> isn’t on Talk yet", "Invite them: once they join,
  you’re contacts." and **Invite**, which opens [Invite family](invite.md) with the email filled in.
- **Add** asks them (`Messaging.askToPair`): the server gives a pairing token of theirs made for this user
  (`requestPair`), their key comes from their prekey bundles, and the pair request goes as after a scan, with no secret.
  The row says "Request sent to <user>" and "They get a notification and tap Add. Then you’re contacts." Their phone
  shows **"<user> wants to add you"** ("They asked by your email. Add them only if you know them.") as a notification
  with **Add** and **Ignore**, and as a card in [Chats](chats.md) that opens the Review step below. Both sides end
  **not verified** (the key came from the server); the safety number verifies. When both asked each other, the second
  ask pairs at once.
- **From your groups**: before anything is typed, the readers of this user's groups who aren't contacts (or asking),
  by name, each with "In <group>" and **Add**.
- **In person**: "Show or scan a QR code", "Pairs you at once, and verified", opens Add contact below.

## Add contact (in person)

Pairing by QR code in person (`ui/contacts/AddContactScreen.kt`, `PairingController`), Signal's "scan or show a code"
in Journal's look. Opened from [New chat](contacts.md), or from a pair request's card in [Chats](chats.md) (then it
opens on Review). The code's format and what each phone checks are in [design.md](../design.md), "Pairing".

One scan pairs both (2026-12-06, hen: no second Pair): either phone may scan the other's code; the scan is the
scanning user's yes and showing the code the other's, so neither phone asks. Each step takes the code's place:

- **Showing** (the first step): "Meet in person. They scan your code, or you scan theirs: one scan pairs you both.";
  this phone's QR code (black on white, 240 dp), the user's name under it, and "Works once, until <time>". A new code
  is made 30 seconds before it expires while the page is open, and as soon as someone used it (their pair request
  came in: the server takes a code once). While it is made: Loading…; when it can't be (offline,
  too many codes, keys not uploaded yet), why, and **Make a code**. **Scan their code** (ink, the Scan icon) opens
  Google's code scanner. **Invite a friend** (outlined, the Share icon) opens [Invite family](invite.md), for a
  friend who isn't there. An invite link opened on this phone opens here on Scanned ("Pair with <inviter>?"), and so does
  an Add contact code read by the phone's own camera ("Pair with <user>?", or what's wrong with it, as if scanned here;
  `LinkRoute.Contact`, both apps, 2026-11-30). The QR code carries the code's web form
  (`https://chencohensolutions.github.io/push-to-talk-server-go/pair#…`, a verified App Link on Android; iOS's too);
  Talk's scanner reads both forms. On a phone not set up yet, it opens the wizard's code step, which says it is an Add
  contact code.
- **Scanned:** "Pair with <user>?" with **Pair** and **Cancel**, only for an invite link opened on this phone; a
  scanned Add contact code goes straight to Sending.
- **Added by** (the phone that showed its code): "<user> added you", "They scanned your code in person: you’re
  contacts, verified.", **Message** (their chat) and **Undo** (unpairs them). The phone also posts it as a notification
  with Message and Undo, for when the page was closed. A new code is made for the next person.
- **Review** (`PairingStep.Review`): an ask by email, "<user> wants to add you", "<user> asked by your email. Add them
  only if you know them; you can compare safety numbers later.", **Add** and **Ignore** (forgets it and closes the
  page). A request by QR code from an older app (which still waits for a second Pair) shows "Pair with <user>?" with
  **Pair** and **Decline**.
- **Sending:** their letter, a spinner, "Pairing with <user>…".
- **Waiting:** "Waiting for <user>": this phone confirmed and they haven't yet; it turns into Paired when they do.
  **Done** goes home.
- **Paired:** "You and <user> are paired", and a pointer to the safety number. **Done** goes home.
- **Not paired** (`PairingStep.Failed`), with what went wrong and **Back to your code**:
  - not a Talk code; a code from a newer app; this phone's own code (or another phone of the same account);
  - a code from a phone on another server;
  - used or older than 10 minutes ("Ask them to show their code again.");
  - the server gave other keys than the code's ("Don’t pair now; scan their code again in person.");
  - their phone has no keys yet; one of them blocked the other; no such user; too many codes;
  - this phone's keys aren't on the server yet; the server can't be reached.
- **Scanning failed:** a message, "The camera couldn’t read a code. Try again." Closing the scanner does nothing.

Leaving the page stops making codes and forgets a code that was read and not paired.
