package com.dotmusic.app

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/**
 * A message from the app itself: one glass pill near the foot of the screen, above the dock,
 * rising into place and leaving after a moment. Android's grey toast is never used for the things
 * the app confirms, so "Number copied" or "Recording saved" read as part of Dot.
 */
object DotToast {
    private const val TAG = "dot-toast"
    private const val SHOW_MS = 2200L

    fun show(activity: Activity, message: CharSequence) {
        if (message.isEmpty()) return
        val host = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        // One at a time: a second message replaces the first instead of stacking pills.
        host.findViewWithTag<View>(TAG)?.let { host.removeView(it) }
        val pill = Glass.text(activity, message, 13f, Glass.INK, medium = true).apply {
            tag = TAG
            gravity = Gravity.CENTER
            background = Glass.panel(activity, 999f)
            setPadding(Glass.px(activity, 18f), Glass.px(activity, 10f), Glass.px(activity, 18f), Glass.px(activity, 10f))
            elevation = Glass.dp(activity, 6f)
        }
        host.addView(
            pill,
            FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = Glass.px(activity, 96f)
            }
        )
        pill.alpha = 0f
        pill.translationY = Glass.dp(activity, 10f)
        pill.animate().alpha(1f).translationY(0f).setDuration(200).start()
        pill.postDelayed({
            val parent = pill.parent as? ViewGroup ?: return@postDelayed
            pill.animate().alpha(0f).translationY(Glass.dp(activity, 6f)).setDuration(220)
                .withEndAction { parent.removeView(pill) }.start()
        }, SHOW_MS)
    }
}
