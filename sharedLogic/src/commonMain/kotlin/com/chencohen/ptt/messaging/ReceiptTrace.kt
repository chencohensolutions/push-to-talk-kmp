package com.chencohen.ptt.messaging

/**
 * Receipts and the faces they move, in the log of test builds only (2026-12-21: hen didn't see faces move and the
 * phone's log couldn't say whether a receipt came; docs/emulator-driving.md, "TalkReceipt"). No message text, ids
 * shortened. [sink] is set by the app in test builds; null (nothing logged) otherwise.
 */
object ReceiptTrace {
    var sink: ((String) -> Unit)? = null

    /** An id as the lines show it: its last 6 characters. */
    fun id(id: String): String = id.takeLast(6)

    fun ids(ids: Collection<String>): String = ids.joinToString(",") { id(it) }

    inline fun log(line: () -> String) {
        sink?.invoke(line())
    }
}
