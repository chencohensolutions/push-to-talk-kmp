package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Refactor step 8: the Chats and Calls lists and their rows' lines, once for Android and iOS. */
class ChatListTest {
    private fun text(id: String, chat: String, at: Long, outgoing: Boolean = false, author: String? = null, body: String = "hi") =
        TextMessage(id, chat, outgoing, body, at, author = author)

    private val dana = Contact("dana", "k", paired = true, addedAt = 100)
    private val omer = Contact("omer", "k", paired = true, addedAt = 300)
    private val family = Group("g1", owner = "hen", name = "Family", members = listOf(GroupMember("hen", "k")), createdAt = 200)
    private val invite = Group("g2", owner = "dana", serverInvited = listOf("hen"))

    @Test
    fun rowsAreTheLatestTextFirstThenTheNewestAndInvitationsAreCards() {
        val state = MessagingState(
            contacts = listOf(dana, omer),
            groups = listOf(family, invite),
            lastMessages = mapOf("dana" to text("m1", "dana", 5_000)),
            unread = mapOf("dana" to 3),
        )
        val rows = ChatList.rows(state, "hen")
        // dana has a text; then omer (added 300) before Family (created 200); the invitation isn't a row.
        assertEquals(listOf("dana", "omer", family.chat), rows.map { it.chat })
        assertEquals(3, rows[0].unread)
        assertEquals(family, rows[2].group)
        assertEquals(listOf(invite), ChatList.invitations(state, "hen"))
    }

    @Test
    fun callsAreEveryCallEntryNewestFirst() {
        val call = { id: String, at: Long -> text(id, "dana", at).copy(call = CallEntry(video = false, outcome = CallOutcome.MISSED)) }
        val state = MessagingState(conversations = mapOf("dana" to listOf(call("c1", 1), text("t", "dana", 2)), "omer" to listOf(call("c2", 3))))
        assertEquals(listOf("c2", "c1"), ChatList.calls(state).map { it.id })
    }

    @Test
    fun badgeStopsAt99() {
        assertEquals("7", ChatList.badge(7))
        assertEquals("99", ChatList.badge(99))
        assertEquals("99+", ChatList.badge(100))
    }

    @Test
    fun aContactsLineSaysWhatIsWrongFirst() {
        val last = text("m", "dana", 1)
        assertEquals(RowLineKind.BLOCKED, ChatList.line(dana.copy(blocked = true, changedKey = "x"), last).kind)
        val changed = ChatList.line(dana.copy(changedKey = "x"), last)
        assertEquals(RowLineKind.KEY_CHANGED, changed.kind)
        assertTrue(changed.warning)
        assertEquals(RowLineKind.WAITING, ChatList.line(dana.copy(paired = false), last).kind)
        val lastLine = ChatList.line(dana, last.copy(outgoing = true))
        assertEquals(RowLineKind.LAST, lastLine.kind)
        assertTrue(lastLine.mine)
        assertEquals(RowLineKind.PAIRED, ChatList.line(dana, null).kind)
    }

    @Test
    fun aGroupsLineIsGoneOrTheLastWithItsWriterOrTheCount() {
        assertEquals(RowLineKind.GONE, ChatList.line(family.copy(gone = true), text("m", family.chat, 1), null).kind)
        val last = ChatList.line(family, text("m", family.chat, 1, author = "dana"), null)
        assertEquals(RowLineKind.LAST, last.kind)
        assertTrue(last.group)
        assertEquals("dana", last.author)
        assertEquals("Dana Levi", ChatList.line(family, text("m", family.chat, 1, author = "dana"), "Dana Levi").author)
        val members = ChatList.line(family, null, null)
        assertEquals(RowLineKind.MEMBERS, members.kind)
        assertEquals(1, members.count)
        assertNull(ChatList.lineOf(ChatListRow("x", null, null, null, 0, false, null)))
    }

    @Test
    fun aPreviewIsDeletedACallAClipMediaOrTheText() {
        val m = text("m", "dana", 1, body = "words")
        assertEquals(PreviewKind.DELETED, MessagePreview.of(m.copy(deleted = true, body = "")).kind)
        assertEquals(PreviewKind.CALL, MessagePreview.of(m.copy(call = CallEntry(video = true, outcome = CallOutcome.ANSWERED))).kind)
        val burst = MessagePreview.of(m.copy(body = "", clip = Clip("c", "k", ClipKind.BURST, durationMs = 4_000)))
        assertEquals(PreviewKind.BURST, burst.kind)
        assertEquals(4_000, burst.lengthMs)
        assertEquals(PreviewKind.VOICE, MessagePreview.of(m.copy(body = "", clip = Clip("c", "k", ClipKind.VOICE))).kind)
        // A row says a deleted message is deleted, its words or not (2026-11-30: no blank line, no old words).
        assertEquals(PreviewKind.DELETED, MessagePreview.of(m.copy(deleted = true)).kind)
        assertEquals("", MessagePreview.of(m.copy(deleted = true)).text)
        // A picture without words says "Picture", one with a caption the caption, a file "File".
        assertEquals(PreviewKind.PICTURE, MessagePreview.of(m.copy(body = "", media = MediaContent(items = listOf(AttachmentContent(kind = MediaKind.IMAGE))))).kind)
        assertEquals(PreviewKind.FILE, MessagePreview.of(m.copy(body = "", media = MediaContent(items = listOf(AttachmentContent(kind = MediaKind.FILE))))).kind)
        val video = MediaContent(items = listOf(AttachmentContent(kind = MediaKind.VIDEO)))
        assertEquals(PreviewKind.VIDEO, MessagePreview.of(m.copy(body = "", media = video)).kind)
        val captioned = MessagePreview.of(m.copy(body = "", media = video.copy(caption = "the sea")))
        assertEquals(PreviewKind.CAPTION, captioned.kind)
        assertEquals("the sea", captioned.text)
        assertEquals(PreviewKind.PICTURE, MessagePreview.of(m.copy(body = "", media = MediaContent())).kind)
        // Media with words reads as the words.
        assertEquals(PreviewKind.TEXT, MessagePreview.of(m.copy(media = video)).kind)
        assertEquals("words", MessagePreview.of(m).text)
    }

    @Test
    fun namesAndPicks() {
        assertEquals("dana", ChatNames.title(dana))
        assertEquals("Dana · dana", ChatNames.title(dana.copy(nickname = "Dana")))
        assertEquals("omer", ChatNames.titleOf(null, "omer"))
        assertNull(ChatNames.group(Group("g3", owner = "hen", name = "  ")))
        val state = MessagingState(contacts = listOf(dana.copy(nickname = "Dana")), groups = listOf(family, Group("g3", owner = "hen")))
        assertEquals("Dana", ChatNames.user(state, "dana"))
        assertEquals("omer", ChatNames.user(state, "omer"))
        assertEquals("Family", ChatNames.chat(state, family.chat, "A group"))
        assertEquals("A group", ChatNames.chat(state, Group.chatOf("g3"), "A group"))
        assertEquals("A group", ChatNames.chat(state, Group.chatOf("nope"), "A group"))
        assertEquals("Dana", ChatNames.chat(state, "dana", "A group"))

        assertEquals(listOf(omer), ChatPicks.contacts(listOf(dana.copy(blocked = true), omer, dana.copy(user = "x", paired = false))))
        assertTrue(ChatPicks.canPick(family, "hen"))
        assertEquals(false, ChatPicks.canPick(family.copy(gone = true), "hen"))
        assertEquals(false, ChatPicks.canPick(family, "dana"))
    }

    @Test
    fun aGroupsRowNamesItsLastWriterAsThisPhoneNamedThem() {
        val state = MessagingState(
            contacts = listOf(dana.copy(nickname = "Dana Levi")),
            groups = listOf(family),
            lastMessages = mapOf(family.chat to text("m", family.chat, 1, author = "dana")),
        )
        assertEquals("Dana Levi", ChatList.lineOf(ChatList.rows(state, "hen").single { it.group != null })!!.author)
        val stranger = state.copy(lastMessages = mapOf(family.chat to text("m", family.chat, 1, author = "tal")))
        assertEquals("tal", ChatList.lineOf(ChatList.rows(stranger, "hen").single { it.group != null })!!.author)
    }
}
