package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MediaKind
import okio.ByteString.Companion.toByteString

/**
 * A JPEG original as it goes to the server (2026-12-28, hen: "reencoding losslessly from jpeg into jpegxl before sending"):
 * the same picture packed into a JPEG XL, about a fifth smaller, that unpacks to the very same file, byte for byte, with
 * what stands after its picture too (an Ultra HDR photo's gain map). Only the way there is packed: the phone that gets it
 * unpacks it and checks it against the original's SHA-256, so what is opened, saved and shared is the JPEG as it was taken.
 *
 * It is packed only when every reader's app said it unpacks ([com.chencohen.ptt.messaging.ContentCodec.CAPS_UNPACKS]),
 * the packed file is smaller, and this phone unpacked it to the same bytes first; else the JPEG goes as it is.
 */
internal class PackedOriginal(val bytes: ByteArray, val sha256: ByteArray) {

    /** [bytes] read as a file is, for the upload. */
    fun reader(): OriginalReader = object : OriginalReader {
        private var at = 0
        override val size: Long get() = bytes.size.toLong()
        override suspend fun read(max: Int): ByteArray? {
            if (at >= bytes.size) return null
            return bytes.copyOfRange(at, minOf(bytes.size, at + max)).also { at += it.size }
        }

        override fun sha256(): ByteArray = this@PackedOriginal.sha256
        override fun close() = Unit
    }

    companion object {
        const val MIME = "image/jxl"

        /** A bigger file is sent as it is: packing holds it whole in memory. */
        const val MOST_BYTES = 48L * 1024 * 1024

        fun fits(item: AttachmentContent): Boolean =
            item.kind == MediaKind.IMAGE && item.mime == "image/jpeg" && item.size in 1..MOST_BYTES && item.sha256.size == 32

        /** The file at [source] packed, and unpacked once to be sure; null: it goes as it is. */
        suspend fun of(preparer: MediaPreparer, source: String, item: AttachmentContent): PackedOriginal? {
            if (!fits(item)) return null
            val jpeg = whole(preparer.open(source) ?: return null, item) ?: return null
            val packed = preparer.pack(jpeg)?.takeIf { it.size < jpeg.size } ?: return null
            if (preparer.unpack(packed)?.contentEquals(jpeg) != true) return null
            return PackedOriginal(packed, sha256(packed))
        }

        /** All of [reader], when it is still [item]'s file. */
        private suspend fun whole(reader: OriginalReader, item: AttachmentContent): ByteArray? = try {
            val all = ByteArray(item.size.toInt())
            var at = 0
            while (true) {
                val bytes = reader.read(MediaCrypto.CHUNK) ?: break
                if (at + bytes.size > all.size) return null
                bytes.copyInto(all, at)
                at += bytes.size
            }
            all.takeIf { at == all.size && sha256(it).contentEquals(item.sha256) }
        } finally {
            reader.close()
        }

        fun sha256(bytes: ByteArray): ByteArray = bytes.toByteString().sha256().toByteArray()
    }
}

/** How the original on the server as [blob] is packed: the packed file's [size] and [sha256] (hex); kept beside the blob's id. */
internal data class Packing(val blob: String, val size: Long, val sha256: String) {
    override fun toString(): String = "$blob:$size:$sha256"

    companion object {
        /** [kept] as [toString] wrote it, when it is of [blob]. */
        fun of(kept: String?, blob: String): Packing? {
            val parts = kept?.split(':')?.takeIf { it.size == 3 && it[0] == blob } ?: return null
            return Packing(blob, parts[1].toLongOrNull()?.takeIf { it in 1..PackedOriginal.MOST_BYTES } ?: return null, parts[2])
        }
    }
}

/** An original on the server as this phone knows it: its [blob], that file's own [key], and how it was [packing] (null: as it is). */
internal class OriginalOnServer(val blob: String, val key: ByteArray, val packing: Packing?)
