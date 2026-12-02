package com.dotmusic.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Choreographer
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Dot Phone's look: a near-black canvas, one flat card tone, hairline edges, a serif display face
 * for page titles and the Doto dot type for small labels. Everything here is one paint or one
 * gradient drawable, so it stays cheap.
 */
object Glass {
    val BG = Color.rgb(5, 5, 6)

    /** The one surface tone: every card, sheet and key is a shade of this. */
    val CARD = Color.rgb(23, 23, 26)

    /** The sheet the keypad sits on, a touch darker than a card. */
    val SINK = Color.rgb(13, 13, 15)

    /** A one-pixel edge, the only thing separating a card from the canvas. */
    const val EDGE = 0x1CFFFFFF

    val INK = Color.WHITE
    val MUTED = Color.rgb(142, 142, 147)
    val DIM = Color.rgb(98, 98, 104)

    /**
     * The one red. There is exactly one in the app: the brand accent and the call screen's
     * end/decline action are the same colour, never two shades a few points apart.
     */
    val RED = Color.rgb(255, 59, 48)

    /** Ink on a filled red pill: near-black, so it reads as ink on paint. */
    val ON_RED = Color.rgb(18, 4, 3)
    val AMBER = Color.rgb(255, 205, 120)
    val BLUE = Color.rgb(124, 178, 255)

    private var dotoFont: Typeface? = null
    private var serifFont: Typeface? = null

    fun dp(c: Context, v: Float) = v * c.resources.displayMetrics.density
    fun px(c: Context, v: Float) = dp(c, v).toInt()

    fun doto(c: Context): Typeface = dotoFont ?: runCatching {
        Typeface.Builder(c.assets, "fonts/Doto.ttf")
            .setFontVariationSettings("'wght' 900, 'ROND' 100").build()
    }.getOrDefault(Typeface.MONOSPACE).also { dotoFont = it }

    fun serif(c: Context): Typeface = serifFont ?: runCatching {
        Typeface.create("serif", Typeface.NORMAL)
    }.getOrDefault(Typeface.SERIF).also { serifFont = it }

    fun sans(c: Context) = Typeface.create("sans-serif", Typeface.NORMAL)
    fun medium(c: Context) = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    fun light(c: Context) = Typeface.create("sans-serif-light", Typeface.NORMAL)

    fun withAlpha(color: Int, alpha: Int) =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun rounded(c: Context, color: Int, radius: Float, stroke: Float = 1f) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(c, radius)
            if (stroke > 0f) setStroke(px(c, stroke).coerceAtLeast(1), EDGE)
        }

    /**
     * A card: one flat tone and a hairline edge. No gradient, no blur — on a near-black canvas the
     * edge alone is what makes it read as a surface.
     */
    fun card(c: Context, radius: Float = 18f, tone: Int = CARD): GradientDrawable =
        rounded(c, tone, radius)

    /** A tappable card: the same surface with a soft press ripple. */
    fun panel(c: Context, radius: Float = 18f, tint: Int = Color.WHITE, strength: Float = 1f): RippleDrawable {
        val tone = if (strength > 1f) blend(CARD, tint, 0.035f * strength) else CARD
        return RippleDrawable(
            ColorStateList.valueOf(Color.argb(30, 255, 255, 255)),
            rounded(c, tone, radius),
            null
        )
    }

    /** The keypad sheet: the darkest surface, so the keys on it read as raised. */
    fun sheet(c: Context, radius: Float = 28f): GradientDrawable = rounded(c, SINK, radius)

    /** A keypad key: a lighter flat pill on the sheet. */
    fun key(c: Context, radius: Float = 22f): RippleDrawable = RippleDrawable(
        ColorStateList.valueOf(Color.argb(48, 255, 255, 255)),
        rounded(c, blend(CARD, Color.WHITE, 0.045f), radius),
        null
    )

    /**
     * The bubble the selected dock tab sits in: one drop of glass on top of the bar's own glass. A
     * whisper of fill and a brighter hairline are enough for it to read as a separate raised lens.
     */
    fun bubble(c: Context): RippleDrawable = RippleDrawable(
        ColorStateList.valueOf(Color.argb(40, 255, 255, 255)),
        GradientDrawable().apply {
            setColor(Color.argb(22, 255, 255, 255))
            cornerRadius = dp(c, 999f)
            setStroke(px(c, 1f).coerceAtLeast(1), withAlpha(Color.WHITE, 92))
        },
        null
    )

    /** A solid pill, for the one filled button on a screen. Flat, no gloss. */
    fun fill(c: Context, color: Int, radius: Float = 26f): RippleDrawable = RippleDrawable(
        ColorStateList.valueOf(Color.argb(56, 255, 255, 255)),
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(c, radius)
        },
        null
    )

    /** One solid dot: the state rail under a call control. */
    fun bead(color: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        setShape(GradientDrawable.OVAL)
    }

    /** A small rounded chip: a value, a glyph, a state. */
    fun chip(c: Context, tint: Int = Color.WHITE, radius: Float = 12f): GradientDrawable =
        GradientDrawable().apply {
            setColor(withAlpha(tint, 26))
            cornerRadius = dp(c, radius)
            setStroke(px(c, 1f).coerceAtLeast(1), withAlpha(tint, 54))
        }

    /** A one-pixel divider, full width, as inside a grouped list. */
    fun hairline(c: Context): GradientDrawable = GradientDrawable().apply {
        setColor(EDGE)
    }

    /** A row-shaped divider, optionally inset to line up under the row's text. */
    fun divider(c: Context, indent: Int = 0): View = View(c).apply {
        background = hairline(c)
        layoutParams = LinearLayout.LayoutParams(-1, px(c, 1f)).apply { leftMargin = indent }
    }

    /** One card holding several rows: the grouped list every screen uses. */
    fun group(c: Context, radius: Float = 18f): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = card(c, radius)
        clipToOutline = true
    }

    /** A press ripple for a row that sits inside a [group] and carries no surface of its own. */
    fun row(c: Context): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(Color.argb(28, 255, 255, 255)), null, null)

    /** The little grabber bar at the top of a sheet. */
    fun grabber(c: Context): View = View(c).apply {
        background = GradientDrawable().apply {
            setColor(Color.argb(52, 255, 255, 255))
            cornerRadius = dp(c, 99f)
        }
    }

    fun text(
        c: Context,
        content: CharSequence,
        size: Float,
        color: Int = INK,
        dot: Boolean = false,
        spacing: Float = 0f,
        medium: Boolean = false
    ) = TextView(c).apply {
        text = content
        textSize = size * Store.fontScale(c)
        setTextColor(color)
        typeface = when {
            dot -> doto(c)
            medium -> Glass.medium(c)
            else -> sans(c)
        }
        letterSpacing = spacing
    }

    /** A page title: the serif face, the one big voice on a screen. */
    fun display(c: Context, content: CharSequence, size: Float = 32f, color: Int = INK): TextView =
        TextView(c).apply {
            text = content
            textSize = size * Store.fontScale(c)
            setTextColor(color)
            typeface = serif(c)
            letterSpacing = -0.01f
            includeFontPadding = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }

    /** The small grey label that sits above a title or a group of rows. */
    fun section(c: Context, content: CharSequence, color: Int = MUTED): TextView =
        TextView(c).apply {
            text = content
            textSize = 12.5f * Store.fontScale(c)
            setTextColor(color)
            typeface = sans(c)
            letterSpacing = 0.01f
            includeFontPadding = false
        }

    fun label(c: Context, content: CharSequence, color: Int = MUTED) =
        text(c, content, 10f, color, dot = true, spacing = 0.16f)

    /**
     * Every press in the app reports here, so the screen showing it can answer with its own motion
     * (the dialer ripples its dot grid). Null on screens that don't care.
     */
    var tapListener: ((View) -> Unit)? = null

    /** Press feedback: the light tap the whole app uses, and the vibration setting's own buzz. */
    fun tap(v: View) {
        if (Store.hapticsEnabled(v.context)) {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        }
        if (Store.vibrationEnabled(v.context)) buzz(v)
        tapListener?.invoke(v)
    }

    /** A short, soft buzz, so the vibration setting is felt on every key and row. */
    fun buzz(v: View) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = v.context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager
                manager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                v.context.getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator
            }
            if (vibrator.hasVibrator()) {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(10L, 120))
            }
        }
    }

    fun blend(a: Int, b: Int, f: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
    )
}

/**
 * The mark a chooser puts beside its options: a hairline ring at rest, one red bead inside the live
 * one. Drawn rather than styled so it matches the app's own surface instead of the system radio.
 */
class DotRadio(context: Context) : View(context) {
    var on = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy) - Glass.dp(context, 1.4f)
        if (r <= 0f) return
        paint.style = Paint.Style.STROKE
        paint.color = if (on) Glass.RED else Color.argb(76, 255, 255, 255)
        paint.strokeWidth = Glass.dp(context, if (on) 1.6f else 1.2f)
        canvas.drawCircle(cx, cy, r, paint)
        if (on) {
            paint.style = Paint.Style.FILL
            paint.color = Glass.RED
            canvas.drawCircle(cx, cy, r * 0.48f, paint)
        }
    }
}

/**
 * The backdrop every screen sits on: near-black, a whisper of red above and a deeper crimson
 * below, and a very faint dot grid.
 *
 * The grid and the resting auras are painted once into a static child view, so the hardware
 * renderer keeps them as a display list and they cost nothing per frame. Only [AuraGlow] animates,
 * and it draws two soft gradient circles at 30 fps: the surface feels alive without a blur, a
 * texture or a single allocation per frame.
 */
class AuraBackdrop(context: Context, grid: Boolean = true) : FrameLayout(context) {
    /** The grid on top: still at rest, alive under a finger. */
    val matrix: DotMatrix

    /** Whether the grid is part of this backdrop; the call screen shows only its own portrait. */
    val hasGrid = grid

    init {
        isClickable = false
        isFocusable = false
        addView(AuraField(context), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(AuraGlow(context), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        matrix = DotMatrix(context)
        if (grid) addView(matrix, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }
}

/** The still half: base colour and two resting auras. Draws once; the dot grid is [DotMatrix]. */
private class AuraField(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var topGlow: Shader? = null
    private var bottomGlow: Shader? = null

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val reach = max(w, h).toFloat()
        topGlow = RadialGradient(
            w * 0.16f, h * 0.02f, reach * 0.62f,
            intArrayOf(Color.argb(24, 255, 64, 54), Color.TRANSPARENT), null, Shader.TileMode.CLAMP
        )
        bottomGlow = RadialGradient(
            w * 0.92f, h * 1.02f, reach * 0.58f,
            intArrayOf(Color.argb(18, 150, 18, 40), Color.TRANSPARENT), null, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Glass.BG)
        topGlow?.let {
            paint.shader = it
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
        bottomGlow?.let {
            paint.shader = it
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
        paint.shader = null
    }
}

/**
 * The moving half: the two auras drift on long, slow orbits so the background breathes with the
 * screen. Two draw calls a frame, no shader rebuilt, no garbage.
 */
private class AuraGlow(context: Context) : View(context), Choreographer.FrameCallback {
    private val topGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var radius = 1f
    private var t = 0f
    private var last = 0L
    private var running = false

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        radius = max(w, h) * 0.55f
        topGlow.shader = RadialGradient(
            0f, 0f, radius,
            intArrayOf(Color.argb(20, 255, 64, 54), Color.TRANSPARENT), null, Shader.TileMode.CLAMP
        )
        bottomGlow.shader = RadialGradient(
            0f, 0f, radius * 0.85f,
            intArrayOf(Color.argb(15, 150, 18, 40), Color.TRANSPARENT), null, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val mx = width * (0.18f + 0.07f * sin(t * 0.21f))
        val my = height * (0.02f + 0.05f * (0.5f + 0.5f * cos(t * 0.17f)))
        canvas.save()
        canvas.translate(mx, my)
        canvas.drawCircle(0f, 0f, radius, topGlow)
        canvas.restore()

        val cx = width * (0.92f - 0.06f * sin(t * 0.15f))
        val cy = height * (0.99f - 0.05f * (0.5f + 0.5f * cos(t * 0.19f)))
        canvas.save()
        canvas.translate(cx, cy)
        canvas.drawCircle(0f, 0f, radius * 0.85f, bottomGlow)
        canvas.restore()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        last = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        super.onDetachedFromWindow()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (last == 0L) 0f else ((frameTimeNanos - last) / 1e9f).coerceIn(0f, 0.2f)
        last = frameTimeNanos
        t += dt
        invalidate()
        Choreographer.getInstance().postFrameCallbackDelayed(this, 33L)
    }
}
