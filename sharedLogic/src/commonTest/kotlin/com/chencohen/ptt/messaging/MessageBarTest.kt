package com.chencohen.ptt.messaging

import com.chencohen.ptt.messaging.MessageBar.End
import com.chencohen.ptt.messaging.MessageBar.Entry
import com.chencohen.ptt.messaging.MessageBar.Group
import com.chencohen.ptt.messaging.MessageBar.TrayRow
import com.chencohen.ptt.messaging.MessageBar.Written
import kotlin.test.Test
import kotlin.test.assertEquals

/** The writing pill's end (camera or new line), a line break at the caret, and +'s tray. */
class MessageBarTest {
    @Test
    fun theCameraTurnsIntoNewLineWithWords() {
        assertEquals(End.CAMERA, MessageBar.end("", camera = true, saying = false, enterSends = true))
        assertEquals(End.NEW_LINE, MessageBar.end("hi", camera = true, saying = false, enterSends = true))
        // Only spaces are no words.
        assertEquals(End.CAMERA, MessageBar.end("  \n", camera = true, saying = false, enterSends = true))
    }

    @Test
    fun noCameraWhereThereIsNoneOrWhileMyPushFillsThePill() {
        assertEquals(End.NOTHING, MessageBar.end("", camera = false, saying = false, enterSends = true))
        assertEquals(End.NEW_LINE, MessageBar.end("hi", camera = false, saying = false, enterSends = true))
        assertEquals(End.NOTHING, MessageBar.end("", camera = true, saying = true, enterSends = true))
        assertEquals(End.NEW_LINE, MessageBar.end("hi", camera = true, saying = true, enterSends = true))
    }

    @Test
    fun whereEnterBreaksTheLineTheButtonIsSend() {
        assertEquals(End.SEND, MessageBar.end("hi", camera = true, saying = false, enterSends = false))
        assertEquals(End.SEND, MessageBar.end("hi", camera = false, saying = true, enterSends = false))
        // Without words nothing changes.
        assertEquals(End.CAMERA, MessageBar.end(" ", camera = true, saying = false, enterSends = false))
        assertEquals(End.NOTHING, MessageBar.end("", camera = false, saying = false, enterSends = false))
    }

    @Test
    fun aLineBreakGoesInAtTheCaretWhichComesAfterIt() {
        assertEquals(Written("one\n two", 4), MessageBar.newLine("one two", 3, 3))
        assertEquals(Written("\nhi", 1), MessageBar.newLine("hi", 0, 0))
        assertEquals(Written("hi\n", 3), MessageBar.newLine("hi", 2, 2))
        assertEquals(Written("\n", 1), MessageBar.newLine("", 0, 0))
        // One after another.
        assertEquals(Written("a\n\nb", 3), MessageBar.newLine("a\nb", 2, 2))
    }

    @Test
    fun aLineBreakReplacesTheSelectionEitherWayRound() {
        assertEquals(Written("one\nthree", 4), MessageBar.newLine("one two three", 3, 8))
        assertEquals(Written("one\nthree", 4), MessageBar.newLine("one two three", 8, 3))
        assertEquals(Written("\n", 1), MessageBar.newLine("all", 0, 3))
    }

    @Test
    fun aCaretPastTheTextIsAtItsEnd() {
        assertEquals(Written("hi\n", 3), MessageBar.newLine("hi", 9, 12))
        assertEquals(Written("\nhi", 1), MessageBar.newLine("hi", -1, -1))
    }

    @Test
    fun theSentWordsDontComeBackFromTheKeyboard() {
        assertEquals(true, MessageBar.sentAgain("hi", "hi ", 20))
        assertEquals(true, MessageBar.sentAgain("hi ", "hi ", 20))
        // The box emptied, other words, and the same words written once more later are taken.
        assertEquals(false, MessageBar.sentAgain("", "hi ", 20))
        assertEquals(false, MessageBar.sentAgain("h", "hi ", 20))
        assertEquals(false, MessageBar.sentAgain("hi", "hi ", 900))
    }

    @Test
    fun theSentCopyIsUnseenOnThePillAndWholeOnceItIsOnItsWay() {
        assertEquals(0f, MessageBar.flown(0f))
        assertEquals(0.5f, MessageBar.flown(0.125f))
        assertEquals(1f, MessageBar.flown(0.25f))
        assertEquals(1f, MessageBar.flown(1f))
    }

    private fun tray(attach: Boolean = true, camera: Boolean = true, film: Boolean = true, location: Boolean = true, faces: Boolean = true) = MessageBar.tray(attach, camera, film, location, faces)

    @Test
    fun theTrayHasWhatShootsAndUnderItWhatSends() {
        val shoot = TrayRow(Group.SHOOT, listOf(Entry.CAMERA, Entry.SERIES, Entry.FILM))
        val send = TrayRow(Group.SEND, listOf(Entry.GALLERY, Entry.FILE, Entry.LOCATION, Entry.FACE))
        assertEquals(listOf(shoot, send), tray())
        assertEquals(emptyList(), tray(attach = false))
    }

    @Test
    fun whatTheChatCantDoIsLeftOutAndSoIsAnEmptyGroup() {
        assertEquals(listOf(TrayRow(Group.SEND, listOf(Entry.GALLERY, Entry.FILE))), tray(camera = false, film = false, location = false, faces = false))
        assertEquals(listOf(Entry.CAMERA), tray(film = false).first().entries)
        assertEquals(listOf(Entry.SERIES, Entry.FILM), tray(camera = false).first().entries)
        assertEquals(listOf(Entry.GALLERY, Entry.FILE, Entry.LOCATION), tray(faces = false).last().entries)
        assertEquals(listOf(Entry.GALLERY, Entry.FILE, Entry.FACE), tray(location = false).last().entries)
    }
}
