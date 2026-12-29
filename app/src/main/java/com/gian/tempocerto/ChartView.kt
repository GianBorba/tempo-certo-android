package com.gian.tempocerto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.max

class ChartView(context: Context, private val hours: List<HourForecast>) : View(context) {

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C7D8EE")
        textAlign = Paint.Align.CENTER
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#26FFFFFF")
        strokeWidth = 1.5f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (hours.isEmpty()) return
        val density = resources.displayMetrics.density
        textPaint.textSize = 11f * density
        val labelHeight = 20f * density
        val topPadding = 18f * density
        val chartHeight = height - labelHeight - topPadding
        val baseline = topPadding + chartHeight
        val maxMM = max(5.0, hours.maxOf { it.precipitationMM })
        val slot = width.toFloat() / hours.size
        val barWidth = slot * 0.58f

        for (fraction in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val y = baseline - chartHeight * fraction
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
        }

        hours.forEachIndexed { index, hour ->
            val centerX = slot * index + slot / 2f
            val barHeight = (hour.precipitationMM / maxMM).toFloat() * chartHeight
            val top = baseline - max(barHeight, 3f * density)
            val colors = when {
                hour.precipitationMM >= 10 ->
                    intArrayOf(Color.parseColor("#FF7A7E"), Color.parseColor("#E5484D"))
                hour.precipitationMM >= 2.5 ->
                    intArrayOf(Color.parseColor("#FFC65C"), Color.parseColor("#F5A524"))
                hour.precipitationMM > 0 ->
                    intArrayOf(Color.parseColor("#7FC4FF"), Color.parseColor("#2E7FE8"))
                else ->
                    intArrayOf(Color.parseColor("#33506E"), Color.parseColor("#24425F"))
            }
            barPaint.shader = LinearGradient(
                centerX, top, centerX, baseline, colors[0], colors[1], Shader.TileMode.CLAMP
            )
            val rect = RectF(centerX - barWidth / 2f, top, centerX + barWidth / 2f, baseline)
            canvas.drawRoundRect(rect, 6f * density, 6f * density, barPaint)
            barPaint.shader = null

            if (hour.precipitationMM >= 1) {
                canvas.drawText(Fmt.mm(hour.precipitationMM), centerX, top - 5f * density, textPaint)
            }
            if (index % 3 == 0) {
                canvas.drawText(Fmt.hour(hour.time), centerX, height - 5f * density, textPaint)
            }
        }
    }
}
