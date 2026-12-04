package com.chencohen.ptt.messaging

import io.ktor.http.URLBuilder
import io.ktor.http.Url

/**
 * The approval link a phone that started over sends its contacts through any app (2026-12-04, hen: "allow to send
 * approval links on other apps so they will not need to be near each other to scan the code"; "opening the link will
 * make the approval"), version 1:
 *
 * `ptt://approve?v=1&u=<user>&k=<the new identity key, base64url>`
 *
 * It holds only the public key, which the server hands every contact anyway. Opening it approves only when its key is
 * the one the server announced for [user] ([Messaging.approveByLink]); since it came from them through another app,
 * that also counts as comparing the safety number. A link with any other key approves nothing.
 */
data class ApproveLink(val user: String, val identityKey: ByteArray) {
    fun format(): String = URLBuilder("${PairCode.SCHEME}://$HOST").apply {
        parameters.append("v", VERSION.toString())
        parameters.append("u", this@ApproveLink.user)
        parameters.append("k", PairCode.base64Url.encode(identityKey))
    }.buildString()

    override fun equals(other: Any?): Boolean = other is ApproveLink && user == other.user && identityKey.contentEquals(other.identityKey)
    override fun hashCode(): Int = user.hashCode()

    companion object {
        const val HOST = "approve"
        const val VERSION = 1

        /** An approval link (its web form too); null for anything else, or one with a part missing or malformed. */
        fun parse(text: String): ApproveLink? {
            val url = runCatching { Url(com.chencohen.ptt.AppLinks.toApp(text.trim())) }.getOrNull() ?: return null
            if (url.protocol.name != PairCode.SCHEME || url.host != HOST) return null
            val version = url.parameters["v"]?.toIntOrNull() ?: return null
            if (version > VERSION) return null
            val user = url.parameters["u"]?.takeIf { it.isNotBlank() } ?: return null
            val key = url.parameters["k"]?.let { runCatching { PairCode.base64Url.decode(it) }.getOrNull() }
                ?.takeIf { it.size == 33 && it[0] == 0x05.toByte() } ?: return null
            return ApproveLink(user, key)
        }
    }
}

/** What opening an approval link did. */
enum class ApproveResult {
    /** Their new key is accepted (and the safety number counts as compared). */
    APPROVED,

    /** It is the key already trusted: marked compared, nothing else to do. */
    ALREADY,

    /** Not the key the server announced for them: nothing approved. */
    MISMATCH,

    /** Not a contact of this user (or this phone's own link). */
    UNKNOWN,
}
