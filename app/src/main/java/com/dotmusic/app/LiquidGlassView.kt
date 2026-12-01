package com.dotmusic.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.widget.LinearLayout
import kotlin.math.min

/**
 * Liquid glass, ported from fletchmckee/liquid (Apache-2.0, github.com/FletchMcKee/liquid), which
 * in turn builds on Kyant0's AndroidLiquidGlass. Dot Phone has no Compose, so the same AGSL shader
 * is driven by a plain View: the page behind the bar is drawn into the bar's own layer and the
 * shader bends it at the rim, splits its colours the way a real lens does, tints it, and lights the
 * edge from the shape's own normal.
 *
 * The shader does the shaping too — its anti-aliased alpha is what cuts the capsule out of the
 * layer, so there is no `clipPath` softening the edge into a sticker.
 *
 * Below Android 13, or when a driver refuses the shader, nothing is refracted and this view hides
 * itself; [GlassSheen] still draws the bar's surface, so the capsule never disappears.
 */
class GlassBackdropView(context: Context) : View(context) {
    /** What sits behind the bar — here, the activity's own backdrop. */
    var source: View? = null

    /** Corner radius in dp; zero or less draws a full capsule. */
    var cornerDp = 0f

    /** How far in from the edge the glass bends what is behind it, in dp. */
    var reachDp = 20f

    /** How far that bend pushes the page, in dp. */
    var bendDp = 22f

    /** How wide the lit rim runs, in dp. */
    var rimDp = 2f

    /** Chromatic split at the rim: 0 is plastic, ~0.09 is a drop of glass. */
    var dispersion = 0.09f

    /**
     * Light gathered by the lens. The page behind the bar is near-black, so without a little of
     * this the glass shows nothing but its own rim. This multiplies what is actually there — it
     * does not paint anything in, so an empty page still reads as empty glass.
     */
    var gain = 2.4f

    /** Colour of what sits behind the glass: a touch richer than the page. */
    var saturation = 1.2f

    /** Contrast of what sits behind the glass. */
    var contrast = 1f

    /** A wash over the refracted page, ARGB. Keep it nearly clear or the glass turns to fog. */
    var tint = 0x06ffffff

    /**
     * Frost inside the glass, in dp. Zero keeps the dot grid behind the bar sharp enough to see it
     * bend; anything past a dp or two smears the grid into flat grey and the glass stops looking
     * like it is refracting anything.
     */
    var softnessDp = 0f

    private val density = resources.displayMetrics.density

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
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (live) {
            running = true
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

    /** Re-run the shader attach after a property changes at runtime. */
    fun reattach() {
        if (!live) return
        if (width <= 0 || height <= 0) return
        attach(width, height)
    }

    private fun radiusFor(w: Float, h: Float): Float {
        val corner = if (cornerDp <= 0f) min(w, h) / 2f else cornerDp * density
        return min(corner, min(w, h) / 2f)
    }

    private fun attach(w: Int, h: Int) {
        val glass = lens as? Refraction ?: return
        if (w <= 0 || h <= 0) return
        runCatching {
            glass.attach(
                this, w, h,
                radiusFor(w.toFloat(), h.toFloat()),
                reachDp, bendDp, rimDp, dispersion, gain, saturation, contrast, tint, softnessDp, density
            )
        }.onFailure {
            setRenderEffect(null)
            visibility = GONE
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        attach(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val backdrop = source ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || !isAttachedToWindow || !backdrop.isAttachedToWindow) return

        val here = IntArray(2)
        val there = IntArray(2)
        getLocationInWindow(here)
        backdrop.getLocationInWindow(there)

        // No clip here: the shader cuts the capsule out of this layer with its own anti-aliasing.
        canvas.save()
        canvas.translate((there[0] - here[0]).toFloat(), (there[1] - here[1]).toFloat())
        backdrop.draw(canvas)
        canvas.restore()
    }

    /** The API 33 half: the lens shader and the render effect that feeds it the layer. */
    private class Refraction {
        private val shader = RuntimeShader(GlassBackdropView.LIQUID)

        fun attach(
            view: View,
            w: Int,
            h: Int,
            radius: Float,
            reachDp: Float,
            bendDp: Float,
            rimDp: Float,
            dispersion: Float,
            gain: Float,
            saturation: Float,
            contrast: Float,
            tint: Int,
            softnessDp: Float,
            density: Float
        ) {
            // The shader works in units of the shape's smaller side, the way the original does.
            val unit = min(w, h).toFloat().coerceAtLeast(1f)
            shader.setFloatUniform("size", w.toFloat(), h.toFloat())
            shader.setFloatUniform("cornerRadii", floatArrayOf(radius, radius, radius, radius))
            shader.setFloatUniform("refraction", reachDp * density / unit)
            shader.setFloatUniform("curve", bendDp * density / unit)
            shader.setFloatUniform("edge", rimDp * density / unit)
            shader.setColorUniform("tint", tint)
            shader.setFloatUniform("gain", gain)
            shader.setFloatUniform("saturation", saturation)
            shader.setFloatUniform("dispersion", dispersion)
            shader.setFloatUniform("contrast", contrast)

            val lens = RenderEffect.createRuntimeShaderEffect(shader, "content")
            val blurry = softnessDp * density
            view.setRenderEffect(
                if (blurry < 1f) {
                    lens
                } else {
                    RenderEffect.createChainEffect(
                        lens,
                        RenderEffect.createBlurEffect(blurry, blurry, Shader.TileMode.CLAMP)
                    )
                }
            )
        }
    }

    private companion object {
        /** fletchmckee/liquid's LiquidShader, Apache-2.0, kept as-is except for comment trims. */
        val LIQUID = """
            uniform shader content;
            uniform float2 size;
            uniform float4 cornerRadii;
            uniform float refraction;
            uniform float curve;
            uniform float edge;
            layout(color) uniform half4 tint;
            uniform float gain;
            uniform float saturation;
            uniform float dispersion;
            uniform float contrast;

            const float AA_WIDTH_PX = 1.5;

            float computeSdf(in float2 p, in float2 b, in half4 r) {
                r.xy = (p.x > 0.0) ? r.xy : r.zw;
                r.x = (p.y > 0.0) ? r.x : r.y;
                float2 q = abs(p) - b + r.x;
                return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r.x;
            }

            float2 computeSdfNormal(float2 pos, float2 shapeSize, half4 vr) {
                vr.xy = (pos.x > 0.0) ? vr.xy : vr.zw;
                vr.x = (pos.y > 0.0) ? vr.x : vr.y;
                float r = vr.x;
                float2 w = abs(pos) - (shapeSize - r);
                float2 s = float2(pos.x < 0.0 ? -1.0 : 1.0, pos.y < 0.0 ? -1.0 : 1.0);
                float g = max(w.x, w.y);
                float2 q = max(w, 0.0);
                float l = length(q);
                return s * ((g > 0.0) ? q / l : ((w.x > w.y) ? float2(1.0, 0.0) : float2(0.0, 1.0)));
            }

            half3 applyColorAdjustments(half3 color) {
                // Gather the light that is actually behind the glass, before grading it.
                color = color * gain;
                float lum = dot(color, half3(0.2126, 0.7152, 0.0722));
                color = saturate(mix(half3(lum), color, saturation));
                return saturate((color - 0.5) * contrast + 0.5);
            }

            half4 main(float2 fragCoord) {
                float minDimension = min(size.x, size.y);
                float2 center = size * 0.5;
                float2 shapeCoord = (fragCoord - center) / minDimension;
                float2 shapeSize = size / minDimension;
                float2 halfShapeSize = shapeSize * 0.5;
                half4 shapeVr = half4(cornerRadii);
                float shapeSdf = computeSdf(shapeCoord, halfShapeSize, shapeVr);

                float aaWidth = AA_WIDTH_PX / minDimension;
                if (shapeSdf > aaWidth) {
                    return half4(0.0);
                }

                half4 lensVr = min(shapeVr * 1.5, half4(min(shapeSize.x, shapeSize.y) * 0.5));
                float2 sdfNormal = computeSdfNormal(shapeCoord, halfShapeSize, lensVr);

                half4 fragColor;
                float2 baseCoord = fragCoord;
                if (refraction > 0.0 && curve > 0.0) {
                    float lensDepth = 1.0 - saturate(-shapeSdf / refraction);
                    float distortion = 1.0 - sqrt(1.0 - lensDepth * lensDepth);
                    float normalDisplacement = distortion * -curve * minDimension;
                    baseCoord = fragCoord + normalDisplacement * sdfNormal;
                }

                if (dispersion > 0.0) {
                    float2 distFromCenter = (fragCoord - center) / size;
                    float2 aberration = dispersion * distFromCenter * distFromCenter * distFromCenter * minDimension;
                    float2 coordR = baseCoord - aberration;
                    float2 coordG = baseCoord;
                    float2 coordB = baseCoord + aberration;

                    float2 shapeCoordR = (coordR - center) / minDimension;
                    float2 shapeCoordB = (coordB - center) / minDimension;
                    bool validR = computeSdf(shapeCoordR, halfShapeSize, shapeVr) <= 0.0;
                    bool validB = computeSdf(shapeCoordB, halfShapeSize, shapeVr) <= 0.0;
                    half4 colorG = content.eval(coordG);
                    half4 colorR = validR ? content.eval(coordR) : colorG;
                    half4 colorB = validB ? content.eval(coordB) : colorG;
                    fragColor = half4(colorR.r, colorG.g, colorB.b, colorG.a);
                } else {
                    fragColor = content.eval(baseCoord);
                }

                if (fragColor.a <= 0.0) {
                    fragColor = content.eval(fragCoord);
                }

                fragColor.rgb = applyColorAdjustments(fragColor.rgb);
                fragColor.rgb = mix(fragColor.rgb, tint.rgb, tint.a);

                float edgeSmooth = smoothstep(-edge, 0.0, shapeSdf);
                float2 lightDirection = float2(-0.15, -0.15);
                float nDotL = abs(dot(sdfNormal, lightDirection));
                float edgeLighting = edgeSmooth * nDotL;
                fragColor.rgb += edgeLighting;

                float aaAlpha = 1.0 - smoothstep(-aaWidth * 0.5, aaWidth * 0.5, shapeSdf);
                return fragColor * aaAlpha;
            }
        """.trimIndent()
    }
}

/**
 * The lit half of a glass surface. Refraction can only bend what is behind it, and behind the bar
 * there is a near-black page, so the lens alone has nothing to show. This paints the surface
 * itself: a whisper of white fill that pools at the top, a rim brightest along the top-left and
 * fading away at the bottom, and one soft specular smear where the light lands.
 */
internal class GlassSurface(context: Context) {
    private val d = context.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * d
    }
    private val specular = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrim = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val edge = Path()
    private val box = RectF()
    private val edgeBox = RectF()
    private var built = false

    fun shape(w: Int, h: Int, radiusPx: Float) {
        if (w <= 0 || h <= 0) return
        val radius = min(radiusPx, min(w, h) / 2f).coerceAtLeast(1f)
        box.set(0f, 0f, w.toFloat(), h.toFloat())
        shape.reset()
        shape.addRoundRect(box, radius, radius, Path.Direction.CW)
        // The rim is a centred stroke, so its own path is pulled in by half of it; otherwise the
        // view's clip eats the outer half and the lit edge turns into a dim smudge.
        val half = rim.strokeWidth / 2f
        edgeBox.set(half, half, w - half, h - half)
        edge.reset()
        edge.addRoundRect(
            edgeBox,
            (radius - half).coerceAtLeast(0f),
            (radius - half).coerceAtLeast(0f),
            Path.Direction.CW
        )
        fill.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(
                Color.argb(44, 255, 255, 255),
                Color.argb(14, 255, 255, 255),
                Color.argb(6, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        rim.shader = LinearGradient(
            0f, 0f, w * 0.55f, h.toFloat(),
            intArrayOf(
                Color.argb(150, 255, 255, 255),
                Color.argb(52, 255, 255, 255),
                Color.argb(16, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP
        )
        specular.shader = RadialGradient(
            w * 0.24f, -h * 0.25f, h * 1.9f,
            intArrayOf(Color.argb(64, 255, 255, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP
        )
        built = true
    }

    /**
     * Smoked glass: a near-black wash inside the shape, drawn under the fill and rim. Cards that
     * carry text sit over a moving portrait, so they need to settle what is behind them without
     * losing the glass — the rim and the specular still come through.
     */
    fun drawScrim(canvas: Canvas, alpha: Int) {
        if (!built || alpha <= 0) return
        scrim.color = Color.argb(alpha, 6, 6, 8)
        canvas.drawPath(shape, scrim)
    }

    fun draw(canvas: Canvas) {
        if (!built) return
        val w = box.width()
        val h = box.height()
        canvas.save()
        canvas.clipPath(shape)
        canvas.drawRect(box, fill)
        canvas.drawCircle(w * 0.24f, -h * 0.25f, h * 1.9f, specular)
        canvas.restore()
        canvas.drawPath(edge, rim)
    }
}

/** The dock's lit surface, as a view that can sit over the refraction. */
class GlassSheen(context: Context) : View(context) {
    /** Corner radius in dp; zero or less draws a full capsule. */
    var cornerDp = 0f

    private val d = resources.displayMetrics.density
    private val surface = GlassSurface(context)

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val corner = if (cornerDp <= 0f) min(w, h) / 2f else cornerDp * d
        surface.shape(w, h, corner)
    }

    override fun onDraw(canvas: Canvas) {
        surface.draw(canvas)
    }
}

/**
 * A card that is itself a pane of glass rather than a flat fill, so a sheet over the page lets the
 * page's dots pass under its rim. Children draw above it; the surface is painted in onDraw.
 */
class GlassPanel(context: Context) : LinearLayout(context) {
    var cornerDp = 26f

    /** How much dark wash sits inside the glass: enough for text over a bright portrait. */
    var scrim = 0

    private val d = resources.displayMetrics.density
    private val surface = GlassSurface(context)

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        surface.shape(w, h, cornerDp * d)
    }

    override fun onDraw(canvas: Canvas) {
        surface.drawScrim(canvas, scrim)
        surface.draw(canvas)
    }
}
