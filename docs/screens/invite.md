# Invite family

`ui/contacts/InviteScreen.kt`, `PairingController.makeFamilyInvite`; opened from home's **Invite your family** card
([chats.md](chats.md)) and from [Add contact](add-contact.md). One link that puts Talk on the server for someone and
pairs you. This phone sends it; the server sends no mail. The link's format and what each phone does are in
[design.md](../design.md), "Invites"; the friend's screen is in [enrollment.md](enrollment.md), "Joining by an
invite".

Made simpler on 2026-12-06 (hen): the inviter gives the person's **name and email** (both needed; emails are users'
identity on the server, and the invite works only for that address), the link carries everything, so nothing is
typed on the other side but a confirmation of their name, and it works **once, for 24 hours**.

- **Form:** "Invite family", "Talk sends them a link. It opens Talk with everything filled in.", **Their name**,
  **Their email** ("The invite works only for this address."), "The link works once, for 24 hours. You hear when
  they join.", and **Send invite** (ink, enabled once there is a name and an email; a spinner while it is made).
  Errors under the fields: not an email, invites off on the server, too many invites waiting (5), the server can't
  be reached.
- **Made:** the share sheet opens by itself once, with "<user> invited you to Talk" and "Hi <name>! Join me on Talk,
  our family's push to talk: <link>". The screen says "Invite for <name> is ready", "Works once, until <date>.", with
  **Share again**, **Copy**, a QR code for someone next to you ("Next to <name>? Let them scan this."), and **Make
  another**.

**When they join** (`MessageNotifier.joined`, `Notifications.kt`): the inviter's phone confirms the pairing without a
tap, as before, and shows "<name> joined Talk", "Joined with your invite as <user>.", with **Say hi** (their chat) and
**Not them? Remove** (`removeInvitedUser`: the server deletes that user, which signs their phone out and unpairs;
allowed only to the inviter, for 7 days after they joined; the contact is forgotten here). There is no approval to
wait for (hen, 2026-12-06: "No wait, notify me after").

**Already on Talk** (2026-12-06, hen): when the email has a user on the server (`Invite.onTalk`), the made screen
says "<name> is already on Talk. This link gets them back on, on a new phone. To be sure it's them, Talk also emails
them a sign-in link." The link is the same; opened on a phone that isn't set up it signs them back in
([enrollment.md](enrollment.md), "Signing back in"), and this phone OKs their new phone at once and shows "<name> is
back on Talk" with Say hi (`MessageNotifier.cameBack`).

Add contact's old **Invite a friend** (an invite to anyone, 7 days, `makeInvite(email)`) is kept for iOS until its
screen moves to the family invite.

**Waiting invites** (2026-11-24, hen; 1.4.22): under the form, when there are some, the invites still waiting to be
used (the server's `invites`): who each is for (the email, or anyone with the link), when it was made and when it ends,
and a red Cancel (asked once more in the row; `cancelInvite`): it stops working at once and leaves the list. Read
again when the screen opens and after an invite is made. **Links**: everything an invite sends (share, copy, the mail
draft) and its QR code carry the link's web form (`https://chencohensolutions.github.io/push-to-talk-server-go/invite#…`,
a verified App Link); Talk's scanner reads both forms.
