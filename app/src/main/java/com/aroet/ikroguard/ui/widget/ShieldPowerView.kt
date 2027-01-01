package com.aroet.ikroguard.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.aroet.ikroguard.R
import com.aroet.ikroguard.data.model.ProtectionStatus

/** The dashboard hero: a refined shield with soft ambient glow and animated check mark. */
class ShieldPowerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val shield = Path()
    private val innerShield = Path()
    private val check = Path()
    private val partial = Path()
    private val measure = PathMeasure()
    private val powerIcon = ContextCompat.getDrawable(context, R.drawable.ic_power)?.mutate()
    private var phase = 0f
    private var fill = 0f
    private var loop: ValueAnimator? = null
    private var filler: ValueAnimator? = null

    private var cachedWidth = 0
    private var cachedHeight = 0
    private var glowShader: RadialGradient? = null
    private var busyGlowShader: RadialGradient? = null
    private var fillShader: LinearGradient? = null

    var status: ProtectionStatus = ProtectionStatus.DISCONNECTED
        set(value) {
            if (field == value) return
            field = value
            contentDescription = context.getString(
                when (value) {
                    ProtectionStatus.PROTECTED -> R.string.cd_power_on
                    ProtectionStatus.CONNECTING -> R.string.cd_power_connecting
                    else -> R.string.cd_power_off
                }
            )
            filler?.cancel()
            filler = ValueAnimator.ofFloat(fill, if (value == ProtectionStatus.PROTECTED) 1f else 0f).apply {
                duration = 620L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener {
                    fill = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
            updateLoop()
        }

    init {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.cd_power_off)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = (184 * resources.displayMetrics.density).toInt()
        val size = minOf(resolveSize(desired, widthMeasureSpec), resolveSize(desired, heightMeasureSpec))
        setMeasuredDimension(size, size)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders(w, h)
    }

    private fun rebuildShaders(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        cachedWidth = w
        cachedHeight = h
        val cx = w / 2f
        val cy = h / 2f
        val u = minOf(w, h) / 100f
        val primary = ContextCompat.getColor(context, R.color.ik_primary)
        val glow = ContextCompat.getColor(context, R.color.ik_primary_glow)
        val warning = ContextCompat.getColor(context, R.color.ik_warning)

        glowShader = RadialGradient(
            cx, cy, u * 48f,
            intArrayOf(withAlpha(glow, 68), withAlpha(primary, 18), 0x00000000),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        busyGlowShader = RadialGradient(
            cx, cy, u * 46f,
            intArrayOf(withAlpha(warning, 60), withAlpha(warning, 14), 0x00000000),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        fillShader = LinearGradient(
            cx, cy - 28f * u, cx, cy + 30f * u,
            glow, primary,
            Shader.TileMode.CLAMP
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateLoop()
    }

    override fun onDetachedFromWindow() {
        loop?.cancel()
        loop = null
        filler?.end()
        super.onDetachedFromWindow()
    }

    private fun updateLoop() {
        val needed = status == ProtectionStatus.PROTECTED || status == ProtectionStatus.CONNECTING
        if (needed && isAttachedToWindow) {
            if (loop == null) loop = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 3200L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    phase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            loop?.cancel()
            loop = null
            phase = 0f
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> animate().scaleX(0.94f).scaleY(0.94f).setDuration(90L).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                animate().scaleX(1f).scaleY(1f).setDuration(180L).start()
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        return super.performClick()
    }

    override fun onDraw(canvas: Canvas) {
        if (width != cachedWidth || height != cachedHeight) {
            rebuildShaders(width, height)
        }
        val cx = width / 2f
        val cy = height / 2f
        val u = minOf(width, height) / 100f
        val on = status == ProtectionStatus.PROTECTED
        val busy = status == ProtectionStatus.CONNECTING

        val primaryColor = ContextCompat.getColor(context, R.color.ik_primary)
        val warningColor = ContextCompat.getColor(context, R.color.ik_warning)
        val outlineColor = ContextCompat.getColor(context, R.color.ik_outline)
        val textTertiaryColor = ContextCompat.getColor(context, R.color.ik_text_tertiary)
        val surfaceColor = ContextCompat.getColor(context, R.color.ik_surface)
        val accent = if (busy) warningColor else primaryColor

        // Ambient radial glow behind the shield
        if (on || busy) {
            paint.style = Paint.Style.FILL
            paint.shader = if (busy) busyGlowShader else glowShader
            canvas.drawCircle(cx, cy, u * 48f, paint)
            paint.shader = null
        }

        // Soft circular backdrop ring
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = u * 0.7f
        for (i in 0..2) {
            val p = if (on || busy) (phase + i / 3f) % 1f else i / 3f
            val alpha = if (on || busy) ((1f - p) * 90).toInt() else ((1f - p) * 55).toInt()
            paint.color = withAlpha(if (on || busy) accent else outlineColor, alpha)
            canvas.drawCircle(cx, cy, u * (31f + 17f * p), paint)
        }

        // Crisp subtle plate behind the shield when off
        if (!on && !busy) {
            paint.style = Paint.Style.FILL
            paint.color = withAlpha(surfaceColor, 180)
            canvas.drawCircle(cx, cy, u * 35f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = u * 0.75f
            paint.color = withAlpha(outlineColor, 150)
            canvas.drawCircle(cx, cy, u * 35f, paint)
        }

        buildShieldPath(shield, cx, cy, u, 1f)
        buildShieldPath(innerShield, cx, cy, u, 0.88f)

        // Base shield surface
        paint.style = Paint.Style.FILL
        paint.color = if (on) withAlpha(primaryColor, 34) else surfaceColor
        canvas.drawPath(shield, paint)

        // Rising gradient fill when active
        if (fill > 0.005f) {
            canvas.save()
            canvas.clipPath(shield)
            paint.shader = fillShader
            canvas.drawRect(0f, cy + 30f * u - 60f * u * fill, width.toFloat(), cy + 30f * u, paint)
            paint.shader = null
            canvas.restore()
        }

        // Outer rim
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = u * 1.45f
        paint.color = if (on || busy) accent else outlineColor
        canvas.drawPath(shield, paint)

        // Subtle inner highlight rim
        if (on) {
            paint.strokeWidth = u * 0.65f
            paint.color = withAlpha(0xFFFFFFFF.toInt(), 58)
            canvas.drawPath(innerShield, paint)
        }

        if (on) {
            check.reset()
            check.moveTo(cx - 8.5f * u, cy + 0.5f * u)
            check.lineTo(cx - 2f * u, cy + 7f * u)
            check.lineTo(cx + 10.5f * u, cy - 6.5f * u)
            measure.setPath(check, false)
            partial.reset()
            measure.getSegment(0f, measure.length * fill, partial, true)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = u * 3.8f
            paint.color = ContextCompat.getColor(context, R.color.ik_on_primary)
            canvas.drawPath(partial, paint)
        } else {
            powerIcon?.let {
                val half = (9.5f * u).toInt()
                it.setBounds(cx.toInt() - half, cy.toInt() - half, cx.toInt() + half, cy.toInt() + half)
                it.setTint(if (busy) warningColor else textTertiaryColor)
                it.draw(canvas)
            }
        }
    }

    private fun buildShieldPath(path: Path, cx: Float, cy: Float, u: Float, scale: Float) {
        val s = u * scale
        path.reset()
        path.moveTo(cx, cy - 27f * s)
        path.lineTo(cx + 22f * s, cy - 18.5f * s)
        path.lineTo(cx + 22f * s, cy)
        path.cubicTo(cx + 22f * s, cy + 14.5f * s, cx + 12.5f * s, cy + 23f * s, cx, cy + 29f * s)
        path.cubicTo(cx - 12.5f * s, cy + 23f * s, cx - 22f * s, cy + 14.5f * s, cx - 22f * s, cy)
        path.lineTo(cx - 22f * s, cy - 18.5f * s)
        path.close()
    }

    private fun withAlpha(color: Int, alpha: Int) =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
}
