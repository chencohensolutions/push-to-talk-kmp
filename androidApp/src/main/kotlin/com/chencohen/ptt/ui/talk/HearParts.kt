package com.chencohen.ptt.ui.talk

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.Clip
import com.chencohen.ptt.talk.Hear
import com.chencohen.ptt.talk.HeardStatus
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType

// Who can hear you (2026-11-25, hen; docs/screens/talk.md, "Who can hear you"): the face badges, the header line, the
// talker's bubble labels and the chips under my pill while I push.

/** Whether a user can hear a push now, from their presence (Hear.UNKNOWN when nobody says). */
internal val LocalHear = compositionLocalOf<(String) -> Hear> { { Hear.UNKNOWN } }

/**
 * Whether a user can hear a push in a given chat now (home's: the shared MessagingState.hearOf, with a mute of theirs on
 * my pushes there as Dismissed), for screens that show several chats' people (the Talk tab).
 */
internal val LocalHearIn = compositionLocalOf<(chat: String, user: String) -> Hear> { { _, _ -> Hear.UNKNOWN } }

/**
 * Until when (this phone's clock, ms) each person of the chat on screen dismissed my pushes there (2026-11-29, hen);
 * null when they didn't. The header counts it down.
 */
internal val LocalDismissedUntil = compositionLocalOf<(String) -> Long?> { { null } }

/** They won't hear a push now (Hear.cant). */
internal fun cantHearNow(hear: Hear): Boolean = hear.cant

/** "4:59": what is left until [until], ticking each second while shown. */
@Composable
internal fun timeLeft(until: Long): String {
    var now by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(until) {
        while (true) {
            now = System.currentTimeMillis()
            if (now >= until) break
            kotlinx.coroutines.delay(com.chencohen.ptt.util.Elapsed.nextTickLeft(until, now))
        }
    }
    return com.chencohen.ptt.util.Elapsed.left(until, now)
}

/** A face with its "can't hear" badge (Do Not Disturb, silent, in a call) at its bottom right on screen, in either direction. */
@Composable
internal fun HearFace(user: String, size: Dp, content: @Composable () -> Unit) {
    val hear = LocalHear.current(user)
    Box(Modifier.size(size)) {
        content()
        HearBadge(hear, (size * 0.42f).coerceIn(12.dp, 22.dp), Modifier.align(AbsoluteAlignment.BottomRight))
    }
}

/**
 * The badge (2026-11-25, hen): Do Not Disturb is Android's own sign, a red filled circle with a white bar (never a
 * moon); silent a crossed bell, in a call a phone. It comes and goes in one move, scaling with a fade.
 */
@Composable
internal fun HearBadge(hear: Hear, size: Dp, modifier: Modifier = Modifier) {
    val shown = hear.cant
    // The last one shown, kept while it goes.
    val last = remember { arrayOf(hear) }
    if (shown) last[0] = hear
    AnimatedVisibility(shown, modifier, enter = scaleIn(tween(220)) + fadeIn(tween(220)), exit = scaleOut(tween(220)) + fadeOut(tween(220))) {
        val ring = LibraryColors.Background
        when (last[0]) {
            Hear.DND -> Box(
                Modifier.size(size).drawBehind {
                    val r = this.size.minDimension / 2
                    drawCircle(ring, r)
                    drawCircle(Color(0xFFD93025), r - 1.5.dp.toPx())
                    val barW = r * 1.1f
                    val barH = r * 0.32f
                    drawRoundRect(Color.White, Offset(center.x - barW / 2, center.y - barH / 2), Size(barW, barH), CornerRadius(barH / 2))
                },
            )
            // Dismissed my pushes for a while (2026-11-29, hen): a clock, as it ends by itself.
            Hear.DISMISSED -> Box(Modifier.size(size).background(ring, CircleShape).padding(1.5.dp).background(LibraryColors.Muted, CircleShape), contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.Clock, null, tint = Color.White, modifier = Modifier.size(size * 0.62f))
            }
            Hear.IN_CALL -> Box(Modifier.size(size).background(ring, CircleShape).padding(1.5.dp).background(LibraryColors.Accent, CircleShape), contentAlignment = Alignment.Center) {
                com.chencohen.ptt.ui.style.IconsOnAccent { Icon(LibraryIcons.Call, null, tint = Color.White, modifier = Modifier.size(size * 0.6f)) }
            }
            else -> Box(Modifier.size(size).background(ring, CircleShape).padding(1.5.dp).background(LibraryColors.Muted, CircleShape), contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.BellOff, null, tint = Color.White, modifier = Modifier.size(size * 0.62f))
            }
        }
    }
}

/** A chat header's line for a contact who can't hear now; null when they can (or nobody says). */
@Composable
internal fun hearLine(hear: Hear, dismissedUntil: Long? = null): String? = when (hear) {
    Hear.DISMISSED -> dismissedUntil?.let { stringResource(R.string.hear_dismissed_line, timeLeft(it)) } ?: stringResource(R.string.hear_dismissed)
    Hear.DND -> stringResource(R.string.hear_dnd)
    Hear.SILENT -> stringResource(R.string.hear_silent_line)
    Hear.IN_CALL -> stringResource(R.string.hear_in_call)
    else -> null
}

/** Why they can't hear, short ("Do Not Disturb", "Silent", "In a call"): from what they told of this push, else their presence. */
@Composable
internal fun hearReason(status: Int, hear: Hear): String? = when (status) {
    HeardStatus.SAVED_DND -> stringResource(R.string.hear_dnd)
    HeardStatus.SAVED_SILENT -> stringResource(R.string.hear_silent)
    HeardStatus.SAVED_IN_CALL -> stringResource(R.string.hear_in_call)
    HeardStatus.SAVED_URGENT_NOT_ALLOWED -> stringResource(R.string.heard_saved_urgent)
    HeardStatus.SAVED_DISMISSED -> stringResource(R.string.hear_dismissed)
    HeardStatus.SAVED_ASLEEP -> stringResource(R.string.hear_asleep)
    HeardStatus.SAVED_LOW_BATTERY -> stringResource(R.string.hear_low_battery)
    HeardStatus.SAVED_QUIET -> stringResource(R.string.hear_quiet)
    // Next to me (Together.kt): they heard it in person, nothing to explain.
    HeardStatus.IN_PERSON -> null
    else -> when (hear) {
        Hear.DISMISSED -> stringResource(R.string.hear_dismissed)
        Hear.DND -> stringResource(R.string.hear_dnd)
        Hear.SILENT -> stringResource(R.string.hear_silent)
        Hear.IN_CALL -> stringResource(R.string.hear_in_call)
        else -> null
    }
}

/** A push of mine, as one listener told what became of it: the bubble's label (none for a plain push heard). */
@Composable
internal fun heardLabel(status: Int, urgent: Boolean): String? = when (status) {
    HeardStatus.SAVED_DND -> stringResource(R.string.heard_saved_dnd)
    HeardStatus.SAVED_SILENT -> stringResource(R.string.heard_saved_silent)
    HeardStatus.SAVED_IN_CALL -> stringResource(R.string.heard_saved_call)
    HeardStatus.SAVED_URGENT_NOT_ALLOWED -> stringResource(R.string.heard_saved_urgent)
    HeardStatus.SAVED_ASLEEP -> stringResource(R.string.heard_saved_asleep)
    HeardStatus.HEARD_URGENT_DND -> stringResource(R.string.heard_urgent_dnd)
    HeardStatus.HEARD_URGENT_SILENT -> stringResource(R.string.heard_urgent_silent)
    HeardStatus.SAVED_DISMISSED -> stringResource(R.string.heard_saved_dismissed)
    HeardStatus.SAVED_LOW_BATTERY -> stringResource(R.string.heard_saved_low_battery)
    HeardStatus.SAVED_QUIET -> stringResource(R.string.heard_saved_quiet)
    HeardStatus.IN_PERSON -> stringResource(R.string.heard_in_person)
    HeardStatus.HEARD_URGENT_DISMISSED -> stringResource(R.string.heard_urgent_dismissed)
    HeardStatus.HEARING -> if (urgent) stringResource(R.string.heard_urgent) else null
    else -> null
}

/**
 * Under a push of mine (2026-11-25, hen): "Saved: Do Not Disturb", "URGENT ✓ Heard through Do Not Disturb", and so
 * on; in a group each with the member's name. Red for urgent, muted otherwise.
 */
@Composable
internal fun HeardLabels(clip: Clip, group: Boolean, nameOf: (String) -> String, onInverse: Boolean) {
    val lines = clip.heardBy.entries.sortedBy { it.key }.mapNotNull { (user, status) ->
        // The volume it played at there, when they told it (2026-12-13, hen: "know which volume will i be played"), and
        // whether they played it as a whisper (2026-12-16, hen: "✓ Heard as a whisper at 20%"; an older app never says).
        val at = clip.heardAt[user]
        val label = when (com.chencohen.ptt.messaging.heardLine(status, clip.urgent, at, user in clip.heardWhisper)) {
            com.chencohen.ptt.messaging.HeardLine.WHISPER_AT -> stringResource(R.string.heard_whisper_at, at ?: 0)
            com.chencohen.ptt.messaging.HeardLine.WHISPER -> stringResource(R.string.heard_whisper)
            com.chencohen.ptt.messaging.HeardLine.AT -> stringResource(R.string.heard_at, at ?: 0)
            com.chencohen.ptt.messaging.HeardLine.URGENT_AT -> stringResource(R.string.heard_urgent_at, at ?: 0)
            com.chencohen.ptt.messaging.HeardLine.STATUS_AT -> heardLabel(status, clip.urgent)?.let { stringResource(R.string.heard_with_volume, it, at ?: 0) }
            com.chencohen.ptt.messaging.HeardLine.STATUS -> heardLabel(status, clip.urgent)
        }
        label?.let { (if (group) "${nameOf(user)} · $it" else it) to (clip.urgent || status == HeardStatus.SAVED_URGENT_NOT_ALLOWED) }
    }
    lines.forEach { (line, red) ->
        Text(
            line,
            color = if (red) LibraryColors.Error else if (onInverse) LibraryColors.OnMineMuted else LibraryColors.Muted,
            style = LibraryType.Tiny.copy(fontWeight = if (red) FontWeight.SemiBold else FontWeight.Normal),
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** One listener of my push now: who, their name, whether their presence says they can hear, and what they told of it. */
internal data class PushListener(val user: String, val name: String, val hear: Hear, val status: Int)

/** Whether a listener can't hear my push now (CanHearRules.cantHear, the live view's rule). */
internal fun PushListener.cantHear(): Boolean = com.chencohen.ptt.talk.CanHearRules.cantHear(hear, status)

/** They said it reaches their ears. */
internal fun PushListener.hearing(): Boolean = HeardStatus.heard(status)


/**
 * Under my pill while I push (2026-11-26, hen: "show only when not hearing"): a grey chip for each one who can't hear
 * it now, "Sharon can't hear now · Do Not Disturb · saved" (in a group "testbot · Do Not Disturb · gets it later"), with
 * one short buzz when the first one shows. Nothing while everyone hears. One who stops hearing mid-push drops in, one who
 * hears again leaves, each in one move.
 */
@Composable
internal fun PushHearChip(pushing: String?, listeners: List<PushListener>, group: Boolean, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val cant = if (pushing == null) emptyList() else listeners.filter { it.cantHear() }
    LaunchedEffect(pushing, cant.isNotEmpty()) {
        if (pushing != null && cant.isNotEmpty()) view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }
    // Each one as last shown, kept while their chip leaves.
    val last = remember { LinkedHashMap<String, PushListener>() }
    cant.forEach { last[it.user] = it }
    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        last.keys.toList().forEach { user ->
            androidx.compose.runtime.key(user) {
                val p = last.getValue(user)
                AnimatedVisibility(
                    cant.any { it.user == user },
                    enter = fadeIn(tween(250)) + expandVertically(tween(250)), exit = fadeOut(tween(250)) + shrinkVertically(tween(250)),
                ) {
                    val shape = RoundedCornerShape(20.dp)
                    Row(
                        Modifier.padding(vertical = 3.dp).shadow(4.dp, shape).background(LibraryColors.Raised, shape)
                            .border(1.dp, LibraryColors.Muted.copy(alpha = 0.4f), shape).padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ChipFace(p, cant = true, small = group)
                        val name = android.text.BidiFormatter.getInstance().unicodeWrap(p.name)
                        val until = LocalDismissedUntil.current(p.user)
                        val dismissed = p.status == HeardStatus.SAVED_DISMISSED || (p.status == 0 && p.hear == Hear.DISMISSED)
                        val reason = if (dismissed && until != null) stringResource(R.string.hear_dismissed_line, timeLeft(until)) else hearReason(p.status, p.hear) ?: ""
                        val words = if (group) stringResource(R.string.push_cant_hear_group, name, reason)
                        else com.chencohen.ptt.genderedString(R.string.push_cant_hear, p.user, name, reason)
                        Text(words, color = LibraryColors.Muted, style = LibraryType.Small, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** A listener's face in the chip: teal glowing while they hear, greyed (with its badge) when they can't, plain until known. */
@Composable
private fun ChipFace(p: PushListener, cant: Boolean, small: Boolean = false) {
    val size = if (small) 26.dp else 30.dp
    val lit = p.hearing()
    val grey by animateFloatAsState(if (cant) 0.45f else 1f, tween(250), label = "face grey")
    val glow by animateFloatAsState(if (lit) 1f else 0f, tween(250), label = "face glow")
    val teal = LibraryColors.Accent
    Box(
        Modifier.size(size + 6.dp).drawBehind {
            if (glow > 0f) {
                val r = size.toPx() / 2 + 1.dp.toPx()
                drawCircle(teal.copy(alpha = 0.3f * glow), r + 3.dp.toPx())
                drawCircle(teal.copy(alpha = glow), r, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size).graphicsLayer { alpha = grey }) { com.chencohen.ptt.ui.contacts.Avatar(p.user, size, name = p.name) }
        val reason = when (p.status) {
            HeardStatus.SAVED_DND -> Hear.DND
            HeardStatus.SAVED_SILENT -> Hear.SILENT
            HeardStatus.SAVED_IN_CALL -> Hear.IN_CALL
            HeardStatus.SAVED_DISMISSED -> Hear.DISMISSED
            else -> if (p.status == 0) p.hear else Hear.OK
        }
        HearBadge(if (cant) reason else Hear.OK, if (small) 11.dp else 13.dp, Modifier.align(AbsoluteAlignment.BottomRight))
    }
}

/**
 * A contact's "Let urgent pushes through Do Not Disturb" (2026-11-25, hen; off by default), as rows of their page's
 * "When <name> sends to me" group (2026-12-06, hen: the settings reorganization). Turned on the first time
 * without Do Not Disturb access, it asks for it; without it the note says urgent pushes still arrive, silently.
 */
@Composable
internal fun UrgentRows(
    on: Boolean,
    set: (Boolean) -> Unit,
    /** Ring loudly for urgent messages (2026-12-05, hen; UrgentRing): turning it on turns [on] on too. */
    loud: Boolean = false,
    setLoud: (Boolean) -> Unit = {},
    /** How loud, a share of the alarm volume's most; kept when the finger lifts. */
    level: Double = com.chencohen.ptt.messaging.UrgentRing.DEFAULT_LEVEL,
    setLevel: (Double) -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val notifications = remember { context.getSystemService(android.app.NotificationManager::class.java) }
    var access by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(notifications.isNotificationPolicyAccessGranted) }
    var asking by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    // Back from Android's settings: looked at again.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) access = notifications.isNotificationPolicyAccessGranted }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    SwitchRow(stringResource(R.string.urgent_dnd_title), stringResource(R.string.urgent_dnd_body), on) { now ->
        set(now)
        if (now && !access) asking = true
    }
    if (on && !access) {
        Text(
            stringResource(R.string.urgent_dnd_no_access), color = LibraryColors.Warning, style = LibraryType.Caption,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )
    }
    com.chencohen.ptt.ui.style.RowDivider()
    androidx.compose.foundation.layout.Box(Modifier.testTag("urgent_loud")) {
        SwitchRow(stringResource(R.string.urgent_loud_title), stringResource(R.string.urgent_loud_body), loud) { now ->
            setLoud(now)
            if (now && !access) asking = true
        }
    }
    if (loud) UrgentLoudLevel(level, setLevel)
    if (asking) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.urgent_dnd_ask_title)) },
            text = { Text(stringResource(R.string.urgent_dnd_ask_body)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    asking = false
                    runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                }) { Text(stringResource(R.string.urgent_dnd_ask_open)) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { asking = false }) { Text(stringResource(R.string.urgent_dnd_ask_later)) } },
        )
    }
}

/** Ring loudly's loudness (30% to 100% of the alarm volume) and Test, which plays it a few seconds at that loudness. */
@Composable
private fun UrgentLoudLevel(level: Double, set: (Double) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var value by remember(level) { androidx.compose.runtime.mutableFloatStateOf(level.toFloat()) }
    val label = stringResource(R.string.urgent_loud_level, kotlin.math.round(value * 100).toInt())
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
        Text(label, color = LibraryColors.Muted, style = LibraryType.Caption)
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Slider(
                value = value,
                onValueChange = { value = it },
                onValueChangeFinished = { set(value.toDouble()) },
                valueRange = com.chencohen.ptt.messaging.UrgentRing.MIN_LEVEL.toFloat()..1f,
                modifier = Modifier.weight(1f).testTag("urgent_loud_level")
                    .semantics { contentDescription = label },
            )
            com.chencohen.ptt.ui.style.TextAction(
                stringResource(R.string.urgent_loud_test),
                onClick = { com.chencohen.ptt.UrgentRinger.test(context, value.toDouble()) },
                modifier = Modifier.padding(start = 8.dp).testTag("urgent_loud_test"),
            )
        }
    }
}
