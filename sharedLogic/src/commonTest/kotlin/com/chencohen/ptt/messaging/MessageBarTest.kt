package com.chencohen.ptt.messaging

import com.chencohen.ptt.messaging.MessageBar.End
import com.chencohen.ptt.messaging.MessageBar.Entry
import kotlin.test.Test
import kotlin.test.assertEquals

/** The writing pill's end (camera or Send) and +'s tray. */
class MessageBarTest {
    @Test
    fun theCameraTurnsIntoSendWithWords() {
        assertEquals(End.CAMERA, MessageBar.end("", camera = true, saying = false))
        assertEquals(End.SEND, MessageBar.end("hi", camera = true, saying = false))
        // Only spaces can't be sent.
        assertEquals(End.CAMERA, MessageBar.end("  \n", camera = true, saying = false))
    }

    @Test
    fun noCameraWhereThereIsNoneOrWhileMyPushFillsThePill() {
        assertEquals(End.NOTHING, MessageBar.end("", camera = false, saying = false))
        assertEquals(End.SEND, MessageBar.end("hi", camera = false, saying = false))
        assertEquals(End.NOTHING, MessageBar.end("", camera = true, saying = true))
        assertEquals(End.SEND, MessageBar.end("hi", camera = true, saying = true))
    }

    @Test
    fun theSentCopyIsUnseenOnThePillAndWholeOnceItIsOnItsWay() {
        assertEquals(0f, MessageBar.flown(0f))
        assertEquals(0.5f, MessageBar.flown(0.125f))
        assertEquals(1f, MessageBar.flown(0.25f))
        assertEquals(1f, MessageBar.flown(1f))
    }

    @Test
    fun theTrayHoldsWhatTheChatCanSendInItsOrder() {
        assertEquals(listOf(Entry.GALLERY, Entry.CAMERA, Entry.FILE, Entry.FACE), MessageBar.tray(attach = true, camera = true, faces = true))
        assertEquals(listOf(Entry.GALLERY, Entry.FILE), MessageBar.tray(attach = true, camera = false, faces = false))
        assertEquals(emptyList(), MessageBar.tray(attach = false, camera = true, faces = true))
    }
}
