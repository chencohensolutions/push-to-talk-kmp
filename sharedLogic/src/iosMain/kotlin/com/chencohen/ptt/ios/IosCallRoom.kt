package com.chencohen.ptt.ios

/**
 * A call's LiveKit room, as Swift gives it to the shared code (LiveKit's Swift SDK; docs/ios.md, "Calls"). Only what
 * the SDK does is here: joining with the call's one key, the microphone and the camera. When each of them happens is
 * the shared code's (Calls, through IosCallTransport), as on Android (LiveKitCallTransport).
 *
 * Calls come from any thread; [events] are called from any thread too.
 */
interface IosCallRoom {
    var events: IosCallRoomEvents?

    /**
     * Joins the call's room at [url] (`wss://host:port`, the server's own address) with [token]. Every frame is
     * encrypted with the call's one shared [key] (32 random bytes in base64, as Android's client takes it); a frame
     * without it is dropped. The microphone is on from the start, and the camera too when [video]. [done]: whether it
     * is joined; who is in the room already is told by [IosCallRoomEvents.others] before it.
     */
    fun join(url: String, token: String, key: String, video: Boolean, done: (Boolean) -> Unit)

    /** Leaves the room (a join still on its way is let go too) and gives back the microphone, camera and audio. */
    fun leave()

    fun setMicrophone(on: Boolean, done: () -> Unit)

    fun setCamera(on: Boolean, done: () -> Unit)

    /** Front or back camera. */
    fun switchCamera()
}

/** What happens in a call's room ([IosCallRoom.events]). */
interface IosCallRoomEvents {
    /** Who is in the room besides this phone, by "user.device", whenever it changes (also right after joining). */
    fun others(identities: List<String>)

    /** The room was lost (the network, the server). */
    fun disconnected()

    /** The room's metadata: what the server says about keeping the call (RoomMetadata), or null. */
    fun metadata(json: String?)
}
