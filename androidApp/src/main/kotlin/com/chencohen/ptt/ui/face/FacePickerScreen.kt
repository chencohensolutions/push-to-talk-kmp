package com.chencohen.ptt.ui.face

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.chencohen.ptt.R
import com.chencohen.ptt.face.FaceMaker
import com.chencohen.ptt.face.Portrait
import com.chencohen.ptt.face.PortraitProgress
import com.chencohen.ptt.face.FaceStyle
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PrimaryButton
import com.chencohen.ptt.ui.style.SecondaryButton
import com.chencohen.ptt.ui.style.SettingsScaffold
import com.chencohen.ptt.ui.style.TextAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Once after enrolling (or updating to the version that has pictures): the Your picture step was shown. */
internal object PictureAsked {
    private fun prefs(context: Context) = context.getSharedPreferences("ptt_prefs", Context.MODE_PRIVATE)
    fun asked(context: Context): Boolean = prefs(context).getString("picture_asked", null) == "true"
    fun mark(context: Context) = prefs(context).edit().putString("picture_asked", "true").apply()

    /** A picture was chosen here (Get ready's Your photo shows its check); removing it clears this. */
    fun chosen(context: Context): Boolean = prefs(context).getBoolean("picture_chosen", false)
    fun setChosen(context: Context, chosen: Boolean) = prefs(context).edit().putBoolean("picture_chosen", chosen).apply()
}


/**
 * Your picture (2026-11-24, hen; docs/screens/picture.md): a selfie or a photo, drawn on the phone in the one style
 * (Soft; the others taken out 2026-12-06, hen), shown on light and dark. The photo is never kept or sent. [onboarding]: shown once
 * after enrolling, with Skip (it never blocks, also without a network). [forUser]: A face for Dana (2026-12-07, hen;
 * FaceGift), a face drawn from a photo of a contact who has none, sent to them as theirs ([forName] their name).
 */
@Composable
internal fun FacePickerScreen(onboarding: Boolean, done: () -> Unit, forUser: String? = null, forName: String = "") {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var prepared by remember { mutableStateOf<FaceMaker.Prepared?>(null) }
    var working by remember { mutableStateOf(false) }
    var noFace by remember { mutableStateOf(false) }
    val drawn = remember { mutableStateMapOf<FaceStyle, Bitmap>() }
    var chosen by remember { mutableStateOf<FaceStyle?>(null) }
    var saving by remember { mutableStateOf(false) }
    // The chosen style's faces: each expression, for the emoticons (2026-11-24, hen).
    var set by remember { mutableStateOf<Map<com.chencohen.ptt.face.Expression, Bitmap>?>(null) }
    // Expressions taken from a real selfie instead of made (2026-11-24, hen: "also guided"), in the same style.
    val real = remember { mutableStateMapOf<com.chencohen.ptt.face.Expression, Bitmap>() }
    var asking by remember { mutableStateOf<com.chencohen.ptt.face.Expression?>(null) }
    var taking by remember { mutableStateOf<com.chencohen.ptt.face.Expression?>(null) }
    var notQuite by remember { mutableStateOf<com.chencohen.ptt.face.Expression?>(null) }
    var noCamera by remember { mutableStateOf(false) }
    // How much each expression moves (2026-12-07, hen: "let me pick the motion in a slider"; 2026-12-08: "while picking
    // the generated face i want to adjust the level of expression"): a tapped face shows its own slider, and letting
    // go draws only that face again.
    val levels = remember { mutableStateMapOf<com.chencohen.ptt.face.Expression, Float>() }
    var sliding by remember { mutableFloatStateOf(com.chencohen.ptt.face.FaceMotion.CARTOON) }
    var redrawing by remember { mutableStateOf<com.chencohen.ptt.face.Expression?>(null) }
    // The prompt and the things to avoid as being edited, and whether the portrait is being drawn again with them.
    // The first prompt in this user's gender (2026-12-15, hen: "cartoon [gender (man/woman) according to user gender] cute").
    val firstPrompt = remember { com.chencohen.ptt.face.PortraitPrompt.firstFor(com.chencohen.ptt.face.FaceMaker.myGender(context)) }
    var promptText by remember { mutableStateOf(firstPrompt) }
    var negativeText by remember { mutableStateOf(com.chencohen.ptt.face.PortraitPrompt.NEGATIVE) }
    var redrawingAll by remember { mutableStateOf(false) }
    var dial by remember { mutableFloatStateOf(com.chencohen.ptt.face.PortraitSteps.FIRST_DIAL) }
    // The expressions, drawn again after each new portrait ([redrawn]); a redraw keeps the old ones until the new are
    // ready (2026-12-15, hen: "keep the old image until the generation completed").
    var redrawn by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var pastPick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var setFor by remember { mutableStateOf<FaceMaker.Prepared?>(null) }
    LaunchedEffect(prepared, chosen, redrawn) {
        if (setFor !== prepared) set = null
        val p = prepared ?: return@LaunchedEffect
        val s = chosen ?: return@LaunchedEffect
        val next = runCatching { FaceMaker.drawSet(context, p, s) }.onFailure { android.util.Log.w("FacePicker", "no expressions", it) }.getOrNull()
        levels.clear()
        set = next
        setFor = p
    }
    fun relevel(e: com.chencohen.ptt.face.Expression, level: Float) {
        val p = prepared ?: return
        val s = chosen ?: return
        levels[e] = level
        redrawing = e
        scope.launch {
            try {
                val one = runCatching { FaceMaker.drawOne(context, p, s, e, level) }.getOrNull()
                // Kept only if the photo, style and level are still the ones it was drawn for.
                if (one != null && prepared === p && chosen == s && levels[e] == level) set = set?.plus(e to one)
            } finally { if (redrawing == e) redrawing = null }
        }
    }
    val hasPicture = faceOf("") != null

    // The style's model starts downloading as the step opens.
    LaunchedEffect(Unit) { for (style in FaceStyle.entries) FaceMaker.download(context, style); FaceMaker.downloadTurner(context) }

    // A photo with many faces (2026-12-07, hen: "let me pick a face from a photo if there is many faces"; Fable's mock,
    // /face-pick/): kept, with its faces, until one is tapped; Another face comes back to it.
    var many by remember { mutableStateOf<Pair<Bitmap, List<FaceMaker.FoundFace>>?>(null) }
    var tooSmall by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { many?.first?.recycle() } }

    // The photo and its face, kept for drawing it again. Turning the face to the camera is gone (2026-12-15, hen:
    // "remove the turn face feature, it is not working good"): the face is drawn as the photo has it.
    var source by remember { mutableStateOf<Pair<Bitmap, FaceMaker.FoundFace?>?>(null) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { source?.first?.takeIf { it !== many?.first }?.recycle() } }

    fun draw(photo: Bitmap, face: FaceMaker.FoundFace?) {
        // The photo before goes, unless it is this one or the many faces' one.
        source?.first?.takeIf { it !== photo && it !== many?.first }?.recycle()
        source = photo to face
        working = true
        noFace = false
        tooSmall = false
        drawn.clear()
        chosen = null
        prepared = null
        scope.launch {
            val p = runCatching { FaceMaker.prepare(context, photo, face, turn = false) }.onFailure { android.util.Log.w("FacePicker", "couldn't prepare the photo", it) }.getOrNull()
            prepared = p
            working = false
            if (p == null) {
                noFace = true
                return@launch
            }
            for (style in FaceStyle.entries) {
                runCatching { FaceMaker.draw(context, p, style) }.onFailure { android.util.Log.w("FacePicker", "couldn't draw $style", it) }.getOrNull()?.let { drawn[style] = it; if (chosen == null) chosen = style }
            }
        }
    }

    fun use(photo: Bitmap?) {
        if (photo == null) return
        source?.first?.takeIf { it !== many?.first }?.recycle()
        source = null
        many?.first?.recycle()
        many = null
        working = true
        noFace = false
        tooSmall = false
        prepared = null
        scope.launch {
            val faces = runCatching { FaceMaker.findFaces(photo) }.getOrDefault(emptyList())
            val usable = faces.filter { !it.small }
            if (usable.size > 1) {
                // Two faces or more: the photo, a ring on each, and a tap picks one.
                working = false
                many = photo to faces
            } else {
                // One (a too-small one beside it doesn't count): straight to the drawing, as before. None big enough: the
                // red line, as for no face.
                val face = usable.firstOrNull()
                if (face != null) draw(photo, face) else { photo.recycle(); working = false; noFace = true }
            }
        }
    }

    val selfie = remember { File(File(context.cacheDir, "selfie").apply { mkdirs() }, "selfie.jpg") }
    val selfieUri = remember { FileProvider.getUriForFile(context, "${context.packageName}.calls", selfie) }
    // A real selfie for one expression: found, cut out and drawn in the chosen style; the expression checked by the
    // face detector (smiling, an eye closed), and kept either way with a word when it doesn't look like it.
    val takeOne = rememberLauncherForActivityResult(FrontCamera()) { ok ->
        val e = taking ?: return@rememberLauncherForActivityResult
        taking = null
        scope.launch {
            val photo = if (ok) decode(context, Uri.fromFile(selfie)) else null
            selfie.delete()
            val style = chosen ?: return@launch
            if (photo == null) return@launch
            working = true
            val p = runCatching { FaceMaker.prepare(context, photo) }.getOrNull()
            val looks = runCatching { FaceMaker.looks(photo, e) }.getOrDefault(true)
            photo.recycle()
            val b = p?.let { runCatching { FaceMaker.draw(context, it, style) }.getOrNull() }
            working = false
            if (b == null) { noFace = true; return@launch }
            real[e] = b
            notQuite = if (looks) null else e
        }
    }
    val take = rememberLauncherForActivityResult(FrontCamera()) { ok ->
        scope.launch {
            val photo = if (ok) decode(context, Uri.fromFile(selfie)) else null
            selfie.delete()
            use(photo)
        }
    }
    // The camera app is asked for the selfie, but Talk declares CAMERA (calls, push-to-video), and Android then
    // refuses ACTION_IMAGE_CAPTURE with a SecurityException until Talk itself holds it (2026-12-04: Take a selfie
    // closed the app on phones that had never allowed the camera, such as a Galaxy S25 FE). So it is asked first,
    // and a refused permission or a missing camera app is a line on the screen, not a crash.
    var shootWith by remember { mutableStateOf<androidx.activity.result.ActivityResultLauncher<Uri>?>(null) }
    fun launchCamera(launcher: androidx.activity.result.ActivityResultLauncher<Uri>) {
        try {
            launcher.launch(selfieUri)
        } catch (e: Exception) {
            // ActivityNotFoundException (no camera app) or SecurityException (the camera not allowed).
            android.util.Log.w("FacePicker", "couldn't open the camera", e)
            taking = null
            noCamera = true
        }
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val launcher = shootWith
        shootWith = null
        if (launcher == null) return@rememberLauncherForActivityResult
        if (granted) launchCamera(launcher) else { taking = null; noCamera = true }
    }
    fun shoot(launcher: androidx.activity.result.ActivityResultLauncher<Uri>) {
        noCamera = false
        if (context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            launchCamera(launcher)
        } else {
            shootWith = launcher
            askCamera.launch(android.Manifest.permission.CAMERA)
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { use(decode(context, uri)) }
    }
    // A photo of someone else: the camera app as it opens (most often the back camera).
    val takeOther = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        scope.launch {
            val photo = if (ok) decode(context, Uri.fromFile(selfie)) else null
            selfie.delete()
            use(photo)
        }
    }
    fun finish() {
        if (forUser == null) PictureAsked.mark(context)
        done()
    }
    val messagingState by com.chencohen.ptt.messagingState(context.applicationContext).collectAsState()
    val myFace = messagingState.myFace

    SettingsScaffold(if (forUser != null) stringResource(R.string.face_for_title, forName) else stringResource(R.string.face_title), back = ::finish) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Made by a contact (2026-12-07, hen): who made it, and that the photo stayed on their phone.
            val maker = myFace.madeBy?.takeIf { forUser == null && hasPicture }
            if (maker != null) {
                val makerName = messagingState.contacts.firstOrNull { it.user == maker }?.name ?: maker
                Text(
                    stringResource(R.string.face_made_by_note, makerName),
                    color = LibraryColors.OnBackground, style = LibraryType.Body,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp))
                        .background(LibraryColors.Accent.copy(alpha = 0.14f)).padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("face-made-by"),
                )
            }
            val picking = many?.takeIf { prepared == null && !working }
            if (picking != null) {
                PickFace(picking.first, picking.second, Modifier.fillMaxWidth().padding(top = 8.dp)) { face ->
                    if (face.small) tooSmall = true else draw(picking.first, face)
                }
                Text(
                    if (forUser != null) stringResource(R.string.face_pick_named, forName) else stringResource(R.string.face_pick),
                    color = LibraryColors.OnBackground, style = LibraryType.RowTitle, textAlign = TextAlign.Center,
                )
                if (tooSmall) Text(stringResource(R.string.face_pick_too_small), color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = TextAlign.Center)
            } else if (prepared == null) {
                Box(Modifier.padding(top = 16.dp)) { Avatar(forUser ?: "", 120.dp, name = if (forUser != null) forName.ifEmpty { "?" } else "?") }
                Text(
                    if (forUser != null) stringResource(R.string.face_for_body, forName) else stringResource(R.string.face_body),
                    color = LibraryColors.Muted, style = LibraryType.Body, textAlign = TextAlign.Center,
                )
            }
            if (working) CircularProgressIndicator(Modifier.padding(16.dp).size(32.dp), color = LibraryColors.OnBackground, strokeWidth = 3.dp)
            if (noCamera) Text(stringResource(R.string.face_no_camera), color = LibraryColors.Error, style = LibraryType.Body, textAlign = TextAlign.Center)
            if (noFace) Text(stringResource(R.string.face_no_face), color = LibraryColors.Error, style = LibraryType.Body, textAlign = TextAlign.Center)
            // A head turned a lot: drawn as it is, with a word on a better photo.
            if (prepared?.tooTurned == true) Text(stringResource(R.string.face_too_turned), color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = TextAlign.Center)
            prepared?.let {
                // One style (2026-12-06, hen): the drawn face, large, with nothing to pick.
                FaceStyle.entries.forEach { style -> StyleTile(style, drawn[style], Modifier.fillMaxWidth(0.7f)) }
                // The faces drawn before for this photo, to go back to one (2026-12-15, hen: "i want to generate again and
                // be able to choose between previous results").
                val pastCount = remember(it, redrawn) { FaceMaker.pastCount(it) }
                if (pastCount > 1) {
                    val shown = remember(it, redrawn, pastPick) { FaceMaker.pastShown(it) }
                    val pictures = remember(it, pastCount) { (0 until pastCount).map { i -> FaceMaker.pastPicture(it, i)?.let { b -> circled(b).asImageBitmap() } } }
                    androidx.compose.foundation.lazy.LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("face-past"),
                    ) {
                        items(pastCount) { i ->
                            val picture = pictures.getOrNull(i) ?: return@items
                            Box(
                                Modifier.size(64.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(Brush.horizontalGradient(0.5f to Color(0xFFF4F4F2), 0.5f to Color(0xFF1C1E20)))
                                    .then(if (i == shown) Modifier.border(2.dp, LibraryColors.OnBackground, androidx.compose.foundation.shape.CircleShape) else Modifier)
                                    .clickable(enabled = !redrawingAll && i != shown, role = Role.Button) {
                                        val portrait = it
                                        scope.launch {
                                            FaceMaker.choosePast(portrait, i)
                                            for (style in FaceStyle.entries) {
                                                runCatching { FaceMaker.draw(context, portrait, style) }.getOrNull()
                                                    ?.let { b -> if (prepared === portrait) drawn[style] = b }
                                            }
                                            pastPick++
                                            if (prepared === portrait) redrawn++
                                        }
                                    }
                                    .testTag("face-past-$i"),
                            ) { Image(picture, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                        }
                    }
                }
                // The whole prompt, the person's to edit (2026-12-15, hen: "i want to be able to edit the whole prompt"):
                // the prompt and the things to avoid, filled with the stored ones; Draw again draws the portrait and its
                // expressions anew with them.
                val portrait = it
                val P = com.chencohen.ptt.face.PortraitPrompt
                androidx.compose.material3.OutlinedTextField(
                    value = promptText, onValueChange = { v -> promptText = v.take(600) },
                    label = { Text(stringResource(R.string.face_prompt_label)) },
                    minLines = 3, maxLines = 8, enabled = !redrawingAll,
                    modifier = Modifier.fillMaxWidth().testTag("face-prompt"),
                )
                androidx.compose.material3.OutlinedTextField(
                    value = negativeText, onValueChange = { v -> negativeText = v.take(600) },
                    label = { Text(stringResource(R.string.face_negative_label)) },
                    minLines = 3, maxLines = 8, enabled = !redrawingAll,
                    modifier = Modifier.fillMaxWidth().testTag("face-negative"),
                )
                Text(stringResource(R.string.face_prompt_note), color = LibraryColors.Muted, style = LibraryType.Caption)
                if (P.tidy(promptText) != firstPrompt || P.tidy(negativeText) != P.NEGATIVE) TextAction(stringResource(R.string.face_prompt_reset), {
                    promptText = firstPrompt
                    negativeText = P.NEGATIVE
                }, enabled = !redrawingAll)
                // The dial (2026-12-15, hen: "yes, add the dial"): how far the prompt pulls against the photo; always, since the
                // prompt is always the person's ("cartoon" at first).
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    val title = stringResource(R.string.face_prompt_dial)
                    Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
                    Slider(
                        value = dial, onValueChange = { v -> dial = v }, enabled = !redrawingAll,
                        colors = SliderDefaults.colors(thumbColor = LibraryColors.OnBackground, activeTrackColor = LibraryColors.OnBackground),
                        modifier = Modifier.testTag("face-prompt-dial").semantics { contentDescription = title },
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.face_prompt_dial_photo), color = LibraryColors.Muted, style = LibraryType.Small, modifier = Modifier.weight(1f))
                        Text(stringResource(R.string.face_prompt_dial_words), color = LibraryColors.Muted, style = LibraryType.Small)
                    }
                }
                // Always there (2026-12-15, hen: "i want to generate again"): each tap starts from new noise, so the same
                // words give another face, the ones before kept to choose from.
                SecondaryButton(stringResource(R.string.face_prompt_draw), {
                    redrawingAll = true
                    scope.launch {
                        try {
                            // The old face stays until the new one is drawn, then crossfades to it (2026-12-15, hen: "keep
                            // the old image until the generation completed and crossfade when new image ready").
                            FaceMaker.reword(portrait, promptText, negativeText, dial)
                            for (style in FaceStyle.entries) {
                                runCatching { FaceMaker.draw(context, portrait, style) }.getOrNull()
                                    ?.let { b -> if (prepared === portrait) { drawn[style] = b; if (chosen == null) chosen = style } }
                            }
                            if (prepared === portrait) redrawn++
                        } finally { redrawingAll = false }
                    }
                }, Modifier.fillMaxWidth().testTag("face-prompt-draw"), enabled = !redrawingAll)
                // Back to the same photo's faces, in case the tap landed on the wrong one.
                if (many != null) TextAction(stringResource(R.string.face_pick_another), {
                    prepared = null
                    drawn.clear()
                    chosen = null
                    set = null
                }, modifier = Modifier.testTag("face-pick-another"))
            }
            set?.let { faces ->
                Text(stringResource(R.string.face_expressions), color = LibraryColors.Muted, style = LibraryType.Body, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                FacesRow(faces + real, asking) { e ->
                    asking = if (asking == e) null else e
                    sliding = levels[e] ?: com.chencohen.ptt.face.FaceMotion.CARTOON
                }
                if (asking == null) Text(stringResource(R.string.face_motion_tap), color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = TextAlign.Center)
                asking?.takeIf { it !in real }?.let { e ->
                    MotionSlider(stringResource(R.string.face_motion, stringResource(expressionName(e))), sliding, redrawing == e, { sliding = it }) { relevel(e, sliding) }
                }
                notQuite?.let { e ->
                    Text(stringResource(R.string.face_not_quite, stringResource(expressionName(e))), color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = TextAlign.Center)
                }
                asking?.takeIf { forUser == null }?.let { e ->
                    // One expression: a real selfie for it, or back to the made one.
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextAction(stringResource(R.string.face_real_selfie, stringResource(expressionName(e))), {
                            asking = null
                            taking = e
                            shoot(takeOne)
                        }, icon = LibraryIcons.Person)
                        if (e in real) TextAction(stringResource(R.string.face_made_one), { real.remove(e); asking = null; if (notQuite == e) notQuite = null })
                    }
                }
            }
            val pickedNow = chosen?.let { drawn[it] }
            if (pickedNow != null && forUser != null) {
                // Send to Dana: her phone takes it as her own picture (FaceGift).
                val fallback = stringResource(R.string.face_gift_fallback)
                PrimaryButton(stringResource(R.string.face_for_send, forName), {
                    saving = true
                    scope.launch {
                        val bytes = withContext(Dispatchers.Default) { FaceMaker.encode(pickedNow) }
                        val others = set.orEmpty().filterKeys { it != com.chencohen.ptt.face.Expression.NEUTRAL }
                        val faces = withContext(Dispatchers.Default) { others.map { (e, b) -> e.code to FaceMaker.encode(b) }.toMap() }
                        // Full size and lossless too, each sent after the small ones (2026-12-15, hen).
                        val full = withContext(Dispatchers.Default) {
                            others.map { (e, b) -> e.code to FaceMaker.encodeFull(b) }.toMap() + (com.chencohen.ptt.messaging.FullFaces.MAIN to FaceMaker.encodeFull(pickedNow))
                        }
                        com.chencohen.ptt.sendFaceGift(context, forUser, bytes, faces, fallback, full)
                        saving = false
                        finish()
                    }
                }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("face-for-send"), enabled = set != null && !saving, busy = saving || set == null)
            } else if (pickedNow != null) {
                PrimaryButton(stringResource(R.string.face_use), {
                    saving = true
                    scope.launch {
                        val bytes = withContext(Dispatchers.Default) { FaceMaker.encode(pickedNow) }
                        // The expressions too, for the emoticons (each about 12 KB).
                        val others = (set.orEmpty() + real).filterKeys { it != com.chencohen.ptt.face.Expression.NEUTRAL }
                        val faces = withContext(Dispatchers.Default) { others.map { (e, b) -> e.code to FaceMaker.encode(b) }.toMap() }
                        // Full size and lossless too, shown here and sent after the small ones (2026-12-15, hen).
                        val full = withContext(Dispatchers.Default) {
                            others.map { (e, b) -> e.code to FaceMaker.encodeFull(b) }.toMap() + (com.chencohen.ptt.messaging.FullFaces.MAIN to FaceMaker.encodeFull(pickedNow))
                        }
                        com.chencohen.ptt.setMyFaces(context, bytes, faces, full)
                        PictureAsked.setChosen(context, true)
                        saving = false
                        finish()
                    }
                }, Modifier.fillMaxWidth().padding(top = 8.dp), enabled = set != null && !saving, busy = saving || set == null)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // The selfie is the main action until a picture is drawn; then Use this picture is.
                val takeLabel = stringResource(if (forUser != null) R.string.face_take_photo else R.string.face_take_selfie)
                val takeIt = { if (forUser != null) shoot(takeOther) else shoot(take) }
                if (pickedNow == null) PrimaryButton(takeLabel, takeIt, Modifier.weight(1f), icon = LibraryIcons.Person)
                else SecondaryButton(takeLabel, takeIt, Modifier.weight(1f), icon = LibraryIcons.Person)
                SecondaryButton(stringResource(R.string.face_pick_photo), { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.weight(1f), icon = LibraryIcons.Photo)
            }
            Text(
                if (forUser != null) stringResource(R.string.face_for_private, forName) else stringResource(R.string.face_private),
                color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = TextAlign.Center,
            )
            if (forUser != null) return@Column
            if (onboarding) TextAction(stringResource(R.string.face_skip), ::finish)
            else if (hasPicture) TextAction(stringResource(R.string.face_remove), { com.chencohen.ptt.setMyPicture(context, null); PictureAsked.setChosen(context, false); finish() }, destructive = true)
            if (!onboarding) {
                // Let contacts make me a face (2026-12-07, hen; on by default): off, nobody's face is taken.
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(LibraryColors.Raised)
                        .padding(horizontal = 14.dp, vertical = 10.dp).testTag("face-gifts-switch"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.face_gifts_allowed), color = LibraryColors.OnBackground, style = LibraryType.Body)
                        Text(stringResource(R.string.face_gifts_allowed_body), color = LibraryColors.Muted, style = LibraryType.Caption)
                    }
                    androidx.compose.material3.Switch(checked = !myFace.giftsOff, onCheckedChange = { com.chencohen.ptt.setFaceGiftsAllowed(context, it) })
                }
            }
        }
    }
}

/**
 * [photo] whole, with a ring on each of its [faces] (dashed and thin on one too small to draw); a tap on or near a face
 * picks it ([pick]).
 */
@Composable
private fun PickFace(photo: Bitmap, faces: List<FaceMaker.FoundFace>, modifier: Modifier, pick: (FaceMaker.FoundFace) -> Unit) {
    val image = remember(photo) { photo.asImageBitmap() }
    val ring = LibraryColors.OnInverse
    Box(
        modifier.aspectRatio(photo.width.toFloat() / photo.height.coerceAtLeast(1)).clip(RoundedCornerShape(16.dp))
            .testTag("face-pick")
            .pointerInput(faces) {
                detectTapGestures { at ->
                    val scale = photo.width / size.width.toFloat()
                    val boxes = faces.map { listOf(it.box.left.toFloat(), it.box.top.toFloat(), it.box.width().toFloat(), it.box.height().toFloat()) }
                    val i = com.chencohen.ptt.face.FaceFrame.hit(boxes, at.x * scale, at.y * scale)
                    if (i >= 0) pick(faces[i])
                }
            },
    ) {
        Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val scale = size.width / photo.width
            for (f in faces) {
                val r = maxOf(f.box.width(), f.box.height()) * 0.62f * scale
                val c = androidx.compose.ui.geometry.Offset(f.box.exactCenterX() * scale, f.box.exactCenterY() * scale)
                val stroke = if (f.small) androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                    else androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx())
                drawCircle(Color.Black.copy(alpha = 0.35f), r + 1.5.dp.toPx(), c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                drawCircle(if (f.small) ring.copy(alpha = 0.7f) else ring, r, c, style = stroke)
            }
        }
    }
}

/** The expressions in a row, each on light above and dark below. */
/** One expression's motion, from about a real face's to a cartoon's; the face is drawn again once it is let go. */
@Composable
private fun MotionSlider(title: String, value: Float, redrawing: Boolean, slide: (Float) -> Unit, done: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
            if (redrawing) CircularProgressIndicator(Modifier.size(14.dp), color = LibraryColors.Muted, strokeWidth = 2.dp)
        }
        Slider(
            value = value, onValueChange = slide, onValueChangeFinished = done,
            valueRange = com.chencohen.ptt.face.FaceMotion.LEAST..com.chencohen.ptt.face.FaceMotion.MOST,
            colors = SliderDefaults.colors(thumbColor = LibraryColors.OnBackground, activeTrackColor = LibraryColors.OnBackground),
            modifier = Modifier.testTag("face-motion").semantics { contentDescription = title },
        )
        Row(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.face_motion_less), color = LibraryColors.Muted, style = LibraryType.Small, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.face_motion_more), color = LibraryColors.Muted, style = LibraryType.Small)
        }
    }
}

@Composable
private fun FacesRow(faces: Map<com.chencohen.ptt.face.Expression, Bitmap>, picked: com.chencohen.ptt.face.Expression?, pick: (com.chencohen.ptt.face.Expression) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(faces.entries.filter { it.key != com.chencohen.ptt.face.Expression.NEUTRAL }.toList(), key = { it.key.code }) { (e, b) ->
            val image = remember(b) { circled(b).asImageBitmap() }
            Column(
                Modifier.clip(RoundedCornerShape(12.dp))
                    .then(if (e == picked) Modifier.border(2.dp, LibraryColors.OnBackground, RoundedCornerShape(12.dp)) else Modifier)
                    .background(Brush.verticalGradient(0.5f to Color(0xFFF4F4F2), 0.5f to Color(0xFF1C1E20)))
                    .clickable(role = Role.Button) { pick(e) }.testTag("face-expr-${e.code}").padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(image, stringResource(expressionName(e)), contentScale = ContentScale.Fit, modifier = Modifier.size(72.dp))
            }
        }
    }
}

internal fun expressionName(e: com.chencohen.ptt.face.Expression): Int = when (e) {
    com.chencohen.ptt.face.Expression.NEUTRAL -> R.string.face_expr_neutral
    com.chencohen.ptt.face.Expression.SMILE -> R.string.face_expr_smile
    com.chencohen.ptt.face.Expression.LAUGH -> R.string.face_expr_laugh
    com.chencohen.ptt.face.Expression.SAD -> R.string.face_expr_sad
    com.chencohen.ptt.face.Expression.SURPRISED -> R.string.face_expr_surprised
    com.chencohen.ptt.face.Expression.WINK -> R.string.face_expr_wink
    com.chencohen.ptt.face.Expression.ANGRY -> R.string.face_expr_angry
}

private val PORTRAIT_BUSY = setOf(
    PortraitProgress.Stage.DOWNLOADING, PortraitProgress.Stage.READING, PortraitProgress.Stage.DRAWING, PortraitProgress.Stage.CUTTING,
)

/** The drawn face on light and dark at once (split down the middle), a ring while its model comes. */
@Composable
private fun StyleTile(style: FaceStyle, picture: Bitmap?, modifier: Modifier) {
    val progress by FaceMaker.progressOf(style).collectAsState()
    val portrait by Portrait.progress.collectAsState()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp))
                .background(Brush.horizontalGradient(0.5f to Color(0xFFF4F4F2), 0.5f to Color(0xFF1C1E20)))
                .border(1.dp, LibraryColors.Muted.copy(alpha = 0.3f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            // A new face crossfades over the one before (2026-12-15, hen: "crossfade when new image ready").
            androidx.compose.animation.Crossfade(picture, animationSpec = androidx.compose.animation.core.tween(600), label = "face") { shown ->
                if (shown != null) {
                    val image = remember(shown) { circled(shown).asImageBitmap() }
                    Image(image, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp))
                } else Box(Modifier.fillMaxSize())
            }
        }
        // The progress under the picture (2026-12-15, hen: "show the progress below the image"): the passport portrait's
        // models' download once, then its drawing step by step (2026-12-14, hen: "can i see progress when phone generate
        // the image?"); else, with no picture yet, the style's own.
        if (portrait.stage in PORTRAIT_BUSY) {
            val ring = when (portrait.stage) {
                PortraitProgress.Stage.DOWNLOADING -> if (portrait.total > 0) portrait.done.toFloat() / portrait.total else null
                PortraitProgress.Stage.DRAWING -> if (portrait.steps > 0) portrait.step.toFloat() / portrait.steps else null
                else -> null
            }
            Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 10.dp).testTag("face-portrait-progress"),
            ) {
                if (ring != null) CircularProgressIndicator({ ring }, Modifier.size(18.dp), color = LibraryColors.Muted, strokeWidth = 2.dp)
                else CircularProgressIndicator(Modifier.size(18.dp), color = LibraryColors.Muted, strokeWidth = 2.dp)
                Text(
                    when (portrait.stage) {
                        PortraitProgress.Stage.DOWNLOADING -> stringResource(R.string.face_portrait_downloading, ((ring ?: 0f) * 100).toInt())
                        PortraitProgress.Stage.READING -> stringResource(R.string.face_portrait_reading)
                        PortraitProgress.Stage.DRAWING -> stringResource(R.string.face_portrait_drawing, portrait.step, portrait.steps)
                        else -> stringResource(R.string.face_portrait_cutting)
                    },
                    color = LibraryColors.Muted, style = LibraryType.Caption,
                )
            }
            if (ring != null) androidx.compose.material3.LinearProgressIndicator(
                { ring }, Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = LibraryColors.Muted, trackColor = LibraryColors.Muted.copy(alpha = 0.2f),
            )
        } else if (picture == null) {
            val ring = if (progress.total > 0 && !progress.ready) progress.done.toFloat() / progress.total else null
            Box(Modifier.padding(top = 10.dp)) {
                if (progress.failed) Text(stringResource(R.string.face_offline), color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = TextAlign.Center)
                else if (ring != null) CircularProgressIndicator({ ring }, Modifier.size(18.dp), color = LibraryColors.Muted, strokeWidth = 2.dp)
                else CircularProgressIndicator(Modifier.size(18.dp), color = LibraryColors.Muted, strokeWidth = 2.dp)
            }
        }
    }
}

/** The camera app, asked to start on the front camera (a hint most camera apps follow). */
private class FrontCamera : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input).apply {
        putExtra("android.intent.extras.CAMERA_FACING", 1)
        putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
        putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
    }
}

/** A photo upright (its EXIF turn applied), at most about 1600 px, software pixels. */
private suspend fun decode(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > 1600) decoder.setTargetSampleSize(longest / 1600)
        }
    }.getOrNull()
}
