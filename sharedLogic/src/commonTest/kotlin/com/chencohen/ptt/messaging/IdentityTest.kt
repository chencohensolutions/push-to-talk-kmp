package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IdentityTest {
    @Test
    fun theDeviceIsAfterTheLastDot() {
        assertEquals("dana", Identity.user("dana.2"))
        assertEquals(2, Identity.device("dana.2"))
        assertEquals("dana.cohen", Identity.user("dana.cohen.3"))
        assertEquals(3, Identity.device("dana.cohen.3"))
        assertEquals("dana", Identity.user("dana"))
        assertNull(Identity.device("dana"))
        assertEquals("dana.2", Identity.of("dana", 2))
    }
}
