package com.dotmusic.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Dialling *#number#* opens this: pick the minute the practice call should ring, say what you want
 * to be reminded of, and the call arrives at that time from that number.
 *
 * Both answers live on this screen instead of behind dialogs: the time is picked from an inline
 * strip of hours and minutes (or a shortcut for the next few minutes), and the reminder is a switch
 * that is off until you turn it on, with its text field sitting right under it.
 */
class FakeCallPlanActivity : Activity() {
    private lateinit var aura: AuraBackdrop
    private lateinit var scroll: ScrollView
    private lateinit var timeValue: TextView
    private lateinit var whoValue: TextView
    private lateinit var greetingValue: TextView
    private lateinit var bigTime: TextView
    private lateinit var timeCard: LinearLayout
    private lateinit var reminderState: TextView
    private lateinit var reminderField: EditText
    private lateinit var reminderFieldRow: LinearLayout
    private val hourPicks = ArrayList<Pair<TextView, Int>>()
    private val minutePicks = ArrayList<Pair<TextView, Int>>()
    private var reminderOn = false
    private var hour = -1
    private var minute = -1
    private var who: String? = null
    private var delaySeconds = 0
    private val handler = Handler(Looper.getMainLooper())

    private fun dp(v: Float) = Glass.px(this, v)

    private val caller: String
        get() = (who ?: intent?.getStringExtra(EXTRA_CALLER).orEmpty()).ifBlank {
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
        delaySeconds = intent?.getIntExtra(EXTRA_DELAY, 0) ?: 0
        setContentView(buildUi())
        // A code with seconds in it rings on that countdown instead of a clock time.
        if (delaySeconds > 0) timeValue.text = getString(R.string.practice_in_seconds, delaySeconds)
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
            column.setPadding(
                dp(18f),
                ScreenEdges.top(insets) + dp(10f),
                dp(18f),
                ScreenEdges.bottom(insets) + dp(16f)
            )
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
        titles.addView(Glass.display(this, getString(R.string.practice_title), 32f))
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
        }, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { bottomMargin = dp(4f) })
        column.addView(header, LinearLayout.LayoutParams(-1, -2))

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(body, FrameLayout.LayoutParams(-1, -2))
        }
        column.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        body.addView(Glass.text(this, getString(R.string.practice_code_note), 12.5f, Glass.MUTED).apply {
            setPadding(dp(4f), dp(10f), dp(4f), 0)
            setLineSpacing(dp(3f).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, -2))

        val card = Glass.group(this, 20f)
        card.addView(tappableRow(getString(R.string.practice_who), whoLabel(), { openWho() }) { whoValue = it })
        card.addView(Glass.divider(this, dp(14f)))
        card.addView(tappableRow(getString(R.string.practice_when), clock(), { openTime() }) { timeValue = it })
        card.addView(Glass.divider(this, dp(14f)))
        card.addView(tappableRow(getString(R.string.practice_greeting), greetingLabel(), { recordGreeting() }) { greetingValue = it })
        card.addView(Glass.divider(this, dp(14f)))
        card.addView(reminderRow())
        reminderFieldRow = buildFieldRow()
        card.addView(reminderFieldRow)
        body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16f) })

        timeCard = buildTimeCard().apply { visibility = View.GONE }
        body.addView(timeCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f) })

        body.addView(Glass.text(this, getString(R.string.practice_reminder_note), 12f, Glass.DIM).apply {
            setPadding(dp(4f), dp(12f), dp(4f), 0)
            setLineSpacing(dp(3f).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, -2))

        column.addView(TextView(this).apply {
            text = getString(R.string.practice_start)
            typeface = Glass.medium(this@FakeCallPlanActivity)
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Glass.ON_RED)
            background = Glass.fill(this@FakeCallPlanActivity, Glass.RED, 26f)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.practice_start)
            Motion.press(this, 0.98f)
            setOnClickListener { Glass.tap(this); schedule() }
        }, LinearLayout.LayoutParams(-1, dp(56f)).apply { topMargin = dp(12f) })

        Motion.enter(header, 0, 10f)
        Motion.enter(card, 60, 12f)
        paintPicks()
        return root
    }

    // ---------------------------------------------------------------- the two rows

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

    /** The reminder is a switch in a row, not a question in a dialog: off unless asked for. */
    private fun reminderRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Glass.row(this@FakeCallPlanActivity)
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
            minimumHeight = dp(58f)
            isClickable = true
            isFocusable = true
            setOnClickListener { Glass.tap(this); setReminder(!reminderOn) }
        }
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stack.addView(Glass.text(this, getString(R.string.practice_reminder_title), 15f, Glass.INK))
        stack.addView(Glass.text(this, getString(R.string.practice_reminder_repeat_note), 12f, Glass.MUTED).apply {
            setPadding(0, dp(2f), 0, 0)
        })
        row.addView(stack, LinearLayout.LayoutParams(0, -2, 1f))
        reminderState = Glass.text(this, getString(R.string.practice_reminder_off), 13f, Glass.DIM).apply {
            gravity = Gravity.CENTER
            background = Glass.chip(this@FakeCallPlanActivity, Color.WHITE, 11f)
            setPadding(dp(12f), dp(5f), dp(12f), dp(5f))
        }
        row.addView(reminderState)
        return row
    }

    private fun buildFieldRow(): LinearLayout {
        val holder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), 0, dp(16f), dp(14f))
            visibility = View.GONE
        }
        reminderField = EditText(this).apply {
            hint = getString(R.string.practice_reminder_hint)
            textSize = 15f
            setTextColor(Glass.INK)
            setHintTextColor(Glass.DIM)
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            gravity = Gravity.TOP or Gravity.START
            minLines = 2
            maxLines = 4
            background = Glass.sheet(this@FakeCallPlanActivity, 14f)
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            setLineSpacing(dp(2f).toFloat(), 1f)
        }
        holder.addView(reminderField, LinearLayout.LayoutParams(-1, -2))
        return holder
    }

    private fun setReminder(on: Boolean) {
        reminderOn = on
        reminderState.text = getString(if (on) R.string.practice_reminder_on else R.string.practice_reminder_off)
        reminderState.setTextColor(if (on) Glass.INK else Glass.DIM)
        if (on) {
            if (reminderFieldRow.visibility != View.VISIBLE) {
                reminderFieldRow.visibility = View.VISIBLE
                Motion.enter(reminderFieldRow, 0, 8f)
                scroll.post { scroll.smoothScrollTo(0, scroll.height) }
            }
        } else {
            reminderFieldRow.visibility = View.GONE
            val keys = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            keys?.hideSoftInputFromWindow(reminderField.windowToken, 0)
            reminderField.clearFocus()
        }
    }

    // ---------------------------------------------------------------- who is calling

    private fun whoLabel(): String {
        val handle = caller
        if (handle.filter { it.isDigit() }.length < 3) return handle
        return runCatching { Contacts.nameFor(this, handle) }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: handle
    }

    /** A name can be typed instead of a number, and the phone is asked for the number behind it. */
    private fun openWho() {
        val field = EditText(this).apply {
            hint = getString(R.string.practice_who_hint)
            setText(caller)
            setSingleLine()
            textSize = 16f
            setTextColor(Glass.INK)
            setHintTextColor(Glass.DIM)
            background = Glass.sheet(this@FakeCallPlanActivity, 14f)
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(20f), dp(20f), dp(8f))
        }
        card.addView(Glass.display(this, getString(R.string.practice_who), 22f).apply {
            setPadding(0, 0, 0, dp(8f))
        })
        card.addView(Glass.text(this, getString(R.string.practice_who_note), 13f, Glass.MUTED).apply {
            setPadding(0, 0, 0, dp(14f))
            setLineSpacing(dp(3f).toFloat(), 1f)
        })
        card.addView(field, LinearLayout.LayoutParams(-1, -2))
        val dialog = AlertDialog.Builder(this).setView(card).create()
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(14f), 0, 0)
        }
        val cancel = Glass.label(this, getString(android.R.string.cancel), Glass.MUTED).apply {
            isClickable = true
            isFocusable = true
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            setOnClickListener { Glass.tap(this); dialog.dismiss() }
        }
        actions.addView(cancel)
        val save = TextView(this).apply {
            text = getString(R.string.save)
            typeface = Glass.medium(this@FakeCallPlanActivity)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Glass.ON_RED)
            background = Glass.fill(this@FakeCallPlanActivity, Glass.RED, 18f)
            setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                Glass.tap(this)
                resolveWho(field.text.toString())
                dialog.dismiss()
            }
        }
        actions.addView(save)
        card.addView(actions)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(Glass.card(this@FakeCallPlanActivity, 26f))
            setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), -2)
            setDimAmount(0.72f)
        }
    }

    private fun resolveWho(raw: String) {
        val typed = raw.trim().ifEmpty { getString(R.string.fake_default_caller) }
        if (typed.filter { it.isDigit() }.length >= 3) {
            who = typed
            whoValue.text = whoLabel()
            return
        }
        Thread {
            val people = runCatching { Contacts.load(this) }.getOrDefault(emptyList())
            val match = people.firstOrNull { it.name.equals(typed, true) }
                ?: people.firstOrNull { it.name.contains(typed, true) }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                who = match?.number ?: typed
                whoValue.text = whoLabel()
            }
        }.start()
    }

    private fun greetingLabel(): String =
        if (Store.hasGreeting(this)) getString(R.string.practice_greeting_set) else getString(R.string.practice_greeting_none)

    /** Records a 5-second clip that plays when the practice call is answered. */
    private fun recordGreeting() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_RECORD_GREETING)
            return
        }
        showGreetingRecorder()
    }

    private fun showGreetingRecorder() {
        val file = Store.greetingFile(this)
        var recorder: MediaRecorder? = null
        var recording = false
        var countdown = 5

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(20f), dp(20f), dp(8f))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        card.addView(Glass.display(this, getString(R.string.record_greeting), 20f).apply {
            setPadding(0, 0, 0, dp(8f))
        })
        card.addView(Glass.text(this, getString(R.string.practice_greeting_note), 13f, Glass.MUTED).apply {
            setPadding(0, 0, 0, dp(16f))
            setLineSpacing(dp(3f).toFloat(), 1f)
        })
        val status = Glass.text(this, if (Store.hasGreeting(this)) getString(R.string.practice_greeting_set) else getString(R.string.practice_greeting_none), 15f, Glass.INK).apply {
            setPadding(0, 0, 0, dp(16f))
        }
        card.addView(status)
        val recordBtn = TextView(this).apply {
            text = getString(R.string.greeting_record)
            typeface = Glass.medium(this@FakeCallPlanActivity)
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Glass.ON_RED)
            background = Glass.fill(this@FakeCallPlanActivity, Glass.RED, 22f)
            setPadding(dp(22f), dp(12f), dp(22f), dp(12f))
            isClickable = true
            isFocusable = true
        }
        card.addView(recordBtn, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(8f) })
        val playBtn = TextView(this).apply {
            text = getString(R.string.greeting_play)
            typeface = Glass.medium(this@FakeCallPlanActivity)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Glass.INK)
            background = Glass.panel(this@FakeCallPlanActivity, 18f)
            setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
            isClickable = true
            isFocusable = true
            visibility = if (Store.hasGreeting(this@FakeCallPlanActivity)) View.VISIBLE else View.GONE
        }
        card.addView(playBtn, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(8f) })
        val cancel = Glass.label(this, getString(android.R.string.cancel), Glass.MUTED).apply {
            isClickable = true
            isFocusable = true
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        }
        card.addView(cancel)

        val dialog = AlertDialog.Builder(this).setView(card).create()
        cancel.setOnClickListener { Glass.tap(cancel); dialog.dismiss() }

        fun stopRecording() {
            if (!recording) return
            recording = false
            handler.removeCallbacksAndMessages(null)
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            recorder = null
            recordBtn.text = getString(R.string.greeting_record)
            recordBtn.isClickable = true
            status.text = if (Store.hasGreeting(this@FakeCallPlanActivity)) getString(R.string.practice_greeting_set) else getString(R.string.practice_greeting_none)
            playBtn.visibility = if (Store.hasGreeting(this@FakeCallPlanActivity)) View.VISIBLE else View.GONE
            greetingValue.text = greetingLabel()
        }

        recordBtn.setOnClickListener {
            if (recording) return@setOnClickListener
            Glass.tap(recordBtn)
            file.delete()
            val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this@FakeCallPlanActivity) else MediaRecorder()
            val ok = runCatching {
                r.setAudioSource(MediaRecorder.AudioSource.MIC)
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                r.setOutputFile(file.absolutePath)
                r.prepare()
                r.start()
            }.isSuccess
            if (!ok) {
                runCatching { r.release() }
                Toast.makeText(this@FakeCallPlanActivity, R.string.greeting_failed, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            recorder = r
            recording = true
            countdown = 5
            recordBtn.isClickable = false
            status.text = getString(R.string.recording_greeting, countdown)
            val tick = object : Runnable {
                override fun run() {
                    countdown--
                    if (countdown <= 0) {
                        stopRecording()
                        Toast.makeText(this@FakeCallPlanActivity, R.string.greeting_saved, Toast.LENGTH_SHORT).show()
                    } else {
                        status.text = getString(R.string.recording_greeting, countdown)
                        handler.postDelayed(this, 1000L)
                    }
                }
            }
            handler.postDelayed(tick, 1000L)
        }

        playBtn.setOnClickListener {
            Glass.tap(playBtn)
            if (!Store.hasGreeting(this@FakeCallPlanActivity)) return@setOnClickListener
            val p = MediaPlayer()
            runCatching {
                p.setDataSource(file.absolutePath)
                p.setOnCompletionListener { runCatching { p.release() } }
                p.prepare()
                p.start()
            }.onFailure { runCatching { p.release() } }
        }

        dialog.setOnDismissListener { stopRecording() }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(Glass.card(this@FakeCallPlanActivity, 26f))
            setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), -2)
            setDimAmount(0.72f)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD_GREETING && grantResults.isNotEmpty() &&
            grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            showGreetingRecorder()
        }
    }

    // ---------------------------------------------------------------- the time picker

    private fun buildTimeCard(): LinearLayout {
        val card = Glass.group(this, 22f)
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), 0)
        }
        head.addView(Glass.text(this, getString(R.string.practice_pick_title), 12.5f, Glass.MUTED))
        bigTime = Glass.text(this, clock(), 32f, Glass.INK).apply {
            typeface = Glass.light(this@FakeCallPlanActivity)
            letterSpacing = 0.02f
            setPadding(0, dp(2f), 0, 0)
        }
        head.addView(bigTime)

        val quick = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10f), 0, dp(12f))
        }
        quick.addView(quickChip(getString(R.string.practice_in_5), 5), quickSlot())
        quick.addView(quickChip(getString(R.string.practice_in_15), 15), quickSlot())
        quick.addView(quickChip(getString(R.string.practice_in_30), 30), quickSlot())
        quick.addView(quickChip(getString(R.string.practice_in_60), 60), quickSlot())
        head.addView(quick)
        card.addView(head)

        card.addView(Glass.divider(this, dp(16f)))
        card.addView(stripLabel(getString(R.string.practice_pick_hour)))
        card.addView(strip(hourPicks, 0, 23, 1) { pickHour(it) })
        card.addView(stripLabel(getString(R.string.practice_pick_minute)))
        card.addView(strip(minutePicks, 0, 55, 5) { pickMinute(it) })
        return card
    }

    private fun stripLabel(title: String): View = Glass.text(this, title, 11f, Glass.DIM).apply {
        setPadding(dp(16f), dp(10f), dp(16f), dp(6f))
    }

    private fun stripSlot() = LinearLayout.LayoutParams(dp(46f), dp(40f)).apply {
        rightMargin = dp(6f)
    }

    private fun quickSlot() = LinearLayout.LayoutParams(-2, dp(34f)).apply {
        rightMargin = dp(6f)
    }

    private fun quickChip(label: String, minutesAhead: Int): TextView = TextView(this).apply {
        text = label
        textSize = 12.5f
        typeface = Glass.medium(this@FakeCallPlanActivity)
        gravity = Gravity.CENTER
        setTextColor(Glass.INK)
        background = Glass.chip(this@FakeCallPlanActivity, Color.WHITE, 10f)
        setPadding(dp(12f), 0, dp(12f), 0)
        isClickable = true
        isFocusable = true
        contentDescription = label
        Motion.press(this, 0.94f)
        setOnClickListener { Glass.tap(this); soonBy(minutesAhead) }
    }

    /** One scrolling row of numbers; [each] is called with the number that was tapped. */
    private fun strip(
        picks: ArrayList<Pair<TextView, Int>>,
        from: Int,
        to: Int,
        step: Int,
        each: (Int) -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14f), 0, dp(14f), dp(6f))
        }
        var value = from
        while (value <= to) {
            val v = value
            val chip = TextView(this).apply {
                text = String.format(Locale.getDefault(), "%02d", v)
                textSize = 15f
                typeface = Glass.medium(this@FakeCallPlanActivity)
                gravity = Gravity.CENTER
                setTextColor(Glass.INK)
                background = Glass.chip(this@FakeCallPlanActivity, Color.WHITE, 12f)
                isClickable = true
                isFocusable = true
                contentDescription = text
                Motion.press(this, 0.94f)
                setOnClickListener { Glass.tap(this); each(v) }
            }
            picks += chip to v
            row.addView(chip, stripSlot())
            value += step
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(row, LinearLayout.LayoutParams(-2, -2))
        }
    }

    /** One switch lights up the number you picked and leaves the rest quiet. */
    private fun paintPicks() {
        hourPicks.forEach { (chip, value) -> paintPick(chip, value == hour) }
        minutePicks.forEach { (chip, value) -> paintPick(chip, value == minute) }
    }

    private fun paintPick(chip: TextView, on: Boolean) {
        chip.background = if (on) Glass.fill(this, Color.WHITE, 12f)
        else Glass.chip(this, Color.WHITE, 12f)
        chip.setTextColor(if (on) Glass.BG else Glass.INK)
    }

    private fun pickHour(value: Int) {
        hour = value
        paintPicks()
        syncTime()
    }

    private fun pickMinute(value: Int) {
        minute = value
        paintPicks()
        syncTime()
    }

    /** The next few minutes, for the times nobody wants to dial in by hand. */
    private fun soonBy(minutesAhead: Int) {
        val at = Calendar.getInstance().apply { add(Calendar.MINUTE, minutesAhead) }
        hour = at.get(Calendar.HOUR_OF_DAY)
        minute = at.get(Calendar.MINUTE)
        paintPicks()
        syncTime()
    }

    private fun syncTime() {
        // A clock time was picked, so the seconds code no longer applies.
        delaySeconds = 0
        val now = clock()
        timeValue.text = now
        bigTime.text = now
    }

    private fun openTime() {
        val opening = timeCard.visibility != View.VISIBLE
        if (opening) {
            timeCard.visibility = View.VISIBLE
            Motion.enter(timeCard, 0, 10f)
            timeCard.post { scroll.smoothScrollTo(0, timeCard.bottom) }
        } else {
            timeCard.visibility = View.GONE
        }
    }

    private fun clock() = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)

    // ---------------------------------------------------------------- scheduling

    private fun schedule() {
        val reminder = if (reminderOn) reminderField.text.toString().trim() else ""
        val at = if (delaySeconds > 0) {
            System.currentTimeMillis() + delaySeconds * 1000L + 1_000L
        } else {
            atNext(hour, minute)
        }
        FakeAlarm.schedule(this, caller, reminder, at)
        val stamp = if (delaySeconds > 0) getString(R.string.practice_in_seconds, delaySeconds)
        else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at))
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
        const val EXTRA_DELAY = "com.dotmusic.app.PLAN_DELAY"
        const val REQ_RECORD_GREETING = 71

        /**
         * [delaySeconds] turns the plan into a countdown, for the code that carries seconds.
         */
        fun intent(context: android.content.Context, caller: String, delaySeconds: Int = 0) =
            Intent(context, FakeCallPlanActivity::class.java).apply {
                putExtra(EXTRA_CALLER, caller)
                putExtra(EXTRA_DELAY, delaySeconds)
            }
    }
}
