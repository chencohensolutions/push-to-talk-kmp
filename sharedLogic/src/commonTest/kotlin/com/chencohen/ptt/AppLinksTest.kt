package com.chencohen.ptt

import com.chencohen.ptt.enrollment.parseEnrollmentLink
import com.chencohen.ptt.enrollment.findEnrollmentLink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AppLinksTest {
    private val enroll = "ptt://enroll?code=K7QM-4XPD&server=https%3A%2F%2Fhost%3A56400&fingerprint=" + "a".repeat(64)

    @Test
    fun aWebLinkReadsAsItsAppLink() {
        val web = AppLinks.web(enroll)
        assertEquals("https://chencohensolutions.github.io/push-to-talk-server-go/enroll#code=K7QM-4XPD&server=https%3A%2F%2Fhost%3A56400&fingerprint=" + "a".repeat(64), web)
        assertEquals(enroll, AppLinks.toApp(web))
        assertEquals("K7QM-4XPD", parseEnrollmentLink(web)?.code)
        // In a mail's words too, and the ptt:// form still works.
        assertNotNull(findEnrollmentLink("Open this link on your phone: $web. Thanks"))
        assertEquals("K7QM-4XPD", parseEnrollmentLink(enroll)?.code)
        // Anything else is left alone.
        assertEquals("https://example.com/x#y", AppLinks.web("https://example.com/x#y"))
        assertEquals("ptt://pair?x=1", AppLinks.toApp(AppLinks.web("ptt://pair?x=1")))
        // Invites, contact codes and link codes read the same in their web form.
        val invite = com.chencohen.ptt.messaging.InviteLink(
            code = "abc123456defghijklmnop", server = "https://192.168.50.2:56400", fingerprint = "ab".repeat(32),
            key = null, addresses = emptyList(), inviter = "hen", identityKey = byteArrayOf(5) + ByteArray(32) { 3 },
            secret = ByteArray(16) { 1 }, email = null, passcode = "123456",
        )
        assertEquals(invite.format(), com.chencohen.ptt.messaging.InviteLink.parse(AppLinks.web(invite.format()))?.format())
        assertEquals(invite.format(), com.chencohen.ptt.messaging.InviteLink.find("Open: ${AppLinks.web(invite.format())} thanks")?.format())
    }

    @Test
    fun aLinkGoesWhereAndroidSentIt() {
        val invite = com.chencohen.ptt.messaging.InviteLink(
            code = "abc123456defghijklmnop", server = "https://192.168.50.2:56400", fingerprint = "ab".repeat(32),
            key = null, addresses = emptyList(), inviter = "hen", identityKey = byteArrayOf(5) + ByteArray(32) { 3 },
            secret = ByteArray(16) { 1 }, email = null, passcode = "123456",
        ).format()
        val here = "ab".repeat(8)
        assertTrue(AppLinks.route(invite, enrolled = true, thisServer = here) is LinkRoute.Pair)
        assertTrue(AppLinks.route(AppLinks.web(invite), enrolled = true, thisServer = here) is LinkRoute.Pair, "its web form too")
        assertTrue(AppLinks.route(invite, enrolled = true, thisServer = "cd".repeat(8)) is LinkRoute.EnrollWithInvite, "another server's: enroll there")
        assertTrue(AppLinks.route(invite, enrolled = false, thisServer = null) is LinkRoute.EnrollWithInvite)
        val code = com.chencohen.ptt.messaging.LinkCode("K7QM", null, "a".repeat(64), null, emptyList(), "hen", 2, ByteArray(32) { 7 }).format()
        assertTrue(AppLinks.route(code, enrolled = false, thisServer = null) is LinkRoute.LinkPhone)
        assertEquals(LinkRoute.Ignore, AppLinks.route(code, enrolled = true, thisServer = here))
        assertTrue(AppLinks.route(enroll, enrolled = false, thisServer = null) is LinkRoute.Enroll)
        assertEquals(LinkRoute.Ignore, AppLinks.route(enroll, enrolled = true, thisServer = here), "an old enrollment link on an enrolled phone")
        assertEquals(LinkRoute.Ignore, AppLinks.route("https://example.com/x", enrolled = false, thisServer = null))
        // A mailed sign-in link (signing back in by a friend's invite), as the server's mail writes its web form.
        val signIn = "${AppLinks.WEB}signin#t=${"T".repeat(43)}"
        assertEquals("T".repeat(43), (AppLinks.route(signIn, enrolled = false, thisServer = null) as LinkRoute.SignIn).link.token)
        assertEquals(LinkRoute.Ignore, AppLinks.route(signIn, enrolled = true, thisServer = here))
        assertEquals(LinkRoute.Ignore, AppLinks.route("ptt://signin?t=short", enrolled = false, thisServer = null))
    }

    @Test
    fun everyPairingLinkGoesToItsFlow() {
        val here = "ab".repeat(8)
        // Add contact's QR code, read by the phone's own camera: its web form (the QR code's) and the ptt:// form.
        val contact = com.chencohen.ptt.messaging.PairCode("hen", byteArrayOf(5) + ByteArray(32) { 3 }, "t".repeat(22), ByteArray(16) { 1 }, here).format()
        for (link in listOf(contact, AppLinks.web(contact))) {
            val route = AppLinks.route(link, enrolled = true, thisServer = here)
            assertTrue(route is LinkRoute.Contact, link)
            assertEquals(contact, (route as LinkRoute.Contact).link, "Add contact reads it as its ptt:// link")
            assertEquals(LinkRoute.ContactBeforeEnrolling, AppLinks.route(link, enrolled = false, thisServer = null))
        }
        // Another server's code and a newer app's still open Add contact, which says what's wrong.
        assertTrue(AppLinks.route(contact, enrolled = true, thisServer = "cd".repeat(8)) is LinkRoute.Contact)
        assertTrue(AppLinks.route(contact.replace("v=1", "v=9"), enrolled = true, thisServer = here) is LinkRoute.Contact)
        assertEquals(LinkRoute.Ignore, AppLinks.route("ptt://pair?v=1&u=hen", enrolled = true, thisServer = here), "not a whole code")
        assertEquals(LinkRoute.Ignore, AppLinks.route("ptt://safety?v=1&n=AAAA", enrolled = true, thisServer = here))

        // Invite a friend: the link it shares (web form), and its QR code (the link with the passcode in it).
        val invite = com.chencohen.ptt.messaging.InviteLink(
            code = "abc123456defghijklmnop", server = "https://192.168.50.2:56400", fingerprint = "ab".repeat(32),
            key = null, addresses = emptyList(), inviter = "hen", identityKey = byteArrayOf(5) + ByteArray(32) { 3 },
            secret = ByteArray(16) { 1 }, email = null, passcode = null,
        )
        for (link in listOf(AppLinks.web(invite.format()), AppLinks.web(invite.withPasscode("123456").format()))) {
            assertTrue(AppLinks.route(link, enrolled = true, thisServer = here) is LinkRoute.Pair, link)
            assertTrue(AppLinks.route(link, enrolled = false, thisServer = null) is LinkRoute.EnrollWithInvite, link)
        }

        // Link a phone's QR code (web form): the new phone, not enrolled yet, enrolls and links.
        val code = com.chencohen.ptt.messaging.LinkCode("K7QM", null, "a".repeat(64), null, emptyList(), "hen", 2, ByteArray(32) { 7 }).format()
        assertTrue(AppLinks.route(AppLinks.web(code), enrolled = false, thisServer = null) is LinkRoute.LinkPhone)
        assertEquals(LinkRoute.Ignore, AppLinks.route(AppLinks.web(code), enrolled = true, thisServer = here))

        // An enrollment link (the server's mail, `ptt-server enroll-code`'s QR code), a bare code without a server too.
        assertEquals("K7QM-4XPD", (AppLinks.route(AppLinks.web(enroll), enrolled = false, thisServer = null) as LinkRoute.Enroll).link.code)
        val bare = AppLinks.route("ptt://enroll?code=K7QM-4XPD", enrolled = false, thisServer = null)
        assertTrue(bare is LinkRoute.Enroll && bare.link.code == "K7QM-4XPD" && bare.link.server == null)
    }
    @Test
    fun aPlayInstallsReferrerCarriesTheInvite() {
        val web = AppLinks.WEB + "invite#i=AbC-12_x&s=K7QM&p=042917&n=D%C3%A1na"
        val referrer = "utm_source=talk&invite=" + web.replace("%", "%25").replace("#", "%23").replace("&", "%26").replace("=", "%3D")
        assertEquals("ptt://invite?i=AbC-12_x&s=K7QM&p=042917&n=D%C3%A1na", AppLinks.fromReferrer(referrer))
        assertEquals("ptt://invite?i=x", AppLinks.fromReferrer("invite=ptt%3A%2F%2Finvite%3Fi%3Dx"))
        assertEquals(null, AppLinks.fromReferrer("utm_source=google-play&utm_medium=organic"))
        assertEquals(null, AppLinks.fromReferrer("invite=https%3A%2F%2Fexample.com%2F"))
        assertEquals("a b é", AppLinks.percentDecode("a+b%20%C3%A9"))
    }

    /** The Journal app's link connects the account's backup, on a phone that is enrolled; anything else in its form isn't one. */
    @Test
    fun journalsLinkOpensTheBackupPage() {
        val link = "ptt://journal?code=GOOD1234&id=ABCD-EFG&key=aa&address=203.0.113.9%3A56398&user=Hen%20C"
        val route = AppLinks.route(link, enrolled = true, thisServer = null)
        assertTrue(route is LinkRoute.Journal)
        assertEquals(com.chencohen.ptt.backup.JournalLink(link, "Hen C", "ABCD-EFG"), route.link)
        assertEquals(LinkRoute.Ignore, AppLinks.route(link, enrolled = false, thisServer = null))
        assertEquals(LinkRoute.Ignore, AppLinks.route("ptt://journal?user=hen", enrolled = true, thisServer = null))
        assertEquals(null, com.chencohen.ptt.backup.JournalLink.parse("https://example.com/?code=GOOD&id=x&address=y"))
    }
}
