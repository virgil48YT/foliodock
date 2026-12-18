package app.foliodock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.annotation.TargetApi
import kotlin.math.abs

/**
 * Minimal velocity-aware damped spring solver (zero external dependencies).
 * Gives Liquid Glass elements iOS-like momentum, bounce, and smooth interruption.
 */
class SpringValue(initial: Float, var stiffness: Float = 380f, var damping: Float = 28f) {
    var value: Float = initial
    var target: Float = initial
    var velocity: Float = 0f

    fun snapTo(v: Float) {
        value = v
        target = v
        velocity = 0f
    }

    /** Advance simulation by [dtSeconds]. Returns true while still moving. */
    fun step(dtSeconds: Float): Boolean {
        val dt = dtSeconds.coerceIn(0.001f, 0.032f)
        val displacement = value - target
        val force = -stiffness * displacement - damping * velocity
        velocity += force * dt
        value += velocity * dt
        return if (abs(value - target) < 0.001f && abs(velocity) < 0.01f) {
            value = target
            velocity = 0f
            false
        } else {
            true
        }
    }
}

/**
 * Ambient obsidian backdrop with very subtle deep indigo/cyan/slate glass orbs so
 * blurred & refracted Liquid Glass surfaces visibly breathe even over dark content.
 */
class AmbientGlassDrawable : Drawable() {
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return

        basePaint.shader = LinearGradient(
            0f, 0f, w * 0.4f, h,
            intArrayOf(
                Color.rgb(11, 15, 24),
                Color.rgb(6, 8, 13),
                Color.rgb(5, 7, 11),
                Color.rgb(10, 13, 22)
            ),
            floatArrayOf(0f, 0.35f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(b, basePaint)

        // Subtle sapphire orb near upper-right behind header
        orbPaint.shader = RadialGradient(
            w * 0.84f, h * 0.14f, w * 0.62f,
            intArrayOf(Color.argb(46, 56, 112, 210), Color.argb(0, 56, 112, 210)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(b, orbPaint)

        // Subtle teal-blue orb near lower-left behind floating dock
        orbPaint.shader = RadialGradient(
            w * 0.18f, h * 0.86f, w * 0.58f,
            intArrayOf(Color.argb(42, 42, 132, 186), Color.argb(0, 42, 132, 186)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(b, orbPaint)

        // Very faint slate-violet orb mid-right
        orbPaint.shader = RadialGradient(
            w * 0.86f, h * 0.78f, w * 0.48f,
            intArrayOf(Color.argb(34, 108, 86, 188), Color.argb(0, 108, 86, 188)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(b, orbPaint)
    }

    override fun setAlpha(alpha: Int) {
        basePaint.alpha = alpha
        orbPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        basePaint.colorFilter = colorFilter
        orbPaint.colorFilter = colorFilter
    }

    @Deprecated("Required override for Drawable")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/**
 * Real-time GPU backdrop blur (API 31+) + AGSL curved-glass lens refraction (API 33+).
 *
 * Captures a sibling [sourceView] (never a parent/ancestor, so zero recursion) into a
 * hardware [RenderNode], applies Gaussian blur, and chains a custom AGSL shader for
 * edge warping, faint rim chromatic dispersion, and Fresnel specular light.
 */
class GlassBackdropRenderer(private val targetView: View) {
    private var sourceView: View? = null
    private var dirty = true
    private val clipPath = Path()
    private val srcLoc = IntArray(2)
    private val dstLoc = IntArray(2)

    private val api31: Any? = if (Build.VERSION.SDK_INT >= 31) Api31Holder() else null
    private val api33: Any? = if (Build.VERSION.SDK_INT >= 33) Api33Holder() else null
    private val ambient = AmbientGlassDrawable()

    var blurRadius = 26f
    var lensCenterX = 0f
    var lensWidth = 80f
    var lensStrength = 0f
    var lightShift = 0f

    fun bindSource(source: View?) {
        sourceView = source
        dirty = true
    }

    fun markDirty() {
        dirty = true
    }

    fun drawBackdrop(canvas: Canvas, rect: RectF, radius: Float): Boolean {
        val src = sourceView ?: return false
        if (!canvas.isHardwareAccelerated || Build.VERSION.SDK_INT < 31) return false
        if (src.width <= 0 || src.height <= 0 || rect.width() <= 0f || rect.height() <= 0f) return false
        val holder31 = api31 as? Api31Holder ?: return false
        return try {
            val w = targetView.width
            val h = targetView.height
            if (w <= 0 || h <= 0) return false
            if (dirty || holder31.width != w || holder31.height != h) {
                src.getLocationInWindow(srcLoc)
                targetView.getLocationInWindow(dstLoc)
                val offsetX = (srcLoc[0] - dstLoc[0]).toFloat()
                val offsetY = (srcLoc[1] - dstLoc[1]).toFloat()
                holder31.record(src, ambient, w, h, offsetX, offsetY)
                dirty = false
            }
            val effect = if (Build.VERSION.SDK_INT >= 33) {
                (api33 as? Api33Holder)?.buildEffect(
                    blurRadius, rect.left, rect.top, rect.width(), rect.height(),
                    radius, lensCenterX, lensWidth, lensStrength, lightShift
                ) ?: holder31.blurEffect(blurRadius)
            } else {
                holder31.blurEffect(blurRadius)
            }
            holder31.applyEffect(effect)
            clipPath.reset()
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
            val save = canvas.save()
            canvas.clipPath(clipPath)
            holder31.draw(canvas)
            canvas.restoreToCount(save)
            true
        } catch (_: Throwable) {
            false
        }
    }

    @TargetApi(31)
    private class Api31Holder {
        private val node = RenderNode("FolioDockGlassBackdrop")
        private var cachedBlurRadius = -1f
        private var cachedBlur: RenderEffect? = null
        var width = 0
            private set
        var height = 0
            private set

        fun record(src: View, ambient: Drawable, w: Int, h: Int, offsetX: Float, offsetY: Float) {
            width = w
            height = h
            node.setPosition(0, 0, w, h)
            val rec = node.beginRecording(w, h)
            try {
                // Opaque ambient base guarantees clean premultiplied alpha + visible orbs inside AGSL
                ambient.setBounds(0, 0, src.width.coerceAtLeast(w), src.height.coerceAtLeast(h))
                rec.save()
                rec.translate(offsetX, offsetY)
                ambient.draw(rec)
                src.draw(rec)
                rec.restore()
            } finally {
                node.endRecording()
            }
        }

        fun blurEffect(radius: Float): RenderEffect {
            if (cachedBlur == null || cachedBlurRadius != radius) {
                cachedBlur = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
                cachedBlurRadius = radius
            }
            return cachedBlur!!
        }

        fun applyEffect(effect: RenderEffect?) {
            node.setRenderEffect(effect)
        }

        fun draw(canvas: Canvas) {
            canvas.drawRenderNode(node)
        }
    }

    @TargetApi(33)
    private class Api33Holder {
        private var shader: RuntimeShader? = try {
            RuntimeShader(AGSL_LIQUID_GLASS)
        } catch (_: Throwable) {
            null
        }
        private var cachedBlurRadius = -1f
        private var cachedBlur: RenderEffect? = null

        fun buildEffect(
            blurRadius: Float,
            originX: Float,
            originY: Float,
            sizeW: Float,
            sizeH: Float,
            cornerRadius: Float,
            lensCenterX: Float,
            lensWidth: Float,
            lensStrength: Float,
            lightShift: Float
        ): RenderEffect? {
            val s = shader ?: return null
            if (cachedBlur == null || cachedBlurRadius != blurRadius) {
                cachedBlur = RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.CLAMP)
                cachedBlurRadius = blurRadius
            }
            val blur = cachedBlur ?: return null
            s.setFloatUniform("uOrigin", originX, originY)
            s.setFloatUniform("uSize", sizeW, sizeH)
            s.setFloatUniform("uRadius", cornerRadius)
            s.setFloatUniform("uLensCenterX", lensCenterX)
            s.setFloatUniform("uLensWidth", lensWidth)
            s.setFloatUniform("uLensStrength", lensStrength)
            s.setFloatUniform("uLightShift", lightShift)
            val glass = RenderEffect.createRuntimeShaderEffect(s, "content")
            return RenderEffect.createChainEffect(glass, blur)
        }

        companion object {
            private const val AGSL_LIQUID_GLASS = """
                uniform shader content;
                uniform float2 uOrigin;
                uniform float2 uSize;
                uniform float uRadius;
                uniform float uLensCenterX;
                uniform float uLensWidth;
                uniform float uLensStrength;
                uniform float uLightShift;

                float sdRoundBox(float2 p, float2 b, float r) {
                    float2 q = abs(p) - b + float2(r);
                    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
                }

                half4 main(float2 fragCoord) {
                    float2 local = fragCoord - uOrigin;
                    float2 halfSize = max(uSize * 0.5, float2(1.0));
                    float2 p = local - halfSize;
                    float r = clamp(uRadius, 1.0, min(halfSize.x, halfSize.y));
                    float d = sdRoundBox(p, halfSize, r);

                    float edgeDist = max(-d, 0.0);
                    float bevel = clamp(1.0 - edgeDist / max(r * 0.72, 12.0), 0.0, 1.0);
                    float bevelSq = bevel * bevel;

                    float2 dir = p / max(length(p), 1.0);
                    float2 refractOffset = dir * bevelSq * 10.5;

                    float lensDx = (local.x - uLensCenterX) / max(uLensWidth * 0.5, 14.0);
                    float lensDy = (local.y - halfSize.y) / max(halfSize.y, 12.0);
                    float lensFalloff = clamp(1.0 - (lensDx * lensDx * 0.72 + lensDy * lensDy * 0.65), 0.0, 1.0);
                    float2 lensWarp = float2(lensDx, lensDy) * (-lensFalloff * (1.0 - lensFalloff) * 16.0 * uLensStrength);

                    float2 sampleBase = fragCoord - refractOffset + lensWarp;

                    float chroma = bevelSq * 1.5;
                    float2 cShift = dir * chroma;
                    half cr = content.eval(sampleBase + cShift).r;
                    half cg = content.eval(sampleBase).g;
                    half cb = content.eval(sampleBase - cShift).b;
                    half3 rgb = half3(cr, cg, cb);

                    // Subtle frosted lift + cool glass tint
                    rgb = rgb * half(1.08) + half3(0.032, 0.042, 0.064);

                    // Directional Fresnel rim + shifting specular gleam
                    float lightX = (local.x / max(uSize.x, 1.0)) - (0.5 + uLightShift * 0.28);
                    float topBand = clamp(1.0 - local.y / max(uSize.y * 0.48, 8.0), 0.0, 1.0);
                    float botBand = clamp((local.y - uSize.y * 0.52) / max(uSize.y * 0.48, 8.0), 0.0, 1.0);
                    float gleam = exp(-(lightX * lightX) * 6.5);
                    float fresnel = bevelSq * bevel * (0.18 * topBand + 0.10 * botBand + 0.08 * gleam);
                    rgb += half3(half(fresnel * 0.94), half(fresnel * 0.99), half(fresnel * 1.10));

                    return half4(clamp(rgb, half3(0.0), half3(1.0)), half(1.0));
                }
            """
        }
    }
}

/**
 * Reusable frosted/refractive glass top header container for Liquid Glass mode.
 * Draws the real blurred & refracted sibling backdrop beneath the header bar.
 */
class GlassHeaderFrame(context: Context) : android.widget.FrameLayout(context) {
    private val backdrop = GlassBackdropRenderer(this)
    private val rect = RectF()
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * context.resources.displayMetrics.density
    }

    init {
        setWillNotDraw(!AppTheme.isGlass)
        if (!AppTheme.isGlass) {
            setBackgroundColor(AppTheme.headerBg)
        }
    }

    fun bindBackdrop(source: View?) {
        if (AppTheme.isGlass) {
            backdrop.bindSource(source)
            invalidate()
        }
    }

    fun notifyBackdropChanged() {
        if (AppTheme.isGlass) {
            backdrop.markDirty()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (!AppTheme.isGlass) {
            super.onDraw(canvas)
            return
        }
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = 0f
        rect.set(0f, 0f, w, h)
        backdrop.blurRadius = 24f
        val drewReal = backdrop.drawBackdrop(canvas, rect, r)
        if (!drewReal) {
            tintPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(Color.argb(225, 14, 19, 30), Color.argb(195, 10, 14, 22)),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, tintPaint)
        } else {
            tintPaint.shader = null
            tintPaint.color = Color.argb(115, 10, 14, 22)
            canvas.drawRect(rect, tintPaint)
        }
        borderPaint.color = Color.argb(46, 255, 255, 255)
        canvas.drawLine(0f, h - borderPaint.strokeWidth * 0.5f, w, h - borderPaint.strokeWidth * 0.5f, borderPaint)
    }
}
