package com.chencohen.ptt.messaging

/**
 * The letter in a face's circle (refactor step 8, second sweep: five rules in ten places, trimmed or not, by code
 * point or by character, take(1) or first; the rule Android's Chats list has is the one now, everywhere, on both
 * apps). The first character of the name, upper case; none for a blank name (a person's or group's icon, or the
 * place's own mark, instead). One UTF-16 character: an emoji first in a name shows half of itself, as on the Chats
 * list before.
 */
object FaceLetter {
    fun of(name: String): String? = if (name.isBlank()) null else name.first().uppercaseChar().toString()
}
