package com.dotmusic.app

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.animation.LinearInterpolator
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
     * The floating bar's surface: a translucent capsule with a sheen and a light edge, so whatever
     * sits behind it reads through. Cheap — one fill, one gradient, one highlight, one hairline.
     */
    fun liquid(c: Context, radius: Float = 999f): Drawable =
        RippleDrawable(ColorStateList.valueOf(Color.argb(34, 255, 255, 255)), LiquidGlass(c, radius), null)

    /** A solid pill, for the one filled button on a screen. Flat, no gloss. */
    fun fill(c: Context, color: Int, radius: Float = 26f): RippleDrawable = RippleDrawable(
        ColorStateList.valueOf(Color.argb(56, 255, 255, 255)),
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(c, radius)
        },
        null
    )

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

    /** Press feedback, the light tap the whole app uses. */
    fun tap(v: View) {
        if (Store.hapticsEnabled(v.context)) {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        }
        tapListener?.invoke(v)
    }

    fun blend(a: Int, b: Int, f: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
    )
}

/**
 * Liquid glass: a translucent capsule, a soft sheen down its face, a specular highlight that follows
 * your finger, and a one-pixel edge to hold it together on a near-black screen. When it first
 * appears the highlight sweeps across once, then settles — no permanent animation, no blur pass.
 */
private class LiquidGlass(context: Context, radiusDp: Float) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val radius = radiusDp * density
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        color = Color.argb(40, 255, 255, 255)
    }
    private var gloss: LinearGradient? = null
    private var spec: RadialGradient? = null
    private var specRadius = 1f
    private var sweep = -1f
    private var hotX = 0f
    private var hotY = 0f
    private var hot = false

    private val sweepAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100L
        interpolator = LinearInterpolator()
        addUpdateListener {
            sweep = it.animatedValue as Float
            invalidateSelf()
        }
    }

    override fun onBoundsChange(bounds: Rect) {
        val h = bounds.height().toFloat().coerceAtLeast(1f)
        gloss = LinearGradient(
            0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(),
            intArrayOf(
                Color.argb(52, 255, 255, 255),
                Color.argb(12, 255, 255, 255),
                Color.argb(4, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP
        )
        specRadius = max(bounds.width(), bounds.height()) * 0.62f
        spec = RadialGradient(
            0f, 0f, specRadius,
            intArrayOf(Color.argb(88, 255, 255, 255), Color.argb(20, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        if (h > 0f) invalidateSelf()
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        if (visible && restart) {
            sweepAnim.cancel()
            sweepAnim.start()
        }
        return super.setVisible(visible, restart)
    }

    override fun setHotspot(x: Float, y: Float) {
        hot = true
        hotX = x
        hotY = y
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val l = b.left.toFloat()
        val t = b.top.toFloat()
        val r = b.right.toFloat()
        val bo = b.bottom.toFloat()

        body.color = Color.argb(126, 26, 26, 30)
        canvas.drawRoundRect(l, t, r, bo, radius, radius, body)

        gloss?.let {
            shine.shader = it
            shine.alpha = 255
            canvas.drawRoundRect(l, t, r, bo, radius, radius, shine)
        }

        val cx = when {
            sweep >= 0f -> l + (r - l) * sweep
            hot -> hotX
            else -> l + (r - l) * 0.3f
        }
        val cy = when {
            sweep >= 0f -> t + (bo - t) * 0.28f
            hot -> hotY
            else -> t + (bo - t) * 0.34f
        }
        spec?.let {
            shine.shader = it
            canvas.save()
            canvas.translate(cx, cy)
            canvas.drawCircle(0f, 0f, specRadius, shine)
            canvas.restore()
        }
        shine.shader = null

        canvas.drawRoundRect(l, t, r, bo, radius, radius, edge)

        body.color = Color.argb(26, 255, 255, 255)
        body.style = Paint.Style.STROKE
        body.strokeWidth = density
        canvas.drawRoundRect(l + density, bo - density * 3f, r - density, bo - density, radius, radius, body)
        body.style = Paint.Style.FILL
    }

    override fun setAlpha(alpha: Int) {
        body.alpha = alpha
        shine.alpha = alpha
        edge.alpha = alpha
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        body.colorFilter = colorFilter
        shine.colorFilter = colorFilter
        edge.colorFilter = colorFilter
    }

    @Deprecated("Drawables only ever draw translucent glass here.")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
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
class AuraBackdrop(context: Context) : FrameLayout(context) {
    /** The grid on top: still at rest, alive under a finger. */
    val matrix: DotMatrix

    init {
        isClickable = false
        isFocusable = false
        addView(AuraField(context), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(AuraGlow(context), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        matrix = DotMatrix(context)
        addView(matrix, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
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
