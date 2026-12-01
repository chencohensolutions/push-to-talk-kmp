package com.chencohen.ptt.talk

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RoomHeardTest {
    private val key = ByteArray(32) { 5 }
    private val burst = "0123456789abcdef0123456789abcdef"

    @Test
    fun aPlayedStatusSealsAndOpensWithTheKeyAndTheSender() {
        val sealed = RoomHeard.seal(key, "testbot2.1", burst, HeardStatus.HEARING, Random(1))
        assertEquals(RoomHeard.Heard(burst, HeardStatus.HEARING), RoomHeard.open(key, "testbot2.1", sealed))
        for (status in listOf(HeardStatus.HEARD_URGENT_DND, HeardStatus.HEARD_URGENT_SILENT, HeardStatus.HEARD_URGENT_DISMISSED)) {
            assertEquals(RoomHeard.Heard(burst, status), RoomHeard.open(key, "testbot2.1", RoomHeard.seal(key, "testbot2.1", burst, status, Random(2))))
        }
    }

    @Test
    fun aWrongKeyOrADifferentSenderOpensNothing() {
        val sealed = RoomHeard.seal(key, "testbot2.1", burst, HeardStatus.HEARING, Random(1))
        assertNull(RoomHeard.open(ByteArray(32) { 9 }, "testbot2.1", sealed))
        assertNull(RoomHeard.open(key, "testbot2.2", sealed))
        assertNull(RoomHeard.open(key, "testbot.1", sealed))
        assertNull(RoomHeard.open(key, "testbot2.1", sealed.copyOf(10)))
    }

    @Test
    fun aSavedStatusOpensAndOnlyKnownStatusesDo() {
        for (status in listOf(HeardStatus.SAVED_DND, HeardStatus.SAVED_SILENT, HeardStatus.SAVED_IN_CALL, HeardStatus.SAVED_URGENT_NOT_ALLOWED,
            HeardStatus.SAVED_DISMISSED, HeardStatus.SAVED_ASLEEP)) {
            assertEquals(RoomHeard.Heard(burst, status), RoomHeard.open(key, "testbot2.1", RoomHeard.seal(key, "testbot2.1", burst, status, Random(3))), "status $status")
        }
        for (status in listOf(0, HeardStatus.LAST + 1, -1)) {
            assertNull(RoomHeard.open(key, "testbot2.1", RoomHeard.seal(key, "testbot2.1", burst, status, Random(3))), "status $status")
        }
    }

    @Test
    fun aBeatAndAHeardSignalDontOpenAsEachOther() {
        val heard = RoomHeard.seal(key, "testbot2.1", burst, HeardStatus.HEARING, Random(4))
        assertNull(TalkBeat.read(key, heard))
        assertNull(RoomHeard.open(key, "testbot2.1", TalkBeat.seal(key, burst, Random(5))))
        assertNull(RoomHeard.open(key, "testbot2.1", TalkBeat.sealSince(key, burst, 100, Random(6))))
    }
}
