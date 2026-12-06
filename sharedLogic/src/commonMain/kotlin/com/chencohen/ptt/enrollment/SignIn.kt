package com.chencohen.ptt.enrollment

import com.chencohen.ptt.messaging.PairCode
import io.ktor.http.Url
import kotlinx.serialization.Serializable
import okio.ByteString.Companion.toByteString
import kotlin.random.Random

/**
 * Signing back in by a friend's invite (2026-12-06, hen; the server's docs/authentication.md, "Signing back in"). Dana
 * reinstalls Talk, or has a new phone; a friend sends her an ordinary invite to her email. Opening it, this phone hears
 * the email has an account ("Welcome back, Dana"), makes a secret it keeps ([verifier]) and asks the server to mail a
 * sign-in link to her own email, bound to the secret's SHA-256 ([challenge]). The mailed link (`ptt://signin?t=…`)
 * signs in only here, where the secret is: a link that reaches someone else, or another phone, does nothing.
 */
@Serializable
internal data class PendingSignIn(
    /** The invite link opened (InviteLink.format, with its passcode): the server's key and addresses, and the inviter. */
    val invite: String,
    /** The invite's passcode (the link's, or typed). */
    val passcode: String,
    /** The secret the mailed link opens with; never leaves this phone until completeSignIn. */
    val verifier: String,
    /** The address that answered. */
    val serverAddress: String,
    /** Who signs back in, as the invite preview said ("Dana"). */
    val account: String,
    /** Where the link went, partly hidden; null until it was sent. */
    val sentTo: String? = null,
) {
    val challenge: String get() = challengeOf(verifier)

    companion object {
        /** A new secret: 32 random bytes from [random], which must be a cryptographic source. */
        fun newVerifier(random: Random): String = PairCode.base64Url.encode(random.nextBytes(32))

        /** base64url (no padding) of the SHA-256 of [verifier]'s text, as the server checks it. */
        fun challengeOf(verifier: String): String =
            PairCode.base64Url.encode(verifier.encodeToByteArray().toByteString().sha256().toByteArray())
    }
}

/** A mailed sign-in link, `ptt://signin?t=<token>` (its web form too). */
data class SignInLink(val token: String) {
    fun format(): String = "${PairCode.SCHEME}://$HOST?t=$token"

    companion object {
        const val HOST = "signin"

        /** The link's token; null for anything else. */
        fun parse(text: String): SignInLink? {
            val url = runCatching { Url(com.chencohen.ptt.AppLinks.toApp(text.trim())) }.getOrNull() ?: return null
            if (url.protocol.name != PairCode.SCHEME || url.host != HOST) return null
            val token = url.parameters["t"]?.trim()?.takeIf { t -> t.length in 20..100 && t.all { it.isLetterOrDigit() || it == '-' || it == '_' } }
                ?: return null
            return SignInLink(token)
        }

        /** The first sign-in link in [text] (a pasted mail), or null. */
        fun find(text: String): SignInLink? =
            Regex("""(ptt://signin\?\S+|https://\S+/signin/?#\S+)""").findAll(text).firstNotNullOfOrNull { parse(it.value) }
    }
}
