package com.chencohen.ptt

import android.util.Log
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallsManager

/**
 * The one Telecom adapter (refactor step 6, D17): this app is registered with Telecom once, with every capability its
 * calls need (video calling too), and both the talk session (TalkSession: a self-answered call while woken bursts
 * play) and calls (CallSession) add their Telecom calls through it. Before, each registered on its own with different
 * capabilities, so whichever came first decided. A talk session never starts while a call has the audio
 * (TalkAudio.owner).
 */
object Telecom {
    private const val TAG = "Telecom"
    private val lock = Any()
    @Volatile private var registered = false

    /** The manager, this app registered with Telecom first (once; tried again after a failure). */
    fun manager(app: TalkApp): CallsManager {
        val manager = CallsManager(app)
        synchronized(lock) {
            if (!registered) {
                manager.registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE or CallsManager.CAPABILITY_SUPPORTS_VIDEO_CALLING)
                registered = true
                Log.i(TAG, "registered with Telecom")
            }
        }
        return manager
    }

    /** Adds a Telecom call ([attributes]) and runs [block] in it until it returns (Core-Telecom's addCall). */
    suspend fun addCall(
        app: TalkApp,
        attributes: CallAttributesCompat,
        onAnswer: suspend (callType: Int) -> Unit,
        onDisconnect: suspend (android.telecom.DisconnectCause) -> Unit,
        block: CallControlScope.() -> Unit,
    ) {
        manager(app).addCall(
            attributes,
            onAnswer = onAnswer,
            onDisconnect = onDisconnect,
            onSetActive = {},
            onSetInactive = {},
            block = block,
        )
    }
}
