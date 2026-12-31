# Sharing my location

hen, 2026-12-31: "i want to be able to share my location, suggest ux, it should feel seamless"; then, on design A: "show her
location in header when she sharing live location because the message can become out of view", "stop sharing automatically
when if both at the same location for 2 minutes or at home", "when only one person is sharing, her phone will update my
phone that im close to her", and "see the map and show full information for navigating to each other by direction and
distance and speed, updates each second when map is open". The streets under the maps are OpenStreetMap's
([Streets](#streets)). Android only; iOS and older apps show the message as its text, "📍 32.08530, 34.78180".

The rules are sharedLogic `location/` (`Place`, `LocationRules`, `PlacesMap`, `LocationSharing` the engine, `LocationView`
what the screens say, `MapLook` whom the map follows and whose paths it draws, `MapEdge` the faces at the map's edge, `MapStyle` the streets); the drawing `ui/location/` (`LocationParts.kt`, `PlacesDrawing.kt`,
`LocationBannerRow.kt`, `MapHand.kt`, `StreetMaps.kt`, `LocationMapScreen.kt`).

## Sending

- **Location in +'s tray** (`chat-attach-location`), under Send, between File and Face, a pin in deep teal `#1F8A80` (lighter in the dark theme); one to one
  and in groups. **A tap sends at once**, with no map to confirm. The first time Android asks to allow location ("While
  using the app"), and the send goes on by itself once allowed. Refused: "Location isn't allowed. Nothing was sent."
- A place younger than 2 minutes goes at once; else one is waited for up to 10 s ("Finding your place…" over the writing
  line, `location-finding`), then "Your place couldn't be found. Nothing was sent." When only the approximate location is allowed, that goes, and the message says how exact it is.
- **It gets better for a minute** (2026-12-31, hen: "keep it live for a minute to gain more accuracy over time"; it was 10 s). The
  same message's place is replaced when a fix is clearly more exact (its circle at least a fifth smaller) or I have really moved (5 m at least, and
  further than both can be wrong), at most every 3 s (`LocationRules.better`). It ends sooner once it is 5 m exact and 10 s brought
  nothing better, when it goes live (which goes on from there), or when it is deleted. My bubble says "Exact to 12 m · improving"
  and its circle shrinks; theirs just moves. It is no live share: no path, pin, banner under the header or options row. The places in between go
  only to the phones connected now; the one it stays with waits for a phone that is off. Leaving the app doesn't end it:
  `LocationService` runs from the tap, silent, "Finding your exact place", which Android shows only after about 10 s and which goes by itself.
- **Every location's bubble is as wide as the widest bubble** (2026-12-31, hen; `bubbleMaxWidth`), mine and theirs, live or not. Its
  map fills it, as high as before for its width (145 for 262), up to 220 dp.
- **My bubble**: a small map with my face, a circle as big as the accuracy, "I'm here" and "Exact to 12 m". A location can't
  be edited; it can be deleted, reacted to and replied to. In a chat with Private on it is covered as any private message.
- **Share live** (`location-keep`): the last row inside that bubble, under a hairline, with a teal dot and a chevron, for 60 s while it is my newest message (`LocationRules.offer`; while its menu is open it stays). A tap opens a menu on
  the bubble (`location-keep-menu`), "Share live location": 15 minutes, 1 hour, 8 hours (`location-keep-15`, `-60`, `-480`), **Until I'm home** or, at home, **Until I'm back home** (both `location-keep-home`), and **Until we're all together**
  (`location-keep-together`; "[Until I'm home, until we're together](#until-im-home-until-were-together)"). The same message goes live; nothing new is sent. Only the phone that sent it offers this. (2026-12-31, hen: "i don't like the bar below the
  message, suggest better ux", and of the mocks "A. One button inside the bubble"; until then chips under the bubble, "Keep sharing".)

## A live share

- **The bubble's head** (`location-bubble-head`), a line over its map and not on it (2026-12-31, hen: "add the information at the header of
  the bubble"; `BubbleHead`): a teal dot, "Live · 58 min left"; once over "Ended at 21:31", and why when it stopped by itself: "Ended at 21:31 · home", "· together". A location sent once has none. Under the map
  "My location" or "Dana's location" and "Stops by itself at 22:08"; on the map the way walked as a dotted trail.
- **The first row of the chat's options** (`location-strip`) while I share there: my face, "My location is shared · 58 min left",
  **Stop** (`location-stop`). A tap elsewhere on it opens its sheet (`location-sheet`): +15 min, +1 hour
  (`location-more-15`, `-60`; up to 24 hours ahead), Stop (`location-sheet-stop`), Until I'm home (at home: back home) and Until we're all together (`location-more-home`, `-together`: it goes on until then instead), and Stop by itself. Location in the tray
  while I share there opens the sheet too. (Until 2026-12-31 it was a strip over the writing line; hen: "move the banner to the
  menu".) The **options button** wears a teal pin meanwhile (`chat-options-location`), at its bottom start: the crossed eye of
  Private is at its top start and the bell of a busy chat at its top end, so all three can show. Where nothing can be
  written any more the share has ended by itself; where writing only waits for a new safety number to be accepted, there is no
  options button and the row stands over the note at the bottom.
- **The notification** (`LocationService`, a foreground service of type `location` started by the tap): "Your location is
  shared with Dana", the time left, Stop, which ends every share. While one counts down in the same place it says so instead, "Same place · stops
  in 1:40", each second and without a sound, with **Keep going** beside Stop (`ShareNotice`; shared in several chats: the one that
  stops first, by name), since the chat itself doesn't show it. "While using the app" is enough: background location is never asked for here.
- **My place is read and saved every second** while I share live (2026-12-31, hen: "when i share the location i want to save it each
  second"; `LocationRules.SAVED_MS`), whoever looks, also with the screen off, except at rest (below). Sending is another matter, so that nothing goes each second with no map open:
- **How often places go** (2026-12-31, hen; `LocationRules.due`): each second while anyone in the chat has the full map open; one person is enough
  (they say so each 10 s, and count for 15 s). Else when I am not where the others' phones show me (`Glide.differs`): over 10 m from there, or over my accuracy when
  that is more; and when I begin to go (from 0.8 m/s), stop (under 0.3 m/s) or turn by 45° or more. Never more often than each 3 s, and
  at least each minute; going on steadily, each 17 s, before the others' glide runs out. A steady walk of five minutes sends 18 places (about 60 before), a drive too. They go end to end to the phones connected now, with no push and nothing
  queued. What changes the share (live, longer, ended, a sharper place) is queued for a phone that is off.
- **At rest** (2026-12-31, hen; `Stillness`, `PlaceNeed.rest`): once I stood 30 s in one place (within 10 to 30 m, by how exact the places are, none saying over 0.5 m/s), my
  place is read at low power and saved once a minute; a vaguer one that can be the same place keeps the one I came to rest with. Not while anyone looks at the map, in a meeting, or while
  the share counts down in the same place. What ends it: Android's significant-motion sensor (needs no permission, wakes a sleeping phone; it takes some steps, or
  a moment's ride), a place that is elsewhere, also one another app read, or the map opened. Then each second again; the first exact place can take GPS some seconds more, so the first steps are a
  straight line. A phone without that sensor never rests, nor does iOS.
- **Ended** (2026-12-31, hen: "don't show it grayed out, show in the bubble the map with the rout paths of each member, zoom to
  fit"): in full colour, the paths of whoever shared in this one's time, the same set, time and colours as on the paths' map ("Saved
  paths"): a ring where each began, gaps dashed, their face where they were as it ended, all of it in view. Faces that would lie on one another, as
  after meeting, stand side by side (`FacesBeside`). With no path kept here: the last place, as a live one's. Under it how long it was, how far
  the bubble's person went (left out when not known, or they stayed put): "23 min · 1.2 km" (why it stopped by itself is in the head). A
  small line in the chat at that time says why, too (`location-line`). The lines are worked out from the message, not messages.
  One that comes as the chat's newest while the chat is at its end scrolls into view as a new message does, over the
  writing box (`ChatRows.lineCame`); scrolled up, nothing moves and it isn't counted at the arrow.
- One live share per chat for each person. It also ends when the pairing ends.

## Until I'm home, until we're together

hen, 2026-12-31, on the choices after sending: "add here an option until im home and until we are all together". `ShareEnd`; both also in the sheet
of a share that runs. Start sharing and Join are one tap with no choice, still for an hour; the sheet changes that after.

- **Until I'm home** ends when this phone joins the home Wi-Fi, the rule of "When I get home" below. Offered only with a home Wi-Fi chosen in Settings ›
  Status and while not there (`LocationRules.ends`). Being together doesn't end it.
- **Until I'm back home** stands in its place while I am at home (hen, 2026-12-31: "i want to be able to set end on back home when im home, it will be triggered after i leave home and back home"), with "Starts counting when I leave home, ends when
  I'm back" under it (`ShareEnd.BACK_HOME`). It is live at once. It counts once this phone was off the home Wi-Fi for 2 minutes on end (`LocationRules.LEFT_MS`), so the Wi-Fi dropping for a moment at home isn't going out; a shorter
  walk than that isn't either. From then on being on the home Wi-Fi ends it, as "until I'm home". That I left is kept with the share (`SharedLocation.left`, never sent), so it holds when Android ends the app. A Wi-Fi gone for longer
  at home (the router restarting) does count as going out. Tapped when I am out of the house already, it is "until I'm home".
- **Until we're all together** ends after 2 minutes on end with everyone who is known of within 50 m, with the same countdown and Keep going as
  below. Offered wherever there is someone else. **Who counts**: everyone who shares live in the chat, and everyone who doesn't but whose phone
  reports how close it is ("When only one shares" below; hen, 2026-12-31, asked whether it ends when only one shares, and said yes to counting reports: only those who shared did before). All
  of them, and at least one, must be in the same place; "close" (50 to 100 m) isn't enough and begins the 2 minutes again.
  - Members of a group who neither share nor report don't hold it up: their phones say nothing while over 100 m away, or without a place, so nobody can know. One who
    was close and left says so once, which counts as away until that word is stale.
    So with one friend here and another far away who doesn't share, it ends.
  - A report is said again every 30 s and holds for 100 s (`NEAR_EVERY_MS`, `FRESH_MS`). When someone who was close goes quiet, the 2 minutes begin again from when their word went stale; after that they
    are unknown like the rest, so a phone that was put away doesn't hold it up for good. With nobody else to count it just goes on.
  - Until someone shares or is close, my bubble says "Waiting for someone here to be close, or to share too"; from then on "Stops by itself after 2 minutes in the same place".
    Theirs has Start sharing on its banner and map, as for any live share.
  - **Keep going** holds until one of us was over 100 m away, by their place or by their phone's word; then being together counts again. Going quiet doesn't undo it. Coming home doesn't end the share.
- **They hold whatever the two switches say**, as they were chosen for this share; the switches are for shares that go by time.
- **24 hours at most** (`LONGEST_MS`), as every live share, so neither runs forever: also when the home Wi-Fi was changed or removed, Android
  hides its name, or nobody comes.
- **What it says**, in place of the time left: "Live · until I'm home", for the others "Live · until Sharon is home"; "Live · until we're together" for all; "until I'm back home", "until Sharon is back home" likewise. My bubble's line: "Starts counting when I leave home, ends when I'm back" until I left, then "Stops by itself on the home Wi-Fi". The
  options' row "My location is shared · until I'm home"; the sheet and the notification "Until I'm home · 24 hours at most" (of several shares, the notification has the one that goes on the longest). There is no +15 min,
  no +1 hour and no Stop by itself in the sheet then.
- **Older apps** don't know the field that says it (`LocationContent.ends`). They have its ceiling as its time: "Live · 24 h left", counting down, and it ends there when it ends here.
  "Until I'm back home" travels as "until I'm home" with a field of its own beside it (`LocationContent.back`), so an app that knows only that says "until Sharon is home".

## Receiving

- "Dana's location", and when this phone may know its own place "1.2 km from you · exact to 5 m", live "1.2 km from you ·
  updated now"; receiving never asks. Without my place: "Exact to 5 m". For one that isn't live this phone's place is read
  once as its bubble comes on screen (up to 10 s, `LocationSharing.looksAt`), and again only when that is 2 minutes old with the
  bubble still there; nothing is read in the back.
  The notification and the chat list: "📍 Location", "📍 Live location · 1 hour", "· until home", "· until back home", "· until together".
- The header's line says nothing of it any more (until 2026-12-31: "Live · 1.2 km from you"): the banner under the header does.
- **A pin on the faces in the header** (`header-face-location`; 2026-12-31, hen: "i want to see location indication on the faces in the
  header, if they share location"): teal with a white pin, at the top right of each one who shares live in this chat
  (`LocationPins`), in either direction; a tap on the face does what it did.
- **A tap on a location's bubble or on the banner under the header opens the map.**

## The banner under the header

hen, 2026-12-31: "remove the strip, show only banner with open map and stop sharing or start sharing. and all the faces that share." (Until then
a strip of the real map lay there, which folded to a line.) While anyone in the chat shares live, me too and also when only I do, one row of 48 dp lies
right under the header (`location-banner`), with a teal hairline under it (`LocationBanner`, `LocationBannerRow.kt`).

- **The faces of all who share** (`location-banner-faces`), overlapping, each ringed in their colour in the chat, the same as their path's: the first to begin first, I am last.
  Too many for the width: "+3" (`location-banner-more`), and I am still among those shown when two fit.
- **A short line** (`location-banner-line`): "Sharon · 400 m", of several the nearest to me; "3 sharing" while my place isn't known, "My location, live" when only I share.
- **Open map** (`location-banner-map`). A tap beside the buttons opens it too.
- **Stop sharing** (`location-banner-stop`, red) while I share there from this phone, at once. Else **Start sharing** (`location-banner-start`, teal): live for an hour in one tap; dimmed while my place is being found. Neither where I can't write, nor when I share from another phone of mine: only that one can stop it.
- **When it is narrow** (Hebrew, large text; `BannerFit`) the line goes first, whole, then faces, then Open map's words for its icon. The buttons never go.
- It stays with the keyboard up. It comes and goes in one move of 300 ms; the messages keep their place over the writing box. A call at the top hangs under it. It is part of the
  chat's own screen: not in the floating chat, not over a message's or a picture's page.
- **The options row and the pin on the options button stay**: the row has what the banner hasn't, the time left, the countdown with Keep going, and the sheet.

## Stopping by itself

For a share that goes by time. Two switches in that sheet, kept in TalkSettings, both on at first (hen hasn't confirmed that):

- **When we are in the same place** (`location-stop-met`): 50 m or less for 2 minutes. Everyone in the chat who shares or
  reports counts. The options' row and the notification count down, "Same place · stops in 1:40", with **Keep going** (`location-keep-going`), which
  turns it off for this share. A place vaguer than 100 m says nothing of being near.
- **When I get home** (`location-stop-home`): the phone joins the home Wi-Fi of Settings › Status, after having been away
  since the share began (a share begun at home isn't ended at once). With no home Wi-Fi chosen it is grey and says where to choose it.
- **When only one shares**, the other's phone compares the two places itself and sends back only "close" (under 100 m) or
  "same place" (under 50 m), never where it is: to the sharer alone when paired with them, else through the group. It does so
  with Talk on screen when location is allowed, and in the back only when Android allows it all the time (Settings › Status asks for that,
  not this). The sharer sees "Dana is close to you · less than 100 m" once per share in the chat, and on the map.
- **What it costs their phone** (hen, 2026-12-31: "will it drain the other phone battery if im sharing location?"): in the back it reads its place only while the sharer's places reach it
  (its connection is open, as with Stay connected), and by GPS every 30 s only when near. While everyone who shares with it is over 1.2 km away it reads one place a minute by Wi-Fi and cells, without GPS (`PlaceNeed.coarse`, `FAR_EVERY_MS`), and goes back to
  GPS from 1 km down (`FAR_M`, `NEARING_M`). The distance is the least it can be with how vague both places are, so ±500 m near the line means GPS. It also stays with GPS when it doesn't know where it is (no place, or older than 2 minutes) or how exact a place
  is, and from saying "close" until it said that it isn't any more: only a GPS-quality place says someone left. A new place of a sharer who comes nearer switches it at once.
  Someone who comes at driving speed can be said to be close up to about a minute later than before. With Talk on screen nothing is different.

## The map

`location-map`, over the chat, which is the drawer at its bottom ("The chat under the map"); back (`location-map-back`) folds that first when it is pulled up, then closes the map. North up (or turned with the phone, below), over the
streets, with a scale bar, each one's face with their circle and trail, my place (only
on my phone unless I share), a dotted line between us. It keeps everyone in view, and places glide from one second to the next.

- **Faces glide on** (2026-12-31, hen: "i want to feel that its live"; `Glide`): between two places of a live share the other's face goes on along the last heading at the last speed, on the map and in the
  bubble. Only from 0.5 m/s with a heading and a place exact to 100 m, for 20 s at most (nothing says in time that the phone that shares is gone), and never once they stopped or it ended. The next place comes before that, so the face never waits. A new place is reached through the next
  second, with no jump. Every number (distance, speed, ± m, Navigate) goes by the real place. It is worked out once a second with the screen on, also in battery saver; with Android's animations off the face steps each second.
- **Opened, it gets the whole way so far** (2026-12-31, hen: "when opening the map the full path should be sent to the chat"): first where they are now, then every
  second their phone saved, asked of it by this phone ("Saved paths") and drawn as their path (below), a point each 10 m (`LocationState.ways`). It goes to who opened
  the map, not to everyone: whoever opens it gets it. The newest 1000 places come first and then from further and further back; the path grows backwards, and what is drawn already doesn't move (`DrawnWay`). Opened again, or connected again, only what is new since comes; the same share is asked at most each 30 s. The banner under the
  header isn't an open map: it goes by the places that come with nobody looking, and asks for nothing.
- **Moved by hand** (2026-12-31): dragged with a finger, zoomed with two, it stays where it was left. **Fit everyone**
  (`location-map-fit`), over the card at the right, is there meanwhile: one move, and it follows everyone again.
- **A tap on a face, on the map or in the card, keeps them in the middle** (hen, 2026-12-31: "will i be able to tap on a user and the view will center its
  location?"; `location-face-<user>`, `-me`; `MapFollow`, `PlacesMap.centring`): at the zoom the map had, and from then on the map goes with them. Their pin's ring is teal, and the card's line, the arrow and Navigate are for
  them, one to one too; my own face centres on me, and the line is about me. A pinch zooms round them. It ends when the map is dragged (12 dp, so a finger lifted after a pinch doesn't
  end it), by Fit everyone, by a second tap on the same face, or when they stop sharing: the last three go back to everyone. In a meeting too, by the meeting's rows as well.
- **The compass** (hen, 2026-12-31: "add an option to rotate the map consistently with compass so i could navigate more easily, I'll point to that direction and procceed"; `location-map-compass`), a round button between Fit everyone and Paths: a
  tap turns the map with the phone, so what is ahead of it is up, and a second one puts north up again in one move. Off at first; kept on this phone for every chat (`TalkSettings.locationTurns`). Its needle always points north on the map; teal while on. A phone without a compass has no button.
  - Streets, faces, paths, circles, the meeting's flag and ways, the grid and the faces at the edge with their arrows turn together, about the middle of what the title and the card leave, where whoever is followed stays (`PlacesMap.turn`; MapLibre is told the same). Faces, the flag and Talk's own words
    stay upright. The street names are part of OpenStreetMap's pictures, so they turn with the streets and are upside down when walking south.
  - Everyone is kept in view as the screen stands, so the zoom changes a little as the phone turns; moved by hand or following someone it doesn't. Dragging, pinching, a tap on a face, Fit everyone and holding a spot to meet go by the screen, as with north up. Two fingers don't turn it.
  - It follows softly (two thirds of the way in 0.15 s) and stands until the phone has turned 3 degrees, so it doesn't tremble in the hand (`MapTurn`). By true north. The sensor (`Heading.kt`) is on only while the map is on screen.
  - My dot has a light ahead of it, up, meanwhile; my face, when I share, has none. The card's arrow points where to walk as the phone is held, as it did before; it now goes by the map's own turn, so the two agree.
  - The saved paths' map and the bubbles stay north up. On a screen narrower than 380 dp Paths is only its sign while Fit everyone is there.
- **Paths** (hen, 2026-12-31: "i want to see the path on screen without taping on the clock", "toggle user paths"; `MapPaths`): each one's whole path of the share that is on, a line in
  their colour in the chat (the deep shade its outlines and rings have, mine my bubbles'), the same as in the clock's view and an ended bubble (`colorsOf`), under the faces, with a ring where it began; on at first. A hold on a face in the card turns that one's off and on (its ring is dashed while it is off; `location-path-toggle-<user>`, `-me`, says "path shown" or "path hidden"), and
  **Paths** beside Fit everyone (`location-map-paths`) everyone's: all off when all show, else all on. Kept on this phone for every chat (`TalkSettings.locationPaths`). Off, the last of the way
  is the dotted trail. A path has 1000 points at most (thinned to every other one), and a stretch nothing was heard from is a straight line here; the clock's view dashes it and has every place. In a meeting they are drawn under the ways
  to the point, which have the same colours. Fit everyone fits the faces, not the paths.
- **Whoever is outside what shows has their face at the map's edge** (`location-edge-<user>`, `-me`; hen: "show his face at the edge of
  the map with an arrow about where it is"): on the line from the middle to their place, clear of the title and the card, in a ring with an
  arrow towards them. Several at one place move apart along the edge (`MapEdge`). A tap on it is a tap on their face: into the middle, and followed (until 2026-12-31 it brought them into view
  with whoever was already). On the map of saved paths, where nobody is followed, it still does that. The bubbles
  always hold everyone, so they have none.
- **How exact each place is, live** (hen: "i want to see each one accuracy live"): "± 8 m" in the card's line for the one chosen, me too, in the
  warning colour over 100 m (`HowExact`), and for everyone at once as their circle on the map. Each circle is to scale at any zoom, never smaller than 9 dp, so 5 m is seen too.

### The card

hen, 2026-12-31: "the list of participants panel is too big, how will it look in a group chat? suggest a way to make it more compact", then of three mocks "A. Faces in a row". Until then: a big arrow
and title, wide buttons, and a row for each. `location-map-card`; the rules are sharedLogic's `location/PeopleCard.kt`, Android's parts `ui/location/PeopleCardParts.kt`. It is as high for two people as for twenty.

- **The row of faces** (`location-card-faces`): everyone in the chat, who shares first, the nearest to me first, then who doesn't, I last; it scrolls sideways. Each (`location-card-face-<user>`, `-me`) has a ring in the colour of
  their path, and under it how far they are from me ("400 m"), "not sharing", or "Me"; their name while my own place isn't known. The one chosen has a soft halo and a bold label.
- **A tap** chooses: the line below is about them and, when they are on the map, it keeps them in the middle (a second tap shows everyone again; they stay chosen). **A hold** turns their path off and on. Until a face is tapped the
  nearest who shares is chosen, or I when nobody else does.
- **The line** (`location-card-chosen`): an arrow to them, relative to the way the phone points when it has a compass (read only while the map is open), else north up; "Sharon · 400 m" (`location-map-title`; a long name is cut, never the
  distance); and beneath it "38 km/h west · ± 8 m · getting closer · about 4 min" (`location-map-line`), "not moving", "updated 3 min ago" or "not sharing" ("less than 100 m" when their phone says they are close). From the last 10 s; the minutes only while
  getting closer. What doesn't fit goes, in this order: the minutes, getting closer, the heading (`ChosenWords`).
- **Round buttons** at its end (`CardAction`; each has its words for TalkBack): **Navigate** (`location-navigate`), which hands the place of the one chosen to the phone's map app (`geo:`), when they have one; **Meet** (`location-meet`); and red **Stop sharing**
  (`location-map-stop`) or teal **Start sharing** (`location-map-start`; hen, 2026-12-31: "i want to be able to to stop sharing or start sharing from full screen map"): the banner's button by the banner's rule (`ShareButton`), an hour in one tap, longer in the
  sheet. Stopping leaves the map open with the others on it, and my face becomes a dot only I see.
- **In a meeting** the meeting's own card is there instead, with Stop sharing beside its title; Join is what starts. In my last 50 m the line stands over it, for the one nearest to me.
- A location that isn't live opens the same map with its one place, its sender first among those who don't share.

## The chat under the map

hen, 2026-12-31: "in full screen map i want to be able to push voice and even send and read messages", then of three mocks "B. The chat as a drawer".
On the live map, a single location's and the saved paths' alike. The rules are sharedLogic's `location/MapDrawer.kt`; Android's parts `ui/location/MapDrawerParts.kt`.

- **Folded** (`location-map-chat`, 84 dp over the system's bar), as the map opens: a grip (`location-map-chat-grip`), the chat's newest message in the chat list's words (`location-map-chat-line`; "Dana: …" in a
  group, or what is wrong first: `ChatList.line`), its time, how many are unread (`location-map-chat-unread`), and **Push** (`location-map-chat-push`): the chat's own, in its one size with its camera and lock halves (as
  over a live film: `PushAlone`), so held it talks and let go on a half it goes on hands-free, and the teal microphone stops. Not there where I can't write, nor with **Show talk button** off for this chat (but while a push of mine goes out).
- **Pulled up** (`location-map-chat-open`), by the grip or the line pulled or flung, or a tap on either: the chat itself on 0.6 of the screen, with its list, writing box, +, options button and Push. It is the very chat screen,
  laid out in the drawer and drawn over the map, so its place in the list and what is being written stay; only its header and banner are gone (a thread's page keeps the header, for its way back).
  The map above stays live and is fitted anew over it.
- **Back** folds it first, then closes the map; what is open in the chat closes before that: +'s tray, my faces, the reply box, a thread, a selection, a sheet (`SafeBackHandler`: whatever opened last). Folded, Back is never for anything in the chat. Pulled down, or a tap on the grip or the card's line, folds it too, and the keyboard goes.
- **With the keyboard up** the drawer grows, so 320 dp of chat stay over the keyboard, but never over the map's title. Where that leaves the map less than 110 dp, the card, Fit everyone and Paths go until there is room.
- **The card** stands on the drawer. Pulled up it is one line (`location-map-card-line`; `MapCard`, `MapCardLine`): the arrow and the one chosen, "Sharon · 400 m · 38 km/h · ± 8 m", in a meeting "All together in about 12 min", on the saved
  paths the share's time; a tap folds the chat and the card is whole again. Fit everyone, Paths and the clock stay. Whole, it is never higher than its room and scrolls.
- **What is read**: only what comes, or waits, while the chat is pulled up (`MapDrawer.covers`, `Messaging.coverChat`). Folded, a message changes the line and the count, with no notification and nothing over the map; its writer isn't told
  it is read, or that I look at the chat; a push from the folded drawer reads nothing either. Pushes play as in the open chat.
- **Whoever talks** has a teal ring and a small microphone on their face on the map, at its edge too (`location-talking-<user>`, `-me`; `MapTalkers`).
- **A location's bubble tapped in the drawer** opens no second map: whose it is goes into this one's middle and is followed, the chat still pulled up. An ended live share shows its paths in this map's place, and Back returns to the live one (`MapOpens`).
- The call at the top hangs under the map's title.

## Streets

hen, 2026-12-31: "there is no map, integrate open street map".

- **Where they come from**: OpenStreetMap's standard tiles, `https://tile.openstreetmap.org/{z}/{x}/{y}.png`, up to zoom 19, drawn by
  MapLibre (`org.maplibre.gl:android-sdk`). `MapStyle` (sharedLogic) is the one place that says so. **The plan** is the owner's own server
  instead: one vector map file (PMTiles) over the app's mTLS connection, so nobody outside learns even the area.
- **MapLibre draws the streets and nothing else.** Faces, circles, trails, paths, edge faces and the scale are Talk's, over them,
  as before. The shared `PlacesMap` alone says what a map shows (fit, follow, drag, pinch), in the tiles' own projection (`Mercator`,
  `MapCamera`); MapLibre's camera is put there with every change, with no gestures or moves of its own. North is always up.
- **The dark theme** has the same tiles turned dark: light for dark, with the hues turned back, so water stays blue.
- **Where there is no tile the grid shows**, as before there were streets: while they load, without a network, with the switch off, and
  when a map shows the whole earth from top to bottom.
- **The full map and the paths' map** have a live view (`location-map-streets`). **A bubble has a picture** (`location-bubble-streets`,
  `MapSnapshotter`), as a chat can't hold a live map for each: made one at a time, kept in memory, 16 dp bigger than the bubble on each side so its map can move a
  little over it, and made anew when it moved by over 8 dp, at most every 5 s (`Streets`). One that failed is tried again after 30 s.
- **"© OpenStreetMap" stands on every map with streets** (`location-map-credit`), at its bottom end, over all else on it; on the full maps, over the
  card with the scale and Fit everyone above it, a tap opens openstreetmap.org/copyright.
- **What OpenStreetMap learns**: this phone's internet address and which tiles it asked for, so the area looked at. Never whose place it is, or
  how many. A plain client asks (`StreetMaps`), with the system's trust: not the one with this phone's certificate for our server; it names the
  app as their [tile policy](https://operations.osmfoundation.org/policies/tiles/) asks (`Talk/<version> (Android; com.chencohen.ptt)`),
  and refuses any other host. Only tiles on screen are asked for, none ahead; they are kept in the app's cache folder (MapLibre's own, for as long as their
  headers say). MapLibre's log is off, as it would name the tiles.
- **A covered private message asks for nothing**: its bubble has no map until it is uncovered.
- **Settings › Privacy › Street maps** (`privacy-street-maps`, `TalkSettings.streetMaps`), on at first. Off: the grid, and nothing is asked for.

## Meeting

hen, 2026-12-31: "everyone will walking or drive to the closest position to all of us and meet in the middle … we all know the
shared route". One point for everyone who shares live in the chat, each one's way there, and everyone sees every way. Code: sharedLogic `location/meet/`.

- **Meet** (`location-meet`) stands on the map's card while I share live there and someone else does. The phone it is tapped on is the
  meeting's **planner**. A small line in the chat says "Dana started a meeting" (`location-meet-chat-line`), with **Join** (`location-meet-join`; on the map
  `location-meet-join-map`) for who doesn't share there: live for an hour, and in it. Everyone who shares live is in it; who stops sharing leaves. No phone rings for it.
- **The point** (`MeetingPoint`) is where the last one to arrive arrives soonest; of two such, the one with the smaller sum. Looked for among everyone's own
  place and places each tenth of the ways between them (25 at most; the ways between the 10 pairs furthest apart), by the route planner's table of times and
  each one's way of moving. The planner's phone alone does that and tells the others.
- **It stays put**: looked at again each minute, and when someone comes, leaves or moves another way, it moves only if the last one arrives 2 minutes and a fifth sooner,
  and never while someone arrives: in the last 150 m of their way, having come 150 m nearer to it since it is there. Who only stands at the point holds nothing up
  (2026-12-31: it was stuck at 12 minutes where one of us stood, with one of 6 to be had). When someone comes, leaves or moves another way it is looked at afresh, though someone arrives.
- **By hand**: whoever is in it holds a spot on the map and taps **Meet here** (`location-meet-here`). It moves there for everyone, "Chosen by Dana", and stays until someone taps
  **Best point again** (`location-meet-auto`). Each such tap has a higher turn, so what the planner worked out meanwhile doesn't undo it (`MeetPoint.over`).
- **Walk or Drive** (`location-meet-mode`: `location-meet-walk`, `-drive`): Drive by itself after 20 s over 15 km/h, until I choose.
- **My way** is planned by my own phone and its line is told to the others, who only draw it. Planned again when I am 40 m off it for 10 s (`OffRoute`), when the point moves, or
  when I move another way; what is left of it is read off the line as I go. What is left goes to the others each 10 s, the line when it changes and each 30 s; between those their phones count it down along the line by my live place (`MeetWay.at`).
- **The map**: a red flag at the point (`location-meet-point`), what is left of each one's way in their colour, mine thicker and on top; all of it in view. With a face on the point the flag stands over it, on a pole behind the faces (`FlagOver`), in an ended bubble too. The card
  (`location-meet-card`): "All together in about 12 min" (`location-meet-title`; the longest), under it who chose the point and "No roads yet" (`location-meet-line`), and a row for each
  (`location-meet-person-<user>`, `-me`), the last to arrive at the bottom. In my last 50 m the arrow and the distance are there too, to the one nearest to me.
- **Open in Waze** (`location-meet-waze`), when I drive; once tapped it is gone until the point moves.
- **It ends** when everyone is within 50 m of everyone else for 30 s ("You're together"), by the planner's **Stop meeting** (`location-meet-stop`), or when fewer than two share. The map says so
  for a minute (`location-meet-over`) and the chat has a line. The shares go on until they end by their own rules.
- **When the planner's phone stops sharing, or is silent for 90 s** (it says each 20 s that it is there), the smallest user id of those who share and are heard from goes on, as the
  next term (`Meeting.next`, `hear`). Two who tap Meet at once: the first stays, everywhere.
- **Kept**: the points with their times and each one's routes, with the paths of the shares that were in it (`KeptMeet`), so asked for with them. An ended bubble and the
  paths' map show the flag (there where it was at the moment shown).
- **No roads yet**: what plans is a `RoutePlanner`, given by the platform (`AndroidPtt`, `IosPtt`): on Android `RoadPlanner`, over the roads on the phone (below), on iOS
  `StraightPlanner` for now. While a phone has no roads its way is straight and dashed, and a point its phone works out is in the middle by everyone's speed (5 km/h on foot, 40
  driving). The same stands in when the planner finds no way, fails or takes over 20 s, but a point found by the roads isn't given up for it. Roads that come in the middle of a meeting are used at once.
- **Private messages**: a meeting goes by the shares it is made of. Its lines in the chat are its starter's share's, and the flag is each share's own: covered with it. The live map shows it with the
  live places, covered or not.

## Roads

hen, 2026-12-31, chose that the ways are worked out **on each phone**, which downloads the roads once from its own server (push-to-talk-server-go `docs/roads.md`): OpenStreetMap's roads
of Israel and Palestine, some hundreds of megabytes, new each month. The server hands everyone the same file and learns no place; nobody else is asked anything.
Code: sharedLogic `location/meet/RoadData.kt` (`Roads`, when they are got), `RoadPlanner.kt`, `ValhallaJson`; `androidMain/location/AndroidRoads.kt` (the file, and Valhalla over it by `valhalla-mobile`).

- **When**: only once a meeting I am in needs them, or by a tap; never else. On Wi-Fi they come by themselves. On mobile data the card asks first, with the size: "Roads: get the streets' data
  (N MB)" and **Get** (`location-roads-ask`, `location-roads-get`). A download that came by itself stops when the Wi-Fi is gone, and asks; one that was tapped goes on.
- **Coming**: "Getting the streets: 40 of N MB" with a bar (`location-roads-progress`) and **Stop** (`location-roads-stop`), which throws away what came. Then "Checking the streets…" (`location-roads-checking`).
- **A cut download goes on** from where it was (`Range`), after 1 to 30 s, and by the next minute of the meeting, or a tap, when that didn't help; also after the app was closed.
- **Checked** by the SHA-256 the server told before anything reads them. What is wrong is thrown away, got once more, and then only by a tap. 200 MB of the phone stay free.
- **A newer version** is looked for each hour of a meeting and when Settings open; on Wi-Fi it comes in a meeting without a word and takes the old one's place, on mobile data only by a tap in Settings.
- **Settings › Privacy › Roads for meeting** (`privacy-roads`): their size with **Delete** (`privacy-roads-delete`), or **Get**, or **Update** (`privacy-roads-get`). Deleted, they come again only by a tap.
- They are in the app's own storage, out of any backup, and read in place. Valhalla is opened when a way is first asked for and closed 5 minutes after the last.
- The Valhalla in the app and the one that makes the file are the same version (gradle/libs.versions.toml, the server's `roads.yml`): raise both together.

## Saved paths

hen, 2026-12-31: "i want to be able to see the path of each member after the share is over, save path with time, save all
location information".

- **Everything is kept.** `PathBook` (sharedLogic) keeps every place of a live share in the encrypted store
  (`Spaces.LOCATION_PATHS`), unthinned: its time, place, accuracy, speed, heading, altitude, and how exact each of those is. My
  own phone keeps each fix it reads, one a second, also those too near the last to be sent. The bubble's short trail stays as it was. My places are written together every
  5 s (one piece of 200 places, about 4 KB), so an app that is killed loses those seconds at most; the end of the share writes the rest.
- **When a share ends, its whole path goes to everyone in the chat** (hen: "when ending the sharing the path should be updated"), one to one or a group, with nobody
  asking and no push: Stop, its time, stopping by itself, deleting it for me. Only what the chat wasn't sent yet, in pieces of 1000 places; a phone that is off gets
  them from the server's queue. What couldn't go (no connection, the app closed) stays owed (`PathBook.owed`) and goes with the next connection. A share whose time passed while
  the app was killed ends, and sends its path, when the app next runs.
- **Its size**: an hour, 3600 places with all Android says of each, is 4 messages and 72 KB, 20 bytes a place (the server takes 256 KB in one); 8 hours about 580 KB. The store holds as much.
- **As long as its message.** Deleted for me, my copy goes (once Undo has passed); deleted for everyone, everyone's does; so does a
  chat's with its messages. A single location (never live) has no path.
- **In an ended bubble** (`BubblePaths`): the paths are read and the map worked out off the screen's thread, without the points
  nearer than 1.5 pixels to the last one drawn, and the last 40 maps are kept in memory; the grid shows for the moment the first time takes. It is made
  again when more of a path comes from another phone (`LocationState.pathsCame`, once for pieces that come together), or when whose shares are in it changes.
- **What a phone lacks it asks for** when the paths are on screen, on their map, on the live map or (once while Talk runs) in a bubble: only the phone that shared has them whole. A share that
  ended under 20 s ago isn't asked for yet, as its path comes by itself. The ask says until when
  this phone is whole already, so an ended share is asked for until it is complete, then never again. The answer comes in
  pieces of 1000 places, to the one who asked when the two are paired, else through the group; both wait for a phone that is off. An answer
  is taken only from the share's own writer, and given only to who reads the chat. If that phone is gone for good, or the share is from
  before paths were kept, what came live is all there is ("No path is kept here", `location-path-none`).
- **A tap on an ended share's bubble opens its map on the paths** (`location-path`; back `location-path-back`): everyone who shared
  at an overlapping time, each with their line in their chat colour (mine my bubbles'; in a group with no colours chosen, each
  another one), a ring where it began, a dot where it ended, their face on it. For over 60 s with no place the line is dashed. The
  pin at the top (`location-path-navigate`) takes the share's last place to the phone's map app.
- **The time bar** (`location-path-time`, the clock over its thumb `location-path-clock`): dragging it moves every face to
  where it was. Play (`location-path-play`) runs it 30 times as fast. It goes left to right in Hebrew too, as a clip's does.
- **The card**: "21:08 – 21:31 · 23 min" (`location-path-when`); one to one, how far apart the two were at that moment (`location-path-apart`); for each
  (`location-path-person-<user>`, `-me`) the whole way and the average speed in motion ("3.4 km · 18 km/h on average"), and at that moment "1.2 km so
  far · 42 km/h · heading south-west · ± 8 m", how exact their place was then. Standing, a fix wanders: a step counts once it is over 5 m and over half its accuracy. Up to 3 minutes between two places within 20 m is standing still, and no gap. A gap's
  way counts as gone, in a straight line, but not in the average.
- **While live**: the clock button on the live map (`location-map-history`) shows the same of who shares now, its end following now; back returns to the live map.

## On the wire

`Content` 54 `location` (with the text for older apps), 55 `place` (a live place or a change, by the message's id; field 7 of both, `ends`: 0 its time, 1 home, 2 together, unknown is its time; field 8, `back`: with 1, back home), 56
`mapOpen`, 57 `near`, 58 `pathAsk`, 60 `meet` (the whole meeting each time), 61 `meetWay` (a way as a polyline of six digits, and what is left), 59 `path` (columns of steps, about 20 bytes a place); a place also has its altitude and the accuracies as optional fields; all inside the ciphertext, `PushKind.NONE`. The server needed no change and sees no coordinates.
