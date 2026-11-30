package com.chencohen.ptt.util

/**
 * The first user-perceived character of a string, as a person sees it (Kotlin/Native has no BreakIterator, so a small
 * rule of our own, enough for a name's first character): a whole emoji with its skin tone, variation selector, keycap
 * or tags, a ZWJ sequence (a family, a profession), a flag's two regional indicators, and a letter with its combining
 * marks (accents, Hebrew points).
 */
object Graphemes {
    /** The first grapheme cluster of [text]; "" for "". */
    fun first(text: String): String {
        if (text.isEmpty()) return ""
        var end = next(text, 0)
        val firstCp = codePointAt(text, 0)
        if (isRegionalIndicator(firstCp) && end < text.length && isRegionalIndicator(codePointAt(text, end))) {
            end = next(text, end)
        }
        while (end < text.length) {
            val cp = codePointAt(text, end)
            end = when {
                cp == ZWJ -> {
                    // The joiner and the one after it (the next emoji of a family, a profession's tool).
                    val after = next(text, end)
                    if (after < text.length) next(text, after) else after
                }
                extends(cp) -> next(text, end)
                else -> break
            }
        }
        return text.substring(0, end)
    }

    private const val ZWJ = 0x200D

    /** Whether [cp] belongs to the cluster before it. */
    private fun extends(cp: Int): Boolean = when (cp) {
        in 0x0300..0x036F, in 0x1AB0..0x1AFF, in 0x1DC0..0x1DFF, in 0x20D0..0x20FF, in 0xFE20..0xFE2F -> true // combining marks; 20E3 keycap
        in 0xFE00..0xFE0F -> true // variation selectors (FE0F emoji, FE0E text)
        in 0x1F3FB..0x1F3FF -> true // skin tones
        in 0xE0020..0xE007F -> true // tags (a subdivision flag's letters and its cancel tag)
        in 0xE0100..0xE01EF -> true // variation selectors supplement
        else -> cp < 0x10000 && cp.toChar().category.let {
            it == CharCategory.NON_SPACING_MARK || it == CharCategory.ENCLOSING_MARK || it == CharCategory.COMBINING_SPACING_MARK
        }
    }

    private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF

    /** The code point at [i] (a surrogate pair read whole). */
    internal fun codePointAt(text: String, i: Int): Int {
        val c = text[i]
        if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
            return ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00) + 0x10000
        }
        return c.code
    }

    /** The index after the code point at [i]. */
    private fun next(text: String, i: Int): Int =
        if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) i + 2 else i + 1
}
