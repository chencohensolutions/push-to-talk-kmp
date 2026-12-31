# Style: the rules every screen follows

Journal's look, copied from journal-client-kmp's `docs/screens/style.md` and cut down to what this app has. New
screens follow these rules; a screen that breaks one is a bug. Android code is in `ui/style/`: `LibraryStyle.kt`
(colors, type, shapes), `LibraryIcons.kt` (icons), `LibraryButtons.kt` (buttons), `LibraryPages.kt` (pages, empty and loading states),
`LibraryMessages.kt` (the message bar) and `LibraryChrome.kt` (the Offline pill, the tabs, cards and rows). The names
stay Journal's so the two apps can be compared side by side.

## Colors

One palette, light and dark (`LightLibraryPalette`, `DarkLibraryPalette`). Material's colors are built from it
(`materialColors`), so every Material piece (text fields, switches, default buttons) matches. There are no wallpaper
(Material You) colors: `TalkTheme` is `LibraryTheme`, and enrollment looks like the rest. Every screen follows the
system's light or dark theme.
In the dark theme a chat's page (the floating chat's too) is WhatsApp's dark background, `#0A1014` (`LibraryPalette.onChatPage`;
2026-12-22, hen); what is raised on it is the app's.

| Color | Is for | Never for |
|---|---|---|
| Pink (`Inverse` / `OnInverse`: orange-pink (coral) #E9504F with white, in both themes) | The one main action of a screen (later the talk button), the selected tab, text actions, the profile circle, the new-chat pencil | |
| Teal (`Accent`) | "Live" and progress: a running step, a check, later someone talking | Buttons and links |
| Red (`Error`) | Actions that leave, remove or revoke (not the floating bar's call button: calm grey, or the other person's colour, 2026-11-30) (Register again, Block, Remove contact, later Revoke device), failures | Anything that only changes a setting |
| Orange (`Warning`) | Warnings: the Offline pill's cloud, the rejected card's mark, "Can’t reach your server right now", "Safety number changed" | Links and buttons |
| `Muted` | Second lines, notes, section labels, outlines, a control that isn't there yet | |
| `Raised` | Cards and tiles on `Background` | |

The call's time chip on the card (`LiveChip`, its handset and time `OnLiveChip` #06201E; 2026-12-09, hen: "on light
theme, the teal colour with the black text seems too dark, make the teal brighter"): a clear light teal #6FC8BD on the
light page (8.7:1 with its ink; the deep teal was 2.3:1), the deep teal on the dark page as before. Its ink follows the
theme (2026-12-09, hen: "dark teal with white text on dark theme and light teal with black text on light theme"): #06201E
on the light teal, white on the dark teal #1F5F5B (7.4:1). One pair (`LiveChip`/`OnLiveChip`) for the app, the floating
window, the lock view and the UI lab, which all draw it with CallItems.

Material mapping: primary = Inverse (onPrimary = OnInverse), secondary and tertiary = Accent, surface and background
= Background, surfaceContainer* = Raised, onSurface = OnBackground, onSurfaceVariant and outline = Muted, error = Error.

- **My chat bubbles** (2026-11-23, hen: option C, deep teal; `LibraryColors.Mine`/`OnMine`): `#163A36` with text
  `#DFF3EF` in the dark theme, `#D3EEE9` with `#0E2B28` in the light one; their time and ticks at 60%. In the
  conversation and the quick-reply window; received bubbles stay as they are. A draft (mine or theirs, live typing)
  keeps its outline (mine coral), and mine fills into the teal bubble on Send. Coral stays for the talk button and
  actions.

## Buttons

- **PrimaryButton**: filled ink, full pill. One per screen or card: Get started, Continue, Register phone, Open
  Chats, Register again. `destructive = true` makes it red (only for leaving, removing or revoking).
- **SecondaryButton**: outlined ink, full pill. A second action (Scan QR code, Paste link), or a card's action under
  its body.
- **TextAction**: ink semibold text (red when destructive): actions inside a row ("Change", "Copy", Cancel). Never
  teal or orange.

## Cards on home

A card on home is one `HomeCard`: `Raised`, a title, one line, one ink action. Phase 1 has one: Register again, with a
small warning mark, when the server refuses this phone. Nothing shows on home while all is well.

## Type

Named sizes in `LibraryType` (`LibraryStyle.kt`); no hand-typed sizes. A call may still set its own weight or color.

| Style | Size | Weight | For |
|---|---|---|---|
| ScreenTitle | 30 | bold | "Chats", "Calls" |
| PageTitle | 22 | bold | A page's title (`TitleBar`) |
| SectionLabel | 13 | semibold, Muted | The label over a settings card (`SectionTitle`) |
| RowTitle | 16 | semibold | A row's title, the profile circle's letter |
| Body | 14 | | Text, messages |
| Caption | 13 | | Second lines, notes (`PageNote`) |
| Small | 12 | | Badges and counts |
| Tiny | 11 | | The smallest |

Nothing is drawn below 11 sp. Text fields keep their own sizes.

- **A header's edge** is a 1-px hairline in the outline variant, on the screen's own background (no tinted band;
  2026-11-25, hen chose A).
- **In the chat, edges show only while something is under them** (2026-11-26, hen): the header's hairline, and the one
  on the top edge of the solid strip behind the chat's buttons, fade in over 200 ms while messages are scrolled under
  them and out when none are.

## Motion

- **Combined changes move together, in one move** (2026-11-25, hen: "every combined animation in the app should be in
  one move unless otherwise specified"). When several things change at once (an item's size, its position, others
  making room, an item coming or leaving), they animate together over the same time, about 300 ms with an ease:
  never in steps such as grow-then-recentre, snap-then-slide, or one leaving and then the others gliding back.
- **Pills merge and part in one move** (2026-12-01, hen: "nice animation when two pills are merging into one or one
  leaves"). Two hands-free sides, a video among them, become one pill: both frames glide until they abut in the same
  300 ms and curve (`VideoPill.joined`; the survivor of a split re-centres in one move), their shells and shadows fade as the
  one pill's (grey, shadow, clock, names) comes in, the voice's face fills; a held push beside a standing video is a
  guest that comes and goes without moving it (`LiveItem.guest`).
- **One thing changes, it doesn't swap.** A voice pill becoming a video box is one element whose frame grows (centre
  and top edge fixed), not a pill going and a box coming; an item that stays live across a short gap (voice into
  video) never leaves and comes back.
- **The call-ended pill** (2026-12-01, hen; talk.md; since 2026-12-09 drawn by the call pill): the joined pill narrowing round my face, his face sliding out
  and fading, my face gliding to the middle and the clock cross-fading into the crossed microphone are one move (the
  row's 300 ms and curve). 2 s later, or on a tap, the pill leaves up past the screen's own top edge in one move, past
  the chat's header too. It is the one live item in the chat drawn over the header on its way out.
- **A pill opening into a video is even all round** (2026-12-01, hen, from a recording: it must feel symmetrical,
  without jumping, in one move). The picture is not its full size sliding to its place: it fills an opening inset
  from the growing frame by the same amount left, right and on top in every frame (`VideoPill.opening`, scaled to
  cover it, never stretched), so the grey rim grows with the frame; back into a pill the same. My own box shows no
  large face while its picture is a moment away (it opens on the camera's first frame): only if there is still none
  0.7 s later.
- **The clock comes with the video** (2026-12-01, hen): a push locked on video shows no clock on the voice pill it
  still is while the camera opens; the clock appears as the pill opens into the video, in that one move
  (`MyPush.clockOnVoicePill`). The box opens once its picture can be seen as it grows (`myVideoReady`): with a talk room, when the room's own track
  carries the camera (the camera's first frame comes before the lock, and the camera is set up anew at the lock);
  without one, at the camera's first frame. So picture and clock come in together. No timer and
  no lock opens it: a camera that never gets there never grows the box.
- **A video that stops.** Mine: sending ends at the press, my box goes up showing my camera live, and the camera
  closes after. Theirs: their picture fades to black while their box goes up, in the same move (2026-11-25, hen).
  Their pill stays only about 1 s after their burst ends (a video may follow a slide up), never 3 s.
- **Geometry doesn't depend on the language's direction.** Positions are worked out left to right and the language's
  order (theirs at its start side) is chosen explicitly, so Hebrew mirrors the order, never the motion.
- **Placed by number, not by a row.** Things that move together (the live row's pills and boxes) are each put at a
  place worked out from all of them (LiveLayout) and moved there by one clock (LiveMotion), not laid out by a row or
  an arrangement with its own enter and exit animations: those animate each child by itself and mirror in Hebrew.
- **Several at once is still one move** (2026-11-25, hen, several talking in a group): one joining or leaving, a
  fifth pushing out the quietest (the rest closing up), boxes narrowing from one to four, pills turning face-only:
  all are the same single move, every size worked out before it starts.
- **A shadow is its item's own, in its shape** (2026-12-09, hen: "the shadow seems rectangle for a brief time"). An
  item that moves or fades draws its fade, its shadow and its clip in one layer with its own rounded shape
  (`callLayer` in the app, `labLayer` in the UI lab), so the shadow is the rounded outline at every frame of the
  move. A shadow drawn in a layer under a fading one was cut to that layer's rectangle while it faded.
- **A push pill that goes hands-free only reshapes** (2026-12-09, hen: "when going from push to hands-free voice the
  animation seems to flicker"). The person keeps their item from the push pill to the call's pill or card, and the
  call's grey shell grows out of that very pill, round and seen, and shrinks back into it the other way
  (`CallMotion.becomes`), never growing from a point over it or fading in under it (CallMotionTest).
- **No size guessed and corrected.** A box grows straight to its final size (its picture's shape known before it
  grows), so it never moves a second time.
- **What comes with a move is in the move** (2026-11-29, hen: "fix animations", from a screen recording). A mark that
  appears as its frame widens (the hands-free handset in a voice pill) is as far in as the frame has widened, frame
  by frame, carried by the same clock (`LiveRect.mark`), never switched on and then uncovered; an item sent away
  leaves as it looked. A chip under the row, the bar's slide targets, Push growing into Stop: the same 300 ms and
  curve as what they come with, never a shorter fade beside it. A cross-fade between two of the same colour keeps the
  one underneath whole until the one above is all there, so the colour never thins on the way.
- **An overlay window never moves by Android's hand.** A floating window whose frame follows what it shows turns
  Android's own window move animation off (`setCanPlayMoveAnimation(false)`): otherwise the window slides to its new
  place while what is drawn in it is already there, and everything in it jumps and slides back. When the window
  itself has to travel (the floating row to where the videos rest), it does so on the items' curve and clock
  (`LiveGlide`), begun with their move.

## Saying what is sent

- **Only when the UI says it's transmitting, then transmit** (2026-11-25, hen: "when sending video or voice, only
  when the UI says it's transmitting, then transmit"). A press that waits for the floor is shown as waiting and
  sends nothing; offline is shown as not sending. The other way round too: nothing claims to be live ("You're both
  live", a live pill or box) for a side whose voice or picture isn't actually going.

## Shapes

`LibraryShapes`: cards and sheets 16 dp (`Card`, `Sheet`), tiles inside a card 12 dp (`Tile`), controls a full pill
(`Pill`: buttons, the tabs, the Offline pill). Round things (the profile circle, the pencil) are circles.

## Pages

- A settings-style page is `SettingsScaffold(title, back) { … }` (`LibraryPages.kt`): the page color, the scroll,
  room for the system bars and the floating `TitleBar` (back and the title in PageTitle). Settings uses it, and so
  will every page under it.
- Its sections are a `SectionTitle` over a `SettingsCard` of `InfoRow`s with `RowDivider`s between them.
- Intros and notes on those pages are one `PageNote`: Caption, Muted, 32 dp from the sides.

## Empty, loading, unreachable

- `EmptyState(text, actionLabel?, onAction?)`: a muted line, centered, with an optional outlined button under it.
  Chats and Calls put their line icon over it.
- `LoadingState()`: a small spinner with "Loading…" under it, centered.
- `UnreachableState(onRetry)`: "Can’t reach your server right now." with Try again.

The same paddings everywhere (32 dp).

- **The writing pill** (2026-12-21, hen; conversation.md): the chat screen's writing box is a pill with rounded
  ends, its icons inside it, in the writing bubble's colours: the page's `Background`, dashed in my bubble's colour while
  resting, its solid outline and light tint while writing (hen the same day, after a solid `Raised` pill with no outline:
  "i want the textbox to look like a bubble as before", "the colors"). +'s tray over it is a `Raised` card: what shoots
  is buttons filled with pink, orange (`ChatHuesDeep`) and Series' teal, white icons and words, in both themes; what sends is quiet tiles
  (`OnBackground` at 6%) with only the icon coloured (violet, blue, Location's teal). The one place the chat colours are not a chat's own.

## Icons

Icons in `LibraryIcons` (`ui/style/LibraryIcons.kt`, 24 dp): no typed characters as icons, no Material icon set,
and no Signal icon or artwork. Person (the profile circle before the server says who this is), Chat and Call (the
tabs' empty states), Edit (the new-chat pencil), Scan (scan a QR code), Shield (a verified safety number) and Block
were added for this app; the enrollment wizard's own (Server, QrCode, Paste, Error, ArrowBack) live there too.

The fine style (2026-11-27, hen: "make all icons in the app with the fine details as the app icon"; the approved
sheet is `docs/screens/mocks/ui-icons/ui-icons-fine.html` on `ux/fine-icons-spec`, its layers in `build.js`). Like the
app icon (a front shape, a softer one behind, a thin light edge, one solid part), each icon is ONE tint, the one
`Icon(tint = …)` gives it, at a few strengths:

- **Line.** 1.75 wide (1.5 for small marks), round ends and joins, corners 2.5.
- **Soft fill.** Every closed body is filled with the tint at 8% (light page), 10% (dark), 14% white on coral
  (`IconsOnAccent { }`, around white icons on coral or other strong fills: the Push button, a call's round buttons).
  The strength follows the page by itself (`IconStrength`, `LocalIconStrength`).
- **Solid part and inner edge.** One small part may be solid (the mic's head, the camera's lens, the bell's clapper,
  the server's lights, the pencil's tip), and a 1-unit line runs inside the body, top left, at 30% / 35% / 40%.
- **Off.** A crossed-out icon has no solid part and a gap around its bar.
- **Plain ones stay plain.** Arrows, chevrons, Close, Plus, Check, Expand and Flip only got the new weight.
- **Second colour, six icons** (`FineIcon(icon, …, key = colour)`): only the solid part takes it, only where it means
  something. Mic and Video teal while on in a call (`IconLive`: #1F5F5B light, #5CC1B5 dark); Trash's lid red in the
  chat's delete bar; Talk and Call teal while live, Bell coral for an urgent push, where such a place shows them on
  a plain page. Everywhere else they are one tint like the rest.

The floating bubble's and the widget's icons (`res/drawable/ic_bubble_*.xml`, `ic_widget_mic.xml`) are the same
layers in white at the on-coral strengths; `ic_notification` stays a flat silhouette (the status bar draws only alpha).

QR codes (`ui/Qr.kt`, ZXing, as journal) are drawn black on white in both themes, on a white tile with 8 dp corners;
they are scanned with Google's code scanner from Play services (no camera permission).

## Messages

No toasts and no AlertDialogs. One `MessageBar` (`LibraryMessages.kt`), hosted once by home (and once by
enrollment) above the bottom controls: an ink bar with the text, an optional action and a close button. Screens post
to `LocalMessages`. A plain note goes after 6 s; one with an action stays until dismissed.

## Words

- **This phone**, not "this device", in the app's own strings; enrollment and Settings' device rows keep
  "device", the server's word.
- **Register again** is the one name for enrolling anew, on home's card and in Settings.
- Curly apostrophes (’) in `values/strings.xml`.
- Screens, flows and gestures follow Signal's messenger pattern; no Signal name, icon or artwork.

## Hebrew and right to left

- English (`values/`) and Hebrew (`values-iw/`, Android's folder name for Hebrew; it also serves `he`). Every string
  added in English gets its Hebrew in the same commit. `res/xml/locales_config.xml` lists both, so Settings > Apps >
  Talk > Language picks one apart from the phone's language.
- Native Hebrew words, no loanwords (שרת, קוד רישום, תעודה, מספר ביטחון). 2026-12-06 (hen): התכתבות for chat,
  יישומון for app, דוא״ל for email, מרשתת for internet, דמותן for avatar, מצב for status, סרטון for clip, קירוב for
  zoom, רשת אלחוטית for Wi-Fi, מעצמו for automatic, צילום עצמי for selfie. Kept: וידאו, מיקרופון, מודל, טקסט, מדיה,
  טלפון, קוד, and names (Talk, Android, Google Play, QR). An Android setting is quoted in Android's own words. Buttons and steps in the infinitive
  (להתחיל, סריקת קוד QR, שליחה) and other text phrased so it addresses nobody as a man or a woman (״אין לך חיבור״,
  not ״אתה לא מחובר״). Gershayim and geresh are the Hebrew marks (צ׳אט, דק׳), not quotes.
- Never a slash form (2026-11-30, hen): no ״כותב/ת״, ״מקליד/ה״, ״את/ה״, ״מדבר/ת״, anywhere (messages, headers,
  notifications, settings, the widget, the car). Words about a person take their form when it is known: a string `x`
  has `x_m` and `x_f` (and `x_many` for several) beside it, and `Gendered` (iOS: `LG`) picks one by the contact's gender
  through `Gender.variantKey` in the shared logic (`Gender.pick` for a choice in code). The neutral `x` is what shows
  when it isn't known, so it is worded without a gendered verb: a noun or an impersonal phrase (״הקלדה…״, ״כתיבה…״,
  ״%1$s: כתיבה בשרשור״, ״%1$s בדיבור״, ״אצל %1$s לא שומעים עכשיו״). Words to the user themself follow their own setting
  on Android 14+ (`values-iw-masculine`, `values-iw-feminine`); their neutral is impersonal too (״אני״ on my own tile,
  ״להראות מתי לא שומעים אצלי״).
- Plurals give `one`, `two` and `other` (and `many` as `other`): ״חבר אחד״, ״שני חברים״, ״%d חברים״.
- Screens are right to left as they are (`android:supportsRtl`): padding, alignment and shapes use start and end,
  never left and right. Back and the row chevron are mirrored (`mirrored = true` in `LibraryIcons`); icons whose
  meaning doesn't flip (the pencil, QR, search) aren't. As in Hebrew messengers, your own bubbles sit at the end, which
  is the left.
- What is read left to right stays so: the server address, the enrollment and invite codes and email fields
  (`TextDirection.Ltr`), the safety number's groups (laid out left to right), and IDs and versions inside a
  Hebrew sentence, wrapped in FSI/PDI marks (U+2068, U+2069) so their dashes and brackets don't move.
