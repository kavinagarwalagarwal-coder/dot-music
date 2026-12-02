package com.dotmusic.app

import android.os.Build
import android.view.WindowInsets

/**
 * How much of the window the system bars and the display cutout take, read the way the running
 * Android version reports it. The window is edge to edge, so the page starts under the status bar
 * unless its height is taken from the bars themselves — and on newer versions the old inset fields
 * read as zero, which is what put headers under the clock.
 */
object ScreenEdges {
    /** Space the top needs: the status bar or the cutout, whichever is larger. */
    fun top(insets: WindowInsets): Int {
        if (Build.VERSION.SDK_INT >= 30) {
            return insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            ).top
        }
        @Suppress("DEPRECATION")
        val bar = insets.systemWindowInsetTop
        @Suppress("DEPRECATION")
        val cutout = if (Build.VERSION.SDK_INT >= 28) insets.displayCutout?.safeInsetTop ?: 0 else 0
        return maxOf(bar, cutout)
    }

    /** Space the bottom needs: the navigation bar or the gesture handle. */
    fun bottom(insets: WindowInsets): Int {
        if (Build.VERSION.SDK_INT >= 30) {
            return insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            ).bottom
        }
        @Suppress("DEPRECATION")
        return insets.systemWindowInsetBottom
    }
}
