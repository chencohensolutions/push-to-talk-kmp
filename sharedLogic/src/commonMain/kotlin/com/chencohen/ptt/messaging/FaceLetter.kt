package com.chencohen.ptt.messaging

import com.chencohen.ptt.util.Graphemes

/**
 * The letter in a face's circle (refactor step 8, second sweep: one rule for every circle of both apps). The name's
 * first character as a person sees it ([Graphemes.first], 2026-11-30, hen: a whole emoji, its skin tone, a family's
 * ZWJ sequence or a flag included, a letter with its marks), after leading spaces; upper case only when it is a letter,
 * and one character still ("ß" stays "ß"). None for a blank name (a person's or group's icon, or the place's own mark,
 * instead).
 */
object FaceLetter {
    fun of(name: String): String? {
        val first = Graphemes.first(name.trimStart())
        if (first.isEmpty() || first.isBlank()) return null
        val head = first[0]
        return if (head.isLetter()) head.uppercaseChar() + first.substring(1) else first
    }
}
