package com.dotmusic.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import kotlin.math.min

/**
 * Liquid glass, the way Kyant0's Backdrop library (Apache-2.0, github.com/Kyant0/AndroidLiquidGlass)
 * does it, rebuilt for Views because Dot Phone has no Compose: the backdrop behind the bar is drawn
 * into the bar's own layer, blurred, then bent through a rounded-rect refraction shader, and a
 * translucent surface keeps the labels readable.
 *
 * Everything degrades quietly: below Android 13, or when a driver refuses the shader, nothing is
 * refracted and the rim alone draws the capsule the bar had before.
 */
class GlassBackdropView(context: Context) : View(context) {
    /** What sits behind the bar — here, the activity's own backdrop. */
    var source: View? = null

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

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val glass = lens as? Refraction ?: return
        if (w <= 0 || h <= 0) return
        runCatching { glass.attach(this, w, h, density) }.onFailure {
            setRenderEffect(null)
            visibility = GONE
        }
    }

    override fun onDraw(canvas: Canvas) {
        val backdrop = source ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || !isAttachedToWindow || !backdrop.isAttachedToWindow) return

        val radius = min(w, h) / 2f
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

        fun attach(view: View, w: Int, h: Int, density: Float) {
            val radius = min(w, h) / 2f
            shader.setFloatUniform("size", w.toFloat(), h.toFloat())
            shader.setFloatUniform("cornerRadii", floatArrayOf(radius, radius, radius, radius))
            shader.setFloatUniform("refractionHeight", 16f * density)
            shader.setFloatUniform("refractionAmount", -13f * density)
            shader.setFloatUniform("depthEffect", 0f)
            view.setRenderEffect(
                RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(shader, "content"),
                    RenderEffect.createBlurEffect(7f * density, 7f * density, Shader.TileMode.CLAMP)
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

            half4 main(float2 coord) {
                float2 halfSize = size * 0.5;
                float2 centeredCoord = coord - halfSize;
                float radius = radiusAt(centeredCoord, cornerRadii);

                float sd = sdRoundedRect(centeredCoord, halfSize, radius);
                if (-sd >= refractionHeight) {
                    return content.eval(coord);
                }
                sd = min(sd, 0.0);

                float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
                float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
                float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));

                float2 refractedCoord = coord + d * grad;
                return content.eval(refractedCoord);
            }
        """.trimIndent()
    }
}

/**
 * The readable half of the glass: one translucent tone over the refracted backdrop, a sheen down
 * the top, and a single hairline edge. Without refraction it thickens and draws the plain capsule.
 */
class GlassRimView(context: Context) : View(context) {
    var live = false

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        color = Color.argb(38, 255, 255, 255)
    }
    private var gloss: LinearGradient? = null

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val height = h.toFloat().coerceAtLeast(1f)
        gloss = LinearGradient(
            0f, 0f, 0f, height * 0.62f,
            intArrayOf(Color.argb(22, 255, 255, 255), Color.argb(5, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val radius = min(w, h) / 2f

        fill.color = if (live) Color.argb(92, 12, 12, 15) else Color.argb(190, 14, 14, 16)
        canvas.drawRoundRect(0f, 0f, w, h, radius, radius, fill)

        gloss?.let {
            sheen.shader = it
            canvas.drawRoundRect(0f, 0f, w, h, radius, radius, sheen)
            sheen.shader = null
        }
        canvas.drawRoundRect(0f, 0f, w, h, radius, radius, edge)
    }
}
