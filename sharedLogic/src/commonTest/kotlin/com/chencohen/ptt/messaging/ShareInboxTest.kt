package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals

class ShareInboxTest {
    private class Fake(val items: MutableList<InboxItem>) : InboxFiles {
        override fun list() = items.toList()
        override fun delete(path: String) { items.removeAll { it.path == path } }
    }

    private val now = 10L * ShareInbox.MAX_AGE_MS

    @Test fun dropsEmptyAndOldKeepsTheRestOldestFirst() {
        val files = Fake(mutableListOf(
            InboxItem("/b", "b.jpg", 10, now - 1000),
            InboxItem("/a", "a.jpg", 10, now - 5000),
            InboxItem("/empty", "e.jpg", 0, now),
            InboxItem("/old", "o.jpg", 10, now - ShareInbox.MAX_AGE_MS - 1),
        ))
        val inbox = ShareInbox(files) { now }
        assertEquals(listOf("/a", "/b"), inbox.pending().map { it.path })
        assertEquals(listOf("/a", "/b"), files.items.map { it.path }.sorted())
    }

    @Test fun batchIsCappedAndDoneDeletes() {
        val files = Fake((1..30).map { InboxItem("/f$it", "f$it", 1, now - it).let { i -> i } }.toMutableList())
        val inbox = ShareInbox(files) { now }
        assertEquals(ShareInbox.MAX_ITEMS, inbox.batch().size)
        inbox.done(inbox.batch().map { it.path })
        assertEquals(10, files.items.size)
        inbox.discard()
        assertEquals(0, files.items.size)
    }
}
