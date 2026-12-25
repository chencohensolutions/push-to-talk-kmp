# Settings › Backup

The account kept in the user's own Journal (2026-12-25, hen: "keep everything forever and avoid saving an encryption
key"): the pictures, videos and voice messages of the chats, readable there. How it works: [design.md](../design.md),
"Backup into Journal". Opened from [Settings](settings.md) › Talk and chats › **Backup** (`settings-backup`), whose line
says how it is: "Keep your chats' pictures, videos and voice messages in Journal", "Connected to hen's Journal", "12 files
waiting to be saved", "Paused", or what is wrong. `ui/settings/BackupScreen.kt`, `BackupState`. Android only; iOS not built
yet.

## Not connected

- **Connect Journal** (`backup-connect`): opens the Journal app at `journal://talk`, which asks to let Talk in and comes
  back with a `ptt://journal?…` link. Without the Journal app (or with one from before this) a line says so.
- **Scan Journal's code** (`backup-scan`): the same link as a QR code, when the Journal app is on another phone.
- A note says what is kept, and that the Talk server gets each file's key for it.

**It always asks first**: "Back up to hen's Journal?", with a warning to connect only one's own, since any app or web page
can open a link and whoever owns that Journal can see the chats' pictures. Then "Connecting…". What can go wrong is said
under the card (`backup-error`): not Journal's code, a used or old code, too many tries, the Talk server can't reach the
Journal server, or doesn't answer.

## Connected

- "Connected to hen's Journal", and under it "Everything is saved", "12 files waiting to be saved", "Paused", or the
  problem: the Journal server doesn't answer, its disk is full, it has a problem, or Talk was disconnected in Journal
  (then Connect Journal shows again).
- **Back up to Journal** (`backup-on`): off, new files wait, and go when it is turned on again.
- **In Journal**: how many files are saved and when the last was, and how many couldn't be. The numbers move while the page
  is open and files wait (every 5 seconds).
- **Disconnect** (red, `backup-disconnect`): asks first. What is saved stays in Journal.

The connection is the account's, so the user's other phones show it too.

A server from before backups: "Your Talk server needs an update".
