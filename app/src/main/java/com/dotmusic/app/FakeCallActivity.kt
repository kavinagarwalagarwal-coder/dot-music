package com.dotmusic.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaPlayer
import android.media.Ringtone
import android.net.Uri
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/**
 * A call that never happened: the ring, the dot record, the beat, the answer button and a timer, all
 * with nobody on the other end. Useful for getting out of a conversation, and a way to see the call
 * screen without waiting for the phone to ring.
 */
class FakeCallActivity : Activity() {
    private lateinit var aura: AuraBackdrop
    private lateinit var record: DotRecord
    private lateinit var status: TextView
    private lateinit var ringingRow: LinearLayout
    private lateinit var activeRow: LinearLayout
    private lateinit var declinePill: TextView
    private lateinit var answerPill: TextView
    private lateinit var reminderNote: TextView

    private var summaryShown = false
    private var tts: TextToSpeech? = null
    private var greetingPlayer: MediaPlayer? = null
    private var ttsReady = false
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var beat: RingBeat? = null
    private var ringing = false
    private var waiting = false
    private var waitLeft = 0
    private var answered = false
    private var startedAt = 0L
    private var bottomInset = 0
    private var lookedUp = ""
    private var callName: String? = null
    private var callArt: Bitmap? = null

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (!answered) return
            val seconds = (System.currentTimeMillis() - startedAt) / 1000L
            status.text = clock(seconds)
            handler.postDelayed(this, 1000L)
        }
    }

    /** The chosen delay runs on this screen, so the wait is visible and cancellable from anywhere. */
    private val wait = object : Runnable {
        override fun run() {
            waitLeft--
            if (waitLeft <= 0) beginRinging() else showWait()
        }
    }

    private fun dp(v: Float) = Glass.px(this, v)

    private val caller: String get() = intent?.getStringExtra(EXTRA_NAME).orEmpty()
        .ifBlank { getString(R.string.fake_default_caller) }

    /** What to read back, over and over, once the call is answered. */
    private val reminder: String get() = intent?.getStringExtra(EXTRA_REMINDER).orEmpty().trim()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        setContentView(buildUi())
        FakeAlarm.dismiss(this)
        lookUp(caller)
        waitLeft = ((intent?.getLongExtra(EXTRA_DELAY, 0L) ?: 0L) / 1000L).toInt().coerceAtLeast(0)
        if (waitLeft > 0) startWaiting() else startRinging()
    }

    // ---------------------------------------------------------------- layout

    private fun buildUi(): View {
        val root = FrameLayout(this)
        aura = AuraBackdrop(this)
        root.addView(aura, FrameLayout.LayoutParams(-1, -1))

        record = DotRecord(this).apply {
            topReserve = dp(84f).toFloat()
            bottomReserve = dp(250f).toFloat()
            accent = Glass.RED
            mono = Store.whiteDots(this@FakeCallActivity)
            subtitle = getString(R.string.incoming).uppercase()
        }
        record.setTitle(caller)
        root.addView(record, FrameLayout.LayoutParams(-1, -1))

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Same gutter as the real call screen, so the two read as one screen.
            setPadding(dp(18f), 0, dp(18f), 0)
        }
        topBar.addView(
            Glass.text(this, getString(R.string.simulated_call).uppercase(), 12f, Glass.MUTED, dot = true, spacing = 0.2f),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        status = Glass.text(this, getString(R.string.incoming).uppercase(), 11f, Glass.INK, dot = true, spacing = 0.1f).apply {
            gravity = Gravity.CENTER
            background = Glass.panel(this@FakeCallActivity, 999f)
            setPadding(dp(14f), 0, dp(14f), 0)
        }
        topBar.addView(status, LinearLayout.LayoutParams(-2, dp(32f)))
        root.addView(topBar, FrameLayout.LayoutParams(-1, dp(52f), Gravity.TOP))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = Glass.panel(this@FakeCallActivity, 32f, strength = 1.3f)
            setPadding(dp(10f), dp(12f), dp(10f), dp(12f))
        }

        ringingRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        declinePill = pill(getString(R.string.decline), Glass.RED, Glass.ON_RED) { finish() }
        ringingRow.addView(declinePill,
            LinearLayout.LayoutParams(0, dp(54f), 1f).apply { setMargins(dp(5f), 0, dp(5f), 0) })
        answerPill = pill(getString(R.string.answer), Color.WHITE, Glass.BG, filled = true) { answer() }
        ringingRow.addView(answerPill,
            LinearLayout.LayoutParams(0, dp(54f), 1f).apply { setMargins(dp(5f), 0, dp(5f), 0) })
        panel.addView(ringingRow, LinearLayout.LayoutParams(-1, -2))

        activeRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        reminderNote = Glass.text(this, reminder, 14f, Glass.INK).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16f), 0, dp(16f), dp(16f))
            setLineSpacing(dp(3f).toFloat(), 1f)
            visibility = if (reminder.isEmpty()) View.GONE else View.VISIBLE
        }
        activeRow.addView(reminderNote, LinearLayout.LayoutParams(-1, -2))
        val end = TextView(this).apply {
            text = getString(R.string.end_call).uppercase()
            typeface = Glass.doto(this@FakeCallActivity)
            textSize = 13f
            letterSpacing = 0.16f
            gravity = Gravity.CENTER
            setTextColor(Glass.ON_RED)
            background = Glass.fill(this@FakeCallActivity, Glass.RED, 26f)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.end_call)
            setOnClickListener { Glass.tap(this); endPractice() }
        }
        activeRow.addView(end, LinearLayout.LayoutParams(-1, dp(50f)))
        activeRow.addView(
            Glass.text(this, getString(R.string.fake_note), 11f, Glass.DIM).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(10f), 0, 0)
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        panel.addView(activeRow, LinearLayout.LayoutParams(-1, -2))

        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        root.setOnApplyWindowInsetsListener { _, insets ->
            bottomInset = ScreenEdges.bottom(insets)
            (topBar.layoutParams as FrameLayout.LayoutParams).topMargin = ScreenEdges.top(insets)
            panel.layoutParams = (panel.layoutParams as FrameLayout.LayoutParams).apply {
                setMargins(dp(12f), 0, dp(12f), bottomInset + dp(12f))
            }
            panel.requestLayout()
            insets
        }

        panel.translationY = dp(72f).toFloat()
        panel.alpha = 0f
        panel.animate().translationY(0f).alpha(1f)
            .setDuration(420).setInterpolator(Motion.spring).start()
        return root
    }

    private fun pill(label: String, fill: Int, ink: Int, filled: Boolean = false, action: () -> Unit) =
        TextView(this).apply {
            text = label.uppercase()
            typeface = Glass.doto(this@FakeCallActivity)
            textSize = 12f
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            setTextColor(ink)
            background = if (filled) Glass.fill(this@FakeCallActivity, fill, 26f)
            else Glass.fill(this@FakeCallActivity, Glass.withAlpha(fill, 200), 26f)
            isClickable = true
            isFocusable = true
            contentDescription = label
            Motion.press(this, 0.95f)
            setOnClickListener { Glass.tap(this); action() }
        }

    // ---------------------------------------------------------------- the pretend call

    /** Waiting out the chosen delay: the caller is on screen, the ring has not started yet. */
    private fun startWaiting() {
        if (waiting || ringing || answered) return
        waiting = true
        declinePill.text = getString(R.string.fake_cancel).uppercase()
        declinePill.contentDescription = getString(R.string.fake_cancel)
        answerPill.visibility = View.GONE
        record.subtitle = getString(R.string.fake_waiting).uppercase()
        showWait()
    }

    private fun showWait() {
        status.text = getString(R.string.fake_counting_short, waitLeft).uppercase()
        handler.removeCallbacks(wait)
        handler.postDelayed(wait, 1000L)
    }

    private fun beginRinging() {
        handler.removeCallbacks(wait)
        waiting = false
        if (answered) return
        declinePill.text = getString(R.string.decline).uppercase()
        declinePill.contentDescription = getString(R.string.decline)
        answerPill.visibility = View.VISIBLE
        record.subtitle = getString(R.string.incoming).uppercase()
        status.text = getString(R.string.incoming).uppercase()
        startRinging()
    }

    private fun startRinging() {
        if (ringing || answered) return
        ringing = true
        beat = RingBeat(aura.matrix).also { it.start(this) }
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val sound = RingtoneManager.getRingtone(this, uri)
            if (sound != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) sound.isLooping = true
                sound.play()
                ringtone = sound
            }
        }
        if (Store.vibrationEnabled(this)) {
            vibrator = getSystemService(Vibrator::class.java)
            runCatching {
                vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 700L, 900L), 0))
            }
        }
        record.playing = true
    }

    /** Stops the sound, the buzz and the ticking, whether the call was ended, declined or left. */
    private fun stopRinging() {
        ringtone?.let { sound -> runCatching { if (sound.isPlaying) sound.stop() } }
        ringtone = null
        vibrator?.let { buzz -> runCatching { buzz.cancel() } }
        vibrator = null
        beat?.stop()
        beat = null
        ringing = false
        handler.removeCallbacks(tick)
    }

    private fun answer() {
        if (answered) return
        answered = true
        startedAt = System.currentTimeMillis()
        stopRinging()
        // Answering takes the ringing notification away with it.
        FakeAlarm.dismiss(this)
        ringingRow.visibility = View.GONE
        activeRow.visibility = View.VISIBLE
        status.text = clock(0L)
        record.subtitle = getString(R.string.in_call).uppercase()
        Motion.rise(activeRow, dp(16f).toFloat(), 260)
        handler.post(tick)
        playGreeting { if (answered && !isFinishing) beginSpeaking() }
    }

    /** Plays the recorded greeting once, if there is one, then hands over to the reminder. */
    private fun playGreeting(done: () -> Unit) {
        if (!Store.hasGreeting(this)) {
            done()
            return
        }
        val p = MediaPlayer()
        greetingPlayer = p
        runCatching {
            p.setDataSource(Store.greetingFile(this).absolutePath)
            p.setOnCompletionListener {
                runCatching { p.release() }
                greetingPlayer = null
                if (answered && !isFinishing) done()
            }
            p.setOnErrorListener { _, _, _ ->
                runCatching { p.release() }
                greetingPlayer = null
                if (answered && !isFinishing) done()
                true
            }
            p.prepare()
            p.start()
        }.onFailure {
            runCatching { p.release() }
            greetingPlayer = null
            if (answered && !isFinishing) done()
        }
    }

    /** The reminder is spoken as soon as the call is answered, then again after each reading. */
    private fun beginSpeaking() {
        if (reminder.isEmpty()) return
        if (tts == null) {
            tts = TextToSpeech(this) { status ->
                val engine = tts ?: return@TextToSpeech
                if (status != TextToSpeech.SUCCESS) return@TextToSpeech
                ttsReady = true
                runCatching { engine.language = Locale.getDefault() }
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) {
                        if (answered) handler.postDelayed(again, 2_200L)
                    }

                    @Deprecated("Required by the platform interface.")
                    override fun onError(utteranceId: String?) {
                        if (answered) handler.postDelayed(again, 4_000L)
                    }
                })
                if (answered && !isFinishing) speakOnce()
            }
        } else if (ttsReady) {
            speakOnce()
        }
    }

    private fun speakOnce() {
        if (!answered || isFinishing) return
        val words = reminder
        if (words.isEmpty()) return
        handler.removeCallbacks(again)
        runCatching { tts?.speak(words, TextToSpeech.QUEUE_FLUSH, null, "dot-reminder") }
    }

    private val again = object : Runnable {
        override fun run() {
            if (answered) speakOnce()
        }
    }

    private fun stopSpeaking() {
        handler.removeCallbacks(again)
        tts?.let { engine ->
            runCatching { engine.stop() }
            runCatching { engine.shutdown() }
        }
        tts = null
        ttsReady = false
        greetingPlayer?.let { p ->
            runCatching { p.stop() }
            runCatching { p.release() }
        }
        greetingPlayer = null
    }

    /** A saved number rings with the contact's name and photo, the way a real call would. */
    private fun lookUp(handle: String) {
        if (handle.isBlank() || lookedUp == handle) return
        lookedUp = handle
        if (handle.filter { it.isDigit() }.length < 3) return
        val key = Store.key(handle)
        ContactPhotos.load(this, key)?.let { bmp ->
            callArt = bmp
            runOnUiThread { if (!isFinishing) record.setArt(bmp, animate = true) }
        }
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        Thread {
            val person = Contacts.personFor(this, handle)
            val picture = person?.photoUri?.takeIf { it.isNotBlank() }
                ?.let { ContactPhotos.decode(this, Uri.parse(it)) }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (person != null) {
                    callName = person.name
                    record.setTitle(person.name)
                }
                if (callArt == null && picture != null) {
                    callArt = picture
                    record.setArt(picture, animate = true)
                }
            }
        }.start()
    }

    /**
     * Ending an answered practice call asks how it went, because the point of a rehearsal is the
     * next try. A call nobody answered just closes, and so does the second tap.
     */
    private fun endPractice() {
        if (!answered || summaryShown) {
            finish()
            return
        }
        summaryShown = true
        val seconds = ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(0L)
        val key = Store.key(caller)
        val field = EditText(this).apply {
            hint = getString(R.string.summary_hint)
            setText(Store.note(this@FakeCallActivity, key))
            textSize = 14f
            setTextColor(Glass.INK)
            setHintTextColor(Glass.DIM)
            minLines = 2
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            background = Glass.sheet(this@FakeCallActivity, 14f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(20f), dp(20f), dp(8f))
        }
        card.addView(Glass.display(this, getString(R.string.summary_title, clock(seconds)), 22f).apply {
            setPadding(0, 0, 0, dp(14f))
        })
        card.addView(field, LinearLayout.LayoutParams(-1, -2))
        val dialog = AlertDialog.Builder(this).setView(card).create()
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(14f), 0, 0)
        }
        val skip = Glass.label(this, getString(R.string.summary_skip), Glass.MUTED).apply {
            isClickable = true
            isFocusable = true
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            setOnClickListener { Glass.tap(this); dialog.dismiss(); finish() }
        }
        actions.addView(skip)
        val ringAgain = Glass.label(this, getString(R.string.ring_again), Glass.INK).apply {
            isClickable = true
            isFocusable = true
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            setOnClickListener {
                Glass.tap(this)
                dialog.dismiss()
                startActivity(FakeCallActivity.intent(this@FakeCallActivity, caller, 5_000L, reminder))
                finish()
            }
        }
        actions.addView(ringAgain)
        val save = TextView(this).apply {
            text = getString(R.string.save)
            typeface = Glass.medium(this@FakeCallActivity)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Glass.ON_RED)
            background = Glass.fill(this@FakeCallActivity, Glass.RED, 18f)
            setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                Glass.tap(this)
                Store.setNote(this@FakeCallActivity, key, field.text.toString())
                dialog.dismiss()
                finish()
            }
        }
        actions.addView(save)
        card.addView(actions)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(Glass.card(this@FakeCallActivity, 26f))
            setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), -2)
            setDimAmount(0.72f)
        }
    }

    private fun clock(seconds: Long) = String.format("%02d:%02d", seconds / 60, seconds % 60)

    /** Touches move the grid here too. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (::aura.isInitialized) aura.matrix.track(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onStart() {
        super.onStart()
        when {
            answered -> handler.post(tick)
            waiting -> showWait()
            else -> startRinging()
        }
    }

    /** Leaving the app pauses the countdown and silences the ring; coming back resumes them. */
    override fun onStop() {
        handler.removeCallbacks(wait)
        stopRinging()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        Glass.tapListener = { view -> if (::aura.isInitialized) aura.matrix.rippleFrom(view) }
    }

    override fun onPause() {
        super.onPause()
        Glass.tapListener = null
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopRinging()
        stopSpeaking()
        // The screen is the call: once it is gone there is nothing left to answer, so the
        // notification goes too instead of raising the same practice call again later.
        FakeAlarm.dismiss(this)
        super.onDestroy()
    }

    @Deprecated("A practice call has nothing to go back to.")
    override fun onBackPressed() {
        finish()
    }

    companion object {
        private const val EXTRA_NAME = "com.dotmusic.app.FAKE_NAME"
        private const val EXTRA_DELAY = "com.dotmusic.app.FAKE_DELAY"
        private const val EXTRA_REMINDER = "com.dotmusic.app.FAKE_REMINDER"

        /**
         * [delayMs] keeps the caller on screen with a countdown before the ring starts, and
         * [reminder] is the line read back on repeat once the call is answered.
         */
        fun intent(context: Context, name: String, delayMs: Long = 0L, reminder: String = "") =
            Intent(context, FakeCallActivity::class.java).apply {
                putExtra(EXTRA_NAME, name)
                putExtra(EXTRA_DELAY, delayMs)
                putExtra(EXTRA_REMINDER, reminder)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
    }
}
