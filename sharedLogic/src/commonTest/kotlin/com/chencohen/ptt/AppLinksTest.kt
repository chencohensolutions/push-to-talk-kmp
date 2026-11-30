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
    }
}
