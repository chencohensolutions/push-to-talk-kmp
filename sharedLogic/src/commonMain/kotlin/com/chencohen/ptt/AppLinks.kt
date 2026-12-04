package com.chencohen.ptt

/**
 * Talk's links as web addresses (2026-11-24, hen: Gmail drops `ptt://` links, so an enrollment email's link couldn't
 * be tapped). `ptt://enroll?<query>` is also `https://chencohensolutions.github.io/push-to-talk-server-go/enroll#<query>`
 * (the server repo's GitHub Pages): the same words after `#`, the fragment, which a browser never sends to the site. The page
 * there opens Talk with the `ptt://` link ("Open in Talk"), or says how to get the app; with Talk installed, Android
 * opens it straight away (a verified App Link: chencohensolutions.github.io/.well-known/assetlinks.json, the site
 * repo of the same name, lists the app's keys). Both forms keep working.
 */
object AppLinks {
    const val HOST = "chencohensolutions.github.io"
    const val PATH = "/push-to-talk-server-go/"
    const val WEB = "https://$HOST$PATH"

    /** The kinds of link that have a web form. */
    private val KINDS = listOf("enroll", "invite", "link", "pair", "approve")

    private val WEB_LINK = Regex("""https://${Regex.escape(HOST)}${Regex.escape(PATH)}(${KINDS.joinToString("|")})/?#""")
    private val APP_LINK = Regex("""^ptt://(${KINDS.joinToString("|")})\?""")

    /** [text] with every web-form link written as its `ptt://` link (anything else left as it is). */
    fun toApp(text: String): String = WEB_LINK.replace(text) { "ptt://${it.groupValues[1]}?" }

    /** The web form of a `ptt://` link ([link] itself when it has none). */
    fun web(link: String): String = APP_LINK.find(link)?.let { m -> WEB + m.groupValues[1] + "#" + link.substring(m.range.last + 1) } ?: link

    /** Where a link opened from the camera, a mail or a chat goes (refactor step 8, second sweep: Android's rules, iOS's too). */
    fun route(link: String, enrolled: Boolean, thisServer: String?): LinkRoute {
        val text = toApp(link)
        com.chencohen.ptt.messaging.InviteLink.parse(text)?.let { invite ->
            val forThisServer = thisServer != null && thisServer == com.chencohen.ptt.messaging.PairCode.serverOf(invite.fingerprint)
            return if (enrolled && forThisServer) LinkRoute.Pair(invite) else LinkRoute.EnrollWithInvite(invite)
        }
        // An Add contact QR code read by the phone's own camera (2026-11-30, hen: it did nothing): Add contact on it, as
        // the in-app scanner; before enrolling, the wizard says it is for a phone already set up. A newer code's too,
        // so Add contact says to update.
        if (com.chencohen.ptt.messaging.PairCode.parse(text) != com.chencohen.ptt.messaging.PairCodeParse.NotACode) {
            return if (enrolled) LinkRoute.Contact(text) else LinkRoute.ContactBeforeEnrolling
        }
        com.chencohen.ptt.messaging.ApproveLink.parse(text)?.let { approve -> return if (enrolled) LinkRoute.Approve(approve) else LinkRoute.Ignore }
        com.chencohen.ptt.messaging.LinkCode.parse(text)?.let { code -> return if (enrolled) LinkRoute.Ignore else LinkRoute.LinkPhone(code) }
        val enroll = com.chencohen.ptt.enrollment.parseEnrollmentLink(text) ?: return LinkRoute.Ignore
        return if (enrolled) LinkRoute.Ignore else LinkRoute.Enroll(enroll)
    }
}

/** Where an opened link goes ([AppLinks.route]). */
sealed interface LinkRoute {
    /** An invite of the server this phone is enrolled on: "Pair with <inviter>?" (PairingController.openInvite). */
    class Pair(val invite: com.chencohen.ptt.messaging.InviteLink) : LinkRoute

    /** An invite on a phone not enrolled, or enrolled on another server: enroll with it, then pair (the wizard). */
    class EnrollWithInvite(val invite: com.chencohen.ptt.messaging.InviteLink) : LinkRoute

    /** An Add contact code on an enrolled phone: Add contact with it, as if scanned there (PairingController.scanned). */
    class Contact(val link: String) : LinkRoute

    /** An Add contact code on a phone not enrolled: the wizard's code step says it is for a phone already set up. */
    data object ContactBeforeEnrolling : LinkRoute

    /** A Link a phone code on a phone not enrolled: enroll and link (the wizard). */
    class LinkPhone(val code: com.chencohen.ptt.messaging.LinkCode) : LinkRoute

    /** A contact's approval link on an enrolled phone: their new key approved if it matches (MessagingController.approveByLink). */
    class Approve(val link: com.chencohen.ptt.messaging.ApproveLink) : LinkRoute

    /** An enrollment link on a phone not enrolled (the wizard). */
    class Enroll(val link: com.chencohen.ptt.enrollment.EnrollmentLink) : LinkRoute

    /**
     * Nothing: not a Talk link, a Link a phone code on an enrolled phone, or an enrollment link on an enrolled phone
     * (the task's old link, handed back when the app opens again after an update: its code is used).
     */
    data object Ignore : LinkRoute
}
