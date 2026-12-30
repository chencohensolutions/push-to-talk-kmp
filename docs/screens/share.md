# Send to (sharing to Talk)

`ui/media/ShareToScreen.kt` (2026-11-28, hen). Talk is in Android's Share menu for pictures, videos and files, one or
many (`MainActivity`'s SEND and SEND_MULTIPLE). It opens Talk on **Send to**: the title, "N to send", then the chats,
latest first: paired contacts (not blocked) and the groups this user reads, each with its last message as in
[Chats](chats.md). A tap sends what was shared to that chat and opens it; Back drops it. With no chats yet: "No chats
yet. Add a contact first."

What is sent: [conversation.md](conversation.md), "Shared pictures, videos and files"; how it travels, design.md,
"Sharing media".

## On iOS (2026-12-01; docs/ios.md, "Media")

Talk is in the Share menu for pictures, videos and files, one or many (`iosApp/TalkShare`, an app extension). An
extension can't reach the server or the keys, so it only copies what it was given into the app group
(`group.com.chencohen.ptt`, folder `inbox`) and says "Open Talk to choose a chat." When Talk is next open it shows the
same **Send to** (`Screens/Media/ShareToScreen.swift`): "N to send", the chats latest first (`ShareTargets`, shared:
paired contacts not blocked, and the groups this user reads), a tap shares what waits there (`IosShareInbox.send`, the
files are copies: they go up at once and are deleted once the server has them) and opens the chat; Cancel drops it. What
waits more than a day is dropped (`ShareInbox`, shared, with tests). Opening Talk from the extension is not reliable, so
the sheet comes when Talk is opened by hand.
