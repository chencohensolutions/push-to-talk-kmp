package com.chencohen.ptt.messaging

/** What a group's page says under its name ([GroupPage.header]). */
enum class GroupHeader {
    /** Deleted, or I left or was taken out. */
    GONE,

    /** I'm invited and haven't answered: "Invited by <owner>". */
    INVITED,

    /** How many read it. */
    MEMBERS,
}

/** A person on a group's page: a reader, or [invited] only (asked, not joined yet). */
class GroupPerson(val user: String, val invited: Boolean)

/** How this phone knows a member, in the order the page says them ([GroupPage.labels]). */
enum class MemberLabel {
    OWNER,
    INVITED,
    YOU,
    VERIFIED,
    CONTACT_UNVERIFIED,

    /** Never paired with this user: added by the owner, not verified by me. */
    NOT_VERIFIED_BY_YOU,
}

/** A group chat's note in place of its writing line ([GroupPage.note]). */
enum class GroupNote {
    /** The group isn't known on this phone. */
    MISSING,
    GONE,

    /** I'm invited: join first. */
    INVITATION,

    /** On the server's list, the owner's signed change hasn't named me yet. */
    WAITING_OWNER,
}

/** A group's page and chat (docs/screens/groups.md), the rules both apps draw (refactor step 8). */
object GroupPage {
    /** [me] runs the group (its picture, name, members): the owner, while it isn't gone. */
    fun owns(group: Group, me: String): Boolean = group.owner == me && !group.gone

    fun header(group: Group, me: String): GroupHeader = when {
        group.gone -> GroupHeader.GONE
        group.isInvitation(me) -> GroupHeader.INVITED
        else -> GroupHeader.MEMBERS
    }

    /** The readers, then those invited who haven't joined. */
    fun people(group: Group): List<GroupPerson> =
        group.readers.map { GroupPerson(it.user, false) } + group.invited.filter { !group.isReader(it.user) }.map { GroupPerson(it.user, true) }

    /**
     * [user]'s labels: the owner, invited, then one of you, verified, a contact not verified, or (no contact)
     * not verified by me.
     */
    fun labels(group: Group, user: String, invited: Boolean, contact: Contact?, me: String): List<MemberLabel> = buildList {
        if (user == group.owner) add(MemberLabel.OWNER)
        if (invited) add(MemberLabel.INVITED)
        add(
            when {
                user == me -> MemberLabel.YOU
                contact?.verified == true -> MemberLabel.VERIFIED
                contact != null -> MemberLabel.CONTACT_UNVERIFIED
                else -> MemberLabel.NOT_VERIFIED_BY_YOU
            },
        )
    }

    /** The note a group chat shows instead of writing ([group] null: not known here), or null when I can write. */
    fun note(group: Group?, me: String): GroupNote? = when {
        group == null -> GroupNote.MISSING
        group.gone -> GroupNote.GONE
        group.isInvitation(me) -> GroupNote.INVITATION
        !group.isReader(me) -> GroupNote.WAITING_OWNER
        else -> null
    }
}
