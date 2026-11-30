package com.chencohen.ptt.calls

import com.chencohen.ptt.talk.pairedPhones
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** One side sets the audio mode at a time (refactor step 6, P9). */
@OptIn(ExperimentalCoroutinesApi::class)
class AudioOwnerTest {
    @Test
    fun aCallOwnsTheAudioFromItsRingToItsEnd() {
        assertEquals(AudioOwner.NONE, AudioOwner.of(CallStage.NONE, talkInUse = false))
        assertEquals(AudioOwner.TALK, AudioOwner.of(CallStage.NONE, talkInUse = true))
        assertEquals(AudioOwner.TALK, AudioOwner.of(CallStage.ENDED, talkInUse = true))
        for (stage in listOf(CallStage.RINGING, CallStage.PLACING, CallStage.ON)) {
            assertEquals(AudioOwner.CALL, AudioOwner.of(stage, talkInUse = true), stage.name)
        }
    }

    @Test
    fun messagingSaysWhoOwnsItAsACallStartsAndEnds() = runTest {
        val (_, hen, _) = pairedPhones("testbot")
        val told = mutableListOf<AudioOwner>()
        hen.messaging.onAudioOwner = { told += it }
        assertEquals(AudioOwner.NONE, hen.messaging.audioOwner.value)
        hen.work.launch { hen.messaging.calls.start("testbot", video = false) }
        advanceUntilIdle()
        assertEquals(AudioOwner.CALL, told.first(), "told before its room is joined")
        hen.messaging.calls.hangUp()
        advanceUntilIdle()
        assertEquals(AudioOwner.NONE, hen.messaging.audioOwner.value)
        assertEquals(AudioOwner.NONE, hen.state.audioOwner)
        hen.stop()
    }
}
