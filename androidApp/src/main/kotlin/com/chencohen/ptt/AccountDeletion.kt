package com.chencohen.ptt

import android.app.ActivityManager
import android.content.Context
import android.util.Log

/**
 * Settings › Delete my account (2026-11-30, hen; docs/screens/settings.md): the server deletes the account and
 * everything it keeps of it (its encrypted files and saved-call streams too), then the phone forgets everything:
 * Talk's entries in Android Contacts, and all the app's data (its encrypted database, keys and files), which also
 * closes the app.
 */
object AccountDeletion {
    /** Throws when the server didn't delete the account: nothing on the phone is touched then. */
    suspend fun delete(context: Context) {
        deleteAccount(context)
        Log.i("AccountDeletion", "the server deleted the account: wiping the phone")
        runCatching { AndroidContacts.set(context, false) }
        context.getSystemService(ActivityManager::class.java).clearApplicationUserData()
    }
}
