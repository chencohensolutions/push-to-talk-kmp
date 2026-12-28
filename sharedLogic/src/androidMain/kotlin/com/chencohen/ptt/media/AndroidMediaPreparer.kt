package com.chencohen.ptt.media

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import com.awxkee.jxlcoder.JxlChannelsConfiguration
import com.awxkee.jxlcoder.JxlCoder
import com.awxkee.jxlcoder.JxlCompressionOption
import com.awxkee.jxlcoder.JxlEffort
import com.chencohen.ptt.film.FilmPlace
import com.chencohen.ptt.film.Mp4Places
import com.chencohen.ptt.messaging.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * Reads what the user shares (2026-11-28, hen): its name, size and type, its SHA-256, when and where it was taken
 * (EXIF, or a video's own metadata), and for a picture or a video one JPEG XL preview per width asked for, upright, at
 * quality 95 (hen: "max", as Journal's previews). The file itself isn't copied: its URI is kept.
 *
 * The previews carry the original's EXIF ([PictureExif]) and a video's clip its place and its path ([Mp4Places])
 * (2026-12-26, hen). Android takes the place out of what it gives Talk, except what was picked in its photo picker with
 * "Include location". Never through MediaStore.setRequireOriginal: without ACCESS_MEDIA_LOCATION, which Talk doesn't ask
 * for, such a URI can't be opened at all (every video went as a plain file, 2026-12-01).
 */
class AndroidMediaPreparer(
    context: Context,
    /** Whether what is sent says where it was taken (Settings › Storage). */
    private val places: () -> Boolean = { true },
) : MediaPreparer {
    private val app = context.applicationContext
    private val resolver: ContentResolver = app.contentResolver

    override suspend fun prepare(source: String, widths: (originalWidth: Int) -> List<Int>): PreparedItem? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(source)
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val (name, size) = nameAndSize(uri)
        val sha = sha256(uri) ?: return@withContext null
        val kind = when {
            mime.startsWith("image/") -> MediaKind.IMAGE
            mime.startsWith("video/") -> MediaKind.VIDEO
            else -> MediaKind.FILE
        }
        val started = System.nanoTime()
        val item = when (kind) {
            MediaKind.IMAGE -> image(uri, mime, name, size, sha, source, widths)
            MediaKind.VIDEO -> video(uri, mime, name, size, sha, source, widths)
            else -> null
        } ?: PreparedItem(kind = MediaKind.FILE, mime = mime, name = name, size = size, sha256 = sha, source = source)
        Log.i(TAG, "Prepared $mime ${item.width}x${item.height}, ${size / 1024} KB, previews " +
            item.previews.joinToString { "${it.width}px ${it.bytes.size / 1024} KB" } + " in ${(System.nanoTime() - started) / 1_000_000} ms")
        item
    }

    override suspend fun still(film: ByteArray, widths: (originalWidth: Int) -> List<Int>): List<PreparedPreview> = withContext(Dispatchers.IO) {
        val file = java.io.File(app.cacheDir, "film-${System.nanoTime()}.mp4")
        val retriever = MediaMetadataRetriever()
        try {
            file.writeBytes(film)
            retriever.setDataSource(file.path)
            val frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@withContext emptyList()
            previews(frame, widths(frame.width)).also { frame.recycle() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "no picture for the live film", e)
            emptyList()
        } finally {
            runCatching { retriever.release() }
            file.delete()
        }
    }

    override suspend fun pack(jpeg: ByteArray): ByteArray? = withContext(Dispatchers.Default) {
        packing("Packed", jpeg) { JxlCoder.Convenience.construct(it) }
    }

    override suspend fun unpack(packed: ByteArray): ByteArray? = withContext(Dispatchers.Default) {
        packing("Unpacked", packed) { JxlCoder.Convenience.reconstructJPEG(it) }
    }

    /** What [make] makes of [bytes], with the time it took in the log; null when it can't (the file then goes as it is). */
    private fun packing(what: String, bytes: ByteArray, make: (ByteArray) -> ByteArray): ByteArray? {
        val from = android.os.SystemClock.elapsedRealtime()
        return runCatching { make(bytes) }
            .onSuccess { android.util.Log.i("TalkMedia", "$what an original: ${bytes.size} to ${it.size} bytes in ${android.os.SystemClock.elapsedRealtime() - from} ms") }
            .onFailure { android.util.Log.w("TalkMedia", "$what an original: no", it) }
            .getOrNull()
    }

    override suspend fun open(source: String): OriginalReader? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(source)
        val input = runCatching { resolver.openInputStream(uri) }.getOrNull() ?: return@withContext null
        val size = nameAndSize(uri).second.takeIf { it > 0 } ?: -1L
        object : OriginalReader {
            private val digest = MessageDigest.getInstance("SHA-256")
            private val buffer = ByteArray(MediaCrypto.CHUNK)
            override val size: Long = size

            override suspend fun read(max: Int): ByteArray? = withContext(Dispatchers.IO) {
                val n = input.read(buffer, 0, minOf(max, buffer.size))
                if (n < 0) null else buffer.copyOf(n).also { digest.update(it) }
            }

            override fun sha256(): ByteArray = digest.digest()

            override fun close() = runCatching { input.close() }.let { }
        }
    }

    /**
     * New previews of the picture at [source] from the part of the original [crop] keeps (2026-11-28, hen: "make the
     * cropped preview from the original image"): decoded upright again, just sharp enough for the widest preview.
     */
    override suspend fun crop(source: String, crop: com.chencohen.ptt.messaging.CropContent, widths: (croppedWidth: Int) -> List<Int>): PreparedCrop? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(source)
        val whole = com.chencohen.ptt.messaging.CropContent.WHOLE.toLong()
        // Scaled so the KEPT part is as wide as the widest preview (2026-11-28, hen, on Sharon's phone: "how come 376 ×
        // 544 preview resolution?": the whole picture was scaled to the preview's width, then cut, so a zoomed-in crop
        // came out a fraction of it), never past the original's own pixels; only the kept part is decoded.
        var scale = 1.0
        var keptAcross = 0
        val part = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                keptAcross = (info.size.width * crop.keptWidth / whole).toInt().coerceAtLeast(1)
                val most = widths(keptAcross).maxOrNull() ?: keptAcross
                scale = fit(keptAcross, most)
                val w = (info.size.width * scale).roundToInt().coerceAtLeast(1)
                val h = (info.size.height * scale).roundToInt().coerceAtLeast(1)
                if (scale < 1.0) decoder.setTargetSize(w, h)
                val top = (h * crop.top / whole).toInt()
                val kept = (h * crop.kept / whole).toInt().coerceIn(1, h - top)
                val left = (w * crop.left / whole).toInt()
                val across = (w * crop.keptWidth / whole).toInt().coerceIn(1, w - left)
                if (top != 0 || kept != h || left != 0 || across != w) decoder.crop = android.graphics.Rect(left, top, left + across, top + kept)
            }
        }.getOrNull() ?: return@withContext null
        val started = System.nanoTime()
        val previews = previews(part, widths(keptAcross), exifBlock(runCatching { openExif(uri) }.getOrNull()))
        part.recycle()
        Log.i(TAG, "Cropped ${crop.top}/${crop.bottom}/${crop.left}/${crop.right}: previews " + previews.joinToString { "${it.width}px ${it.bytes.size / 1024} KB" } + " in ${(System.nanoTime() - started) / 1_000_000} ms")
        PreparedCrop(previews)
    }

    /** A copy SharedSources made (files/media-copies, served by the app's FileProvider as .../copies/<name>). */
    override fun temporaryCopy(source: String): Boolean {
        val uri = Uri.parse(source)
        return uri.authority == app.packageName + ".calls" && uri.pathSegments.firstOrNull() == "copies"
    }

    override fun dropCopy(source: String) {
        if (!temporaryCopy(source)) return
        val name = Uri.parse(source).lastPathSegment ?: return
        java.io.File(java.io.File(app.filesDir, "media-copies"), name).takeIf { it.parentFile?.name == "media-copies" }?.delete()
    }

    override suspend fun sizeOf(source: String): Long = withContext(Dispatchers.IO) {
        runCatching { nameAndSize(Uri.parse(source)).second }.getOrDefault(-1L)
    }

    private fun nameAndSize(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment.orEmpty()
        var size = -1L
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { c.getString(it) }?.let { name = it }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { size = c.getLong(it) }
                }
            }
        }
        if (size < 0) size = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: 0
        return name to size
    }

    private fun sha256(uri: Uri): ByteArray? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        resolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        } ?: return null
        digest.digest()
    }.getOrNull()

    private fun image(uri: Uri, mime: String, name: String, size: Long, sha: ByteArray, source: String, widths: (Int) -> List<Int>): PreparedItem? {
        val exif = runCatching { openExif(uri) }.getOrNull()
        // Upright: ImageDecoder turns it by its EXIF orientation.
        // Decoded just wide enough for the widest preview, at an exact size: a sample size may be rounded by the decoder
        // (a HEIC asked for 1/2 came at 1/3, 2026-11-28, hen: "why preview image width is 1000 shouldn't it be 1080?").
        var scale = 1.0
        val full = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                // The size here is already upright (ImageDecoder turns it by its EXIF orientation, and says so).
                val most = widths(info.size.width).maxOrNull() ?: info.size.width
                scale = fit(info.size.width, most)
                if (scale < 1.0) decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
            }
        }.getOrNull() ?: return null
        val width = (full.width / scale).roundToInt()
        val height = (full.height / scale).roundToInt()
        val previews = previews(full, widths(width), exifBlock(exif))
        full.recycle()
        val at = imageTakenWhere(uri, exif)
        return PreparedItem(
            kind = MediaKind.IMAGE, mime = mime, name = name, size = size, width = width, height = height,
            takenAt = at.takenAt, takenOffsetMin = at.takenOffsetMin, latE7 = at.latE7, lonE7 = at.lonE7, hasPlace = at.hasPlace,
            sha256 = sha, previews = previews, source = source,
        )
    }

    /** When and where the picture at [uri] was taken: its EXIF ([exif]), else the date the gallery has. */
    private fun imageTakenWhere(uri: Uri, exif: ExifInterface?): TakenWhere {
        val taken = exif?.let(::takenAt) ?: storeTakenAt(uri)?.let { at -> at to java.util.TimeZone.getDefault().getOffset(at) / 60_000 }
        val place = exif?.let(::placeOf)
        Log.i(TAG, "picked ${uri.authority}: exif ${exif != null}, taken ${taken != null}, place ${place != null}")
        return TakenWhere(
            takenAt = taken?.first ?: 0, takenOffsetMin = taken?.second ?: 0,
            latE7 = place?.let { (it[0] * 1e7).roundToInt() } ?: 0, lonE7 = place?.let { (it[1] * 1e7).roundToInt() } ?: 0,
            hasPlace = place != null,
        )
    }

    /** Where a picture was taken; null when it isn't known, or not to be said. One taken out reads as 0, 0. */
    private fun placeOf(exif: ExifInterface): DoubleArray? {
        if (!places()) return null
        val at = FloatArray(2)
        @Suppress("DEPRECATION")
        if (!exif.getLatLong(at) || at[0] == 0f && at[1] == 0f) return null
        return doubleArrayOf(at[0].toDouble(), at[1].toDouble())
    }

    /** What the original says about itself, for its previews. */
    private fun exifBlock(exif: ExifInterface?): ByteArray? =
        exif?.let { e -> runCatching { PictureExif.of(place = placeOf(e) != null) { e.getAttribute(it) } }.onFailure { Log.w(TAG, "no EXIF for the previews", it) }.getOrNull() }

    override suspend fun takenWhere(source: String): TakenWhere? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(source)
        val mime = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
        when {
            mime.startsWith("image/") -> imageTakenWhere(uri, runCatching { openExif(uri) }.getOrNull())
            mime.startsWith("video/") -> {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(app, uri)
                    val place = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let(::iso6709)?.takeIf { places() }
                    TakenWhere(
                        takenAt = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.let(::videoTakenAt) ?: 0,
                        latE7 = place?.let { (it.first * 1e7).roundToInt() } ?: 0, lonE7 = place?.let { (it.second * 1e7).roundToInt() } ?: 0,
                        hasPlace = place != null,
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            }
            else -> null
        }
    }

    private fun videoTakenAt(d: String): Long? =
        runCatching { java.time.ZonedDateTime.parse(d, DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss.SSSX")).toInstant().toEpochMilli() }.getOrNull()

    // By file descriptor first: the framework reads HEIF (what newer cameras save) only from a seekable file, not a stream.
    private fun openExif(uri: Uri): ExifInterface? =
        runCatching { resolver.openFileDescriptor(uri, "r")?.use { ExifInterface(it.fileDescriptor) } }.getOrNull()
            ?: resolver.openInputStream(uri)?.use { ExifInterface(it) }

    /** When the picture was taken, as the gallery has it (a picture whose EXIF has no date, or one ExifInterface can't read). */
    private fun storeTakenAt(uri: Uri): Long? = runCatching {
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATE_TAKEN), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it > 0 } else null
        }
    }.getOrNull()

    /** When it was taken (ms, UTC) and its place's offset in minutes, from the EXIF's original date and offset. */
    private fun takenAt(exif: ExifInterface): Pair<Long, Int>? {
        val text = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_DATETIME) ?: return null
        val local = runCatching { LocalDateTime.parse(text.trim(), DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")) }.getOrNull() ?: return null
        val offset = (exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_OFFSET_TIME))
            ?.let { runCatching { ZoneOffset.of(it.trim()) }.getOrNull() }
        val zone = offset ?: java.time.ZoneId.systemDefault().rules.getOffset(local)
        return local.toInstant(zone).toEpochMilli() to zone.totalSeconds / 60
    }

    private suspend fun video(uri: Uri, mime: String, name: String, size: Long, sha: ByteArray, source: String, widths: (Int) -> List<Int>): PreparedItem? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(app, uri)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val (width, height) = if (rotation == 90 || rotation == 270) h to w else w to h
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            val place = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let(::iso6709)?.takeIf { places() }
            val taken = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.let(::videoTakenAt)
            // Its first picture stands for it in the chat until its clip plays, and where there is none.
            val wanted = widths(width).maxOrNull() ?: width
            val frame = retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, wanted, PreviewSpec.heightAt(width, height, wanted).coerceAtLeast(1))
            val previews = frame?.let { previews(it, widths(width)).also { _ -> it.recycle() } }.orEmpty()
            PreparedItem(
                kind = MediaKind.VIDEO, mime = mime, name = name, size = size, width = width, height = height, durationMs = duration,
                takenAt = taken ?: 0, latE7 = place?.let { (it.first * 1e7).roundToInt() } ?: 0,
                lonE7 = place?.let { (it.second * 1e7).roundToInt() } ?: 0, hasPlace = place != null,
                sha256 = sha, previews = previews, source = source,
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read the video", e)
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * The video's clip (2026-11-28, hen): the whole video in HEVC, its short side 1080 (never larger than it is), at
     * 5 Mbit/s (2026-12-11, hen: "5mb per second, unlimited length"; 3 before), its own frame rate, HDR only when the
     * original is HDR (2026-12-11, hen: Transformer's default HDR_MODE_KEEP_HDR keeps an HDR video HDR and an SDR one
     * SDR, never tone-mapping up), its sound as it is; an MP4, of any length. Left in the cache as a file, read in pieces as it is sealed,
     * and deleted once it is ([PreparedClip.dispose]). Null when it can't be made here.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override suspend fun clip(source: String, width: Int, height: Int, durationMs: Long, progress: (Float) -> Unit): PreparedClip? = withContext(Dispatchers.IO) {
        makeClip(Uri.parse(source), width, height, durationMs, progress)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private suspend fun makeClip(uri: Uri, width: Int, height: Int, durationMs: Long, progress: (Float) -> Unit): PreparedClip? {
        if (durationMs <= 0) return null
        val out = java.io.File(app.cacheDir, "clip-${System.nanoTime()}.mp4")
        val started = System.nanoTime()
        var handed = false
        try {
            val made = withContext(Dispatchers.Main) {
                kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { done ->
                    val encoders = androidx.media3.transformer.DefaultEncoderFactory.Builder(app)
                        .setRequestedVideoEncoderSettings(androidx.media3.transformer.VideoEncoderSettings.Builder().setBitrate(CLIP_BITRATE).build())
                        .build()
                    val transformer = androidx.media3.transformer.Transformer.Builder(app)
                        .setVideoMimeType(androidx.media3.common.MimeTypes.VIDEO_H265)
                        .setEncoderFactory(encoders)
                        .addListener(object : androidx.media3.transformer.Transformer.Listener {
                            override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: androidx.media3.transformer.ExportResult) {
                                if (done.isActive) done.resumeWith(Result.success(true))
                            }

                            override fun onError(
                                composition: androidx.media3.transformer.Composition,
                                exportResult: androidx.media3.transformer.ExportResult,
                                exportException: androidx.media3.transformer.ExportException,
                            ) {
                                Log.w(TAG, "Couldn't make the video's clip", exportException)
                                if (done.isActive) done.resumeWith(Result.success(false))
                            }
                        })
                        .build()
                    val effects = if (minOf(width, height) > CLIP_SHORT_SIDE) {
                        androidx.media3.transformer.Effects(emptyList(), listOf(androidx.media3.effect.Presentation.createForShortSide(CLIP_SHORT_SIDE)))
                    } else androidx.media3.transformer.Effects.EMPTY
                    val edited = androidx.media3.transformer.EditedMediaItem.Builder(androidx.media3.common.MediaItem.fromUri(uri)).setEffects(effects).build()
                    transformer.start(edited, out.absolutePath)
                    // How far it got, read on the main thread as Transformer wants, every quarter second.
                    val main = android.os.Handler(android.os.Looper.getMainLooper())
                    val holder = androidx.media3.transformer.ProgressHolder()
                    val poll = object : Runnable {
                        override fun run() {
                            if (!done.isActive) return
                            if (transformer.getProgress(holder) == androidx.media3.transformer.Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress / 100f)
                            main.postDelayed(this, 250)
                        }
                    }
                    main.post(poll)
                    done.invokeOnCancellation { main.post { main.removeCallbacks(poll); transformer.cancel() } }
                }
            }
            if (!made || !out.exists() || out.length() == 0L) return null
            if (places()) addPlaces(uri, out)
            val (w, h) = uprightSize(out) ?: (width to height)
            val size = out.length()
            Log.i(TAG, "Clip ${w}x$h, ${size / 1024} KB for ${durationMs / 1000} s in ${(System.nanoTime() - started) / 1_000_000} ms")
            handed = true
            return PreparedClip(w, h, size, "video/mp4", open = { withContext(Dispatchers.IO) { FileReader(out) } }, dispose = { out.delete() })
        } finally {
            if (!handed) out.delete()
        }
    }

    /** Puts where the video at [uri] was filmed, and its path if it has one, into its clip [out], which is as it was if that can't be done. */
    private fun addPlaces(uri: Uri, out: java.io.File) {
        val added = runCatching {
            val retriever = MediaMetadataRetriever()
            val start = try {
                retriever.setDataSource(app, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let(::iso6709)
            } finally {
                retriever.release()
            }
            val way = resolver.openFileDescriptor(uri, "r")?.use { fd ->
                java.io.FileInputStream(fd.fileDescriptor).channel.use { Mp4Places.read(ChannelBytes(it)) }
            }.orEmpty()
            java.io.RandomAccessFile(out, "r").use { f -> Mp4Places.add(ChannelBytes(f.channel), way, start?.let { FilmPlace(it.first, it.second) }) }
                ?.also { Log.i(TAG, "The clip's place: ${start != null}, ${way.size} along its way") }
        }.onFailure { Log.w(TAG, "no place for the clip", it) }.getOrNull() ?: return
        // From here a failure leaves half a file: it is the clip's own.
        java.io.RandomAccessFile(out, "rw").use { f ->
            val size = f.length()
            val grew = added.moov.size - (added.moovEnd - added.moovAt)
            f.setLength(size + grew + added.places.size)
            val buffer = ByteArray(1 shl 20)
            var end = size
            while (end > added.moovEnd) {
                val n = minOf(buffer.size.toLong(), end - added.moovEnd).toInt()
                f.seek(end - n)
                f.readFully(buffer, 0, n)
                f.seek(end - n + grew)
                f.write(buffer, 0, n)
                end -= n
            }
            f.seek(added.moovAt)
            f.write(added.moov)
            f.seek(size + grew)
            f.write(added.places)
        }
    }

    /** A clip's file read in pieces (its SHA-256 isn't needed: the clip is a preview). */
    private class FileReader(file: java.io.File) : OriginalReader {
        private val input = file.inputStream().buffered(1 shl 16)
        override val size: Long = file.length()
        override suspend fun read(max: Int): ByteArray? = withContext(Dispatchers.IO) {
            val buffer = ByteArray(minOf(max, 1 shl 16))
            val n = input.read(buffer)
            if (n < 0) null else buffer.copyOf(n)
        }
        override fun sha256(): ByteArray = ByteArray(0)
        override fun close() = input.close()
    }

    /** A video file's size as it is shown (turned by its rotation). */
    private fun uprightSize(file: java.io.File): Pair<Int, Int>? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) h to w else w to h
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** "+32.0853+034.7818/" → degrees. */
    private fun iso6709(text: String): Pair<Double, Double>? {
        val m = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""").find(text) ?: return null
        // 0, 0: it was taken out, or never known.
        return ((m.groupValues[1].toDoubleOrNull() ?: return null) to (m.groupValues[2].toDoubleOrNull() ?: return null)).takeIf { it.first != 0.0 || it.second != 0.0 }
    }

    /** The scale (at most 1) that makes a picture [width] pixels wide (upright) [most] wide. */
    private fun fit(width: Int, most: Int): Double = minOf(1.0, most.toDouble() / width.coerceAtLeast(1))

    /** [picture] (upright) as one JPEG XL per width, none wider than it, each with [exif]; of an HDR photo each keeps the HDR ([PreviewPicture]). */
    private fun previews(picture: Bitmap, wanted: List<Int>, exif: ByteArray? = null): List<PreparedPreview> = wanted.mapNotNull { w ->
        val scaled = if (w >= picture.width) picture else Bitmap.createScaledBitmap(picture, w, PreviewSpec.heightAt(picture.width, picture.height, w), true)
        val bytes = (if (scaled.hasGainmap()) PreviewPicture.glowing(scaled, QUALITY) else null) ?: runCatching {
            JxlCoder.encode(scaled, JxlChannelsConfiguration.RGB, JxlCompressionOption.LOSSY, JxlEffort.SQUIRREL, quality = QUALITY)
        }.onFailure { Log.w(TAG, "JPEG XL encoding failed", it) }.getOrNull()
        val preview = bytes?.let { PreparedPreview(scaled.width, scaled.height, if (exif == null) it else JxlBoxes.withExif(it, exif)) }
        if (scaled !== picture) scaled.recycle()
        preview
    }

    private companion object {
        const val TAG = "TalkMedia"

        /** EXIF orientations that swap width and height. */
        val TURNED = setOf(ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE)

        /** Journal's "max" preview quality (2026-11-28, hen: "so use max"). */
        const val QUALITY = 95
        /** A video's clip (2026-11-28, hen): 1080p HEVC, flat, at 5 Mbit/s (2026-12-11, hen; 3 before), any length. */
        const val CLIP_SHORT_SIDE = 1080
        const val CLIP_BITRATE = 5_000_000
    }
}
