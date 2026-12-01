package com.dotmusic.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/**
 * The call screen: the contact's photo spinning as a record of dots, their name in dot type, the
 * timer counted in dots, and glass controls for answering, muting, the keypad, speaker, hold and
 * ending the call.
 */
class DotCallActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var aura: AuraBackdrop
    private lateinit var record: DotRecord
    private lateinit var topBar: LinearLayout
    private lateinit var status: TextView
    private lateinit var panel: LinearLayout
    private lateinit var activeRow: LinearLayout
    private lateinit var ringingRow: LinearLayout
    private lateinit var mute: TextView
    private lateinit var dialpad: TextView
    private lateinit var routeButton: TextView
    private lateinit var hold: TextView
    private lateinit var end: TextView
    private lateinit var keypad: LinearLayout
    private lateinit var recordButton: TextView
    private lateinit var recordShell: View
    private lateinit var ticker: TextView
    private lateinit var eraseDigit: TextView
    private lateinit var farewell: LinearLayout
    private lateinit var farewellTitle: TextView
    private lateinit var farewellNote: TextView
    private val rails = HashMap<TextView, View>()
    private val digits = StringBuilder()
    private var padOpen = false
    private var recordOn: Boolean? = null
    private var beat: RingBeat? = null
    private var beatRinging = false
    private var tts: TextToSpeech? = null
    private var announced = ""

    private var number = ""
    private var muteOn: Boolean? = null
    private var routeShown = -1
    private var holdOn: Boolean? = null
    private var connectedSeconds = 0L
    private var recordSaved = false
    private var savedKnown = false
    private var recordingAtEnd = false
    private var recorderKicked = false
    private var farewellShown = false
    private var finished = false
    private var fallbackArt: Bitmap? = null
    private var fallbackTitle = ""
    private var name: String? = null
    private var art: Bitmap? = null
    private var lookedUp = ""
    private var signature = ""
    private var bottomInset = 0

    private val handler = Handler(Looper.getMainLooper())

    /** Closes the end card once it has been up long enough to read. */
    private val closeCard = Runnable { if (!isFinishing) finish() }
    private val tick = object : Runnable {
        override fun run() {
            updateCall()
            if (!finished && !isFinishing) handler.postDelayed(this, 1000L)
        }
    }
    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                CallRecorderService.ACTION_STATE -> onRecording(intent)
                else -> updateCall()
            }
        }
    }

    private fun dp(v: Float) = Glass.px(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // The call takes the whole screen: no status bar, no navigation bar, nothing in the way.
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
        updateCall()
    }

    // ---------------------------------------------------------------- layout

    private fun buildUi(): View {
        root = FrameLayout(this)
        aura = AuraBackdrop(this)
        root.addView(aura, FrameLayout.LayoutParams(-1, -1))

        record = DotRecord(this).apply {
            topReserve = dp(84f).toFloat()
            bottomReserve = dp(250f).toFloat()
            accent = Glass.RED
            mono = Store.whiteDots(this@DotCallActivity)
        }
        root.addView(record, FrameLayout.LayoutParams(-1, -1))

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // The bar's labels sit on the app's page gutter, not an inset of their own.
            setPadding(dp(18f), 0, dp(18f), 0)
        }
        topBar.addView(Glass.text(this, getString(R.string.call_title).uppercase(), 12f, Glass.MUTED, dot = true, spacing = 0.2f),
            LinearLayout.LayoutParams(0, -2, 1f))
        status = Glass.text(this, "", 11f, Glass.INK, dot = true, spacing = 0.1f).apply {
            gravity = Gravity.CENTER
            background = Glass.panel(this@DotCallActivity, 999f)
            setPadding(dp(14f), 0, dp(14f), 0)
        }
        topBar.addView(status, LinearLayout.LayoutParams(-2, dp(32f)))
        root.addView(topBar, FrameLayout.LayoutParams(-1, dp(52f), Gravity.TOP))

        // The panel is a pane of glass rather than a fill, so the portrait's dots pass under it.
        panel = GlassPanel(this).apply {
            cornerDp = 32f
            scrim = 128
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(10f), dp(12f), dp(10f), dp(12f))
        }

        activeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        mute = circle(getString(R.string.mute)) {
            DotInCallService.service?.setMuted(!DotInCallService.muted)
        }
        dialpad = circle(getString(R.string.keypad)) { showKeypad(!padOpen) }
        routeButton = circle(getString(R.string.audio_route)) { cycleRoute() }
        hold = circle(getString(R.string.hold)) {
            val call = DotInCallService.currentCall ?: return@circle
            if (call.state == Call.STATE_HOLDING) call.unhold() else call.hold()
        }
        // Four controls, each with a rail that lights under it while its state is on. Recording is
        // not a state of the line, so it sits on its own above the panel instead of in this row.
        activeRow.addView(slot(mute), LinearLayout.LayoutParams(0, -2, 1f))
        activeRow.addView(slot(dialpad), LinearLayout.LayoutParams(0, -2, 1f))
        activeRow.addView(slot(routeButton), LinearLayout.LayoutParams(0, -2, 1f))
        activeRow.addView(slot(hold), LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(activeRow, LinearLayout.LayoutParams(-1, -2))

        end = TextView(this).apply {
            text = getString(R.string.end_call).uppercase()
            typeface = Glass.doto(this@DotCallActivity)
            textSize = 13f
            letterSpacing = 0.16f
            gravity = Gravity.CENTER
            setTextColor(Glass.ON_RED)
            background = Glass.fill(this@DotCallActivity, Glass.RED, 26f)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.end_call)
            setOnClickListener { Glass.tap(this); DotInCallService.currentCall?.disconnect() }
        }
        panel.addView(end, LinearLayout.LayoutParams(-1, dp(54f)).apply { topMargin = dp(12f) })

        ringingRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val decline = pill(getString(R.string.decline), Glass.RED, Glass.ON_RED) {
            DotInCallService.currentCall?.disconnect()
        }
        val answer = pill(getString(R.string.answer), Color.WHITE, Glass.BG, filled = true) {
            DotInCallService.currentCall?.answer(VideoProfile.STATE_AUDIO_ONLY)
        }
        ringingRow.addView(decline, LinearLayout.LayoutParams(0, dp(54f), 1f).apply { setMargins(dp(5f), 0, dp(5f), 0) })
        ringingRow.addView(answer, LinearLayout.LayoutParams(0, dp(54f), 1f).apply { setMargins(dp(5f), 0, dp(5f), 0) })
        panel.addView(ringingRow, LinearLayout.LayoutParams(-1, -2))

        keypad = buildKeypad()

        recordButton = circle(getString(R.string.record_short)) { toggleRecording() }
        recordShell = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            addView(recordButton, LinearLayout.LayoutParams(dp(46f), dp(46f)))
        }
        val deck = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(recordShell, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8f) })
            addView(panel, LinearLayout.LayoutParams(-1, -2))
        }

        val bottom = FrameLayout(this)
        bottom.addView(deck, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        bottom.addView(keypad, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            // The keypad is the same width as the control panel above it.
            setMargins(dp(12f), 0, dp(12f), 0)
        })
        root.addView(bottom, FrameLayout.LayoutParams(-1, -1))

        farewell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.card(this@DotCallActivity, 26f)
            setPadding(dp(30f), dp(24f), dp(30f), dp(24f))
            visibility = View.GONE
        }
        farewellTitle = Glass.display(this, "", 36f).apply { gravity = Gravity.CENTER }
        farewell.addView(farewellTitle, LinearLayout.LayoutParams(-1, -2))
        farewellNote = Glass.text(this, "", 10f, Glass.MUTED, dot = true, spacing = 0.18f).apply {
            gravity = Gravity.CENTER
        }
        farewell.addView(farewellNote, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f) })
        root.addView(farewell, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        topBar.alpha = 0f
        topBar.animate().alpha(1f).setDuration(360).start()
        deck.translationY = dp(64f).toFloat()
        deck.alpha = 0f
        deck.animate().translationY(0f).alpha(1f)
            .setDuration(380).setInterpolator(Motion.out).start()

        root.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            val cutout = if (Build.VERSION.SDK_INT >= 28) insets.displayCutout?.safeInsetTop ?: 0 else 0
            @Suppress("DEPRECATION")
            val top = maxOf(insets.systemWindowInsetTop, cutout)
            @Suppress("DEPRECATION")
            bottomInset = insets.systemWindowInsetBottom
            (topBar.layoutParams as FrameLayout.LayoutParams).topMargin = top
            (deck.layoutParams as FrameLayout.LayoutParams).apply {
                setMargins(dp(12f), 0, dp(12f), bottomInset + dp(12f))
            }
            (keypad.layoutParams as FrameLayout.LayoutParams).bottomMargin = bottomInset + dp(12f)
            (keypad.layoutParams as FrameLayout.LayoutParams).leftMargin = dp(12f)
            (keypad.layoutParams as FrameLayout.LayoutParams).rightMargin = dp(12f)
            topBar.requestLayout()
            deck.requestLayout()
            keypad.requestLayout()
            insets
        }
        return root
    }

    private fun pill(label: String, fill: Int, ink: Int, filled: Boolean = false, action: () -> Unit) =
        TextView(this).apply {
            text = label.uppercase()
            typeface = Glass.doto(this@DotCallActivity)
            textSize = 12f
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            setTextColor(ink)
            background = if (filled) Glass.fill(this@DotCallActivity, fill, 26f)
            else Glass.fill(this@DotCallActivity, Glass.withAlpha(fill, 200), 26f)
            isClickable = true
            isFocusable = true
            contentDescription = label
            Motion.press(this, 0.95f)
            setOnClickListener { Glass.tap(this); action() }
        }

    /** A round glass button with its label underneath, the player's control style. */
    private fun circle(label: String, action: () -> Unit): TextView = TextView(this).apply {
        text = label.uppercase()
        typeface = Glass.doto(this@DotCallActivity)
        textSize = 8.5f
        letterSpacing = 0.04f
        gravity = Gravity.CENTER
        maxLines = 1
        // A circle is a fixed size and the dot face is wide, so the label fits itself to the dial
        // instead of being clipped: SPKR and WIRE both land inside the ring on any screen.
        setAutoSizeTextTypeUniformWithConfiguration(
            6, 9, 1, android.util.TypedValue.COMPLEX_UNIT_SP
        )
        setPadding(dp(5f), 0, dp(5f), 0)
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextColor(Glass.INK)
        background = Glass.panel(this@DotCallActivity, 999f)
        isClickable = true
        isFocusable = true
        contentDescription = label
        Motion.press(this, 0.9f)
        setOnClickListener { Glass.tap(this); action() }
    }

    private fun buildKeypad(): LinearLayout {
        val card = GlassPanel(this).apply {
            cornerDp = 30f
            scrim = 160
            setPadding(dp(10f), dp(10f), dp(10f), dp(12f))
            visibility = View.GONE
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), 0, dp(6f), dp(6f))
        }
        // What has been typed, in dots, inside the sheet: a menu sequence is no longer blind.
        ticker = Glass.text(this, getString(R.string.keypad).uppercase(), 10f, Glass.MUTED, dot = true, spacing = 0.16f).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.START
        }
        header.addView(ticker, LinearLayout.LayoutParams(0, dp(30f), 1f).apply { gravity = Gravity.CENTER_VERTICAL })
        eraseDigit = TextView(this).apply {
            text = "⌫"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Glass.MUTED)
            visibility = View.GONE
            contentDescription = getString(R.string.delete_digit)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                Glass.tap(this)
                if (digits.isNotEmpty()) {
                    digits.deleteCharAt(digits.lastIndex)
                    paintDigits()
                }
            }
        }
        header.addView(eraseDigit, LinearLayout.LayoutParams(dp(34f), dp(30f)))
        header.addView(TextView(this).apply {
            text = "✕"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Glass.MUTED)
            isClickable = true
            setOnClickListener { showKeypad(false) }
        }, LinearLayout.LayoutParams(dp(34f), dp(30f)))
        card.addView(header, LinearLayout.LayoutParams(-1, -2))

        val keys = listOf(
            listOf("1" to "", "2" to "ABC", "3" to "DEF"),
            listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
            listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
            listOf("*" to "", "0" to "+", "#" to "")
        )
        keys.forEach { rowKeys ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowKeys.forEach { (digit, letters) ->
                row.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = Glass.panel(this@DotCallActivity, 20f)
                    isClickable = true
                    isFocusable = true
                    addView(Glass.text(this@DotCallActivity, digit, 20f, Glass.INK, dot = true, spacing = 0.02f))
                    if (letters.isNotEmpty()) addView(
                        Glass.text(this@DotCallActivity, letters, 7f, Glass.MUTED, dot = true, spacing = 0.12f)
                    )
                    setOnClickListener { tone(this, digit.first()) }
                }, LinearLayout.LayoutParams(0, dp(48f), 1f).apply { setMargins(dp(3f), dp(3f), dp(3f), dp(3f)) })
            }
            card.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        return card
    }

    /** Starts or stops the recording, asking for the one permission it needs the first time. */
    private fun toggleRecording() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_RECORD)
            return
        }
        if (CallRecorder.active) {
            CallRecorderService.stop(this)
        } else {
            // The service may not have the recorder open yet, so the ask itself is latched: a
            // recording begun in the call's last second still gets its outcome on the end card.
            recorderKicked = true
            CallRecorderService.start(this)
        }
    }

    /** The recorder answers with what actually happened, so the button never lies. */
    private fun onRecording(intent: Intent) {
        if (isFinishing) return
        val running = intent.getBooleanExtra(CallRecorderService.EXTRA_RUNNING, false)
        val saved = intent.getBooleanExtra(CallRecorderService.EXTRA_SAVED, false)
        val both = intent.getBooleanExtra(CallRecorderService.EXTRA_TWO_SIDED, false)
        recordOn = running
        recorderKicked = false
        if (running) {
            // A file has begun: the last outcome no longer describes what is being written now,
            // and the call now has a recording of its own whether or not a tick has run since.
            recordingAtEnd = true
            savedKnown = false
            recordSaved = false
        } else {
            savedKnown = true
            if (saved) recordSaved = true
            // The card may already be up: name the file now, or stop lingering on a failure.
            settleCard(saved)
        }
        paintRecord(running)
        val message = when {
            running -> R.string.recording_started
            saved -> if (both) R.string.recording_saved else R.string.recording_saved_mic
            else -> R.string.recording_failed_call
        }
        Toast.makeText(this, message, if (running) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
    }

    private fun tone(key: View, digit: Char) {
        Glass.tap(key)
        digits.append(digit)
        paintDigits()
        val call = DotInCallService.currentCall ?: return
        runCatching { call.playDtmfTone(digit) }
        handler.postDelayed({ runCatching { call.stopDtmfTone() } }, 160)
    }

    /** The sheet's line: the typed digits while there are some, its name when there are none. */
    private fun paintDigits() {
        if (digits.isEmpty()) {
            ticker.text = getString(R.string.keypad).uppercase()
            ticker.textSize = 10f * Store.fontScale(this)
            ticker.setTextColor(Glass.MUTED)
            ticker.letterSpacing = 0.16f
            eraseDigit.visibility = View.GONE
        } else {
            ticker.text = digits.toString()
            ticker.textSize = 18f * Store.fontScale(this)
            ticker.setTextColor(Glass.INK)
            ticker.letterSpacing = 0.08f
            eraseDigit.visibility = View.VISIBLE
        }
    }

    private fun showKeypad(open: Boolean) {
        if (padOpen == open) return
        padOpen = open
        // The sheet is a layer over the call, so the record recedes instead of being covered.
        val shrink = if (open) 0.96f else 1f
        val fade = if (open) 0.45f else 1f
        if (::record.isInitialized) {
            record.touchable = !open
            record.animate().scaleX(shrink).scaleY(shrink).alpha(fade)
                .setDuration(260).setInterpolator(Motion.out).start()
        }
        if (open) {
            keypad.visibility = View.VISIBLE
            panel.visibility = View.GONE
            recordShell.visibility = View.GONE
            keypad.translationY = dp(28f).toFloat()
            keypad.alpha = 0f
            keypad.animate().translationY(0f).alpha(1f)
                .setDuration(240).setInterpolator(Motion.out).start()
        } else {
            keypad.visibility = View.GONE
            panel.visibility = View.VISIBLE
            if (DotInCallService.currentCall?.state != Call.STATE_RINGING) recordShell.visibility = View.VISIBLE
            panel.translationY = dp(24f).toFloat()
            panel.alpha = 0f
            panel.animate().translationY(0f).alpha(1f)
                .setDuration(240).setInterpolator(Motion.out).start()
        }
    }

    // ---------------------------------------------------------------- the call

    private fun updateCall() {
        val call = DotInCallService.currentCall
        if (call == null) {
            // The line is gone, but the screen stays a beat so the length and the recording land.
            if (!finished) endCallCard()
            return
        }

        val handle = call.details.handle?.schemeSpecificPart.orEmpty()
        if (handle != number) {
            number = handle
            name = null
            art = null
            lookedUp = ""
            recordingAtEnd = false
            recorderKicked = false
            savedKnown = false
            recordSaved = false
            lookUp(handle)
        }

        val callState = call.state
        val incoming = callState == Call.STATE_RINGING
        val active = callState == Call.STATE_ACTIVE
        val held = callState == Call.STATE_HOLDING
        if ((active || held) && call.details.connectTimeMillis > 0) {
            connectedSeconds = ((System.currentTimeMillis() - call.details.connectTimeMillis) / 1000L)
                .coerceAtLeast(0L)
        }
        val stateText = when {
            incoming -> getString(R.string.incoming)
            active -> clock(connectedSeconds)
            held -> getString(R.string.on_hold)
            callState == Call.STATE_DIALING -> getString(R.string.calling)
            callState == Call.STATE_CONNECTING -> getString(R.string.connecting)
            callState == Call.STATE_DISCONNECTED || callState == Call.STATE_DISCONNECTING -> getString(R.string.ended)
            else -> getString(R.string.in_call)
        }
        status.text = stateText.uppercase()
        status.setTextColor(if (held) Glass.AMBER else Glass.INK)

        val title = name?.takeIf { it.isNotBlank() } ?: number.ifBlank { getString(R.string.unknown_caller) }
        if (incoming) announce(title)
        val accent = when {
            held -> Glass.AMBER
            active || incoming -> Glass.RED
            else -> Glass.BLUE
        }
        val playing = callState == Call.STATE_RINGING || callState == Call.STATE_DIALING ||
            callState == Call.STATE_CONNECTING || callState == Call.STATE_ACTIVE
        val now = "$title|${art?.hashCode()}|$playing|$accent"
        if (now != signature) {
            signature = now
            record.setTitle(title)
            record.setArt(if (art != null) art else initialArt(title), animate = true)
            record.accent = accent
            record.playing = playing
        }
        // The record owns the call's length: a minute ring of dots, not a second clock.
        record.seconds = if (active || held) connectedSeconds else 0L
        record.waits = callState == Call.STATE_DIALING || callState == Call.STATE_CONNECTING

        val muted = DotInCallService.muted
        val route = DotInCallService.route
        record.subtitle = when {
            incoming -> getString(R.string.answer_or_decline)
            held -> getString(R.string.on_hold)
            muted -> "${getString(R.string.muted)} · ${routeName(route)}"
            else -> ""
        }.uppercase()
        // Backgrounds are only rebuilt when the state actually flips, not once a second.
        if (muteOn != muted) {
            muteOn = muted
            paint(mute, muted, getString(R.string.unmute), getString(R.string.mute))
        }
        if (routeShown != route) {
            routeShown = route
            paintRoute(route)
        }
        if (holdOn != held) {
            holdOn = held
            paint(hold, held, getString(R.string.unhold), getString(R.string.hold))
        }
        // Only offer a route switch when the phone actually has somewhere else to send the sound.
        routeButton.visibility = if (availableRoutes().size <= 1) View.GONE else View.VISIBLE

        ringingRow.visibility = if (incoming) View.VISIBLE else View.GONE
        activeRow.visibility = if (incoming) View.GONE else View.VISIBLE
        end.visibility = if (incoming) View.GONE else View.VISIBLE
        recordShell.visibility = if (incoming || padOpen) View.GONE else View.VISIBLE

        // A ringtone is in the phone's output mix, so while it rings the grid and the ring ride the
        // visualizer. Call voices are not in that mix at all — the platform keeps them on the call
        // path — so on a live line the ring follows the recorder's own meter (see hearLevel), and the
        // record's steady pulse carries it when nothing is being recorded.
        if (incoming != beatRinging) {
            beatRinging = incoming
            beat?.stop()
            beat = null
            if (incoming) {
                beat = RingBeat(aura.matrix, ::hear, steady = { record.beat() }).also { it.start(this) }
            }
        }
        if (!CallRecorder.active && !beatRinging) record.quiet()

        // A recording belongs to the call: when the call ends, so does the file. It stays with the
        // call through dialing, connecting and hold, and only stops once there is no line left.
        val canRecord = active || held || callState == Call.STATE_DIALING ||
            callState == Call.STATE_CONNECTING
        val rec = CallRecorder.active && canRecord
        if (CallRecorder.active && !canRecord) CallRecorderService.stop(this)
        if (rec != recordOn) {
            recordOn = rec
            paintRecord(rec)
        }
    }

    /** The call's own audio, handed to the record so its ring follows the voices. */
    private fun hear(level: Float, bands: FloatArray) {
        if (::record.isInitialized) record.hear(level, bands)
    }

    /** The recorder's meter: the loudness of the call audio that is actually being written. */
    private fun hearLevel(level: Float) {
        if (::record.isInitialized) record.hear(level)
    }

    private fun paintRecord(on: Boolean) {
        recordButton.text = (if (on) getString(R.string.stop_recording) else getString(R.string.record_short)).uppercase()
        recordButton.background = if (on) Glass.fill(this, Glass.RED, 999f) else Glass.panel(this, 999f)
        recordButton.setTextColor(if (on) Glass.ON_RED else Glass.INK)
        recordButton.contentDescription = getString(if (on) R.string.stop_recording else R.string.record)
    }

    /**
     * A round button that reads as switched on when its state is on, with the rail under it lit so
     * the state is legible at arm's length and not only in the small label.
     */
    private fun paint(button: TextView, on: Boolean, onLabel: String, offLabel: String) {
        button.text = (if (on) onLabel else offLabel).uppercase()
        button.background = if (on) Glass.fill(this, Color.WHITE, 999f) else Glass.panel(this, 999f)
        button.setTextColor(if (on) Glass.BG else Glass.INK)
        rails[button]?.visibility = if (on) View.VISIBLE else View.INVISIBLE
    }

    /** A control and the rail that lights under it while its state is on. */
    private fun slot(button: TextView): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        column.addView(
            button,
            LinearLayout.LayoutParams(dp(56f), dp(56f)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )
        val rail = View(this).apply {
            background = Glass.bead(Glass.RED)
            visibility = View.INVISIBLE
        }
        rails[button] = rail
        column.addView(rail, LinearLayout.LayoutParams(dp(14f), dp(3f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(8f)
        })
        return column
    }

    /** The routes this phone offers, in the order the button cycles them. */
    private fun availableRoutes(): IntArray {
        val mask = DotInCallService.routes
        val order = intArrayOf(
            CallAudioState.ROUTE_EARPIECE,
            CallAudioState.ROUTE_SPEAKER,
            CallAudioState.ROUTE_BLUETOOTH,
            CallAudioState.ROUTE_WIRED_HEADSET
        )
        val found = order.filter { mask and it != 0 }
        return if (found.isEmpty()) intArrayOf(CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_SPEAKER) else found.toIntArray()
    }

    private fun cycleRoute() {
        val routes = availableRoutes()
        if (routes.size <= 1) return
        val current = DotInCallService.route
        val at = routes.indexOfFirst { it == current }.coerceAtLeast(0)
        DotInCallService.service?.setAudioRoute(routes[(at + 1) % routes.size])
    }

    private fun routeName(route: Int): String = when (route) {
        CallAudioState.ROUTE_SPEAKER -> getString(R.string.speaker)
        CallAudioState.ROUTE_BLUETOOTH -> getString(R.string.bluetooth)
        CallAudioState.ROUTE_WIRED_HEADSET -> getString(R.string.headset)
        else -> getString(R.string.earpiece)
    }

    private fun routeShort(route: Int): Int = when (route) {
        CallAudioState.ROUTE_SPEAKER -> R.string.route_speaker
        CallAudioState.ROUTE_BLUETOOTH -> R.string.route_bluetooth
        CallAudioState.ROUTE_WIRED_HEADSET -> R.string.route_headset
        else -> R.string.route_earpiece
    }

    /** The route control names where the sound goes, and lights when it is not the earpiece. */
    private fun paintRoute(route: Int) {
        val away = route == CallAudioState.ROUTE_SPEAKER || route == CallAudioState.ROUTE_BLUETOOTH ||
            route == CallAudioState.ROUTE_WIRED_HEADSET
        routeButton.text = getString(routeShort(route)).uppercase()
        routeButton.background = if (away) Glass.fill(this, Color.WHITE, 999f) else Glass.panel(this, 999f)
        routeButton.setTextColor(if (away) Glass.BG else Glass.INK)
        routeButton.contentDescription = getString(R.string.audio_route) + ": " + routeName(route)
        rails[routeButton]?.visibility = if (away) View.VISIBLE else View.INVISIBLE
    }

    /** The call is over but the screen holds a beat, so the length and the recording land. */
    private fun endCallCard() {
        finished = true
        handler.removeCallbacks(tick)
        // Latch the recording from the line's real state, not from the last one-second tick: a
        // recording started in the final second, or a service still opening its file, counts.
        recordingAtEnd = recordingAtEnd || recorderKicked || CallRecorder.active
        keypad.visibility = View.GONE
        record.waits = false
        record.touchable = false
        recordShell.animate().alpha(0f).setDuration(160).start()
        panel.animate().alpha(0f).translationY(dp(20f).toFloat())
            .setDuration(200).setInterpolator(Motion.out).start()
        topBar.animate().alpha(0f).setDuration(160).start()
        showFarewell()
    }

    /** The card appears at once with the call's length; a recording is named when it lands. */
    private fun showFarewell() {
        if (farewellShown) return
        farewellShown = true
        handler.removeCallbacks(closeCard)
        farewellTitle.text = if (connectedSeconds > 0) clock(connectedSeconds) else getString(R.string.ended).uppercase()
        if (recordSaved) showRecordedNote(animate = false) else farewellNote.visibility = View.GONE
        farewell.visibility = View.VISIBLE
        farewell.alpha = 0f
        farewell.scaleX = 0.94f
        farewell.scaleY = 0.94f
        farewell.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(260).setInterpolator(Motion.spring).start()
        // While a file is still being written the card stays a little longer; it never waits to
        // appear, and if the recorder answers late the note is added and the card holds again.
        handler.postDelayed(closeCard, if (recordingAtEnd && !savedKnown) RECORDER_WAIT_MS else CARD_MS)
    }

    /** The recorder answered after the card was already up: add the note and hold it a beat. */
    private fun settleCard(saved: Boolean) {
        if (!farewellShown) return
        handler.removeCallbacks(closeCard)
        if (saved) showRecordedNote(animate = true)
        handler.postDelayed(closeCard, CARD_MS)
    }

    private fun showRecordedNote(animate: Boolean) {
        farewellNote.text = getString(R.string.recorded_call).uppercase()
        farewellNote.visibility = View.VISIBLE
        if (!animate) {
            farewellNote.alpha = 1f
            farewellNote.translationY = 0f
            return
        }
        farewellNote.animate().cancel()
        farewellNote.alpha = 0f
        farewellNote.translationY = dp(6f).toFloat()
        farewellNote.animate().alpha(1f).translationY(0f)
            .setDuration(220).setInterpolator(Motion.out).start()
    }

    /** No photo: the same dot portrait the lists draw, so a person looks the same everywhere. */
    private fun initialArt(title: String): Bitmap {
        fallbackArt?.let { if (fallbackTitle == title) return it }
        fallbackTitle = title
        val size = 512
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = size * 0.012f
            color = Glass.withAlpha(Color.WHITE, 60)
        }
        canvas.drawCircle(size / 2f, size / 2f, size * 0.44f, ring)
        val letter = title.trim().firstOrNull()?.uppercase().orEmpty().ifEmpty { "#" }
        val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Glass.doto(this@DotCallActivity)
            textSize = size * 0.5f
            color = Glass.withAlpha(Glass.BLUE, 235)
            textAlign = Paint.Align.CENTER
        }
        val metrics = glyph.fontMetrics
        canvas.drawText(letter, size / 2f, size / 2f - (metrics.ascent + metrics.descent) / 2f, glyph)
        fallbackArt = out
        return out
    }

    private fun clock(seconds: Long) = String.format("%02d:%02d", seconds / 60, seconds % 60)

    /** Says who is calling, once, when the setting is on and the name is known. */
    private fun announce(who: String) {
        if (!Store.announceCaller(this) || who.isBlank() || announced == who) return
        announced = who
        val engine = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.getDefault()
                tts?.speak(getString(R.string.announce_call, who), TextToSpeech.QUEUE_FLUSH, null, "caller")
            }
        }
        tts = engine
    }

    /** The contact's name and photo: Dot's own photo first, then the address book's. */
    private fun lookUp(handle: String) {
        if (handle.isBlank() || lookedUp == handle) return
        lookedUp = handle
        val key = Store.key(handle)
        ContactPhotos.load(this, key)?.let { art = it }
        if (art != null) {
            signature = ""
            updateCall()
            return
        }
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        Thread {
            val person = Contacts.personFor(this, handle)
            val picture = person?.photoUri?.takeIf { it.isNotBlank() }
                ?.let { ContactPhotos.decode(this, Uri.parse(it)) }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (person != null && name.isNullOrBlank()) name = person.name
                if (art == null && picture != null) art = picture
                signature = ""
                updateCall()
            }
        }.start()
    }

    // ---------------------------------------------------------------- lifecycle

    /** Touches anywhere on the call screen move the grid, the same as the dialer. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (::aura.isInitialized) aura.matrix.track(ev)
        return super.dispatchTouchEvent(ev)
    }

    @Deprecated("Platform permission result callback is sufficient here.")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD && grantResults.firstOrNull() ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            toggleRecording()
        }
    }

    override fun onResume() {
        super.onResume()
        Glass.tapListener = { view ->
            if (::aura.isInitialized) aura.matrix.rippleFrom(view)
            if (::record.isInitialized) record.beat()
        }
    }

    override fun onPause() {
        super.onPause()
        Glass.tapListener = null
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(DotInCallService.ACTION_CALL_CHANGED)
        filter.addAction(CallRecorderService.ACTION_STATE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(changes, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(changes, filter)
        }
        CallRecorder.onLevel = ::hearLevel
        handler.post(tick)
    }

    override fun onStop() {
        handler.removeCallbacks(tick)
        CallRecorder.onLevel = null
        runCatching { unregisterReceiver(changes) }
        beat?.stop()
        beat = null
        beatRinging = false
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacks(closeCard)
        beat?.stop()
        beat = null
        tts?.let { engine ->
            runCatching { engine.stop() }
            runCatching { engine.shutdown() }
        }
        tts = null
        // The recording lives in its foreground service, so leaving this screen does not end it.
        super.onDestroy()
    }

    companion object {
        private const val REQ_RECORD = 61

        /** How long the end card stays up by itself. */
        private const val CARD_MS = 1500L

        /** How long it stays when a recording was still being written as the line dropped. */
        private const val RECORDER_WAIT_MS = 2600L

        fun intent(context: Context) = Intent(context, DotCallActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
    }
}
