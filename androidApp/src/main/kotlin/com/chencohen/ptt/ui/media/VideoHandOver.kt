package com.chencohen.ptt.ui.media

import androidx.compose.runtime.withFrameNanos
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A video that plays on the whole screen goes back into the chat as the same player (hen, 2026-12-22: "the player in chat
 * should be resumed seamlessly like it was the same player"): sound and picture never stop. The full screen, by then shrunk
 * onto the bubble, holds its last picture over it until the bubble has drawn its own first one, and only then goes.
 */
internal object VideoHandOver {
    private val bubbles = HashMap<String, (ExoPlayer) -> Unit>()

    // Players that are a bubble's now: the full screen that made them must not release them.
    private val given = HashSet<Player>()

    /** The chat shows video [key]: [take] makes a player its own. */
    fun bubble(key: String, take: (ExoPlayer) -> Unit) { bubbles[key] = take }

    fun gone(key: String, take: (ExoPlayer) -> Unit) { bubbles.remove(key, take) }

    /** Whether [player] was given away; asked once, by who made it. */
    fun away(player: Player): Boolean = given.remove(player)

    /** Gives [player] to the bubble of [key], if the chat shows it, and waits until it is seen there. */
    suspend fun toBubble(key: String, player: ExoPlayer) {
        val take = bubbles[key] ?: return
        give(player) { take(player) }
    }

    suspend fun give(player: ExoPlayer, take: () -> Unit) {
        given += player
        seen(player, take)
    }

    /** Does [move], which gives [player] another view, and waits for its picture there; not for long. */
    suspend fun seen(player: Player, move: () -> Unit) {
        val drawn = CompletableDeferred<Unit>()
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { drawn.complete(Unit) }
        }
        player.addListener(listener)
        try {
            move()
            withTimeoutOrNull(MOST_MS) {
                drawn.await()
                // Given to the view, it is on the screen a frame or two later.
                repeat(2) { withFrameNanos { } }
            }
        } finally {
            player.removeListener(listener)
        }
    }

    private const val MOST_MS = 300L
}
