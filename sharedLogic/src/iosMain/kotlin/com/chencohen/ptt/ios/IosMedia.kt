package com.chencohen.ptt.ios

import platform.Foundation.NSData

/**
 * Facts about one picked picture, video or file ([IosMediaHost.inspect]); the shared preparer turns them into a
 * `PreparedItem`. [kind] is `MediaKind` (1 picture, 2 video, 3 file); a picture's size is upright.
 */
class IosMediaFacts(
    val kind: Int,
    val mime: String,
    val name: String,
    val size: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val takenAt: Long,
    val takenOffsetMin: Int,
    val latE7: Int,
    val lonE7: Int,
    val hasPlace: Boolean,
)

/** One preview Swift made: [bytes] JPEG XL for a picture, an MP4 for a video's clip. */
class IosPreviewData(val width: Int, val height: Int, val bytes: NSData, val mime: String)

/**
 * What only Swift can do for sharing media (the shared `IosMediaPreparer` calls it; `Host/MediaWork.swift` implements
 * it): read the picked item's facts (ImageIO, AVFoundation, PhotoKit), scale a picture and encode its previews
 * (JPEG XL), encode a video's clip (AVAssetWriter, HEVC), and give a readable file for an original. A [source] is
 * `ph://<local identifier>` (the Photos library; the original stays there) or a file path (a copy the app made).
 * Every call answers once through its callback, on any thread; a null or empty answer means it couldn't.
 */
interface IosMediaHost {
    fun inspect(source: String, done: (IosMediaFacts?) -> Unit)

    /** A picture's previews, one per width, upright, from the part (left, top, right, bottom as 0..1) it keeps. */
    fun previews(source: String, widths: List<Int>, left: Double, top: Double, right: Double, bottom: Double, done: (List<IosPreviewData>) -> Unit)

    /** A video's clip: 1080p HEVC at 3 Mbit/s, SDR, an MP4; [progress] 0 to 1; null when it can't be made. */
    fun clip(source: String, width: Int, height: Int, durationMs: Long, progress: (Double) -> Unit, done: (IosPreviewData?) -> Unit)

    /** A readable file with the untouched original (exported from Photos when it isn't a file); null when it can't be had. */
    fun fileFor(source: String, done: (String?) -> Unit)

    /** Whether [source] is a copy this app made only to be able to read it later (deleted once its original is up). */
    fun isCopy(source: String): Boolean

    fun dropCopy(source: String)
}
