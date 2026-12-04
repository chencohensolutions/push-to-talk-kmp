package com.chencohen.ptt.calls

import com.chencohen.ptt.ios.IosCallRoom
import com.chencohen.ptt.ios.IosCallRoomEvents
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Calls' carrier on iOS: [CallTransport] over a room Swift holds ([IosCallRoom], LiveKit's Swift SDK), as Android's
 * LiveKitCallTransport: the call's media encrypted with its one shared key, the microphone on from the start.
 *
 * Not on iOS yet: Save calls on the phone (the server can still keep a call), the camera's format events and face
 * hints, and choosing H.265 (the SDK sends VP8, which every phone plays).
 */
internal class IosCallTransport(private val room: IosCallRoom) : CallTransport {
    override var listener: CallTransportListener? = null

    init {
        room.events = object : IosCallRoomEvents {
            override fun others(identities: List<String>) {
                listener?.others(identities)
            }

            override fun disconnected() {
                listener?.disconnected()
            }

            override fun metadata(json: String?) {
                listener?.serverRecording(RoomMetadata.recorderOf(json))
            }
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    override suspend fun join(url: String, token: String, key: ByteArray, video: Boolean): Boolean =
        suspendCancellableCoroutine { waiting ->
            room.join(url, token, Base64.encode(key), video) { ok -> if (waiting.isActive) waiting.resume(ok) }
        }

    override fun leave() = room.leave()

    override suspend fun setMicrophone(on: Boolean) =
        suspendCancellableCoroutine { waiting -> room.setMicrophone(on) { if (waiting.isActive) waiting.resume(Unit) } }

    override suspend fun setCamera(on: Boolean) =
        suspendCancellableCoroutine { waiting -> room.setCamera(on) { if (waiting.isActive) waiting.resume(Unit) } }

    override fun switchCamera() = room.switchCamera()

    /** Saving on the phone isn't on iOS yet: Save asks only the server to keep the call (Calls.setRecording). */
    override fun startRecording(): Boolean = false

    override fun stopRecording(): String? = null
}
