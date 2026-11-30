package com.chencohen.ptt.talk

import android.app.NotificationManager
import kotlin.test.Test
import kotlin.test.assertEquals

/** NoticeRules' interruption filter values are Android's own (compile-time constants of android.jar). */
class InterruptionFilterTest {
    @Test
    fun theFilterValuesAreAndroids() {
        assertEquals(NotificationManager.INTERRUPTION_FILTER_UNKNOWN, NoticeRules.FILTER_UNKNOWN)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, NoticeRules.FILTER_ALL)
    }
}
