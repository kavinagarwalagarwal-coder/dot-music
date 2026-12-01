package com.dotmusic.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The dot record: a photo turned into a spinning disc of hundreds of springy dots, with an
 * equaliser ring and the name set in dots underneath.
 *
 * This is the same picture the app has always drawn, now used for people: a contact's photo becomes
 * the record, the ring breathes while the line is live, and the row of dots underneath counts the
 * call. No gestures, no media controls: the host owns everything around it.
 */
class DotRecord(context: Context) : View(context), Choreographer.FrameCallback {
    /** Draw the name in dots. */
    var showTitle = true
    /** Draw the subtitle line and the row of dots under it. */
    var showInfo = true
    /** White dots, Nothing style, instead of the photo's own colours. */
    var mono = false
        set(value) {
            if (field == value) return
            field = value
            art?.let { loadCover(it, animate = false) }
            invalidate()
        }
    /** Spinning and rippling. Off while a call is on hold. */
    var playing = true
        set(value) {
            field = value
            invalidate()
        }
    var accent = Glass.RED
        set(value) {
            field = value
            glowColor = 0
            invalidate()
        }
    /**
     * The call's own audio: 0..1 loudness and one level per equaliser band. The ring and the ripples
     * follow it while the line is live, so the record moves with the voices rather than a metronome.
     */
    fun hear(level: Float, bandLevels: FloatArray) {
        liveLevel = level
        val n = minOf(bandLevels.size, liveBands.size)
        for (b in 0 until n) liveBands[b] = bandLevels[b]
        invalidate()
    }

    /**
     * The line's own loudness, straight from the recorder's meter. A single meter cannot split the
     * spectrum, so the bands are spread around the measured level: still while the line is quiet,
     * moving all round the ring while someone is talking.
     */
    fun hear(level: Float) {
        liveLevel = level.coerceIn(0f, 1f)
        val phase = t * 2.4f
        for (b in 0 until bands) {
            val a = b * 2f * PI.toFloat() / bands
            val shape = 0.5f + 0.34f * sin(phase + a * 3f) + 0.16f * sin(phase * 1.6f - a * 5f)
            liveBands[b] = (liveLevel * (0.45f + 0.55f * shape.coerceIn(0f, 1f))).coerceIn(0f, 1f)
        }
        invalidate()
    }

    /** Nothing to listen to any more: back to the steady pulse. */
    fun quiet() {
        liveLevel = -1f
        invalidate()
    }

    /** A ring out from the middle, for a tap on the controls. */
    fun beat(strength: Float = 0.8f) {
        if (!playing) return
        ripple(cx, cy, strength.coerceIn(0.2f, 1f))
    }

    /** The line under the title: the call's states, never the clock that is already on screen. */
    var subtitle: String? = null
    var topReserve = 0f
    var bottomReserve = 0f

    /**
     * Seconds into the call. A minute ring of sixty dots hugs the disc, one lit per second, so the
     * length of the call is something you can see rather than read.
     */
    var seconds = 0L
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** The line is still being set up: three dots walk under the name instead of a word. */
    var waits = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Whether a finger may touch the portrait. Off while a sheet covers it. */
    var touchable = true
        set(value) {
            field = value
            if (!value) pressing = false
            invalidate()
        }

    /**
     * Frames stop while nothing on screen needs them: the keypad sheet covering the portrait, or a
     * window that has gone invisible. The picture stays correct, it just stops being rebuilt.
     */
    var paused = false
        set(value) {
            if (field == value) return
            field = value
            if (value) stopFrames() else {
                last = 0L
                ensureFrames()
            }
        }

    /**
     * Build the record when a call is placed: the dots wait just outside the disc and arrive ring
     * by ring, so a portrait you have just dialed assembles itself instead of being there already.
     */
    var building = false
        set(value) {
            if (field == value) return
            field = value
            if (value) assemble() else buildStart = -1f
        }

    /** When the current build began; negative once it has finished. */
    private var buildStart = -1f

    /**
     * The line is over: the dots leave the way they arrived. A build pulled them in from the
     * outside a ring at a time; this lets each ring go from the middle outward, so the portrait
     * comes apart into the end card instead of vanishing in one frame.
     */
    var dissolving = false
        set(value) {
            if (field == value) return
            field = value
            if (value) disperse() else dissolveStart = -1f
        }

    /** When the picture started coming apart; negative while it is whole. */
    private var dissolveStart = -1f

    private fun disperse() {
        // A call cancelled in the middle of the build: the dots stop arriving and start leaving.
        buildStart = -1f
        dissolveStart = t
        lastBeat = t
    }

    /** How far a dot has left, by how far out on the disc it sits: the middle goes first. */
    private fun gone(radius: Float, age: Float): Float =
        if (dissolveStart < 0f) 0f else ((age - radius * 0.05f) / 0.45f).coerceIn(0f, 1f)

    /** How much of the picture is left, for the parts of it that are not dots. */
    private fun dissolveFade(): Float =
        if (dissolveStart < 0f) 1f else 1f - ease(((t - dissolveStart) / 0.8f).coerceIn(0f, 1f))

    private fun assemble() {
        dissolving = false
        buildStart = t
        lastBeat = t
        for (i in 0 until count) {
            if (!alive[i]) continue
            val (hx, hy) = placeHome(i) ?: continue
            x[i] = cx + (hx - cx) * 1.8f
            y[i] = cy + (hy - cy) * 1.8f
            vx[i] = 0f
            vy[i] = 0f
        }
    }

    /** 0 before a dot's turn to arrive, 1 once it is home; the centre lands first. */
    private fun born(i: Int, age: Float): Float =
        if (buildStart < 0f) 1f else ((age - homeR[i] * 0.035f) / 0.5f).coerceIn(0f, 1f)

    /** How settled the build is, for the parts of the picture that are not dots. */
    private fun buildFade(): Float =
        if (buildStart < 0f) 1f else ease(((t - buildStart) / 0.9f).coerceIn(0f, 1f))

    // ---------------------------------------------------------------- touch

    private var pressing = false
    private var poke = 0f
    private var pokeX = 0f
    private var pokeY = 0f
    private var lastAngle = 0f

    /**
     * The portrait answers a finger the way the grid does: the dots around it move aside and swell,
     * and dragging round the disc turns it. Everything springs back when the finger lifts.
     */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!touchable) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (hypot(event.x - cx, event.y - cy) > discRadius * 1.15f) return false
                pokeX = event.x
                pokeY = event.y
                lastAngle = atan2(event.y - cy, event.x - cx)
                pressing = true
                ripple(pokeX, pokeY, 0.55f)
                if (Store.hapticsEnabled(context)) {
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pressing) return false
                pokeX = event.x
                pokeY = event.y
                val angle = atan2(event.y - cy, event.x - cx)
                var turn = angle - lastAngle
                if (turn > PI.toFloat()) turn -= 2f * PI.toFloat()
                if (turn < -PI.toFloat()) turn += 2f * PI.toFloat()
                // The disc follows the finger round, so it can be turned like a record.
                spin += turn * 0.55f
                lastAngle = angle
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!pressing) return false
                pressing = false
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private var art: Bitmap? = null
    private var width = 0
    private var height = 0
    private var running = false
    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    // ---------------------------------------------------------------- the record

    private val n = 31
    private val count = n * n
    private val alive = BooleanArray(count)
    private val homeR = FloatArray(count)
    private val homeA = FloatArray(count)
    private val x = FloatArray(count)
    private val y = FloatArray(count)
    private val vx = FloatArray(count)
    private val vy = FloatArray(count)
    private val lumFrom = FloatArray(count)
    private val lumTo = FloatArray(count)
    private val colFrom = IntArray(count)
    private val colTo = IntArray(count)
    private var mix = 1f

    private var cx = 0f
    private var cy = 0f
    private var cell = 0f
    private var discRadius = 0f
    private var spin = 0f
    private var spinSpeed = 0f

    // ---------------------------------------------------------------- ring equaliser

    private val bands = 48
    private val ring = FloatArray(bands)

    // Live audio from the line: -1 loudness means nothing is being listened to and the ring falls
    // back to its own steady pulse.
    private val liveBands = FloatArray(bands)
    private var liveLevel = -1f
    private var liveLast = 0f

    // ---------------------------------------------------------------- ripples

    private val rippleT = FloatArray(6)
    private val rippleS = FloatArray(6)
    private val rippleX = FloatArray(6)
    private val rippleY = FloatArray(6)
    private var nextRipple = 0
    private var lastBeat = 0f
    private var beatGlow = 0f

    // ---------------------------------------------------------------- name in dots

    private var titleMask = BooleanArray(0)
    private var titleCols = 0
    private val titleRows = 11
    private var titleBorn = 0f
    private var marquee = 0f

    // ---------------------------------------------------------------- drawing

    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glowColor = 0
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(178, 255, 255, 255)
        textAlign = Paint.Align.CENTER
        typeface = runCatching {
            Typeface.Builder(context.assets, "fonts/Doto.ttf")
                .setFontVariationSettings("'wght' 800, 'ROND' 100").build()
        }.getOrDefault(Typeface.MONOSPACE)
    }
    private val dialLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(168, 255, 255, 255)
        textAlign = Paint.Align.CENTER
        typeface = runCatching {
            Typeface.Builder(context.assets, "fonts/Doto.ttf")
                .setFontVariationSettings("'wght' 800, 'ROND' 100").build()
        }.getOrDefault(Typeface.MONOSPACE)
    }

    private var last = 0L
    private var t = 0f
    private var titleTop = 0f
    private var infoY = 0f
    private var barY = 0f
    private var barLeft = 0f
    private var barRight = 0f
    private var topInset = 0f
    private var bottomInset = 0f

    init {
        loadCover(demoCover(), animate = false)
        buildTitle("")
    }

    // ---------------------------------------------------------------- public API

    fun setArt(bitmap: Bitmap?, animate: Boolean = true) {
        art = bitmap
        loadCover(bitmap ?: demoCover(), animate)
    }

    fun setTitle(text: String) {
        if (text == shownTitle) return
        shownTitle = text
        buildTitle(text)
        invalidate()
    }

    private var shownTitle = ""

    /** Re-lay out after the space reserved above or below changed. */
    fun relayout() {
        if (width > 0 && height > 0) onSizeChanged(width, height, width, height)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val insets = rootWindowInsets
        @Suppress("DEPRECATION")
        val top = insets?.systemWindowInsetTop?.toFloat() ?: 0f
        @Suppress("DEPRECATION")
        val bottom = insets?.systemWindowInsetBottom?.toFloat() ?: 0f
        resize(w, h, top, bottom)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        last = 0L
        ensureFrames()
    }

    override fun onDetachedFromWindow() {
        running = false
        stopFrames()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) {
            last = 0L
            ensureFrames()
        } else {
            stopFrames()
        }
    }

    private var posted = false

    private fun ensureFrames() {
        if (posted || !running || paused) return
        posted = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun stopFrames() {
        Choreographer.getInstance().removeFrameCallback(this)
        posted = false
    }

    override fun doFrame(frameTimeNanos: Long) {
        posted = false
        if (!running || paused) return
        advanceFrame(frameTimeNanos)
        invalidate()
        ensureFrames()
    }

    /** Advance one frame without a window, for hosts that draw their own canvas. */
    fun advanceFrame(frameTimeNanos: Long) {
        val dt = if (last == 0L) 1f / 60f else ((frameTimeNanos - last) / 1e9f).coerceIn(0f, 1f / 20f)
        last = frameTimeNanos
        t += dt
        step(dt)
    }

    // ---------------------------------------------------------------- layout

    fun resize(w: Int, h: Int, top: Float, bottom: Float) {
        width = w
        height = h
        topInset = top + topReserve
        bottomInset = bottom + bottomReserve
        val usable = max(1f, h - topInset - bottomInset)
        val compact = !showTitle && !showInfo
        val size = if (compact) min(w, h).toFloat() * 0.82f else min(w - dp(76f), usable * 0.52f)
        discRadius = size / 2f
        cell = size / n
        cx = w / 2f
        if (compact) {
            cy = h / 2f
            titleTop = cy + discRadius
            infoY = titleTop
            barY = titleTop
        } else {
            val titleH = titleRows * pitch()
            val stack = size + (if (showTitle) dp(38f) + titleH + dp(26f) else 0f) +
                (if (showInfo) dp(30f) + dp(22f) else 0f)
            val topY = topInset + max(dp(8f), (usable - stack) / 2f)
            cy = topY + discRadius
            titleTop = cy + discRadius + dp(38f)
            infoY = titleTop + titleH + dp(26f)
            barY = infoY + dp(30f)
        }
        barLeft = dp(46f)
        barRight = w - dp(46f)
        label.textSize = dp(15f)
        for (i in 0 until count) if (alive[i]) placeHome(i)?.let { (hx, hy) -> x[i] = hx; y[i] = hy }
        // A build that starts before the first layout still has to begin outside the disc.
        if (buildStart >= 0f) {
            val age = t - buildStart
            for (i in 0 until count) {
                if (!alive[i]) continue
                val b = ease(born(i, age))
                if (b >= 1f) continue
                val out = 1f + 0.8f * (1f - b)
                x[i] = cx + (x[i] - cx) * out
                y[i] = cy + (y[i] - cy) * out
            }
        }
    }

    private fun pitch() = max(5f, min(width.toFloat() - dp(64f), 999f) / 70f)

    private fun placeHome(i: Int): Pair<Float, Float>? {
        if (!alive[i]) return null
        val a = homeA[i] + spin
        val r = homeR[i] * cell
        return Pair(cx + r * cos(a), cy + r * sin(a))
    }

    // ---------------------------------------------------------------- photo to dots

    private fun loadCover(src: Bitmap, animate: Boolean) {
        val sampled = DotArt.sample(src, n)
        val half = n / 2f
        for (yy in 0 until n) for (xx in 0 until n) {
            val i = yy * n + xx
            val dx = xx + .5f - half
            val dy = yy + .5f - half
            val dist = sqrt(dx * dx + dy * dy)
            alive[i] = dist <= half - .2f && dist >= n * 0.07f
            homeR[i] = dist
            homeA[i] = atan2(dy, dx)
            val c = sampled[i]
            val lum = DotArt.luminance(c)
            val color = if (mono) Color.WHITE else DotArt.vivid(c)
            colFrom[i] = if (animate) blend(colFrom[i], colTo[i], ease(mix)) else color
            lumFrom[i] = if (animate) lumFrom[i] + (lumTo[i] - lumFrom[i]) * ease(mix) else lum
            colTo[i] = color
            lumTo[i] = lum
        }
        mix = if (animate) 0f else 1f
    }

    /** Nothing chosen yet: a soft red-to-white gradient record, so the screen still looks alive. */
    private fun demoCover(): Bitmap {
        val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 64f, 64f,
                intArrayOf(0xFFFF3B30.toInt(), 0xFF1C070A.toInt(), 0xFFF8EEEE.toInt()),
                null, Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, 64f, 64f, p)
        return b
    }

    private fun buildTitle(text: String) {
        val probe = Paint().apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = titleRows * 1.18f
            isAntiAlias = false
        }
        val s = text.uppercase().trim().ifEmpty { " " }
        val cols = max(1, (probe.measureText(s) + 2).roundToInt())
        val mask = Bitmap.createBitmap(cols, titleRows, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawText(s, 0f, titleRows - probe.descent() * 0.55f, probe.apply { color = Color.WHITE })
        val px = IntArray(cols * titleRows)
        mask.getPixels(px, 0, cols, 0, 0, cols, titleRows)
        mask.recycle()
        titleMask = BooleanArray(px.size) { Color.alpha(px[it]) > 100 }
        titleCols = cols
        titleBorn = t
        marquee = 0f
    }

    // ---------------------------------------------------------------- motion

    private fun ripple(x0: Float, y0: Float, strength: Float) {
        val k = nextRipple
        rippleT[k] = t
        rippleS[k] = strength
        rippleX[k] = x0
        rippleY[k] = y0
        nextRipple = (k + 1) % rippleT.size
        beatGlow = max(beatGlow, strength)
    }

    /**
     * The ring follows the call's audio when there is some, and a steady 116 bpm pulse when there
     * isn't. Both fade through the same spring, so the record never jumps between the two.
     */
    private fun listen(dt: Float) {
        if (liveLevel >= 0f) {
            for (b in 0 until bands) {
                val v = if (playing) (0.10f + liveBands[b] * 0.95f).coerceIn(0f, 1f) else 0.04f
                ring[b] += (v - ring[b]) * min(1f, dt * 12f)
            }
            if (playing && liveLevel > 0.14f && liveLevel > liveLast * 1.45f && t - lastBeat > 0.14f) {
                lastBeat = t
                ripple(cx, cy, (0.35f + liveLevel * 1.5f).coerceIn(0.35f, 1f))
            }
            liveLast = liveLevel
        } else {
            val period = 60f / 116f
            if (playing && t - lastBeat > period) {
                lastBeat = t
                val bar = ((t / period).roundToInt() % 4) == 0
                ripple(cx, cy, if (bar) 1f else 0.55f)
            }
            for (b in 0 until bands) {
                val a = b * 2f * PI.toFloat() / bands
                val v = if (!playing) 0.04f else (0.30f + 0.20f * sin(t * 2.3f + a * 3f) +
                    0.16f * sin(t * 3.7f - a * 5f) + 0.24f * exp(-((t - lastBeat) * 6f))).coerceIn(0f, 1f)
                ring[b] += (v - ring[b]) * min(1f, dt * 10f)
            }
            liveLast = 0f
        }
        beatGlow = max(0f, beatGlow - dt * 2.2f)
    }

    private fun step(dt: Float) {
        val targetSpin = if (playing) (2f * PI.toFloat() / 18f) else 0f
        spinSpeed += (targetSpin - spinSpeed) * min(1f, dt * 1.5f)
        spin += spinSpeed * dt
        poke += ((if (pressing) 1f else 0f) - poke) * min(1f, dt * 9f)
        if (mix < 1f) mix = min(1f, mix + dt / 0.9f)
        listen(dt)

        val k = 210f
        val damp = 2f * sqrt(k) * 0.62f
        val buildAge = if (buildStart >= 0f) t - buildStart else -1f
        if (buildAge > 2.2f) buildStart = -1f
        for (i in 0 until count) {
            if (!alive[i]) continue
            val a = homeA[i] + spin
            val r = homeR[i] * cell
            var hx = cx + r * cos(a)
            var hy = cy + r * sin(a)
            for (j in rippleT.indices) {
                val age = t - rippleT[j]
                if (rippleS[j] <= 0f || age > 1.6f) continue
                val dx = hx - rippleX[j]
                val dy = hy - rippleY[j]
                val dist = hypot(dx, dy) + 0.01f
                val front = age * 520f * d - dist
                val e = rippleS[j] * exp(-(front * front) / (2f * (34f * d) * (34f * d))) * (1f - age / 1.6f)
                hx += dx / dist * e * 9f * d
                hy += dy / dist * e * 9f * d
            }
            if (poke > 0.01f) {
                // A finger is on the portrait: nearby dots lean away from it and spring back.
                val dx = hx - pokeX
                val dy = hy - pokeY
                val dist = hypot(dx, dy)
                val reach = dp(96f)
                if (dist < reach && dist > 0.01f) {
                    val f = (1f - dist / reach) * poke
                    hx += dx / dist * f * dp(30f)
                    hy += dy / dist * f * dp(30f)
                }
            }
            if (buildAge >= 0f) {
                // Dots that have not had their turn wait further out, so the springs pull them in
                // one ring after another rather than all at once.
                val b = ease(born(i, buildAge))
                if (b < 1f) {
                    val out = 1f + 0.8f * (1f - b)
                    hx = cx + (hx - cx) * out
                    hy = cy + (hy - cy) * out
                }
            }
            val ax = (hx - x[i]) * k - vx[i] * damp
            val ay = (hy - y[i]) * k - vy[i] * damp
            vx[i] += ax * dt
            vy[i] += ay * dt
            x[i] += vx[i] * dt
            y[i] += vy[i] * dt
        }
        if (showTitle) {
            val titleW = titleCols * pitch()
            if (titleW > width - dp(48f) && t - titleBorn > 2.5f) marquee += dt * 34f * d
        }
    }

    // ---------------------------------------------------------------- draw

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        render(canvas)
    }

    /** Draw one frame into any canvas: the view's own draw, and the headless tests. */
    fun render(canvas: Canvas) {
        drawGlow(canvas)
        drawRing(canvas)
        drawDial(canvas)
        drawRecord(canvas)
        if (showTitle) drawTitle(canvas)
        if (showInfo) drawInfo(canvas)
    }

    /**
     * The minute dial: sixty dots just off the disc's edge. Elapsed seconds are lit, the second the
     * call is in is the accent, and each whole minute adds a count outside the ring.
     */
    private fun drawDial(canvas: Canvas) {
        if (!showInfo) return
        val fade = buildFade() * dissolveFade()
        val r = discRadius + dp(7f)
        // A whole minute lights the full ring for that second instead of blanking it.
        val into = if (seconds > 0 && seconds % 60L == 0L) 60 else (seconds % 60L).toInt()
        val minutes = (seconds / 60L).toInt()
        val step = 2f * PI.toFloat() / 60f
        for (i in 0 until 60) {
            val a = i * step - PI.toFloat() / 2f
            val head = seconds > 0 && i == into - 1
            val lit = seconds > 0 && i < into
            dot.color = if (head) accent else Color.WHITE
            dot.alpha = (when {
                head -> 240
                lit -> 155
                else -> 34
            } * fade).toInt().coerceIn(0, 255)
            canvas.drawCircle(
                cx + r * cos(a), cy + r * sin(a),
                if (head) dp(2.3f) else dp(1.6f), dot
            )
        }
        if (minutes > 0) {
            dialLabel.textSize = dp(11f)
            canvas.drawText("$minutes×", cx, cy + r + dp(22f), dialLabel)
        }
    }

    private fun drawGlow(canvas: Canvas) {
        if (glowColor != accent || glow.shader == null) {
            glowColor = accent
            glow.shader = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(Glass.withAlpha(accent, 90), Glass.withAlpha(accent, 0)),
                null, Shader.TileMode.CLAMP
            )
        }
        val rad = discRadius * (1.45f + 0.12f * beatGlow)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(rad, rad)
        glow.alpha = (buildFade() * dissolveFade() * (if (playing) 0.5f else 0.22f) * 255 *
            (0.7f + 0.3f * beatGlow))
            .toInt().coerceIn(0, 255)
        canvas.drawCircle(0f, 0f, 1f, glow)
        canvas.restore()
    }

    private fun drawRing(canvas: Canvas) {
        val fade = buildFade() * dissolveFade()
        val base = discRadius + dp(18f)
        for (b in 0 until bands) {
            val a = b * 2f * PI.toFloat() / bands - PI.toFloat() / 2 + spin * 0.25f
            val level = ring[b]
            val stack = 1 + (level * 4f).roundToInt()
            for (s in 0 until stack) {
                val rr = base + s * dp(7f)
                dot.color = if (s == stack - 1 && level > 0.62f) accent else Color.WHITE
                dot.alpha = (fade * (if (playing) 0.8f else 0.26f) * 255 * (1f - s * 0.16f))
                    .toInt().coerceIn(0, 255)
                canvas.drawCircle(cx + rr * cos(a), cy + rr * sin(a), dp(2.2f) - s * dp(0.25f), dot)
            }
        }
    }

    private fun drawRecord(canvas: Canvas) {
        val m = ease(mix)
        val dim = if (playing) 1f else 0.6f
        val age = if (buildStart >= 0f) t - buildStart else -1f
        val goneAge = if (dissolveStart >= 0f) t - dissolveStart else -1f
        for (i in 0 until count) {
            if (!alive[i]) continue
            // A dot that has not arrived yet is not drawn, and one arriving grows into its size.
            val b = if (age >= 0f) ease(born(i, age)) else 1f
            if (b <= 0.005f) continue
            // Leaving: each ring gets its turn from the middle outward, spreading as it goes.
            val leave = if (goneAge >= 0f) ease(gone(homeR[i], goneAge)) else 0f
            if (leave >= 1f) continue
            val lum = lumFrom[i] + (lumTo[i] - lumFrom[i]) * m
            var r = DotArt.halftoneRadius(lum, cell) * (0.3f + 0.7f * b) * (1f - leave)
            r *= 1f + (if (playing) 0.07f else 0.02f) * sin(t * 1.8f - homeR[i] * 0.42f)
            for (j in rippleT.indices) {
                val age = t - rippleT[j]
                if (rippleS[j] <= 0f || age > 1.6f) continue
                val dist = hypot(x[i] - rippleX[j], y[i] - rippleY[j])
                val front = age * 520f * d - dist
                r *= 1f + 0.55f * rippleS[j] * exp(-(front * front) / (2f * (30f * d) * (30f * d))) * (1f - age / 1.6f)
            }
            if (poke > 0.01f) {
                val near = hypot(x[i] - pokeX, y[i] - pokeY)
                val reach = dp(80f)
                if (near < reach) r *= 1f + 0.45f * poke * (1f - near / reach)
            }
            val speed = kotlin.math.abs(vx[i]) + kotlin.math.abs(vy[i])
            val c = blend(colFrom[i], colTo[i], m)
            dot.color = if (speed > 900f * d) blend(c, Color.WHITE, 0.35f) else c
            dot.alpha = (255 * dim * min(1f, b * 1.7f) * (1f - leave)).toInt().coerceIn(0, 255)
            canvas.drawCircle(
                x[i] + (x[i] - cx) * 0.85f * leave,
                y[i] + (y[i] - cy) * 0.85f * leave,
                r, dot
            )
        }
        val coreFade = if (goneAge >= 0f) 1f - ease(gone(0f, goneAge)) else 1f
        val core = (if (age >= 0f) ease((age / 0.3f).coerceIn(0f, 1f)) else 1f) * coreFade
        if (core > 0.01f) {
            dot.color = DotArt.SPINDLE_RED
            dot.alpha = (255 * coreFade).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, cell * (0.62f + 0.25f * beatGlow) * core, dot)
        }
    }

    private fun drawTitle(canvas: Canvas) {
        val p = pitch()
        val fade = dissolveFade()
        val w = titleCols * p
        val scrolls = w > width - dp(48f)
        val gap = dp(60f)
        val start = if (scrolls) dp(24f) - (marquee % (w + gap)) else (width - w) / 2f
        val age = t - titleBorn
        val copies = if (scrolls) 2 else 1
        for (copy in 0 until copies) {
            val left = start + copy * (w + gap)
            for (cX in 0 until titleCols) {
                val xx = left + (cX + .5f) * p
                if (xx < -p || xx > width + p) continue
                val local = ((age - cX * 0.012f) / 0.45f).coerceIn(0f, 1f)
                val drop = (1f - ease(local)) * -dp(40f)
                for (r in 0 until titleRows) {
                    val on = titleMask[r * titleCols + cX]
                    dot.color = if (on) Color.WHITE
                    else Color.argb((22 * fade).toInt().coerceIn(0, 255), 255, 255, 255)
                    if (on) dot.alpha = (255 * local * fade).toInt().coerceIn(0, 255)
                    canvas.drawCircle(xx, titleTop + (r + .5f) * p + drop, if (on) p * 0.4f else p * 0.22f, dot)
                }
            }
        }
    }

    private fun drawInfo(canvas: Canvas) {
        val fade = dissolveFade()
        if (waits) {
            // Three dots on a slow wave: the line exists, it just isn't up yet.
            for (i in 0 until 3) {
                val wave = sin(t * 2.6f - i * 0.7f) * 0.5f + 0.5f
                dot.color = Color.WHITE
                dot.alpha = ((44 + 190 * wave) * fade).toInt().coerceIn(0, 255)
                canvas.drawCircle(width / 2f + (i - 1) * dp(15f), infoY - dp(5f), dp(2.4f), dot)
            }
            return
        }
        label.alpha = (178 * fade).toInt().coerceIn(0, 255)
        canvas.drawText((subtitle ?: "").uppercase(), width / 2f, infoY, label)
    }

    // ---------------------------------------------------------------- helpers

    private fun ease(v: Float) = 1f - (1f - v) * (1f - v) * (1f - v)

    private fun blend(a: Int, b: Int, f: Float): Int {
        if (f <= 0f) return a
        if (f >= 1f) return b
        return Glass.blend(a, b, f)
    }
}

/**
 * A recording's length as a row of dots: one lights for every two seconds of the current minute,
 * the newest in the accent, so a long recording has a visible shape while it is still being
 * written instead of only a count in the corner.
 */
class RecordTicker(context: Context) : View(context) {
    /** Seconds recorded so far; the strip rolls over each minute. */
    var seconds = 0L
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var accent = Glass.RED

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val dots = 30
        val gap = width.toFloat() / dots
        if (gap <= 0f) return
        val radius = minOf(gap * 0.32f, height * 0.32f)
        val lit = ((seconds % 60L).toInt() / 2).coerceIn(0, dots)
        for (i in 0 until dots) {
            val head = i == lit - 1
            paint.color = if (head) accent else Color.WHITE
            paint.alpha = when {
                head -> 235
                i < lit -> 150
                else -> 40
            }
            canvas.drawCircle((i + .5f) * gap, height / 2f, if (head) radius * 1.35f else radius, paint)
        }
    }
}
