package com.chencohen.ptt.ui.live

import androidx.compose.ui.graphics.toArgb
import com.chencohen.ptt.messaging.GLOBAL_COLORS
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.ui.style.chatHue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * The floating window's pill rings take each person's chat bubble colour, as the chat's own pills do (2026-11-29,
 * hen: "the circle around the avatar in the pill should be the same colour as in chat", "only the circle color").
 */
class PillRingsTest {
    private val dark = false
    private val light = true

    @Test
    fun withNoColoursChosenMineIsMyGreenAndTheirsTheirOutlinesTeal() {
        val s = TalkSettings()
        assertEquals(PillRings.MINE_DEFAULT, PillRings.ringOf(s, "dana", true, null, emptyList(), dark))
        assertEquals(PillRings.THEIRS_DEFAULT, PillRings.ringOf(s, "dana", false, "dana", emptyList(), light))
    }

    @Test
    fun aChatsOwnColoursAreItsBubblesInTheThemesShade() {
        val s = TalkSettings().withColors("dana", 3, 5)
        assertEquals(chatHue(3, false, null)!!.toArgb(), PillRings.ringOf(s, "dana", true, null, emptyList(), dark))
        assertEquals(chatHue(5, true, null)!!.toArgb(), PillRings.ringOf(s, "dana", false, "dana", emptyList(), light))
        // The light and the dark shades differ, as the bubbles' do.
        assertNotEquals(PillRings.ringOf(s, "dana", true, null, emptyList(), dark), PillRings.ringOf(s, "dana", true, null, emptyList(), light))
        // Another chat keeps the default.
        assertEquals(PillRings.MINE_DEFAULT, PillRings.ringOf(s, "sharon", true, null, emptyList(), dark))
    }

    @Test
    fun settingsColoursForEveryChatCountWhereAChatHasNone() {
        val s = TalkSettings().withColors(GLOBAL_COLORS, 1, 4)
        assertEquals(chatHue(1, false, null)!!.toArgb(), PillRings.ringOf(s, "dana", true, null, emptyList(), dark))
        assertEquals(chatHue(4, false, null)!!.toArgb(), PillRings.ringOf(s, "dana", false, "dana", emptyList(), dark))
    }

    @Test
    fun inAGroupEachMemberHasTheirOwnHue() {
        val chat = Group.chatOf("g1")
        val others = listOf("dana", "sharon")
        val s = TalkSettings()
        val hues = s.memberHues(chat, others)
        for (m in others) {
            assertEquals(hues.getValue(m), PillRings.hueOf(s, chat, false, m, others))
            assertEquals(chatHue(hues.getValue(m), false, null)!!.toArgb(), PillRings.ringOf(s, chat, false, m, others, dark))
        }
        // Mine in the group is my bubbles' there.
        assertEquals(PillRings.MINE_DEFAULT, PillRings.ringOf(s, chat, true, null, others, dark))
    }
}
