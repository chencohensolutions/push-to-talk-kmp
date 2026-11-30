package com.chencohen.ptt.messaging

/** When one of my devices was last seen, as Your devices says it ([OwnDevices.seen]). */
enum class DeviceSeen {
    /** This phone, or one seen in the last [OwnDevices.ACTIVE_MS]. */
    ACTIVE_NOW,

    /** It never reached the server. */
    UNKNOWN,

    /** Within the last day: said as how long ago. */
    TODAY,

    /** Longer ago: said as the date (both apps; iOS said how long ago at any age before the second sweep). */
    EARLIER,
}

/** Where a device's key is kept, in the words Your devices has ([OwnDevices.keyWord]). */
enum class DeviceKeyWord { STRONGBOX, TEE, SOFTWARE }

/** Your devices' rules (refactor step 8: Android's and iOS's devices pages each had them). */
object OwnDevices {
    /** Seen this recently counts as active now. */
    const val ACTIVE_MS = 2 * 60_000L

    /** Within this, a time is said as how long ago. */
    const val DAY_MS = 24 * 60 * 60_000L

    fun seen(device: OwnDevice, now: Long): DeviceSeen {
        val at = device.lastSeenAt
        return when {
            device.current -> DeviceSeen.ACTIVE_NOW
            at == null -> DeviceSeen.UNKNOWN
            now - at < ACTIVE_MS -> DeviceSeen.ACTIVE_NOW
            now - at < DAY_MS -> DeviceSeen.TODAY
            else -> DeviceSeen.EARLIER
        }
    }

    /** [protection] (OwnDevice.keyProtection, a KeyProtection's name) in words; a Secure Enclave is said as a TEE; null: unknown. */
    fun keyWord(protection: String): DeviceKeyWord? = when (protection) {
        "STRONGBOX" -> DeviceKeyWord.STRONGBOX
        "TEE", "SECURE_ENCLAVE" -> DeviceKeyWord.TEE
        "SOFTWARE" -> DeviceKeyWord.SOFTWARE
        else -> null
    }
}
