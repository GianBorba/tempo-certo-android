package com.gian.tempocerto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.max
import kotlin.math.min

private fun rainColors(mm: Double): IntArray = when {
    mm >= 10 -> intArrayOf(Color.parseColor("#FF7A7E"), Color.parseColor("#E5484D"))
    mm >= 2.5 -> intArrayOf(Color.parseColor("#FFC65C"), Color.parseColor("#F5A524"))
    mm >= 0.2 -> intArrayOf(Color.parseColor("#7FC4FF"), Color.parseColor("#2E7FE8"))
    else -> intArrayOf(Color.parseColor("#33506E"), Color.parseColor("#24425F"))
}

private fun rainPillColor(mm: Double): Int = when {
    mm >= 10 -> Color.parseColor("#E5484D")
    mm >= 2.5 -> Color.parseColor("#F5A524")
    else -> Color.parseColor("#2E7FE8")
}

class ChartView(context: Context, private val hours: List<HourForecast>) : View(context) {

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B9D2EE")
        textAlign = Paint.Align.CENTER
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#26FFFFFF")
        strokeWidth = 1.5f
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (hours.isEmpty()) return
        val density = resources.displayMetrics.density
        axisPaint.textSize = 11f * density
        labelPaint.textSize = 10f * density
        val leftAxis = 34f * density
        val labelHeight = 22f * density
        val topPadding = 30f * density
        val chartHeight = height - labelHeight - topPadding
        val baseline = topPadding + chartHeight
        val maxMM = max(5.0, hours.maxOf { it.precipitationMM })
        val plotWidth = width - leftAxis
        val slot = plotWidth / hours.size
        val barWidth = slot * 0.6f

        for (fraction in listOf(0f, 0.5f, 1f)) {
            val y = baseline - chartHeight * fraction
            canvas.drawLine(leftAxis, y, width.toFloat(), y, gridPaint)
            val value = maxMM * fraction
            canvas.drawText(
                if (fraction == 0f) "0" else Fmt.mm(value),
                leftAxis / 2f, y + 4f * density, axisPaint
            )
        }
        canvas.drawText("mm", leftAxis / 2f, 12f * density, axisPaint)

        hours.forEachIndexed { index, hour ->
            val centerX = leftAxis + slot * index + slot / 2f
            val barHeight = (hour.precipitationMM / maxMM).toFloat() * chartHeight
            val top = baseline - max(barHeight, 3f * density)
            val colors = rainColors(hour.precipitationMM)
            barPaint.shader = LinearGradient(
                centerX, top, centerX, baseline, colors[0], colors[1], Shader.TileMode.CLAMP
            )
            val rect = RectF(centerX - barWidth / 2f, top, centerX + barWidth / 2f, baseline)
            canvas.drawRoundRect(rect, 7f * density, 7f * density, barPaint)
            barPaint.shader = null

            if (hour.precipitationMM >= 0.5) {
                val label = "💧${Fmt.mm(hour.precipitationMM)}"
                val textWidth = labelPaint.measureText(label)
                val pillWidth = textWidth + 10f * density
                val pillHeight = 17f * density
                val pillCenterX = min(
                    max(centerX, leftAxis + pillWidth / 2f),
                    width - pillWidth / 2f
                )
                val pillBottom = top - 4f * density
                val pillTop = pillBottom - pillHeight
                pillPaint.color = rainPillColor(hour.precipitationMM)
                canvas.drawRoundRect(
                    RectF(
                        pillCenterX - pillWidth / 2f, pillTop,
                        pillCenterX + pillWidth / 2f, pillBottom
                    ),
                    pillHeight / 2f, pillHeight / 2f, pillPaint
                )
                canvas.drawText(
                    label, pillCenterX, pillBottom - 5f * density, labelPaint
                )
            }
            if (index % 3 == 0) {
                canvas.drawText(Fmt.hour(hour.time), centerX, height - 6f * density, axisPaint)
            }
        }
    }
}

class AccumulatedChartView(
    context: Context,
    private val hours: List<HourForecast>
) : View(context) {

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7FC4FF")
        style = Paint.Style.STROKE
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B9D2EE")
        textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2E7FE8")
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#26FFFFFF")
        strokeWidth = 1.5f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (hours.isEmpty()) return
        val density = resources.displayMetrics.density
        linePaint.strokeWidth = 3f * density
        axisPaint.textSize = 11f * density
        labelPaint.textSize = 11f * density
        val leftAxis = 34f * density
        val labelHeight = 22f * density
        val topPadding = 30f * density
        val chartHeight = height - labelHeight - topPadding
        val baseline = topPadding + chartHeight

        var running = 0.0
        val cumulative = hours.map {
            running += it.precipitationMM
            running
        }
        val maxMM = max(5.0, cumulative.maxOrNull() ?: 0.0)
        val plotWidth = width - leftAxis - 8f * density
        val stepX = if (hours.size > 1) plotWidth / (hours.size - 1) else plotWidth

        for (fraction in listOf(0f, 0.5f, 1f)) {
            val y = baseline - chartHeight * fraction
            canvas.drawLine(leftAxis, y, width.toFloat(), y, gridPaint)
            canvas.drawText(
                if (fraction == 0f) "0" else Fmt.mm(maxMM * fraction),
                leftAxis / 2f, y + 4f * density, axisPaint
            )
        }
        canvas.drawText("mm", leftAxis / 2f, 12f * density, axisPaint)

        val linePath = Path()
        val fillPath = Path()
        hours.forEachIndexed { index, hour ->
            val x = leftAxis + stepX * index
            val y = baseline - (cumulative[index] / maxMM).toFloat() * chartHeight
            if (index == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, baseline)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (index % 6 == 0) {
                canvas.drawText(Fmt.hour(hour.time), x, height - 6f * density, axisPaint)
            }
        }
        val lastX = leftAxis + stepX * (hours.size - 1)
        fillPath.lineTo(lastX, baseline)
        fillPath.close()
        fillPaint.shader = LinearGradient(
            0f, topPadding, 0f, baseline,
            Color.parseColor("#662E7FE8"), Color.parseColor("#0D2E7FE8"),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(fillPath, fillPaint)
        fillPaint.shader = null
        canvas.drawPath(linePath, linePaint)

        val total = cumulative.lastOrNull() ?: 0.0
        val lastY = baseline - (total / maxMM).toFloat() * chartHeight
        pillPaint.color = Color.parseColor("#7FC4FF")
        canvas.drawCircle(lastX, lastY, 4.5f * density, pillPaint)
        val label = "💧 ${Fmt.mm(total)} mm"
        val pillWidth = labelPaint.measureText(label) + 14f * density
        val pillHeight = 20f * density
        val pillCenterX = min(max(lastX, leftAxis + pillWidth / 2f), width - pillWidth / 2f)
        val pillBottom = max(lastY - 8f * density, pillHeight + 2f * density)
        pillPaint.color = Color.parseColor("#2E7FE8")
        canvas.drawRoundRect(
            RectF(
                pillCenterX - pillWidth / 2f, pillBottom - pillHeight,
                pillCenterX + pillWidth / 2f, pillBottom
            ),
            pillHeight / 2f, pillHeight / 2f, pillPaint
        )
        canvas.drawText(label, pillCenterX, pillBottom - 6f * density, labelPaint)
    }
}

class DailyChartView(
    context: Context,
    private val days: List<Pair<String, Double>>
) : View(context) {

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B9D2EE")
        textAlign = Paint.Align.CENTER
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#26FFFFFF")
        strokeWidth = 1.5f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (days.isEmpty()) return
        val density = resources.displayMetrics.density
        axisPaint.textSize = 10f * density
        labelPaint.textSize = 9f * density
        val leftAxis = 34f * density
        val labelHeight = 22f * density
        val topPadding = 34f * density
        val chartHeight = height - labelHeight - topPadding
        val baseline = topPadding + chartHeight
        val maxMM = max(10.0, days.maxOf { it.second })
        val slot = (width - leftAxis) / days.size
        val barWidth = slot * 0.62f

        for (fraction in listOf(0f, 0.5f, 1f)) {
            val y = baseline - chartHeight * fraction
            canvas.drawLine(leftAxis, y, width.toFloat(), y, gridPaint)
            canvas.drawText(
                if (fraction == 0f) "0" else Fmt.mm(maxMM * fraction),
                leftAxis / 2f, y + 4f * density, axisPaint
            )
        }
        canvas.drawText("mm", leftAxis / 2f, 12f * density, axisPaint)

        days.forEachIndexed { index, day ->
            val centerX = leftAxis + slot * index + slot / 2f
            val mm = day.second
            val barHeight = (mm / maxMM).toFloat() * chartHeight
            val top = baseline - max(barHeight, 3f * density)
            val colors = rainColors(mm / 6.0)
            barPaint.shader = LinearGradient(
                centerX, top, centerX, baseline, colors[0], colors[1], Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(
                RectF(centerX - barWidth / 2f, top, centerX + barWidth / 2f, baseline),
                6f * density, 6f * density, barPaint
            )
            barPaint.shader = null

            if (mm >= 1) {
                val symbol = when {
                    mm >= 60 -> "⛈️"
                    mm >= 15 -> "🌦️"
                    else -> "💧"
                }
                canvas.drawText(symbol, centerX, top - 18f * density, axisPaint)
                val label = Fmt.mm(mm)
                val pillWidth = labelPaint.measureText(label) + 8f * density
                val pillHeight = 15f * density
                val pillCenterX = min(
                    max(centerX, leftAxis + pillWidth / 2f),
                    width - pillWidth / 2f
                )
                val pillBottom = top - 3f * density
                pillPaint.color = rainPillColor(mm / 6.0)
                canvas.drawRoundRect(
                    RectF(
                        pillCenterX - pillWidth / 2f, pillBottom - pillHeight,
                        pillCenterX + pillWidth / 2f, pillBottom
                    ),
                    pillHeight / 2f, pillHeight / 2f, pillPaint
                )
                canvas.drawText(label, pillCenterX, pillBottom - 4.5f * density, labelPaint)
            }
            canvas.drawText(
                day.first.replace(".", ""), centerX, height - 6f * density, axisPaint
            )
        }
    }
}
