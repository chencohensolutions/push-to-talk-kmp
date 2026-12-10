# Enrollment wizard

Shown while this phone has no identity, and again after **Register again**. The server side (codes, certificates,
the QR link) is ptt-server's `enroll-code` and `enrollDevice`; this page is what the app does
(`EnrollmentController`, `ui/EnrollmentWizard.kt`). Copied from journal's wizard and adapted.

## Steps

Onboarding was made simpler on 2026-12-06 (hen: "extremely simple and pleasant"; mocks in the project's
onboarding folder). Most people join by an invite and type only their name.

1. **Welcome:** the app's icon, "Welcome to Talk", "Push to talk, messages and calls with your family. Open the
   invite you got to join.", **Paste invite link** (ink) and **Scan invite QR**, and under them "Have a setup code?"
   **Set up with a code** for a phone set up by whoever runs the server. Paste reads any Talk link from the
   clipboard (an invite, a setup link, a Link a phone code), as below. A Play install from an invite skips this
   screen: the invite came through Play ([Joining by an invite](#joining-by-an-invite)).
2. **Setup code** (`EnrollmentStep.EnterCode`): "Scan your setup code", "Ask whoever runs your family's server for
   one. It works for 10 minutes.", **Scan QR code** (the Google code scanner, no camera permission) and **Paste
   link**; the server address and the 8-character code are behind **Type it in**. A `ptt://enroll?…` link fills both
   in and checks the code at once, whether it was scanned, pasted or opened from the phone's camera.

   **Paste link** (`EnrollmentController.openPasted`, `findEnrollmentLink`) reads the clipboard only when tapped:
   - A link anywhere in it (a chat message with words around it) opens exactly as a scan does.
   - Without a link, a code in the text fills in the code.
   - With neither, it says "Nothing to paste. Copy the invite link or setup code first." and nothing changes.

   Someone's Add contact code (`ptt://pair?…`) is not taken as a code: it is for phones already set up, so the
   screen says so and asks for an invite. An invite's QR code or link opens [Joining by an invite](#joining-by-an-invite).
3. **Confirm** (`EnrollmentStep.Confirm`): "Register this phone?" with the server, the account the code is for and
   when it expires, and the device name (the phone's model, editable).
4. **Setting up Talk…** (`EnrollmentStep.Registering`): `SettingUpAnimation` (`ui/SettingUpAnimation.kt`), the
   app icon's shapes drawn in code on a Canvas, looping every 5.2 s: the roof draws itself, the white bubble pops in
   and "talks" (bars), the mint bubble answers (typing dots), then it settles and starts again. Under it "Setting up
   Talk…" and "Making your keys. Only your phones can read your chats.", and Cancel. Meanwhile the key is created in
   secure hardware (StrongBox, else TEE), the certificate request is sent, the certificate saved with the server's
   CA, and the connection tested with `me`.

   Then the app opens on [Get ready](#get-ready) (no "You're connected" page any more), or the wizard ends on
   **Failed** with what went wrong and "Ask whoever invited you for a new invite." (no server command); the key made
   for the attempt is deleted.

## Get ready

`ui/onboarding/GetReady.kt`, over home right after joining (`GetReady.begin` marks it pending; Later or Done ends
it). "Get ready to talk", "1 of 5 done", and five rows, each with its button until it is done:

- **Your avatar** (2026-12-06, hen: a step for the avatar; it is said as an illustrated avatar, since "a selfie is too
  demanding"): "One quick photo, and Talk draws you an illustrated avatar. The photo isn't
  kept." with **Make my avatar**, which opens [Your picture](picture.md) over Get ready (selfie or photo,
  the drawn styles, Use this picture or Skip for now). Its check shows once a picture is chosen. Home's once-only Your picture
  page doesn't show while Get ready is pending, nor after it.
- **Notifications**: "So you hear when someone talks to you." (Android 13+'s ask; on older phones it is on).
- **Microphone**: "So you can push to talk and send voice messages."
- **Talk over other apps**: "The Push button floats over other apps while you talk." Turn on first explains that
  Android opens a list of apps where Talk's "Allow display over other apps" is turned on, then opens it.
- **Get messages right away** (2026-12-10, hen, after Sharon's Samsung woke for pushes minutes late): "Lets Talk run in
  the background, so messages and talk reach you even while the phone sleeps." Turn on shows Android's own "let it
  always run in the background?" dialog (battery optimization off, Samsung's Unrestricted).

Then **Say hi to <inviter>** (ink; "Hold Push and say something. They hear it right away.") opens the inviter's chat;
without an inviter (a setup code) it is **Done**. **Later** closes it. Wake the screen (full-screen notifications) is
not asked here (hen, 2026-12-06): it is asked later, only on phones that need it. The startup notification ask is skipped while Get ready is pending.

## Linking a phone

Scanning another phone's [Link a phone](link-phone.md) code (or opening its `ptt://link` link from the camera) is the
same as scanning an enrollment QR code: the server and code fill in and the wizard goes to Confirm, with the account
that phone is on. Once registered, this phone asks that one for the keys (Chats shows "Finishing linking").

## Enrolling by id

`ptt://enroll?server=https://host:56400&code=ABCD2345&fingerprint=<64 hex>&key=<64 hex>&address=…` (`address=` once
per address). With a `fingerprint`, every connection of the enrollment trusts that key only
(`MtlsHttpClientFactory.createPinned`), so a bare IP that the server certificate doesn't list works. When the address
doesn't answer, the link's other addresses are tried, then the DHT under `key` ([design.md](../design.md), "Finding
the server"). The wizard goes on at the address that answered. Nothing is written to the settings until the phone is
enrolled. An address typed by hand, with no link, must have a certificate the system trusts.

## Joining by an invite

An invite ([invite.md](invite.md)) opened on a phone that isn't set up, by its link, a scan, Paste, or a Play
install (below), goes straight to one screen (`EnrollmentStep.InviteCode`):

1. **Join:** the inviter's letter circle, "<inviter> invited you", "Join Talk to push to talk, message and call each
   other.", **Your name** (filled in with the name the inviter gave; "This is how your family sees you."), a
   **Joining as <email>** card for the email the invite is for (an invite to anyone asks for an optional email
   instead), **How should Talk refer to you?** (Male, Female, Not set; saved at once), and **Join**. The code is in
   the link (from 2026-12-06); an older link without it shows the **Code** field, and so does a wrong one.
2. **Setting up Talk…** as with a code, then [Get ready](#get-ready) with **Say hi to <inviter>**. The phone pairs
   with the inviter on its own, and the inviter's phone shows "<name> joined Talk" ([invite.md](invite.md)).

Errors say what to do, under the field they are about: the link was used, canceled or expired (ask for a new one);
a wrong code; too many tries; not an email; the invite is for another address; the email has an account already; no
name.

## Signing back in

Someone who already has a user on the server reinstalls Talk, or has a new phone (2026-12-06, hen: no note kept on
the phone, no code from the owner): a friend sends them an ordinary family invite to their email
([invite.md](invite.md)). Opening it, `invitePreview` gives `account` (their name), and the wizard shows
**Welcome back, <name>** (`EnrollmentStep.WelcomeBack`) instead of the join screen:

1. With the code in the link, the phone at once makes a secret it keeps (`PendingSignIn`, in `PttSettings`) and asks
   for a sign-in link (`requestSignIn` with the SHA-256 of the secret). The server mails it to the account's own
   email. The screen says "<inviter> sent you a link to get back on Talk. To make sure it's you, we emailed a sign-in
   link to" the address (partly hidden, `da••@gmail.com`), "Open it on this phone. It works once, for an hour.", with
   **Open my email**, **Send it again** (a new link; the old one stops working) and "Not your email? Ask <inviter> to
   check it." An older link without the code shows the Code field and **Email me a sign-in link**.
2. The mail's link (`ptt://signin?t=…`, web form `…/signin#t=…`, a verified App Link) opens Talk:
   `EnrollmentController.openSignIn` runs **Setting up Talk…** with `completeSignIn` (the token, the secret, the
   certificate request). On another phone it says the link works only on the phone that asked for it. If Android
   ended the app meanwhile, the kept `PendingSignIn` brings Welcome back again and the link still opens.
3. Enrolled, the phone **starts over by itself** (`PttSettings.startOverAfterSignIn`: `Messaging` calls
   `replaceIdentityKey` when the account's key is another install's), which signs the old install out, and pairs
   with the inviter by the invite's token: the inviter's phone OKs the new key at once and shows "<name> is back on
   Talk". Other contacts get "<name> has a new phone" with **OK** ([notifications.md](notifications.md)); each chat's
   history comes over after that contact's OK, not during onboarding (hen: wait for the OK). Get ready follows.

Errors: the server can't send mail (ask whoever runs it for a code), the link was used, replaced or is over an hour
old (Send it again), too many links for one invite (5).

**A Play install** (2026-12-06): the invite page's Google Play link carries the invite in the install referrer
(`referrer=invite%3D<the link>`). On the first start before setting up, `InstallInvite` (androidApp
`ui/onboarding/`) reads it once (Play's Install Referrer library) and `AppLinks.fromReferrer` turns it back into the
`ptt://invite` link, which opens the join screen as a tap on the link would. The direct APK download copies the
invite instead, for Paste invite link. The Play listing is internal testing only for now, so the Play link works for
testers until it is opened wider.

**Links as web addresses** (2026-11-24, hen: Gmail drops `ptt://` links). Every `ptt://<kind>?<words>` link (enroll,
invite, link, pair, approve, signin) also has a web form, `https://chencohensolutions.github.io/push-to-talk-server-go/<kind>#<words>`: the
app repo's GitHub Pages (branch gh-pages). The words after `#` never reach GitHub. The page there opens Talk with the
`ptt://` link ("Open in Talk", an Android intent falling back to the latest release; on Android it tries at once), shows
the link to copy, and says how to get the app. The app takes the web form too: a verified App Link (autoVerify) for those four
paths, through https://chencohensolutions.github.io/.well-known/assetlinks.json (repo chencohensolutions.github.io, the
release and debug keys), so with Talk installed a tap opens it straight away and reads it as its `ptt://` link
(`AppLinks`), when opened or pasted. Invite messages carry the web form; the server's enrollment mail too. Where an
opened link goes is `AppLinks.route`, both apps: an invite or an Add contact code to Add contact on an enrolled phone
(another server's invite enrolls with it), a Link a phone code or an enrollment link to the wizard only before
enrolling.
