package com.chencohen.ptt.ui.face

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.FaceGift
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.TextAction

/**
 * A face made for someone (2026-12-07, hen; FaceGift, Fable's mock "She is told, in the chat"), as a card in the chat
 * instead of words. Theirs, taken: "Hen made you a face. It's your picture now", with Keep it ([keep], which leaves the
 * card without its buttons) and Change or remove ([change]: Your picture). Not taken: that this user kept their own.
 * Mine: "You made Dana a face".
 */
@Composable
internal fun FaceGiftCard(message: TextMessage, keep: (String) -> Unit, change: () -> Unit) {
    val context = LocalContext.current
    val state by com.chencohen.ptt.messagingState(context.applicationContext).collectAsState()
    val name = state.contacts.firstOrNull { it.user == message.user }?.name ?: message.user
    val (face, title, body) = when (message.faceGift) {
        FaceGift.SENT -> Triple(message.user, stringResource(R.string.face_gift_card_mine, name), stringResource(R.string.face_gift_card_mine_body))
        FaceGift.NOT_TAKEN -> Triple(message.user, stringResource(R.string.face_gift_card_title, name), stringResource(R.string.face_gift_card_kept_own))
        else -> Triple("", stringResource(R.string.face_gift_card_title, name), stringResource(R.string.face_gift_card_body))
    }
    Column(
        Modifier.padding(vertical = 6.dp).widthIn(max = 300.dp).fillMaxWidth()
            .background(LibraryColors.Raised, LibraryShapes.Card).padding(16.dp).testTag("face-gift-card"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Avatar(face, 64.dp, name = name)
        Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, textAlign = TextAlign.Center)
        Text(body, color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = TextAlign.Center)
        if (message.faceGift == FaceGift.TAKEN) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextAction(stringResource(R.string.face_gift_keep), { keep(message.id) })
                TextAction(stringResource(R.string.face_gift_change), change)
            }
        }
    }
}
