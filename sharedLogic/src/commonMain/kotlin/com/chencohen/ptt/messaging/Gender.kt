package com.chencohen.ptt.messaging

/**
 * How the app refers to someone in Hebrew (2026-11-23, hen): each user picks theirs (Settings › Profile), shared with
 * contacts end to end (ProfileContent), so others see "כותב" or "כותבת". Not set: the neutral wording, which never has
 * a slash form (2026-11-30, hen: no "כותב/ת" anywhere): a noun or an impersonal phrase ("כתיבה…", "הקלדה…").
 */
object Gender {
    const val NOT_SET = 0
    const val MALE = 1
    const val FEMALE = 2

    /** The form for one person: [masculine], [feminine], or [neutral] when their gender isn't known. */
    fun <T> pick(gender: Int, masculine: T, feminine: T, neutral: T): T = when (gender) {
        MALE -> masculine
        FEMALE -> feminine
        else -> neutral
    }

    /** The string variant's suffix for one person: "_m", "_f", or none (the neutral string). */
    fun suffix(gender: Int): String? = pick(gender, "_m", "_f", null)

    /** For several people (a group's typers): the plural ("_many"); for one, theirs. */
    fun suffixFor(genders: List<Int>): String? = when {
        genders.size > 1 -> "_many"
        genders.size == 1 -> suffix(genders[0])
        else -> null
    }

    /**
     * The string key to show for one person: [key] with their suffix when that variant [exists], else [key] itself (the
     * neutral wording). Android's Gendered and iOS's LG both pick through this.
     */
    fun variantKey(key: String, gender: Int, exists: (String) -> Boolean): String = variant(key, suffix(gender), exists)

    /** [variantKey] for several people ([suffixFor]). */
    fun variantKeyFor(key: String, genders: List<Int>, exists: (String) -> Boolean): String =
        variant(key, suffixFor(genders), exists)

    private fun variant(key: String, suffix: String?, exists: (String) -> Boolean): String {
        if (suffix == null) return key
        val alt = key + suffix
        return if (exists(alt)) alt else key
    }
}
