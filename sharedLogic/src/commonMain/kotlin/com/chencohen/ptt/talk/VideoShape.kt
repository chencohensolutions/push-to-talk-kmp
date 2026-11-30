package com.chencohen.ptt.talk

/**
 * A picture's shape on the screen, width for 1 high (refactor step 8, second sweep: the floating row, the Talk video
 * view, the viewer and a kept call's player each turned it upright themselves).
 */
object VideoShape {
    /** A phone's camera upright, the shape assumed before a picture says its own (3:4). */
    const val UPRIGHT = 3f / 4f

    /** A camera's frame as it comes, on its side (4:3). */
    const val SIDEWAYS = 4f / 3f

    /**
     * A [width]×[height] frame turned by [rotation] degrees (clockwise; 90 or 270 turns it on its side), as shown
     * upright; [fallback] is the frame's own shape while its size isn't known, turned the same way.
     */
    fun upright(width: Int, height: Int, rotation: Int, fallback: Float): Float {
        val own = if (width > 0 && height > 0) width.toFloat() / height else fallback
        return upright(own, rotation)
    }

    /** A frame of shape [own] turned by [rotation] degrees, as shown upright. */
    fun upright(own: Float, rotation: Int): Float = if (turned(rotation)) 1f / own else own

    /** Whether [rotation] degrees lays a frame on its side. */
    fun turned(rotation: Int): Boolean = rotation % 180 != 0
}
