package com.chencohen.ptt.ui.location

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.location.meet.RoadsCard
import com.chencohen.ptt.location.meet.RoadsState
import com.chencohen.ptt.location.meet.RoadsTrouble
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.util.ByteSizes

/*
 * The roads on this phone (2026-12-31, hen; docs/screens/location.md, "Roads"): asked for and shown coming on a
 * meeting's card, and their row in Settings › Privacy. What is said and when is sharedLogic's (location/meet/RoadData).
 */

@Composable
private fun troubleWords(trouble: RoadsTrouble): String = stringResource(
    when (trouble) {
        RoadsTrouble.NETWORK -> R.string.location_roads_network
        RoadsTrouble.ROOM -> R.string.location_roads_room
        RoadsTrouble.BROKEN -> R.string.location_roads_broken
    },
)

/** On the meeting's card. */
@Composable
internal fun RoadsLine(card: RoadsCard, get: () -> Unit, stop: () -> Unit) {
    when (card) {
        is RoadsCard.Ask -> Row(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("location-roads-ask"), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(stringResource(R.string.location_roads_ask, ByteSizes.mb(card.size)), color = LibraryColors.OnBackground, style = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold))
                Text(card.again?.let { troubleWords(it) } ?: stringResource(R.string.location_roads_why), color = LibraryColors.Muted, style = LibraryType.Caption)
            }
            MeetButton(stringResource(R.string.location_roads_get), "location-roads-get", onClick = get)
        }
        is RoadsCard.Getting -> Coming(card, stop, Modifier.padding(top = 8.dp))
        RoadsCard.Checking -> Text(stringResource(R.string.location_roads_checking), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(top = 8.dp).testTag("location-roads-checking"))
    }
}

@Composable
private fun Coming(card: RoadsCard.Getting, stop: () -> Unit, modifier: Modifier) {
    Row(modifier.fillMaxWidth().testTag("location-roads-progress"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(stringResource(R.string.location_roads_getting, ByteSizes.mb(card.done), ByteSizes.mb(card.size)), color = LibraryColors.Muted, style = LibraryType.Caption)
            LinearProgressIndicator(progress = { card.part }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = LocationTeal, trackColor = LibraryColors.Muted.copy(alpha = 0.2f))
        }
        MeetButton(stringResource(R.string.location_roads_stop), "location-roads-stop", onClick = stop)
    }
}

/** Settings › Privacy › Roads for meeting: their size with Delete, or Get. */
@Composable
internal fun RoadsRow(state: RoadsState, refresh: () -> Unit, get: () -> Unit, delete: () -> Unit) {
    LaunchedEffect(Unit) { refresh() }
    val have = state.have
    val offer = state.offer
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).testTag("privacy-roads")) {
        Text(stringResource(R.string.privacy_roads), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
        val body = when {
            have != null -> stringResource(R.string.privacy_roads_here, ByteSizes.mb(have.size))
            offer == null -> stringResource(R.string.privacy_roads_none)
            state.byTap -> stringResource(R.string.privacy_roads_by_tap, ByteSizes.mb(offer.size))
            else -> stringResource(R.string.privacy_roads_missing, ByteSizes.mb(offer.size))
        }
        Text(body, color = LibraryColors.Muted, style = LibraryType.Caption)
        if (state.newer && !state.busy && offer != null) Text(stringResource(R.string.privacy_roads_newer, ByteSizes.mb(offer.size)), color = LibraryColors.Muted, style = LibraryType.Caption)
        val done = state.done
        val trouble = state.trouble
        when {
            state.checking -> Text(stringResource(R.string.location_roads_checking), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(top = 8.dp).testTag("location-roads-checking"))
            // (With roads here already, Stop would delete those too: the newer ones just come.)
            done != null && offer != null -> if (have == null) Coming(RoadsCard.Getting(done, offer.size), delete, Modifier.padding(top = 8.dp))
            else Text(stringResource(R.string.location_roads_getting, ByteSizes.mb(done), ByteSizes.mb(offer.size)), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(top = 8.dp).testTag("location-roads-progress"))
            trouble != null -> Text(troubleWords(trouble), color = LibraryColors.Error, style = LibraryType.Caption, modifier = Modifier.padding(top = 4.dp).testTag("privacy-roads-trouble"))
        }
        if (!state.busy) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (offer != null && have != offer) MeetButton(stringResource(if (have == null) R.string.location_roads_get else R.string.privacy_roads_update), "privacy-roads-get", Modifier.padding(top = 8.dp), onClick = get)
            if (have != null) MeetButton(stringResource(R.string.privacy_roads_delete), "privacy-roads-delete", Modifier.padding(top = 8.dp), LibraryColors.Error, delete)
        }
    }
}
