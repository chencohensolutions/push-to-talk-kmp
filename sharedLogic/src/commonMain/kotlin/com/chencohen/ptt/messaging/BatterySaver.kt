package com.chencohen.ptt.messaging

// Saving battery (2026-12-22, hen: "each user handles their own battery saving strategy, not me ... the other user can
// force the user join the server if he thinks its important"; docs/screens/settings.md, "Battery"). A phone whose battery
// is low says so to the server, which leaves out the wake-ups that can wait and tells the contacts and the groups'
// members; chats don't bring it into their talk room, and pushes wait for it as messages with Play. A contact may
// connect it all the same (Connect anyway), until they leave the chat or its user disconnects them.

/** When a phone saves its own battery. */
object SaverRules {
    /** Saving begins at this percent or less, not charging. */
    const val START = 15

    /** It ends once charging and above [START] (2026-12-22, hen: "when charging and the battery raised above 15%"), or at
     *  this percent whatever the charger says: it was charged while the app didn't run. */
    const val END = 20

    /** Over: charged enough; "Don't save this time" and who was disconnected are forgotten then. */
    fun over(percent: Int, charging: Boolean): Boolean = percent >= END || (charging && percent > START)

    /** Whether to save now: [was] saving, [on] the user's switch, [skipped] "Don't save this time". -1 percent: not known. */
    fun saves(was: Boolean, percent: Int, charging: Boolean, on: Boolean, skipped: Boolean): Boolean =
        on && !skipped && percent >= 0 && !over(percent, charging) && (was || (percent <= START && !charging))
}

/** Who saves battery ([MessagingState.saver]). */
data class BatterySaver(
    /** This phone saves its battery now, and its percent then. */
    val own: Boolean = false,
    val percent: Int = -1,
    /** The contacts and groups' members who save theirs, by user: whether they let others connect them all the same. */
    val savers: Map<String, Boolean> = emptyMap(),
    /** The chats I connected anyway, until I leave them. */
    val connected: Set<String> = emptySet(),
    /** Who disconnected again after I connected them, until their saving ends. */
    val stayed: Set<String> = emptySet(),
    /** The chats someone connected this phone in while it saves, and who. */
    val connectedBy: Map<String, String> = emptyMap(),
) {
    /** [chat] as its screen shows it; [others]: its people but this user. */
    fun of(chat: String, others: List<String>): ChatSaving {
        val saving = others.filter { it in savers }
        return if (saving.isEmpty() && chat !in connectedBy) ChatSaving.NONE else ChatSaving(
            savers = saving,
            canConnect = saving.any { savers[it] == true && it !in stayed },
            connected = chat in connected,
            stayed = saving.filter { it in stayed },
            connectedBy = connectedBy[chat],
        )
    }
}

/** One chat's part of [BatterySaver]. */
data class ChatSaving(
    /** Who here saves battery. */
    val savers: List<String> = emptyList(),
    /** One of them at least may be connected anyway. */
    val canConnect: Boolean = false,
    /** I connected them, and am still in the chat. */
    val connected: Boolean = false,
    /** Those who disconnected again. */
    val stayed: List<String> = emptyList(),
    /** Who connected this phone here while it saves. */
    val connectedBy: String? = null,
) {
    /** Those a push of mine waits for as a message: the savers I haven't connected (or who disconnected again). */
    val waiting: List<String> get() = if (connected) stayed else savers

    companion object {
        val NONE = ChatSaving()
    }
}
