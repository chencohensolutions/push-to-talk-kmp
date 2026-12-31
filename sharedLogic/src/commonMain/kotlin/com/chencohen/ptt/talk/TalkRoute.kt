package com.chencohen.ptt.talk

/** Where talk plays on a phone (2026-12-31, hen), as it is told to a contact ([code]). */
enum class TalkRoute(val code: Int) {
    UNKNOWN(0),
    /** The phone's own loudspeaker. */
    SPEAKER(1),
    /** On their ears: wired or USB headphones, Bluetooth LE earbuds, a hearing aid. */
    HEADPHONES(2),
    /** A Bluetooth device Android doesn't tell apart: headphones, a speaker or a car's audio. */
    BLUETOOTH(3),
    /** A car, by Android Auto's word. */
    CAR(4),
    /** At their ear, as a phone call: listening closely in a hands-free call (talk/live/EarListen; 2026-12-31, hen). */
    EARPIECE(5);

    /** The same while [driving] (Android Auto is connected): what isn't the phone's speaker or on their ears is the car. */
    fun inCar(driving: Boolean): TalkRoute = if (driving && (this == BLUETOOTH || this == UNKNOWN)) CAR else this

    companion object {
        fun of(code: Int): TalkRoute = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}
