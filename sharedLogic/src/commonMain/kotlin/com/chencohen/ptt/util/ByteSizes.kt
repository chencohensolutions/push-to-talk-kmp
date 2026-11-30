package com.chencohen.ptt.util

import kotlin.math.roundToLong

/**
 * Byte sizes in words (refactor step 8, second sweep: four formatters in Android's media and storage screens, each
 * with its own rule; each rule kept, now in one place for both apps). Decimal units (1 KB = 1000 bytes) except
 * [gib]; a decimal point, whatever the language.
 */
object ByteSizes {
    /** A chat's storage card: KB rounded up under 1 MB, MB with one decimal under 1 GB, else GB with two ("12 KB", "3.4 MB", "1.25 GB"). */
    fun short(bytes: Long): String = when {
        bytes < 1_000_000 -> "${(bytes + 999) / 1000} KB"
        bytes < 1_000_000_000 -> "${fixed(bytes / 1_000_000.0, 1)} MB"
        else -> "${fixed(bytes / 1_000_000_000.0, 2)} GB"
    }

    /** The viewer's Info: nothing for an unknown (0) size, KB rounded up under 1 MB, else MB with one decimal. */
    fun info(bytes: Long): String? = when {
        bytes <= 0 -> null
        bytes < 1_000_000 -> "${(bytes + 999) / 1000} KB"
        else -> "${fixed(bytes / 1_000_000.0, 1)} MB"
    }

    /** MB as a bare number for the viewer's "Get the original (N MB)": one decimal under 1 MB ("0.4"), whole MB above ("12"). */
    fun mb(bytes: Long): String = if (bytes < 1_000_000) fixed(bytes / 1_000_000.0, 1) else (bytes / 1_000_000).toString()

    /** GiB (1024³) with one decimal, a bare number: Storage's cache line. */
    fun gib(bytes: Long): String = fixed(bytes / (1024.0 * 1024 * 1024), 1)

    /** [value] rounded half up to [decimals] places, written with a point ("%.Nf" in English). */
    fun fixed(value: Double, decimals: Int): String {
        var scale = 1L
        repeat(decimals) { scale *= 10 }
        val negative = value < 0
        val scaled = (kotlin.math.abs(value) * scale).roundToLong()
        val whole = scaled / scale
        val part = (scaled % scale).toString().padStart(decimals, '0')
        val text = if (decimals == 0) "$whole" else "$whole.$part"
        return if (negative && scaled != 0L) "-$text" else text
    }
}
