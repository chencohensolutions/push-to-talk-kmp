package com.chencohen.ptt

import android.content.Context
import android.graphics.PixelFormat
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.chencohen.ptt.OverlayTime.keepsTime
import com.chencohen.ptt.FloatingWindows.dock
import com.chencohen.ptt.FloatingWindows.onHost
import com.chencohen.ptt.FloatingBar.pill
import com.chencohen.ptt.talk.live.DockEdge
import com.chencohen.ptt.ui.contacts.HANG_MENU_WIDTH
import com.chencohen.ptt.ui.contacts.HANG_SHADOW
import com.chencohen.ptt.ui.contacts.HangUpMenu
import com.chencohen.ptt.ui.contacts.hangMenuHeight

/**
 * The floating bar's Hang up menu (2026-12-01, hen: menu E): the chat's own card ([HangUpMenu]) in a window of its own
 * beside the bar, so the bar's window stays as small as the bar. It opens on the screen's inside of the bar: above it at
 * the bottom, under it at the top, beside it on a side edge, level with Hang up. A touch elsewhere closes it and goes on
 * to what it is on. Main thread.
 */
internal object FloatingHangMenu {
    private const val TAG = "TalkBubble"

    /** A tap on Hang up that closed the menu from outside it doesn't open it again. */
    private const val AGAIN_MS = 300L

    private class Shown(
        val window: View, val params: WindowManager.LayoutParams, val owner: QuickReplyWindow.Owner,
        val button: View,
    ) {
        var rows by mutableStateOf(emptyList<HangUpLook>())
        var most by mutableStateOf(0)
    }

    private var shown: Shown? = null
    private var closedAt = 0L

    val isOpen: Boolean get() = shown != null

    fun justClosed(): Boolean = SystemClock.uptimeMillis() - closedAt < AGAIN_MS

    /** Opens it for [rows] by [button]; [end] ends those chats' calls. */
    fun open(context: Context, button: View, rows: List<HangUpLook>, end: (List<String>) -> Unit) {
        close()
        val owner = QuickReplyWindow.Owner()
        val frame = object : FrameLayout(context) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    closedAt = SystemClock.uptimeMillis()
                    close()
                    return true
                }
                return super.dispatchTouchEvent(event)
            }
        }
        val params = WindowManager.LayoutParams(
            0, 0,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).onHost().apply {
            gravity = Gravity.TOP or Gravity.LEFT
            fitInsetsTypes = 0
            setCanPlayMoveAnimation(false)
            title = "Talk hang up menu"
        }
        val menu = Shown(frame, params, owner, button)
        menu.rows = rows
        menu.most = rows.size
        val edge = dock.edge
        val reading = if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) LayoutDirection.Rtl else LayoutDirection.Ltr
        val at = when (edge) {
            DockEdge.BOTTOM -> Alignment.BottomCenter
            DockEdge.TOP -> Alignment.TopCenter
            DockEdge.LEFT, DockEdge.RIGHT -> Alignment.Center
        }
        val compose = ComposeView(context).apply {
            keepsTime(owner)
            setContent {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    com.chencohen.ptt.ui.TalkTheme {
                        HangUpMenu(
                            menu.rows, menu.most, reading, at, ownTouch = {}, close = { close() },
                            end = { chat -> end(listOf(chat)) },
                            endAll = { chats ->
                                close()
                                end(chats)
                            },
                        )
                    }
                }
            }
        }
        // Compose looks for its lifecycle from the window's root view.
        frame.setViewTreeLifecycleOwner(owner)
        frame.setViewTreeSavedStateRegistryOwner(owner)
        frame.setViewTreeViewModelStoreOwner(owner)
        frame.addView(compose)
        place(menu)
        owner.start()
        runCatching { context.getSystemService(WindowManager::class.java).addView(frame, params) }
            .onSuccess {
                shown = menu
                Log.i(TAG, "hang up menu: ${rows.size} chats")
            }
            .onFailure {
                owner.stop()
                Log.w(TAG, "can't show the hang up menu", it)
            }
    }

    /** The chats now: rows come and go, and the menu closes with the last one. */
    fun rows(list: List<HangUpLook>) {
        val menu = shown ?: return
        if (!com.chencohen.ptt.talk.live.HangUpButton.menuStays(true, list.size)) {
            // Not at once: the last row folds away first.
            menu.rows = list
            val window = menu.window
            window.postDelayed({ if (shown === menu && menu.rows.isEmpty()) close() }, AGAIN_MS)
            return
        }
        if (menu.rows == list) return
        menu.rows = list
        if (list.size > menu.most) {
            menu.most = list.size
            place(menu)
            runCatching { menu.window.context.getSystemService(WindowManager::class.java).updateViewLayout(menu.window, menu.params) }
        }
    }

    fun close() {
        val menu = shown ?: return
        shown = null
        runCatching { menu.window.context.getSystemService(WindowManager::class.java).removeView(menu.window) }
        menu.owner.stop()
    }

    /** The window's frame: one size for the most rows it has had ([HangUpMenu]), by the bar and Hang up. */
    private fun place(menu: Shown) {
        val context = menu.button.context
        val density = context.resources.displayMetrics.density
        val screen = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        val shadow = (HANG_SHADOW.value * density).toInt()
        val gap = (8 * density).toInt()
        val w = (HANG_MENU_WIDTH.value * density).toInt() + 2 * shadow
        val h = (hangMenuHeight(menu.most).value * density).toInt() + 2 * shadow
        val bar = pill ?: return
        val barAt = IntArray(2).also { bar.getLocationOnScreen(it) }
        val buttonAt = IntArray(2).also { menu.button.getLocationOnScreen(it) }
        // Hang up's middle as the bar is now: its own place, its size not yet grown.
        val cx = buttonAt[0] + menu.button.width * menu.button.scaleX / 2
        val cy = buttonAt[1] + menu.button.height * menu.button.scaleY / 2
        val across = (cx - w / 2).toInt().coerceIn(0, (screen.width() - w).coerceAtLeast(0))
        val level = (cy - h / 2).toInt().coerceIn(0, (screen.height() - h).coerceAtLeast(0))
        val (x, y) = when (dock.edge) {
            DockEdge.BOTTOM -> across to barAt[1] - gap - h + shadow
            DockEdge.TOP -> across to barAt[1] + bar.height + gap - shadow
            DockEdge.LEFT -> barAt[0] + bar.width + gap - shadow to level
            DockEdge.RIGHT -> barAt[0] - gap - w + shadow to level
        }
        menu.params.x = x
        menu.params.y = y
        menu.params.width = w
        menu.params.height = h
    }
}
