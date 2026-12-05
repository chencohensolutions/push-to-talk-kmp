package com.chencohen.ptt.messaging

import com.chencohen.ptt.talk.Hear
import com.chencohen.ptt.talk.HungUp
import com.chencohen.ptt.talk.NowPlaying
import com.chencohen.ptt.talk.OwnTalk
import com.chencohen.ptt.talk.TalkPhase
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ChatSliceTest {
    private fun text(id: String, chat: String, at: Long) = TextMessage(id, chat, outgoing = false, body = id, at = at)
    private val dana = Contact("dana", "key", paired = true)
    private val noa = Contact("noa", "key", paired = true)
    private val danas = listOf(text("a", "dana", 1), text("b", "dana", 2))
    private val state = MessagingState(
        contacts = listOf(dana, noa),
        conversations = mapOf("dana" to danas, "noa" to listOf(text("n", "noa", 1))),
        presence = mapOf("dana" to UserPresence("dana", online = true, lastSeen = null, hear = Hear.DND)),
    )

    @Test
    fun whatHappensElsewhereLeavesTheSliceAsItIs() {
        val slicer = ChatSlicer("dana", "me")
        val first = slicer.of(state)
        assertSame(danas, first.messages, "the chat's own list, not a copy")
        assertEquals(Hear.DND, first.hears["dana"])
        // Another contact's presence, typing, draft and message, a clip playing on, another chat's talker, a setting of another chat.
        val elsewhere = state.copy(
            presence = state.presence + ("noa" to UserPresence("noa", online = true, lastSeen = null)),
            typing = mapOf("noa" to 99L),
            drafts = mapOf("noa" to Draft("hi", 5)),
            viewing = mapOf("noa" to 99L),
            conversations = state.conversations + ("noa" to listOf(text("n", "noa", 1), text("m", "noa", 2))),
            unread = mapOf("noa" to 1),
            talk = TalkUiState(talking = mapOf("noa" to listOf(Talker("noa", 1, "clip", 5))), queued = listOf("x")),
            talkSettings = state.talkSettings.copy(keepVoice = setOf("noa"), notifyOnly = setOf("noa")),
        )
        assertSame(first, slicer.of(elsewhere))
    }

    @Test
    fun aClipPlayingOnIsNotAChangeButAnotherClipIs() {
        val slicer = ChatSlicer("dana", "me")
        val playing = NowPlaying("dana", "clip", "dana", live = false)
        val first = slicer.of(state.copy(talk = TalkUiState(playing = playing)))
        assertSame(first, slicer.of(state.copy(talk = TalkUiState(playing = playing.copy(playedMs = 400, behindMs = 30)))))
        assertEquals(0, first.talk.playing?.playedMs)
        assertNotSame(first, slicer.of(state.copy(talk = TalkUiState(playing = playing.copy(clip = "other")))))
    }

    @Test
    fun theChatsOwnChangesAreInIt() {
        val slicer = ChatSlicer("dana", "me")
        val first = slicer.of(state)
        val more = danas + text("c", "dana", 3)
        val next = slicer.of(
            state.copy(
                conversations = state.conversations + ("dana" to more),
                typing = mapOf("dana" to 50L, "noa" to 60L),
                drafts = mapOf("dana" to Draft("he", 5)),
                replying = mapOf("dana" to ReplyRef("a")),
                talk = TalkUiState(
                    talking = mapOf("dana" to listOf(Talker("dana", 1, "clip", 5)), "noa" to listOf(Talker("noa", 1, "other", 5))),
                    own = OwnTalk("dana", "mine", TalkPhase.TALKING, 7),
                    heard = mapOf("mine" to mapOf("dana" to 1), "old" to mapOf("dana" to 2)),
                    suggestCall = "noa",
                ),
                talkSettings = state.talkSettings.copy(keepVideo = setOf("dana"), bothLiveCall = setOf("dana")),
            ),
        )
        assertNotSame(first, next)
        assertSame(more, next.messages)
        assertEquals(mapOf("dana" to 50L), next.typing)
        assertEquals(setOf("dana"), next.drafts.keys)
        assertEquals(ReplyRef("a"), next.replying)
        assertEquals(setOf("dana"), next.talk.talking.keys)
        assertEquals(setOf("mine"), next.talk.heard.keys)
        assertNull(next.talk.suggestCall)
        assertTrue(next.keepVideo && !next.keepVoice && next.autoCall)
        assertEquals(mapOf("dana" to "dana"), next.talkNames)
    }

    @Test
    fun theTalkStateComesThroughWholeButForOtherChats() {
        // 2026-11-30, refactor step 0: the slice once rebuilt the talk state and left out hands-free, the call time,
        // the hang-up, what else plays and the muted clips; the chat's timers read nothing.
        val slicer = ChatSlicer("dana", "me")
        val also = NowPlaying("noa", "n1", "noa", live = true, playedMs = 300)
        val talk = TalkUiState(
            myHandsFreeSince = mapOf("dana" to 10L, "noa" to 11L),
            callSince = mapOf("dana" to 5L, "noa" to 6L),
            hungUp = mapOf("dana" to HungUp("", 20), "noa" to HungUp("noa", 21)),
            alsoPlaying = listOf(also),
            dismissed = mapOf("dana" to 99L, "noa" to 98L),
            dismissedClips = setOf("c1"),
        )
        val slice = slicer.of(state.copy(talk = talk)).talk
        assertEquals(mapOf("dana" to 10L), slice.myHandsFreeSince)
        assertEquals(mapOf("dana" to 5L), slice.callSince)
        assertEquals(mapOf("dana" to HungUp("", 20)), slice.hungUp)
        assertEquals(listOf(also.copy(playedMs = 0)), slice.alsoPlaying, "which clip, not how far")
        assertEquals(mapOf("dana" to 99L), slice.dismissed)
        assertEquals(setOf("c1"), slice.dismissedClips)
        // Every field the slice doesn't cut is the state's own.
        assertEquals(
            talk.copy(myHandsFreeSince = slice.myHandsFreeSince, callSince = slice.callSince, hungUp = slice.hungUp, alsoPlaying = slice.alsoPlaying, dismissed = slice.dismissed),
            slice,
            "nothing else changed",
        )
    }

    @Test
    fun aGroupsSliceHasItsMembersOnly() {
        val group = Group("x", owner = "me", name = "Friends", members = listOf(GroupMember("me", "k"), GroupMember("dana", "k")))
        val chat = group.chat
        val slicer = ChatSlicer(chat, "me")
        val slice = slicer.of(
            state.copy(
                groups = listOf(group),
                typing = mapOf("$chat/dana" to 50L, "dana" to 60L),
                viewing = mapOf("$chat/dana" to 70L, "noa" to 80L),
                presence = state.presence + ("noa" to UserPresence("noa", online = true, lastSeen = null)),
            ),
        )
        assertEquals(group, slice.group)
        assertNull(slice.contact)
        assertEquals(setOf("$chat/dana"), slice.typing.keys)
        assertEquals(setOf("$chat/dana"), slice.viewing.keys)
        assertEquals(setOf("dana"), slice.presences.keys)
        assertEquals(setOf("dana"), slice.memberHues.keys)
        assertEquals(setOf("me", "dana"), slice.hears.keys)
    }

    @Test
    fun aGroupNamesItsMembersAsThisPhoneNamedThem() {
        val group = Group("x", owner = "me", name = "Friends", members = listOf(GroupMember("me", "k"), GroupMember("dana", "k"), GroupMember("noa", "k"), GroupMember("tal", "k")))
        // Dana renamed here; Noa a contact under her user name; Tal not a contact.
        val named = state.copy(groups = listOf(group), contacts = listOf(dana.copy(nickname = "Dana Levi"), noa))
        val slice = ChatSlicer(group.chat, "me").of(named)
        assertEquals(mapOf("dana" to "Dana Levi"), slice.memberNames)
        assertTrue(ChatSlicer("dana", "me").of(named).memberNames.isEmpty(), "a contact's own chat names nobody over its messages")
    }
}
