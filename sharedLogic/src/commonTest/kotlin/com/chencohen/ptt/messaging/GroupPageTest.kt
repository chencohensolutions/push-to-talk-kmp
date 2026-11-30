package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Refactor step 8: a group's page and chat note, once for Android and iOS. */
class GroupPageTest {
    private val group = Group(
        "g1", owner = "hen",
        members = listOf(GroupMember("hen", "k"), GroupMember("dana", "k")),
        invited = listOf(GroupMember("dana", "k"), GroupMember("omer", "k")),
    )

    @Test
    fun theOwnerRunsItWhileItIsNotGone() {
        assertTrue(GroupPage.owns(group, "hen"))
        assertFalse(GroupPage.owns(group, "dana"))
        assertFalse(GroupPage.owns(group.copy(gone = true), "hen"))
    }

    @Test
    fun headerIsGoneInvitedOrMembers() {
        assertEquals(GroupHeader.GONE, GroupPage.header(group.copy(gone = true, serverInvited = listOf("omer")), "omer"))
        assertEquals(GroupHeader.INVITED, GroupPage.header(group.copy(serverInvited = listOf("omer")), "omer"))
        assertEquals(GroupHeader.MEMBERS, GroupPage.header(group, "hen"))
    }

    @Test
    fun peopleAreTheReadersThenTheInvitedNotYetIn() {
        val people = GroupPage.people(group)
        assertEquals(listOf("hen" to false, "dana" to false, "omer" to true), people.map { it.user to it.invited })
    }

    @Test
    fun labelsSayOwnerInvitedThenHowIKnowThem() {
        assertEquals(listOf(MemberLabel.OWNER, MemberLabel.YOU), GroupPage.labels(group, "hen", false, null, "hen"))
        val verified = Contact("dana", "k", paired = true, verified = true)
        assertEquals(listOf(MemberLabel.VERIFIED), GroupPage.labels(group, "dana", false, verified, "hen"))
        assertEquals(listOf(MemberLabel.CONTACT_UNVERIFIED), GroupPage.labels(group, "dana", false, verified.copy(verified = false), "hen"))
        assertEquals(listOf(MemberLabel.INVITED, MemberLabel.NOT_VERIFIED_BY_YOU), GroupPage.labels(group, "omer", true, null, "hen"))
    }

    @Test
    fun aGroupChatsNote() {
        assertEquals(GroupNote.MISSING, GroupPage.note(null, "hen"))
        assertEquals(GroupNote.GONE, GroupPage.note(group.copy(gone = true), "hen"))
        assertEquals(GroupNote.INVITATION, GroupPage.note(group.copy(serverInvited = listOf("omer")), "omer"))
        assertEquals(GroupNote.WAITING_OWNER, GroupPage.note(group, "zoe"))
        assertNull(GroupPage.note(group, "hen"))
    }
}
