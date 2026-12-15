# Your picture

Settings › Account › Your picture (the own face in the top corner of home opens Settings), and once after enrolling (or after updating to the version with pictures), before
home. A phone that just joined offers it in Get ready instead, as its first step, Your avatar
([enrollment.md](enrollment.md), "Get ready"). See docs/design.md, "Pictures".

- **Before a photo:** the current picture (or a letter circle), a line on what it is, **Take a selfie** (the camera app,
  asked to start on the front camera) and **Pick a photo** (the photo picker), and the privacy line: drawn on this phone,
  the photo never kept or sent. Onboarding adds **Skip for now**; it never blocks, with or without a network.
- **After a photo:** the face drawn in the one style (Soft; 2026-12-06, hen: "use only the first style, remove the
  other styles"), one large tile split light and dark down the middle, so the cut-out shows on both themes. It shows
  a progress ring while its model downloads, a spinner while it draws, or "Needs the internet once". Nothing to pick.
  Since 2026-12-14 it is the passport portrait (docs/design.md): a face and a little neck and shoulders, transparent
  around. While it comes the tile shows a ring and a muted line under it (hen: "can i see progress when phone generate
  the image?"): "Getting the face models, once: 40%" (1.7 GB, only the first time), "Reading the face…", "Drawing,
  step 3 of 6" (the ring fills by step), "Cutting it out…". When it can't be drawn, the old drawing shows instead.
- **Use this picture** saves it and sends it to contacts and groups, end to end. Take a selfie and Pick a photo stay
  below to try again.
- No face in the photo: a red line asks for one with the face clear and facing the camera.
- **Many faces** (2026-12-07, hen): the photo whole, a white ring on each face, and "Tap the face to use" ("Tap Dana's
  face" for a contact). A face too small to draw has a dashed ring; tapping it says so. After the drawing,
  **Another face** goes back to the same photo's faces.
- Every face is framed the same: eyes level, at the same height and the same distance apart (docs/design.md).
- A turned face is drawn as the photo has it: turning it to the camera is gone (2026-12-15, hen: "remove the turn
  face feature, it is not working good"; it bent the face, docs/design.md, "Looking straight"). A head turned past 40°
  gets a muted line under the drawing: "The head is turned a lot. A photo facing the camera looks best."
- The prompt box starts with "cartoon man cute" / "cartoon woman cute" (the user's own gender; "person" when not set),
  the things to avoid empty, and the dial at Like the words (2026-12-15, hen).
- Draw again keeps the face (and its expressions) on screen until the new one is drawn, then crossfades to it; the
  progress (download, then the drawing's steps) shows under the picture (2026-12-15, hen).
- Each face drawn for the photo is kept (up to 12): once there are two, a row of small circles under the face shows
  them, the one shown ringed; a tap shows that one again, with its expressions (2026-12-15, hen: "i want to generate
  again and be able to choose between previous results").
- Take a selfie asks for the camera permission first when Talk doesn't have it (Android refuses the camera app's
  intent to an app that declares CAMERA without holding it). Refused, or no camera app: a red line says Talk needs the
  camera for a selfie, or to pick a photo instead.
- From Settings, with a picture: **Remove my picture** (red text).
- The picture shows cut by a circle (2026-12-15, hen), 1.03 times as big from its bottom, so the shoulders fill the circle's bottom and the hair stays inside, wherever a letter circle was; the faces on this screen are shown the same way. The reader circle
  becomes the face at 26 dp.
- **Your faces, to send in chats:** under the styles, the chosen style's face in each expression (smiling, laughing,
  sad, surprised, winking, angry), each over light and dark. Use this picture keeps the picture and the faces; it waits
  until they are drawn.
- **How much** (2026-12-07, hen; each face its own, 2026-12-08: "while picking the generated face i want to adjust the
  level of expression"): tapping a face rings it and shows its slider, "How much: Smiling", from Real to Cartoon (in the
  middle by default); letting go draws only that face again, with a small spinner by the title meanwhile. Nothing tapped:
  a muted "Tap a face to set how much it shows". A real selfie's face has no slider. The levels start over with a new
  photo.
- **A real one instead** (2026-11-24, hen: "also guided"): a tap on an expression offers **Take a real one for …**: a
  selfie for that expression, drawn in the same style and cut out the same way, replaces the made one; **Use the made
  one** brings it back. The face detector checks it (smiling for smiling and laughing, an eye closed for winking, not
  smiling for sad and angry); when it doesn't look like it, a muted line says so and it is kept anyway.
- The picture is the head only: face and hair, nothing below the jaw line.
- **Made by a contact** (2026-12-07, hen): a teal note at the top, "Hen made this face for you. The photo stayed on
  their phone." Take a selfie, Pick a photo and Remove my picture work as always, and either makes the picture the
  user's own. Below them (not in onboarding), the switch **Let contacts make me a face** ("Only while you have none.
  Turn off to keep your letter.", on by default).

## A face for Dana (2026-12-07, hen)

From a contact's page ([contacts.md](contacts.md), "A face for them"), the same screen for someone else
(`FacePickerScreen(forUser)`): titled "A face for Dana", **Take a photo** (the camera app as it opens) and **Pick a
photo**, the same drawing and expressions (no real ones per expression), and **Send to Dana**. The caption says the
photo is never kept or sent and that Dana will see it's from you and can remove it or make their own. Sending goes as
a message (`FaceGiftContent`, docs/design.md, "Pictures"); their phone takes it as their own picture when they have
none (or have the one this user made before) and the switch is on.

- **In the chat:** both sides see a card instead of words. Theirs: their new face, "Hen made you a face. It’s your
  picture now. Everyone you talk with sees it.", with **Keep it** (the card stays, without its buttons) and **Change or
  remove** (Your picture), and an ordinary notification. Not taken: "You kept your own picture." Mine: "You made Dana
  a face". An older app shows the words "I made you a face 🙂".
- **After a reinstall** the user's face comes back by itself from the first contact (or a group's owner) whose phone
  answers the history request, with its expressions, who made it and the switch; nothing is asked.

## Faces in chats

- **Sending:** with a picture, the own face sits at the start of the writing line; a tap opens a row of the faces above
  it, and a tap on one sends it. It shows free-standing, 112 dp, with no bubble, and can't be edited.
- **Reacting:** a long press selects a message; with one selected, the faces show in a row under the selection bar,
  and a tap reacts (the same face again takes it back). Reactions show under the message as the reacters' own faces,
  26 dp, a little overlapped.
- Someone without faces (an older app) sees the matching emoji.
