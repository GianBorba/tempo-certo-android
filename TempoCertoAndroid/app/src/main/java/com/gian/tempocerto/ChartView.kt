package com.gian.tempocerto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.max

class ChartView(context: Context, private val hours: List<HourForecast>) : View(context) {

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B9D2EE")
        textAlign = Paint.Align.CENTER
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3A5A80")
        strokeWidth = 2f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (hours.isEmpty()) return
        val density = resources.displayMetrics.density
        textPaint.textSize = 11f * density
        val labelHeight = 18f * density
        val topPadding = 16f * density
        val chartHeight = height - labelHeight - topPadding
        val baseline = topPadding + chartHeight
        val maxMM = max(5.0, hours.maxOf { it.precipitationMM })
        val slot = width.toFloat() / hours.size
        val barWidth = slot * 0.62f

        canvas.drawLine(0f, baseline, width.toFloat(), baseline, linePaint)

        hours.forEachIndexed { index, hour ->
            val centerX = slot * index + slot / 2f
            val barHeight = (hour.precipitationMM / maxMM).toFloat() * chartHeight
            barPaint.color = when {
                hour.precipitationMM >= 10 -> Color.parseColor("#E5484D")
                hour.precipitationMM >= 2.5 -> Color.parseColor("#F5A524")
                hour.precipitationMM > 0 -> Color.parseColor("#4DA3FF")
                else -> Color.parseColor("#24425F")
            }
            val rect = RectF(
                centerX - barWidth / 2f,
                baseline - max(barHeight, 3f * density),
                centerX + barWidth / 2f,
                baseline
            )
            canvas.drawRoundRect(rect, 4f * density, 4f * density, barPaint)

            if (hour.precipitationMM >= 1) {
                canvas.drawText(
                    Fmt.mm(hour.precipitationMM),
                    centerX,
                    rect.top - 4f * density,
                    textPaint
                )
            }
            if (index % 3 == 0) {
                canvas.drawText(
                    Fmt.hour(hour.time),
                    centerX,
                    height - 4f * density,
                    textPaint
                )
            }
        }
    }
}
