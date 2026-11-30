package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Refactor step 8: Your devices' "seen" and key words, once for Android and iOS. */
class OwnDevicesTest {
    private fun device(lastSeenAt: Long?, current: Boolean = false, key: String = "TEE") = OwnDevice(2, "Pixel", 0, lastSeenAt, current, key)

    @Test
    fun seenIsActiveNowUnknownTodayOrEarlier() {
        val now = 10 * OwnDevices.DAY_MS
        assertEquals(DeviceSeen.ACTIVE_NOW, device(null, current = true).let { OwnDevices.seen(it, now) })
        assertEquals(DeviceSeen.UNKNOWN, OwnDevices.seen(device(null), now))
        assertEquals(DeviceSeen.ACTIVE_NOW, OwnDevices.seen(device(now - OwnDevices.ACTIVE_MS + 1), now))
        assertEquals(DeviceSeen.TODAY, OwnDevices.seen(device(now - OwnDevices.ACTIVE_MS), now))
        assertEquals(DeviceSeen.TODAY, OwnDevices.seen(device(now - OwnDevices.DAY_MS + 1), now))
        assertEquals(DeviceSeen.EARLIER, OwnDevices.seen(device(now - OwnDevices.DAY_MS), now))
    }

    @Test
    fun keyWordsSayASecureEnclaveAsATee() {
        assertEquals(DeviceKeyWord.STRONGBOX, OwnDevices.keyWord("STRONGBOX"))
        assertEquals(DeviceKeyWord.TEE, OwnDevices.keyWord("TEE"))
        assertEquals(DeviceKeyWord.TEE, OwnDevices.keyWord("SECURE_ENCLAVE"))
        assertEquals(DeviceKeyWord.SOFTWARE, OwnDevices.keyWord("SOFTWARE"))
        assertNull(OwnDevices.keyWord("?"))
    }
}
