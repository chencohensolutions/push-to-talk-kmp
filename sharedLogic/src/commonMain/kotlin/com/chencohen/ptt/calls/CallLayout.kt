package com.chencohen.ptt.calls

/**
 * The call screen's layout choice (refactor step 8, second sweep: Android's CallParts decided it in the screen; iOS's
 * calls are next).
 */
enum class CallLayout {
    /** Three or more in the call: everyone, this phone too, in equal tiles (2026-11-23, hen). */
    GROUP,

    /** One or two others, not maximized: theirs whole at its own shape, this phone's as big as fits in the rest. */
    NORMAL,

    /** Maximized with one other: their video over the whole screen, the face height and this phone's window places apply. */
    SOLO,

    /** Anything else: theirs (when any) over the screen, this phone's in its window; before the call is on. */
    PLAIN;

    companion object {
        /** The layout for a call in [phase] with [others] people's videos, [maximized] or not. */
        fun of(phase: CallPhase, others: Int, maximized: Boolean): CallLayout {
            val group = phase == CallPhase.ACTIVE && others >= 2
            return when {
                group -> GROUP
                !maximized && others > 0 -> NORMAL
                maximized && others == 1 -> SOLO
                else -> PLAIN
            }
        }

        /** Whether there is video to look at (the call on, and theirs or mine): a tap then hides or shows the controls. */
        fun videoOn(phase: CallPhase, others: Int, own: Boolean): Boolean = phase == CallPhase.ACTIVE && (others > 0 || own)

        /** Whether the controls show: always without video; else as the last tap left them ([controls]). */
        fun controlsShown(controls: Boolean, videoOn: Boolean): Boolean = controls || !videoOn

        /** A picture's shape before its own frames say it (width for 1 high): a camera's, on its side in [landscape]. */
        fun defaultShape(landscape: Boolean): Float = if (landscape) 4f / 3f else 3f / 4f
    }
}

/** Live talk full screen's microphone and camera: what turning one of them on or off leaves on ([mic] and [camera]). */
data class MicCamera(val mic: Boolean, val camera: Boolean) {
    companion object {
        /** The microphone [on] or off: off turns the camera off too ([camera]: the camera now). */
        fun microphone(on: Boolean, camera: Boolean): MicCamera = MicCamera(on, on && camera)

        /** The camera [on] or off: on or off, the microphone is on (a picture without my voice isn't sent). */
        fun camera(on: Boolean): MicCamera = MicCamera(true, on)
    }
}
