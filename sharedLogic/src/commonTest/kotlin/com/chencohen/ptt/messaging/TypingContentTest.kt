@file:OptIn(ExperimentalSerializationApi::class)

package com.chencohen.ptt.messaging

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TypingContentTest {
    /** Typing as an app from before replies in a thread knew it (fields 1 to 4). */
    @Serializable
    private data class OlderTyping(
        @ProtoNumber(1) val typing: Boolean = false,
        @ProtoNumber(2) val draft: String? = null,
        @ProtoNumber(3) val selStart: Int = -1,
        @ProtoNumber(4) val selEnd: Int = -1,
    )

    @Test
    fun whatADraftAnswersTravelsAndOlderAppsSkipIt() {
        val now = TypingContent(true, "Hel", 3, 3, ReplyToContent("m1", "p1"))
        val bytes = ProtoBuf.encodeToByteArray(TypingContent.serializer(), now)
        assertEquals(now, ProtoBuf.decodeFromByteArray(TypingContent.serializer(), bytes))
        assertEquals(ReplyRef("m1", "p1"), ProtoBuf.decodeFromByteArray(TypingContent.serializer(), bytes).replyTo?.toRef())
        // An older app reads the rest as before.
        assertEquals(OlderTyping(true, "Hel", 3, 3), ProtoBuf.decodeFromByteArray(OlderTyping.serializer(), bytes))
        // Nor does it know that the box says when it is left (2026-12-23), and its own drafts don't say it.
        val focused = ProtoBuf.encodeToByteArray(TypingContent.serializer(), TypingContent(true, "Hel", 3, 3, focused = true))
        assertEquals(true, ProtoBuf.decodeFromByteArray(TypingContent.serializer(), focused).focused)
        assertEquals(OlderTyping(true, "Hel", 3, 3), ProtoBuf.decodeFromByteArray(OlderTyping.serializer(), focused))
        // An older app's draft answers nothing: shown at the chat's end, as before.
        val older = ProtoBuf.encodeToByteArray(OlderTyping.serializer(), OlderTyping(true, "Hel", 3, 3))
        assertNull(ProtoBuf.decodeFromByteArray(TypingContent.serializer(), older).replyTo)
        assertEquals(false, ProtoBuf.decodeFromByteArray(TypingContent.serializer(), older).focused)
    }
}
