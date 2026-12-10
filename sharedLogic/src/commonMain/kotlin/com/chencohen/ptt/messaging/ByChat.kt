package com.chencohen.ptt.messaging

/**
 * One chat's part of the state's maps that are kept by "chat" one-to-one and by "chat/user" in a group (viewing, live
 * drafts, typing): who, and what, in [chat] (refactor step 8: Android's home held these, iOS its own typing).
 * [group] says the chat is a group's ([Group.idOf]).
 */
object ByChat {
    /** Who has [chat] in view at [now]: the contact, or a group's members (MessagingState.viewing, liveWaiting). */
    fun viewing(viewing: Map<String, Long>, chat: String, now: Long, group: Boolean): Set<String> =
        if (group) viewing.filter { (k, until) -> k.startsWith("$chat/") && until > now }.keys.map { it.substringAfter('/') }.toSet()
        else setOfNotNull(chat.takeIf { (viewing[chat] ?: 0L) > now })

    /** Who is typing in [chat] at [now]: the contact, or a group's members (MessagingState.typing). */
    fun typing(typing: Map<String, Long>, chat: String, now: Long, group: Boolean): List<String> =
        if (group) typing.filter { it.key.startsWith("$chat/") && it.value > now }.map { it.key.substringAfter('/') }
        else listOfNotNull(chat.takeIf { (typing[chat] ?: 0L) > now })

    /** Live drafts in [chat] still fresh at [now] ([Draft.FRESH_MS]): (who, text); who is null one-to-one. */
    fun drafts(drafts: Map<String, Draft>, chat: String, now: Long, group: Boolean): List<Pair<String?, String>> =
        if (group) {
            drafts.filter { (k, d) -> k.startsWith("$chat/") && now - d.at < Draft.FRESH_MS }.map { (k, d) -> k.substringAfter('/') to d.text }
        } else {
            listOfNotNull(drafts[chat]?.takeIf { now - it.at < Draft.FRESH_MS }?.let { null as String? to it.text })
        }

    /** Where each live writer's caret is in [chat]: by who ("" one-to-one), start to end; only those that said. */
    fun carets(drafts: Map<String, Draft>, chat: String, group: Boolean): Map<String, Pair<Int, Int>> =
        if (group) {
            drafts.filter { (k, d) -> k.startsWith("$chat/") && d.selEnd >= 0 }.map { (k, d) -> k.substringAfter('/') to (d.selStart to d.selEnd) }.toMap()
        } else {
            drafts[chat]?.takeIf { it.selEnd >= 0 }?.let { mapOf("" to (it.selStart to it.selEnd)) } ?: emptyMap()
        }

    /** Each live writer's draft in [chat] that is a push's words: by who ("" one-to-one), how long the push is so far. */
    fun voices(drafts: Map<String, Draft>, chat: String, group: Boolean): Map<String, Long> =
        if (group) {
            drafts.filter { (k, d) -> k.startsWith("$chat/") && d.voiceMs >= 0 }.map { (k, d) -> k.substringAfter('/') to d.voiceMs }.toMap()
        } else {
            drafts[chat]?.takeIf { it.voiceMs >= 0 }?.let { mapOf("" to it.voiceMs) } ?: emptyMap()
        }

    /** What each live writer's draft answers in [chat] (who, "" one-to-one): only those writing a reply ([Draft.replyTo]). */
    fun replies(drafts: Map<String, Draft>, chat: String, group: Boolean): Map<String, ReplyRef> =
        if (group) {
            drafts.mapNotNull { (k, d) -> d.replyTo?.takeIf { k.startsWith("$chat/") }?.let { k.substringAfter('/') to it } }.toMap()
        } else {
            drafts[chat]?.replyTo?.let { mapOf("" to it) } ?: emptyMap()
        }
}
