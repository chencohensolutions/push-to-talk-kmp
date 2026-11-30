package com.chencohen.ptt.messaging

/**
 * How people and chats are named on screen, and who can be chosen (refactor step 8: written out in Android's home,
 * contact and group screens and in iOS's).
 */
object ChatNames {
    /** A contact's title: the name they are shown by with the user name the server knows ("Dana · dana"), when they differ. */
    fun title(contact: Contact): String = contact.name.takeIf { it != contact.user }?.let { "$it · ${contact.user}" } ?: contact.user

    /** [user]'s title: their contact's ([title]), else the user name. */
    fun titleOf(contact: Contact?, user: String): String = contact?.let { title(it) } ?: user

    /** A group's own name, or null while it is blank (the owner's change hasn't come): the screens then say "A group". */
    fun group(group: Group): String? = group.name.takeIf { it.isNotBlank() }

    /** [user]'s name: their contact's name, else the user name. */
    fun user(state: MessagingState, user: String): String = state.contacts.firstOrNull { it.user == user }?.name ?: user

    /** A chat's name: a group's ([unnamed] while blank or not known), else the contact's ([user]). */
    fun chat(state: MessagingState, chat: String, unnamed: String): String {
        val id = Group.idOf(chat) ?: return user(state, chat)
        return state.groups.firstOrNull { it.id == id }?.let { group(it) } ?: unnamed
    }
}

/** Who can be chosen for a new chat, a group, a share or the Talk tab. */
object ChatPicks {
    /** A contact a chat can go to: paired and not blocked. */
    fun canPick(contact: Contact): Boolean = contact.paired && !contact.blocked

    /** The contacts a chat can go to ([canPick]), in their order. */
    fun contacts(contacts: List<Contact>): List<Contact> = contacts.filter { canPick(it) }

    /** A group [me] can write and talk in: not gone, and I read it. */
    fun canPick(group: Group, me: String): Boolean = !group.gone && group.isReader(me)
}
