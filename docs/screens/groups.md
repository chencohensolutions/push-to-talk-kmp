# Groups

`ui/groups/` (`NewGroupScreen.kt`, `GroupScreen.kt`, `GroupParts.kt`) and the group mode of
`ui/contacts/ConversationScreen.kt`. Signal's groups in the library's look. How groups work is in
[design.md](../design.md), "Phase 4: groups".

- **New chat** has **New group** first (the group icon in a Raised circle), then Add contact and the contacts.
- **The group's picture** without a photo (2026-12-15, hen: "all faces surrounding the circle while their top of the
  face is in direction to the center"; "don't add shoulder, use only the faces the app uses"; "b overlap"): the
  members' faces in a ring (`GroupRing` in sharedLogic, `GroupAvatar` in `GroupParts.kt`). Each member's whole face
  picture lies with its bottom edge just past the circle (1.02 of the radius), turned so the top of the head points at
  the centre: the owner at the bottom, upright, the others clockwise in the group's order, me included. Only the
  circle cuts, so it takes whatever neck or shoulders the picture has; neighbours overlap a little, drawn from the one
  opposite the owner to the owner, in front. Pictures are 0.99 of the radius for up to 4, 0.88 for 5–6, 0.78 for 7–8.
  Under 64 dp the first 6 show with no number; from 64 dp the first 8 and "+N" upright in the centre. A member with no
  face is a round head in the ink colour with their letter, upright. A photo the owner picks still wins; with no face
  among those shown it is the letter as before. Every phone draws it from the faces it holds; nothing is sent. New
  group shows it as people are ticked. Mocks: the project's `group-ring-faces/`.
- **New group:** the picture (a tap picks a photo; it is made small, at most 192 pixels a side), "Group name", and
  "Add people" (2026-12-06, hen: groups take anyone): **Add by email** (who has the address is ticked, "On Talk"; an
  address nobody has shows "Not on Talk: gets an invite once the group is made", ticked), then the paired contacts that
  aren't blocked and the people from this user's other groups ("In <group>"), each with a tick box. **Create group**
  (ink, enabled with a name) makes the group with this user as owner, invites the ones ticked, and opens its chat; with
  an email nobody has, [Invite family](invite.md) opens over the chat with it filled in, and that invite also puts
  them in the group once they join (`Messaging.newGroupInvite`).
- **Chats** lists groups among the contacts, newest activity first: the picture (or the name's first letter), the name,
  and the last message with who wrote it ("You: …" for ours), or "N members", or "You’re not in this group anymore".
  An invitation is a card on top: "<owner> invited you to <group>", **Open** goes to the group's page. An invitation
  from a **contact** is no card: this phone joins by itself and posts "<owner> added you to <group>", "With <names>",
  with **Open** and **Leave** (2026-12-06, hen: a contact you add is just in). Only someone who isn't the owner's
  contact answers the invitation.
- **Group chat:** the header has the picture, the name, and "N members" or "<names> typing…"; a tap opens the group's
  page. Each member's face in the header carries what they share with me in our own chat (2026-12-06, hen: "in
  group, if the user share the state privately, show his state on avatar"; "also include home or driving status"):
  home or driving bottom left, their battery at the bottom middle (grey, red at 10% or less, green while charging,
  whatever its level), the can't-hear badge bottom right as before. Who shares their location live in the group has a teal pin top right, whatever
  is chosen for battery and status ([location.md](location.md), 2026-12-31); the linked rings of who is next to me are top left. It is the reading this phone already has from
  that chat, so nothing new goes to the group and only I see it; the group's page has **Battery and status on faces**:
  Always (the default), Battery only at 15% or less (2026-12-06, hen: "show the battery only on 15 percent or lower";
  not charging and told in the last 2 hours; home or driving still always), or Off (`TalkSettings.groupFacesOff`,
  `groupFacesLow`). Mock: the project's `group-battery/`. Someone else's messages sit in a column after a gutter for their face: a run of their messages one after another (`ChatRuns`, see conversation.md, "Runs") shows their face once, beside its first bubble, its top on the bubble's top and as tall as its first line with the bubble's padding (8 dp) above and below, so it is centred on that line, in their colour, with no name inside the bubble; their time looks as mine does (muted) (2026-12-07, hen picked "face by the first message" of the project's `group-bubbles/` mocks). A picture message, full width, keeps the name over it. Ours show "Sent" (no receipts in groups yet).
  Instead of the line to write in: "Join the group on its page to send messages." (an invitation), "Waiting for the
  owner’s phone to add you.", or "You’re not in this group anymore. Its messages stay here."
- **The group's page:** the picture (the owner taps it to change it) and the name, "N members" or "<owner> invited
  you". An invitation shows **Decline** (outlined) and **Join** (ink). The owner has **Change the name**. **Members**:
  each with what this phone knows of them: Owner, Invited, You, Verified, "Your contact, not verified", or "Added by the
  owner, not verified by you" (never paired with this user); a tap opens their page (or Add someone for one who isn't
  a contact), and one who isn't a contact has **Add**, which asks them to pair as Add someone does ("Request sent to
  <user>"). The owner has **Remove** (red, asked in the message bar) on each and **Add members** (as New group's people: by email,
  contacts and people from other groups not in it, ticked, then **Add**; an email nobody on Talk has opens Invite
  family for this group). For a member: **When I’m away** (the **Show on the Talk screen** switch is gone,
  2026-12-04: every group is on the [Talk screen](quick-talk.md)). Last, in red: **Leave group** (a member) or **Delete group** (the owner), both asked
  first in the message bar.

## In the chat (2026-11-24, hen)

Since 2026-12-06 (hen: the settings reorganization) a group's page has the same groups as a contact's (contacts.md, "A contact"; `ChatPageGroups.kt`): What <group> sees, When <group> sends to me, This chat on this phone, Pictures and videos, without the status, battery and urgent rows a contact has, and with **Battery and status on faces** under When <group> sends to me. Lists of choices are one row each.

The same three switches as a contact's page (Keep voice in chat, Keep videos in chat, Both live becomes a call), for
the group's chat; off by default. In a group the top panel shows whoever holds the floor, with their name, and both
live counts any member hands-free and waiting.

**When I mute them** (2026-11-29, hen), under those: As in Settings (the default; it says which it is now), Tell them
when I mute them, Mute without telling them: whether Mute, Hang up and Dismiss tell this chat's talkers (talk.md,
"Dismiss a push"). This phone's only.

**Speech language** (2026-12-01, hen), under it: As in Settings (the default; it says
which language that is now, and when its model isn't on the phone that there are no words until it downloads), English,
Hebrew: the language this chat's voice bubbles are written out in (design.md, "Pushes as text"). A language whose model
isn't on this phone is greyed and can't be chosen, with "Download the English model first (156 MB), under Speech models in
Settings › Talk" under it; one already chosen stays chosen with the same words. This phone's only.

