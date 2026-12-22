package com.chencohen.ptt.media

/**
 * When the originals I share go up to the server (2026-12-06, hen: "i want that for client by default that the
 * original will upload to server only when connected to charger and on wifi"; docs/design.md, "When originals go up").
 * [ahead]: Settings › Storage › Upload my originals; [wifiCharging]: its Only on Wi-Fi while charging; [requests]:
 * When someone asks for an original, one of [RequestedOriginals]; [pictures]: Upload my original pictures, at once on any
 * network (2026-12-11, hen: "images should upload the original by default"), so they open sharp for everyone.
 */
data class UploadPolicy(
    val ahead: Boolean = false,
    val wifiCharging: Boolean = true,
    val requests: Int = RequestedOriginals.WIFI_OR_CHARGING,
    val pictures: Boolean = true,
)

/** Settings › Storage › When someone asks for an original (2026-12-06, hen chose three; a fourth, the default, since 2026-12-22). */
object RequestedOriginals {
    /** It goes up by itself on Wi-Fi while charging, without asking me (the default until 2026-12-22). */
    const val WIFI_CHARGING = 0
    /** At once, on any network. */
    const val AT_ONCE = 1
    /** I'm asked each time (a notification: on Wi-Fi while charging, now, or not). */
    const val ASK = 2
    /**
     * It goes up by itself on Wi-Fi or while charging, one is enough, without asking me (the default; 2026-12-22, hen:
     * "when charging or on wifi", "without the need for user approval"). Charging off Wi-Fi it uses mobile data.
     */
    const val WIFI_OR_CHARGING = 3
}

/** What an original waits for before it goes up: bits, 0 for nothing (it goes now). */
object WaitFor {
    const val WIFI = 1
    const val CHARGING = 2
    /** Its sharer to say yes (When someone asks: Ask me). */
    const val ANSWER = 4
    /** Never by itself: Upload my originals is off and nobody asked. */
    const val NEVER = 8
    /**
     * Beside [WIFI] and [CHARGING]: either is enough. Beside [CHARGING] alone: a phone saving its battery holds what
     * would otherwise go. An app from before 2026-12-22 doesn't know the bit and says "on Wi-Fi while charging".
     */
    const val EITHER = 16

    /** Whether [waits] ends when Wi-Fi or a charger comes, so the platform's background run is needed. */
    fun conditions(waits: Int): Boolean = has(waits, WIFI) || has(waits, CHARGING)

    /** Whether [waits] holds [bit]. */
    fun has(waits: Int, bit: Int): Boolean = waits and bit != 0
}

object OriginalUploads {
    /** What is missing of Wi-Fi and a charger ([WaitFor] bits). */
    fun missing(unmetered: Boolean, charging: Boolean): Int =
        (if (unmetered) 0 else WaitFor.WIFI) or (if (charging) 0 else WaitFor.CHARGING)

    /**
     * What an original nobody asked for waits for: a picture's ([picture]) nothing while Upload my original pictures is
     * on (the default, 2026-12-11, hen); otherwise (videos, files) with Upload my originals off it never goes by itself;
     * with Only on Wi-Fi while charging, Wi-Fi and a charger; else nothing. A temporary copy (a Share from another app) waits the
     * same way (2026-12-11, hen: "don't upload the original video by default"; it went at once on any network before),
     * and stays on this phone until its original is up or its message is deleted.
     */
    fun ahead(policy: UploadPolicy, picture: Boolean, unmetered: Boolean, charging: Boolean): Int = when {
        picture && policy.pictures -> 0
        !policy.ahead -> WaitFor.NEVER
        policy.wifiCharging -> missing(unmetered, charging)
        else -> 0
    }

    /**
     * What an original someone asked for waits for: [answered], its sharer said "on Wi-Fi while charging" to a request
     * that asked them; [now], they said "now" (any network, any policy). [plugged]: on a charger as far as the phone
     * says, unlike [charging], which is also true on a phone that doesn't tell its battery (iOS for now): there Wi-Fi or
     * charging must mean Wi-Fi, not always.
     */
    fun requested(policy: UploadPolicy, unmetered: Boolean, charging: Boolean, answered: Boolean, now: Boolean, plugged: Boolean = charging): Int = when {
        now -> 0
        policy.requests == RequestedOriginals.AT_ONCE -> 0
        policy.requests == RequestedOriginals.WIFI_OR_CHARGING ->
            if (unmetered || plugged) 0 else WaitFor.WIFI or WaitFor.CHARGING or WaitFor.EITHER
        policy.requests == RequestedOriginals.ASK && !answered -> WaitFor.ANSWER
        else -> missing(unmetered, charging)
    }
}
