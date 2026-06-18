package com.sellen.dsbalance.widget.usage

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

object UsageChartRenderer {

    private const val CHART_WIDTH = 480
    private const val CHART_HEIGHT = 280
    private const val PADDING_LEFT = 44f
    private const val PADDING_RIGHT = 12f
    private const val PADDING_TOP = 20f
    private const val PADDING_BOTTOM = 28f

    private val proPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6C5CE7.toInt() }
    private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00B894.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8899AA.toInt()
        textSize = 22f
        textAlign = Paint.Align.CENTER
    }
    private val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFCCCCDD.toInt()
        textSize = 18f
        textAlign = Paint.Align.CENTER
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x22FFFFFF.toInt()
        strokeWidth = 1f
    }

    fun renderDailyChart(data: List<UsagePeriod>): Bitmap {
        return renderChart(data)
    }

    fun renderWeeklyChart(data: List<UsagePeriod>): Bitmap {
        return renderChart(data)
    }

    fun renderMonthlyChart(data: List<UsagePeriod>): Bitmap {
        return renderChart(data)
    }

    private fun renderChart(bars: List<UsagePeriod>): Bitmap {
        val bitmap = Bitmap.createBitmap(CHART_WIDTH, CHART_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val chartLeft = PADDING_LEFT
        val chartRight = CHART_WIDTH - PADDING_RIGHT
        val chartTop = PADDING_TOP + 10f
        val chartBottom = CHART_HEIGHT - PADDING_BOTTOM
        val chartWidth = chartRight - chartLeft

        val maxTokens = bars.maxOfOrNull { it.proTokens + it.flashTokens } ?: 1L
        if (maxTokens <= 0) return bitmap

        val barWidth = chartWidth / bars.size * 0.55f
        val barGap = chartWidth / bars.size * 0.45f
        val availableHeight = chartBottom - chartTop

        for ((i, bar) in bars.withIndex()) {
            val total = bar.proTokens + bar.flashTokens
            val totalH = if (maxTokens > 0) (total.toFloat() / maxTokens * availableHeight) else 0f
            val proH = if (total > 0) (bar.proTokens.toFloat() / total * totalH) else 0f
            val flashH = totalH - proH

            val barLeft = chartLeft + i * (barWidth + barGap)
            val barRight = barLeft + barWidth
            val barBottom = chartBottom

            if (flashH > 0) {
                canvas.drawRoundRect(
                    RectF(barLeft, barBottom - totalH + proH, barRight, barBottom),
                    4f, 4f, flashPaint
                )
                canvas.drawRect(
                    RectF(barLeft, barBottom - totalH + proH, barRight, barBottom - flashH / 2),
                    flashPaint
                )
            }
            if (proH > 0) {
                canvas.drawRoundRect(
                    RectF(barLeft, barBottom - totalH, barRight, barBottom - totalH + proH),
                    4f, 4f, proPaint
                )
                canvas.drawRect(
                    RectF(barLeft, barBottom - totalH, barRight, barBottom - totalH + proH / 2),
                    proPaint
                )
                canvas.drawRoundRect(
                    RectF(barLeft, barBottom - totalH + proH - 4f, barRight, barBottom - totalH + proH),
                    0f, 0f, proPaint
                )
            }

            canvas.drawText(
                "¥%.2f".format(bar.cost),
                barLeft + barWidth / 2,
                barBottom - totalH - 6f,
                amountPaint
            )

            canvas.drawText(
                bar.label,
                barLeft + barWidth / 2,
                CHART_HEIGHT - 4f,
                textPaint
            )
        }

        return bitmap
    }
}
