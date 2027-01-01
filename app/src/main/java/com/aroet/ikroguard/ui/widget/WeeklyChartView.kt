package com.aroet.ikroguard.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.aroet.ikroguard.R
import com.aroet.ikroguard.util.Formatters

/** Clean 7-bar weekly chart styled with Inter sans-serif. Today is highlighted. */
class WeeklyChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var values = LongArray(7)
    private var labels: List<String> = List(7) { "" }
    private var grow = 1f

    private val density = resources.displayMetrics.density
    private val fontMedium = ResourcesCompat.getFont(context, R.font.figtree_medium)
    private val fontRegular = ResourcesCompat.getFont(context, R.font.figtree_regular)

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val baselinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = density * 1f
        color = ContextCompat.getColor(context, R.color.ik_outline)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
        typeface = fontMedium
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10.5f, resources.displayMetrics)
        typeface = fontRegular
    }
    private val rect = RectF()

    private val colorBar = ContextCompat.getColor(context, R.color.ik_primary_container)
    private val colorBarEmpty = ContextCompat.getColor(context, R.color.ik_surface_high)
    private val colorBarToday = ContextCompat.getColor(context, R.color.ik_primary)
    private val colorLabel = ContextCompat.getColor(context, R.color.ik_text_tertiary)
    private val colorLabelToday = ContextCompat.getColor(context, R.color.ik_text)
    private val colorValue = ContextCompat.getColor(context, R.color.ik_text_secondary)

    private var animator: ValueAnimator? = null

    fun setData(newValues: LongArray, newLabels: List<String>) {
        if (newValues.size != 7 || newLabels.size != 7) return
        val changed = !values.contentEquals(newValues)
        values = newValues.copyOf()
        labels = newLabels
        if (changed) {
            animator?.cancel()
            animator = ValueAnimator.ofFloat(0.15f, 1f).apply {
                duration = 460L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    grow = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredHeight = (104 * density).toInt()
        setMeasuredDimension(
            resolveSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val labelArea = 22f * density
        val valueArea = 18f * density
        val chartTop = valueArea
        val chartBottom = h - labelArea
        val chartHeight = chartBottom - chartTop
        if (chartHeight <= 0f) return

        // Subtle baseline separator
        baselinePaint.alpha = 110
        canvas.drawLine(0f, chartBottom, w, chartBottom, baselinePaint)

        val slot = w / 7f
        val barWidth = (slot * 0.42f).coerceAtMost(24f * density)
        val minBar = 5f * density
        val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)

        for (i in 0 until 7) {
            val isToday = i == 6
            val centerX = slot * i + slot / 2f
            val ratio = values[i].toFloat() / max.toFloat()
            val barHeight = (minBar + (chartHeight - minBar) * ratio) * grow
            val top = chartBottom - barHeight

            barPaint.color = when {
                isToday -> colorBarToday
                values[i] > 0L -> colorBar
                else -> colorBarEmpty
            }
            val radius = barWidth / 2.2f
            rect.set(centerX - barWidth / 2f, top, centerX + barWidth / 2f, chartBottom - density)
            canvas.drawRoundRect(rect, radius, radius, barPaint)

            if (values[i] > 0 && grow > 0.92f) {
                valuePaint.color = if (isToday) colorLabelToday else colorValue
                valuePaint.typeface = if (isToday) fontMedium else fontRegular
                canvas.drawText(Formatters.compactCount(values[i]), centerX, top - 5f * density, valuePaint)
            }

            labelPaint.color = if (isToday) colorLabelToday else colorLabel
            canvas.drawText(labels[i], centerX, h - 5f * density, labelPaint)
        }
    }
}
