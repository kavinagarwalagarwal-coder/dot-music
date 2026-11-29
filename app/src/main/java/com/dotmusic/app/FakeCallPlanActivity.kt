package com.dotmusic.app

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Dialling *#number#* opens this: pick the minute the practice call should ring, say what you want
 * to be reminded of, and the call arrives at that time from that number.
 */
class FakeCallPlanActivity : Activity() {
    private lateinit var aura: AuraBackdrop
    private lateinit var timeValue: TextView
    private var hour = -1
    private var minute = -1

    private fun dp(v: Float) = Glass.px(this, v)

    private val caller: String
        get() = intent?.getStringExtra(EXTRA_CALLER).orEmpty().ifBlank {
            getString(R.string.fake_default_caller)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Glass.BG
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        val soon = Calendar.getInstance().apply { add(Calendar.MINUTE, 5) }
        hour = soon.get(Calendar.HOUR_OF_DAY)
        minute = soon.get(Calendar.MINUTE)
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        Glass.tapListener = { view -> if (::aura.isInitialized) aura.matrix.rippleFrom(view) }
    }

    override fun onPause() {
        super.onPause()
        Glass.tapListener = null
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (::aura.isInitialized) aura.matrix.track(ev)
        return super.dispatchTouchEvent(ev)
    }

    private fun buildUi(): View {
        val root = FrameLayout(this)
        aura = AuraBackdrop(this)
        root.addView(aura, FrameLayout.LayoutParams(-1, -1))
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            val cutout = if (Build.VERSION.SDK_INT >= 28) insets.displayCutout?.safeInsetTop ?: 0 else 0
            @Suppress("DEPRECATION")
            val top = maxOf(insets.systemWindowInsetTop, cutout)
            @Suppress("DEPRECATION")
            val bottom = insets.systemWindowInsetBottom
            column.setPadding(dp(18f), top + dp(10f), dp(18f), bottom + dp(18f))
            insets
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Glass.text(this, "DOT", 9f, Glass.RED, dot = true, spacing = 0.22f).apply {
            setPadding(dp(2f), 0, 0, dp(4f))
        })
        titles.addView(Glass.display(this, getString(R.string.practice_title), 30f))
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "✕"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Glass.MUTED)
            background = Glass.panel(this@FakeCallPlanActivity, 999f)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.close)
            Motion.press(this, 0.94f)
            setOnClickListener { Glass.tap(this); finish() }
        }, LinearLayout.LayoutParams(dp(42f), dp(42f)).apply { bottomMargin = dp(4f) })
        column.addView(header, LinearLayout.LayoutParams(-1, -2))

        column.addView(Glass.text(this, getString(R.string.practice_code_note), 12.5f, Glass.MUTED).apply {
            setPadding(dp(4f), dp(10f), dp(4f), 0)
            setLineSpacing(dp(3f).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, -2))

        val card = Glass.group(this, 20f)
        card.addView(plainRow(getString(R.string.practice_who), caller))
        card.addView(Glass.divider(this, dp(14f)))
        card.addView(tappableRow(getString(R.string.practice_when), clock(), { pickTime() }, { timeValue = it }))
        column.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16f) })

        column.addView(Glass.text(this, getString(R.string.practice_reminder_note), 12f, Glass.DIM).apply {
            setPadding(dp(4f), dp(12f), dp(4f), 0)
            setLineSpacing(dp(3f).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, -2))

        column.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))

        column.addView(TextView(this).apply {
            text = getString(R.string.practice_continue)
            typeface = Glass.medium(this@FakeCallPlanActivity)
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Glass.ON_RED)
            background = Glass.fill(this@FakeCallPlanActivity, Glass.RED, 26f)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.practice_continue)
            Motion.press(this, 0.98f)
            setOnClickListener { Glass.tap(this); askReminder() }
        }, LinearLayout.LayoutParams(-1, dp(56f)))

        Motion.enter(header, 0, 10f)
        Motion.enter(card, 60, 12f)
        return root
    }

    private fun plainRow(title: String, value: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            minimumHeight = dp(58f)
        }
        row.addView(Glass.text(this, title, 15f, Glass.INK), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Glass.text(this, value, 15f, Glass.MUTED).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(10f), 0, 0, 0)
        }, LinearLayout.LayoutParams(-2, -2))
        return row
    }

    private fun tappableRow(
        title: String,
        value: String,
        onClick: () -> Unit,
        keep: (TextView) -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Glass.row(this@FakeCallPlanActivity)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            minimumHeight = dp(58f)
            isClickable = true
            isFocusable = true
            setOnClickListener { Glass.tap(this); onClick() }
        }
        row.addView(Glass.text(this, title, 15f, Glass.INK), LinearLayout.LayoutParams(0, -2, 1f))
        val shown = Glass.text(this, value, 15f, Glass.INK)
        keep(shown)
        row.addView(shown)
        row.addView(Glass.text(this, "\u203A", 20f, Glass.DIM).apply {
            setPadding(dp(10f), 0, 0, 0)
        })
        return row
    }

    private fun clock() = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)

    private fun pickTime() {
        TimePickerDialog(this, { _, h, m ->
            hour = h
            minute = m
            timeValue.text = clock()
        }, hour, minute, true).show()
    }

    /** The second question: whether anything should be read back out loud. */
    private fun askReminder() {
        val field = EditText(this).apply {
            hint = getString(R.string.practice_reminder_hint)
            textSize = 17f
            setTextColor(Glass.INK)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine(false)
            minLines = 2
            motionEventSplittingEnabled = false
            background = Glass.panel(this@FakeCallPlanActivity, 14f)
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(6f), dp(18f), 0)
        }
        box.addView(field, LinearLayout.LayoutParams(-1, -2))
        AlertDialog.Builder(this)
            .setTitle(R.string.practice_reminder_title)
            .setView(box)
            .setPositiveButton(R.string.practice_set) { _, _ -> schedule(field.text.toString().trim()) }
            .setNegativeButton(R.string.practice_no_reminder) { _, _ -> schedule("") }
            .show()
    }

    private fun schedule(reminder: String) {
        val at = atNext(hour, minute)
        FakeAlarm.schedule(this, caller, reminder, at)
        val stamp = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at))
        Toast.makeText(this, getString(R.string.practice_scheduled, stamp), Toast.LENGTH_LONG).show()
        finish()
    }

    /** Today at the chosen minute if that is still ahead, otherwise the same time tomorrow. */
    private fun atNext(hour: Int, minute: Int): Long {
        val at = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (at.timeInMillis <= System.currentTimeMillis() + 5_000L) {
            at.add(Calendar.DAY_OF_YEAR, 1)
        }
        return at.timeInMillis
    }

    companion object {
        const val EXTRA_CALLER = "com.dotmusic.app.PLAN_CALLER"

        fun intent(context: android.content.Context, caller: String) =
            Intent(context, FakeCallPlanActivity::class.java).putExtra(EXTRA_CALLER, caller)
    }
}
