package com.dotmusic.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Liquid glass, the way Kyant0's Backdrop library (Apache-2.0, github.com/Kyant0/AndroidLiquidGlass)
 * does it, rebuilt for Views because Dot Phone has no Compose: the backdrop behind the bar is drawn
 * into the bar's own layer, blurred, then bent through a rounded-rect refraction shader, and a
 * translucent surface keeps the labels readable.
 *
 * [reachDp] and [bendDp] decide how thick the bent edge looks; [softnessDp] how much of the page
 * behind it survives. Higher values read as a fatter drop of glass, which is what the reference bar
 * looks like.
 *
 * Everything degrades quietly: below Android 13, or when a driver refuses the shader, nothing is
 * refracted and the rim alone draws the capsule the bar had before.
 */
class GlassBackdropView(context: Context) : View(context) {
    /** What sits behind the bar — here, the activity's own backdrop. */
    var source: View? = null

    /** Corner radius in dp; zero or less draws a full capsule. */
    var cornerDp = 0f

    /** How far in from the edge the glass bends what is behind it, in dp. */
    var reachDp = 22f

    /** How far the bent edge pushes the backdrop, in dp. */
    var bendDp = 24f

    /** How much the centre pulls inward, for the magnifying-lens feel, 0..1. */
    var depthEffect = 0.28f

    /** The blur inside the glass, in dp. */
    var softnessDp = 11f

    /** A small brightness lift, so the glass reads a shade lighter than the page. */
    var lift = 1.06f

    private val density = resources.displayMetrics.density
    private val shape = Path()

    // Held as Any so this class never resolves an API 33 type on an older phone.
    private val lens: Any? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { Refraction() }.getOrNull()
        } else {
            null
        }

    /** Whether refraction is actually running, so the rim can dress for it. */
    val live: Boolean get() = lens is Refraction

    init {
        isClickable = false
        isFocusable = false
        if (!live) visibility = GONE
    }

    // The backdrop has to redraw every frame, otherwise the refraction freezes on the first
    // picture of whatever sat behind it and never "moves" when the page behind it animates.
    private var running = false
    private var lastFrame = 0L
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (live) {
            running = true
            lastFrame = 0L
            android.view.Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }
    override fun onDetachedFromWindow() {
        running = false
        android.view.Choreographer.getInstance().removeFrameCallback(frameCallback)
        super.onDetachedFromWindow()
    }
    private val frameCallback = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            invalidate()
            android.view.Choreographer.getInstance().postFrameCallbackDelayed(this, 33L)
        }
    }

    /** Re-run the shader attach after a property (reach/bend/...) changes at runtime. */
    fun reattach() {
        if (!live) return
        val glass = lens as? Refraction ?: return
        if (width <= 0 || height <= 0) return
        runCatching { glass.attach(this, width, height, density, radiusFor(width.toFloat(), height.toFloat()), reachDp, bendDp, softnessDp, depthEffect, lift) }
            .onFailure { setRenderEffect(null); visibility = GONE }
    }

    private fun radiusFor(w: Float, h: Float): Float {
        val corner = if (cornerDp <= 0f) min(w, h) / 2f else cornerDp * density
        return min(corner, min(w, h) / 2f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val glass = lens as? Refraction ?: return
        if (w <= 0 || h <= 0) return
        runCatching {
            glass.attach(this, w, h, density, radiusFor(w.toFloat(), h.toFloat()), reachDp, bendDp, softnessDp, depthEffect, lift)
        }.onFailure {
            setRenderEffect(null)
            visibility = GONE
        }
    }

    override fun onDraw(canvas: Canvas) {
        val backdrop = source ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || !isAttachedToWindow || !backdrop.isAttachedToWindow) return

        val radius = radiusFor(w, h)
        shape.reset()
        shape.addRoundRect(0f, 0f, w, h, radius, radius, Path.Direction.CW)

        val here = IntArray(2)
        val there = IntArray(2)
        getLocationInWindow(here)
        backdrop.getLocationInWindow(there)

        canvas.save()
        canvas.clipPath(shape)
        canvas.translate((there[0] - here[0]).toFloat(), (there[1] - here[1]).toFloat())
        backdrop.draw(canvas)
        canvas.restore()
    }

    /** The API 33 half: the lens shader and the render effect that feeds it the layer. */
    private class Refraction {
        private val shader = RuntimeShader(GlassBackdropView.REFRACTION)

        fun attach(
            view: View,
            w: Int,
            h: Int,
            density: Float,
            radius: Float,
            reachDp: Float,
            bendDp: Float,
            softnessDp: Float,
            depthEffect: Float,
            lift: Float
        ) {
            shader.setFloatUniform("size", w.toFloat(), h.toFloat())
            shader.setFloatUniform("cornerRadii", floatArrayOf(radius, radius, radius, radius))
            shader.setFloatUniform("refractionHeight", reachDp * density)
            shader.setFloatUniform("refractionAmount", -bendDp * density)
            shader.setFloatUniform("depthEffect", depthEffect)
            shader.setFloatUniform("lift", lift)
            view.setRenderEffect(
                RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(shader, "content"),
                    RenderEffect.createBlurEffect(softnessDp * density, softnessDp * density, Shader.TileMode.CLAMP)
                )
            )
        }
    }

    private companion object {
        /**
         * Rounded-rect refraction, adapted from com.kyant.backdrop's
         * RoundedRectRefractionShaderString (Apache-2.0): pixels near the edge are displaced along
         * the shape's gradient, most at the rim and not at all past [refractionHeight].
         */
        val REFRACTION = """
            uniform shader content;
            uniform float2 size;
            uniform float4 cornerRadii;
            uniform float refractionHeight;
            uniform float refractionAmount;
            uniform float depthEffect;
            uniform float lift;

            float radiusAt(float2 centeredCoord, float4 radii) {
                if (centeredCoord.x >= 0.0) {
                    if (centeredCoord.y <= 0.0) return radii.y;
                    else return radii.z;
                } else {
                    if (centeredCoord.y <= 0.0) return radii.x;
                    else return radii.w;
                }
            }

            float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
                float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
                float outside = length(max(cornerCoord, 0.0)) - radius;
                float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
                return outside + inside;
            }

            float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
                float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
                if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
                    return sign(coord) * normalize(max(cornerCoord, 0.0));
                } else {
                    float gradX = step(cornerCoord.y, cornerCoord.x);
                    return sign(coord) * float2(gradX, 1.0 - gradX);
                }
            }

            float circleMap(float x) {
                return 1.0 - sqrt(1.0 - x * x);
            }

            half4 sampleLifted(float2 coord) {
                half4 c = content.eval(coord);
                return half4(min(c.rgb * lift, half3(1.0)), c.a);
            }

            half4 main(float2 coord) {
                float2 halfSize = size * 0.5;
                float2 centeredCoord = coord - halfSize;
                float radius = radiusAt(centeredCoord, cornerRadii);

                float sd = sdRoundedRect(centeredCoord, halfSize, radius);
                if (-sd >= refractionHeight) {
                    return sampleLifted(coord);
                }
                sd = min(sd, 0.0);

                float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
                float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
                float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));

                float2 refractedCoord = coord + d * grad;
                return sampleLifted(refractedCoord);
            }
        """.trimIndent()
    }
}

/**
 * The readable half of the glass: a light wash over the refracted backdrop, a sheen down the top,
 * one bright highlight sitting just inside the top edge, a soft shade along the bottom and a rim
 * that runs from bright to quiet — the cue that says "a drop of glass" rather than "a grey pill".
 *
 * [lift] brightens all of it: the tab you are on is a raised bubble, the others sit in the bar.
 * Without refraction it thickens and draws the plain capsule the bar had before.
 */
class GlassRimView(context: Context) : View(context) {
    var live = false

    /** Corner radius in dp; zero or less draws a full capsule. */
    var cornerDp = 0f

    /** 0 for the quiet bar, 1 for the raised bubble of the tab you are on. */
    var lift = 0f

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spark = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        color = Color.argb(40, 255, 255, 255)
    }

    // A slowly drifting highlight, so the glass reads as alive instead of a sticker.
    private var phase = 0f
    private var running = false
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (live) {
            running = true
            android.view.Choreographer.getInstance().postFrameCallback(driftCallback)
        }
    }
    override fun onDetachedFromWindow() {
        running = false
        android.view.Choreographer.getInstance().removeFrameCallback(driftCallback)
        super.onDetachedFromWindow()
    }
    private val driftCallback = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            phase += 0.012f
            if (phase > 6.283f) phase -= 6.283f
            invalidate()
            android.view.Choreographer.getInstance().postFrameCallbackDelayed(this, 40L)
        }
    }

    private var gloss: LinearGradient? = null
    private var sparkle: RadialGradient? = null
    private var foot: LinearGradient? = null
    private var rim: LinearGradient? = null

    init {
        isClickable = false
        isFocusable = false
    }

    private fun radiusFor(w: Float, h: Float): Float {
        val corner = if (cornerDp <= 0f) min(w, h) / 2f else cornerDp * density
        return min(corner, min(w, h) / 2f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val height = h.toFloat().coerceAtLeast(1f)
        val width = w.toFloat().coerceAtLeast(1f)
        gloss = LinearGradient(
            0f, 0f, 0f, height * 0.8f,
            intArrayOf(Color.argb(44, 255, 255, 255), Color.argb(10, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        sparkle = RadialGradient(
            width * 0.32f, -height * 0.1f, max(width * 0.55f, 1f),
            intArrayOf(Color.argb(64, 255, 255, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP
        )
        foot = LinearGradient(
            0f, height * 0.42f, 0f, height,
            intArrayOf(Color.TRANSPARENT, Color.argb(40, 0, 0, 0)),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        rim = LinearGradient(
            0f, 0f, width * 0.55f, height,
            intArrayOf(
                Color.argb(190, 255, 255, 255),
                Color.argb(70, 255, 255, 255),
                Color.argb(26, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val radius = radiusFor(w, h)

        if (live) {
            fill.color = Color.argb((26 + 20f * lift).toInt(), 255, 255, 255)
            canvas.drawRoundRect(0f, 0f, w, h, radius, radius, fill)

            sparkle?.let {
                spark.shader = it
                canvas.save()
                canvas.translate(
                    kotlin.math.sin(phase) * (w * 0.06f),
                    kotlin.math.cos(phase * 0.7f) * (h * 0.04f)
                )
                canvas.drawRoundRect(0f, 0f, w, h, radius, radius, spark)
                canvas.restore()
                spark.shader = null
            }
            gloss?.let {
                sheen.shader = it
                canvas.drawRoundRect(0f, 0f, w, h, radius, radius, sheen)
                sheen.shader = null
            }
            foot?.let {
                shade.shader = it
                canvas.drawRoundRect(0f, 0f, w, h, radius, radius, shade)
                shade.shader = null
            }
        } else {
            fill.color = Color.argb((190 + 24f * lift).toInt(), 14, 14, 16)
            canvas.drawRoundRect(0f, 0f, w, h, radius, radius, fill)
            gloss?.let {
                sheen.shader = it
                canvas.drawRoundRect(0f, 0f, w, h, radius, radius, sheen)
                sheen.shader = null
            }
        }

        val glow = rim
        if (live && glow != null) {
            edge.color = Color.WHITE
            edge.alpha = (120 + 60f * lift).toInt().coerceIn(0, 255)
            edge.shader = glow
            canvas.drawRoundRect(0f, 0f, w, h, radius, radius, edge)
            edge.shader = null
        } else {
            edge.color = Color.argb(38, 255, 255, 255)
            canvas.drawRoundRect(0f, 0f, w, h, radius, radius, edge)
        }
    }
}
