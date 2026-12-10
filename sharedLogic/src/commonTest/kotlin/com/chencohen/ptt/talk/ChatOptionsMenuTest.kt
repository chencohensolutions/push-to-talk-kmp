package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.ChatOption
import com.chencohen.ptt.messaging.ChatOptions
import com.chencohen.ptt.messaging.ChatSilence
import com.chencohen.ptt.messaging.ChatSilences
import com.chencohen.ptt.messaging.ChatTones
import com.chencohen.ptt.messaging.OptionChip
import com.chencohen.ptt.messaging.OptionChipKind
import com.chencohen.ptt.messaging.SilenceLength
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.messaging.Tone
import com.chencohen.ptt.messaging.ToneLength
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The options card, Fable's menu (2026-12-02, hen): "When I send to <name>" and "When <name> sends to me", and the
// button's state pill.
class ChatOptionsMenuTest {
    private val now = 1_000_000L
    private val five = ChatSilences.ms(SilenceLength.FIVE_MIN)

    @Test
    fun urgentLastsTheNextMessageOrAnHourButNeverUntilTurnedOff() {
        assertEquals(listOf(ToneLength.NEXT, ToneLength.HOUR), ChatTones.lengths(Tone.URGENT))
        assertEquals(listOf(ToneLength.UNTIL_OFF, ToneLength.NEXT, ToneLength.HOUR, ToneLength.EIGHT_HOURS), ChatTones.lengths(Tone.QUIET))
        assertEquals(ToneLength.UNTIL_OFF, ChatTones.defaultLength(Tone.QUIET))
        assertEquals(ToneLength.NEXT, ChatTones.defaultLength(Tone.URGENT))
        val urgent = ChatTones.set(emptyMap(), "a", Tone.URGENT, now)
        assertEquals(urgent, ChatTones.setLength(urgent, "a", ToneLength.UNTIL_OFF, now), "refused")
        assertEquals(urgent, ChatTones.setLength(urgent, "a", ToneLength.EIGHT_HOURS, now), "eight hours refused too")
        val hour = ChatTones.setLength(urgent, "a", ToneLength.HOUR, now)
        assertEquals(ToneLength.HOUR, hour.getValue("a").length)
        // Through the card's own door too.
        val talk = ChatOptions.setLength(TalkSettings(tones = urgent), "a", ToneLength.UNTIL_OFF, now)
        assertEquals(ToneLength.NEXT, talk.tones.getValue("a").length)
    }

    @Test
    fun aSecondTileStartsTheTimeAgainForBothAndALengthReappliesToThem() {
        var s = ChatSilence(0, 0, SilenceLength.FIVE_MIN)
        s = ChatSilences.change(s, voice = true, messages = false, SilenceLength.FIVE_MIN, now)
        assertEquals(ChatSilence(now + five, 0, SilenceLength.FIVE_MIN), s)

        // A minute later Messages is turned on: both run five minutes from now.
        val later = now + 60_000
        s = ChatSilences.change(s, voice = true, messages = true, SilenceLength.FIVE_MIN, later)
        assertEquals(ChatSilence(later + five, later + five, SilenceLength.FIVE_MIN), s)

        // A new length: both from now for an hour.
        val again = later + 30_000
        s = ChatSilences.change(s, voice = true, messages = true, SilenceLength.HOUR, again)
        assertEquals(ChatSilence(again + ChatTones.HOUR_MS, again + ChatTones.HOUR_MS, SilenceLength.HOUR), s)

        // Voice off: Messages keeps its time.
        val off = again + 60_000
        s = ChatSilences.change(s, voice = false, messages = true, SilenceLength.HOUR, off)
        assertEquals(ChatSilence(0, again + ChatTones.HOUR_MS, SilenceLength.HOUR), s)

        // Both off: nothing, the length stays chosen.
        s = ChatSilences.change(s, voice = false, messages = false, SilenceLength.HOUR, off)
        assertEquals(ChatSilence(0, 0, SilenceLength.HOUR), s)

        // Until turned off: a year.
        s = ChatSilences.change(s, voice = true, messages = false, SilenceLength.UNTIL_OFF, off)
        assertEquals(off + ChatSilences.UNTIL_OFF_MS, s.voiceUntil)

        // Eight hours.
        s = ChatSilences.change(s, voice = true, messages = true, SilenceLength.EIGHT_HOURS, off)
        assertEquals(ChatSilence(off + 8 * ChatTones.HOUR_MS, off + 8 * ChatTones.HOUR_MS, SilenceLength.EIGHT_HOURS), s)
    }

    @Test
    fun theSilenceStartsUntilTurnedOffAndOffersEightHours() {
        assertEquals(
            listOf(SilenceLength.UNTIL_OFF, SilenceLength.FIVE_MIN, SilenceLength.HOUR, SilenceLength.EIGHT_HOURS),
            ChatSilences.lengths,
        )
        assertEquals(SilenceLength.UNTIL_OFF, ChatSilences.lengthOf(TalkSettings(), "dana"), "nothing chosen yet")
        // A length kept by an older app keeps its meaning.
        assertEquals(SilenceLength.FIVE_MIN, ChatSilences.lengthOf(TalkSettings(silenceLengths = mapOf("dana" to 0)), "dana"))
        assertEquals(SilenceLength.HOUR, ChatSilences.lengthOf(TalkSettings(silenceLengths = mapOf("dana" to 1)), "dana"))
        assertEquals(SilenceLength.UNTIL_OFF, ChatSilences.lengthOf(TalkSettings(silenceLengths = mapOf("dana" to 2)), "dana"))
        // Turning a tile on with nothing chosen: until turned off.
        val on = ChatSilences.change(ChatSilences.of(TalkSettings(), "dana", 0, now), voice = false, messages = true, ChatSilences.lengthOf(TalkSettings(), "dana"), now)
        assertEquals(now + ChatSilences.UNTIL_OFF_MS, on.messagesUntil)
    }

    @Test
    fun eightHoursShowTheirEndTimeOnThePill() {
        val eight = 8 * ChatTones.HOUR_MS
        // Quiet for eight hours: the moon with its end.
        val quiet = TalkSettings(tones = ChatTones.setLength(ChatTones.set(emptyMap(), "dana", Tone.QUIET, now), "dana", ToneLength.EIGHT_HOURS, now))
        val view = ChatOptions.view(quiet, "dana", now, 0)
        assertEquals(now + eight, view.endsAt)
        assertEquals(listOf(OptionChip(OptionChipKind.QUIET, ToneLength.EIGHT_HOURS, now + eight)), view.chips)
        assertEquals(emptyList(), ChatOptions.view(quiet, "dana", now + eight, 0).chips, "over after eight hours")
        // Their silence for eight hours: its end time, not ∞, also later on.
        val silenced = TalkSettings(silencedMessages = mapOf("dana" to now + eight))
        assertEquals(listOf(OptionChip(OptionChipKind.SILENCE, SilenceLength.EIGHT_HOURS, now + eight)), ChatOptions.view(silenced, "dana", now, 0).chips)
        assertEquals(
            listOf(OptionChip(OptionChipKind.SILENCE, SilenceLength.EIGHT_HOURS, now + eight)),
            ChatOptions.view(silenced, "dana", now + 3 * ChatTones.HOUR_MS, 0).chips,
        )
    }

    @Test
    fun silencedMessagesAreQuietButAnUrgentOneStillSounds() {
        val talk = TalkSettings(silencedMessages = mapOf("dana" to now + five), urgentThroughDnd = setOf("dana"))
        assertEquals(Tone.QUIET, ChatSilences.noticeTone(talk, "dana", "dana", Tone.NORMAL, 0L, now))
        assertEquals(Tone.URGENT, ChatSilences.noticeTone(talk, "dana", "dana", Tone.URGENT, 0L, now), "urgent is heard")
        assertEquals(Tone.NORMAL, ChatSilences.noticeTone(talk, "dana", "dana", Tone.NORMAL, 0L, now + five), "over")
        // An urgent one from someone not let through DND is an ordinary message, still not quieted.
        val notLet = talk.copy(urgentThroughDnd = emptySet())
        assertEquals(Tone.NORMAL, ChatSilences.noticeTone(notLet, "dana", "dana", Tone.URGENT, 0L, now))
        assertEquals(Tone.QUIET, ChatSilences.noticeTone(TalkSettings(), "dana", "dana", Tone.QUIET, 0L, now), "sent quietly")
    }

    @Test
    fun aSilencedTalkersMessagesAreQuietToo() {
        // 2026-12-10, hen: their voice silenced here for 5 minutes (Silence beside Push), their texts come silently too.
        val talk = TalkSettings(urgentThroughDnd = setOf("dana"))
        assertEquals(Tone.QUIET, ChatSilences.noticeTone(talk, "dana", "dana", Tone.NORMAL, now + five, now))
        assertEquals(Tone.URGENT, ChatSilences.noticeTone(talk, "dana", "dana", Tone.URGENT, now + five, now), "urgent is heard")
        assertEquals(Tone.NORMAL, ChatSilences.noticeTone(talk, "dana", "dana", Tone.NORMAL, now + five, now + five), "over")
        assertEquals(Tone.NORMAL, ChatSilences.noticeTone(talk, "dana", "dana", Tone.NORMAL, 0L, now), "not silenced")
    }

    @Test
    fun showTalkButtonIsOnByDefaultAndPerChat() {
        // 2026-12-04, hen: "in the menu it should be show the talk button and enabled by default".
        val talk = TalkSettings()
        assertTrue(ChatOptions.view(talk, "dana", now, 0).showPush, "on by default")
        val off = ChatOptions.set(talk, "dana", ChatOption.SHOW_PUSH, false, now)
        assertEquals(setOf("dana"), off.hidePush)
        assertFalse(ChatOptions.view(off, "dana", now, 0).showPush)
        assertTrue(ChatOptions.view(off, "sam", now, 0).showPush, "only that chat")
        assertEquals(emptyList(), ChatOptions.view(off, "dana", now, 0).chips, "never on the button")
        val back = ChatOptions.set(off, "dana", ChatOption.SHOW_PUSH, true, now)
        assertEquals(emptySet(), back.hidePush)
    }

    @Test
    fun floatingChatIsSettingsOrItsOppositePerChat() {
        // 2026-12-04, hen: "the first option is the global setting, the second option is the inverse option".
        val on = TalkSettings(quickReply = true)
        val first = ChatOptions.view(on, "dana", now, 0)
        assertTrue(first.floatingChat, "follows Settings by default")
        assertFalse(first.floatingOwn)
        val offHere = ChatOptions.set(on, "dana", ChatOption.FLOATING_OWN, true, now)
        assertFalse(offHere.quickReplyIn("dana"), "the second choice is the opposite: off")
        assertTrue(offHere.quickReplyIn("sam"), "only that chat")
        assertTrue(ChatOptions.view(offHere, "dana", now, 0).floatingOwn)
        assertEquals(emptyMap(), ChatOptions.set(offHere, "dana", ChatOption.FLOATING_OWN, false, now).quickReplyFor, "back to Settings")

        val off = TalkSettings(quickReply = false)
        val onHere = ChatOptions.set(off, "dana", ChatOption.FLOATING_OWN, true, now)
        assertTrue(onHere.quickReplyIn("dana"), "Settings off: the second choice is on")
        assertFalse(onHere.quickReplyIn("sam"))

        // Settings flipped later: the chat keeps its own choice; now the same as Settings, it reads as "As in Settings".
        val flipped = offHere.copy(quickReply = false)
        assertFalse(flipped.quickReplyIn("dana"))
        assertFalse(ChatOptions.view(flipped, "dana", now, 0).floatingOwn)
    }

    @Test
    fun turningTellThemBackToSettingsRemovesTheChatsOwnChoice() {
        val talk = TalkSettings(tellMuted = true)
        val off = ChatOptions.set(talk, "dana", ChatOption.TELL_MUTED, false, now)
        assertEquals(mapOf("dana" to false), off.tellMutedFor)
        assertFalse(off.tellsMuted("dana"))
        val back = ChatOptions.set(off, "dana", ChatOption.TELL_MUTED, true, now)
        assertEquals(emptyMap(), back.tellMutedFor, "follows Settings again")
        assertTrue(ChatOptions.view(back, "dana", now, 0).tellMuted)
    }

    @Test
    fun thePillShowsMyToneFirstThenTheSilenceAndNothingAtNormal() {
        val none = TalkSettings()
        assertEquals(emptyList(), ChatOptions.view(none, "dana", now, 0).chips, "the round button")
        // Live typing and Show I've read never show on the button.
        assertEquals(emptyList(), ChatOptions.view(none.copy(hideRead = setOf("dana"), liveTypingFor = mapOf("dana" to true)), "dana", now, 0).chips)

        val quiet = none.copy(tones = ChatTones.set(emptyMap(), "dana", Tone.QUIET, now))
        assertEquals(listOf(OptionChip(OptionChipKind.QUIET, ToneLength.UNTIL_OFF, null)), ChatOptions.view(quiet, "dana", now, 0).chips, "∞ by default")

        // Quiet and their voice silenced for five minutes: two chips, mine first.
        val both = ChatOptions.view(quiet, "dana", now, now + five).chips
        assertEquals(listOf(OptionChipKind.QUIET, OptionChipKind.SILENCE), both.map { it.kind })
        assertEquals(OptionChip(OptionChipKind.SILENCE, SilenceLength.FIVE_MIN, now + five), both[1])

        // Urgent, next message; their messages silenced until turned off: ∞.
        val urgent = none.copy(tones = ChatTones.set(emptyMap(), "dana", Tone.URGENT, now), silencedMessages = mapOf("dana" to now + ChatSilences.UNTIL_OFF_MS))
        assertEquals(
            listOf(OptionChip(OptionChipKind.URGENT, ToneLength.NEXT, null), OptionChip(OptionChipKind.SILENCE, SilenceLength.UNTIL_OFF, null)),
            ChatOptions.view(urgent, "dana", now, 0).chips,
        )
        // The silence alone, an hour.
        val hour = ChatOptions.view(none, "dana", now, now + ChatTones.HOUR_MS).chips
        assertEquals(listOf(OptionChip(OptionChipKind.SILENCE, SilenceLength.HOUR, now + ChatTones.HOUR_MS)), hour)
        assertNull(ChatOptions.view(none, "dana", now + five, now + five).chips.firstOrNull(), "ended")
    }

    @Test
    fun whetherUrgentIsAllowedTravelsInAboutBothWays() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        hen.messaging.appVersion = "1.5.0"
        bot.messaging.appVersion = "1.5.0"
        // Nothing said yet: allowed (not greyed).
        assertTrue(ChatOptions.view(hen.state.talkSettings, "testbot", hen.clock, 0).urgentAllowed)

        hen.messaging.shareAbout()
        bot.messaging.shareAbout()
        advanceUntilIdle()
        assertEquals(false, bot.state.talkSettings.urgentFrom["hen"], "hen doesn't let testbot's urgent through")
        assertEquals(false, hen.state.talkSettings.urgentFrom["testbot"])
        assertFalse(ChatOptions.view(hen.state.talkSettings, "testbot", hen.clock, 0).urgentAllowed, "greyed")

        // testbot lets hen through Do Not Disturb: hen's card knows at once.
        bot.messaging.setTalkSettings(bot.messaging.talkSettings().let { it.copy(urgentThroughDnd = it.urgentThroughDnd + "hen") })
        advanceUntilIdle()
        assertEquals(true, hen.state.talkSettings.urgentFrom["testbot"])
        assertTrue(ChatOptions.view(hen.state.talkSettings, "testbot", hen.clock, 0).urgentAllowed)
        assertEquals(false, bot.state.talkSettings.urgentFrom["hen"], "the other way is hen's to say")

        // And hen lets testbot through.
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(urgentThroughDnd = it.urgentThroughDnd + "testbot") })
        advanceUntilIdle()
        assertEquals(true, bot.state.talkSettings.urgentFrom["hen"])
        // Kept across a restart of the settings, and never written by the screens.
        assertEquals(mapOf("hen" to true), bot.settings.urgentFrom)
        bot.messaging.setTalkSettings(bot.messaging.talkSettings().copy(urgentFrom = emptyMap()))
        assertEquals(true, bot.state.talkSettings.urgentFrom["hen"])
        // A group is never greyed.
        assertTrue(ChatSilences.urgentAllowed(TalkSettings(urgentFrom = mapOf("#g1" to false)), "#g1"))
        hen.stop()
        bot.stop()
    }

    @Test
    fun theVoiceTileIsTheChatsMuteAndUntilTurnedOffIsAYearTheTalkerKeepsToAnHour() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        hen.messaging.setSilence("testbot", voice = true, messages = false, length = SilenceLength.FIVE_MIN)
        advanceUntilIdle()
        assertEquals(hen.clock + five, hen.state.talk.dismissed["testbot"])
        assertFalse(ChatSilences.messagesSilenced(hen.state.talkSettings, "testbot", hen.clock))

        // Messages on a minute later: both from now.
        hen.clock += 60_000
        hen.messaging.setSilence("testbot", voice = true, messages = true, length = SilenceLength.FIVE_MIN)
        advanceUntilIdle()
        assertEquals(hen.clock + five, hen.state.talk.dismissed["testbot"])
        assertEquals(hen.clock + five, hen.state.talkSettings.silencedMessages["testbot"])
        assertEquals(hen.clock + five, hen.settings.silencedMessages["testbot"], "kept")

        // Until turned off: a year here; testbot's phone keeps what it was told to an hour.
        hen.messaging.setSilence("testbot", voice = true, messages = true, length = SilenceLength.UNTIL_OFF)
        advanceUntilIdle()
        assertEquals(hen.clock + ChatSilences.UNTIL_OFF_MS, hen.state.talk.dismissed["testbot"])
        assertEquals(SilenceLength.UNTIL_OFF, hen.state.talkSettings.silenceLengths["testbot"])
        val told = bot.state.talk.dismissedBy["hen"]?.get("hen")
        assertTrue(told != null && told <= bot.clock + MuteLength.LONGEST_MS, "clamped: $told")

        // Both off: the mute ends and the messages sound again.
        hen.messaging.setSilence("testbot", voice = false, messages = false, length = SilenceLength.UNTIL_OFF)
        advanceUntilIdle()
        assertNull(hen.state.talk.dismissed["testbot"])
        assertFalse(ChatSilences.messagesSilenced(hen.state.talkSettings, "testbot", hen.clock))
        hen.stop()
        bot.stop()
    }
}
