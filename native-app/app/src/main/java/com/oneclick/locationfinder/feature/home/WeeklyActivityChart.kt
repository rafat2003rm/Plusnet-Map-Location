package com.oneclick.locationfinder.feature.home

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.common.WeeklyActivity
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.ui.components.AppCard
import com.oneclick.locationfinder.ui.strings.AppStrings
import java.util.Locale

/**
 * Compact 7-day capture activity chart (v3.2.4): pure Compose [Canvas],
 * zero chart-library overhead, allocation-free during draw (paints are
 * created once via `remember`; only bar geometry is computed per frame).
 * Emerald bars, today's bar saturated, day labels + counts under/above
 * bars, and a graceful all-zero state. Kept deliberately small so Home
 * stays uncluttered on low-end phones.
 */
@Composable
internal fun WeeklyActivityChart(
    strings: AppStrings,
    locale: Locale,
    customers: List<CustomerLocationEntity>,
    modifier: Modifier = Modifier,
) {
    val now = remember { System.currentTimeMillis() }
    val dayStarts = remember(now) { WeeklyActivity.dayStarts(now) }
    val counts = remember(customers, now) {
        WeeklyActivity.counts(customers.map { it.createdAt }, now)
    }
    val dayLabels = remember(dayStarts, locale) {
        dayStarts.map { Format.weekdayShort(it, locale) }
    }
    val total = remember(counts) { counts.sum() }

    val barColor = MaterialTheme.colorScheme.primary
    val barColorPast = barColor.copy(alpha = 0.45f)
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val countPaint = remember(labelColor) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
    }
    val labelPaint = remember(labelColor) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT
            textAlign = Paint.Align.CENTER
        }
    }

    AppCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier) {
        Text(
            text = strings.activityTitle,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (total == 0) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = strings.activityNoCaptures,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(10.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
                .padding(horizontal = 2.dp),
        ) {
            drawWeeklyBars(
                counts = counts,
                dayLabels = dayLabels,
                barColor = barColor,
                barColorPast = barColorPast,
                baselineColor = baselineColor,
                countPaint = countPaint.apply {
                    color = android.graphics.Color.argb(
                        (barColor.alpha * 255).toInt(),
                        (barColor.red * 255).toInt(),
                        (barColor.green * 255).toInt(),
                        (barColor.blue * 255).toInt(),
                    )
                },
                labelPaint = labelPaint.apply {
                    color = android.graphics.Color.argb(
                        (labelColor.alpha * 255).toInt(),
                        (labelColor.red * 255).toInt(),
                        (labelColor.green * 255).toInt(),
                        (labelColor.blue * 255).toInt(),
                    )
                },
            )
        }
    }
}

private fun DrawScope.drawWeeklyBars(
    counts: List<Int>,
    dayLabels: List<String>,
    barColor: Color,
    barColorPast: Color,
    baselineColor: Color,
    countPaint: Paint,
    labelPaint: Paint,
) {
    val days = WeeklyActivity.DAYS
    if (counts.size != days || dayLabels.size != days) return
    val maxCount = counts.maxOrNull() ?: 0
    val chartHeight = size.height - 34.dp.toPx() // room for day labels at bottom
    val slotWidth = size.width / days
    val barWidth = (slotWidth * 0.58f).coerceAtLeast(6.dp.toPx())
    val corner = CornerRadius(barWidth * 0.4f, barWidth * 0.4f)
    val baselineY = chartHeight
    val minBarHeight = 5.dp.toPx()

    // Baseline.
    drawLine(
        color = baselineColor,
        start = Offset(0f, baselineY),
        end = Offset(size.width, baselineY),
        strokeWidth = 1.5.dp.toPx(),
    )
    countPaint.textSize = 11.dp.toPx()
    labelPaint.textSize = 10.dp.toPx()

    for (index in 0 until days) {
        val count = counts[index]
        val centerX = slotWidth * index + slotWidth / 2f
        val fraction = if (maxCount > 0) count.toFloat() / maxCount else 0f
        val barHeight = if (count == 0) {
            minBarHeight
        } else {
            (minBarHeight + fraction * (chartHeight - minBarHeight - 14.dp.toPx()))
                .coerceAtMost(chartHeight)
        }
        val top = baselineY - barHeight
        drawRoundRect(
            color = if (index == days - 1) barColor else barColorPast,
            topLeft = Offset(centerX - barWidth / 2f, top),
            size = Size(barWidth, barHeight),
            cornerRadius = corner,
        )
        with(drawContext.canvas.nativeCanvas) {
            if (count > 0) {
                drawText(count.toString(), centerX, top - 4.dp.toPx(), countPaint)
            }
            drawText(dayLabels[index], centerX, baselineY + 16.dp.toPx(), labelPaint)
        }
    }
}
