package com.chencohen.ptt.talk.live

/**
 * A call in a chat's talk room (both live became one; 2026-11-25, hen): [chat], since when ([since]), whether cameras
 * were live ([video]), and this phone's microphone and camera in it now. Kept in Talk's state (TalkUiState.roomCall,
 * refactor step 6: it was Messaging's own) and read as [ChatLive.call].
 */
data class RoomCall(val chat: String, val since: Long, val video: Boolean, val microphone: Boolean = true, val camera: Boolean = video)
