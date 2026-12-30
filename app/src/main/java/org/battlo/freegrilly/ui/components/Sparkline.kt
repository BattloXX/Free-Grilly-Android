package org.battlo.freegrilly.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import org.battlo.freegrilly.domain.temperatureChartScale
import org.battlo.freegrilly.ui.theme.LocalGrillyColors

@Composable
fun Sparkline(
    data: List<Float>,
    targetTemp: Float?,
    color: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Float = 3f,
    minimumTemp: Float? = null,
    rangeColor: Color = LocalGrillyColors.current.successGreen,
) {
    val limitColor = MaterialTheme.colorScheme.outline
    val target = targetTemp?.takeIf { it > 0f }
    val minimum = minimumTemp?.takeIf { it > 0f && target != null }
    Canvas(modifier = modifier) {
        if (data.size < 2) return@Canvas
        val scale = temperatureChartScale(data.min(), data.max(), target, minimum)
        val range = scale.endInclusive - scale.start
        val width = size.width
        val height = size.height

        fun xOf(index: Int): Float = index.toFloat() / (data.size - 1) * width
        fun yOf(value: Float): Float = height - ((value - scale.start) / range) * height

        if (minimum != null && target != null) {
            drawAlarmRange(yOf(minimum), yOf(target), rangeColor, limitColor)
        }
        val path = Path()
        path.moveTo(xOf(0), yOf(data[0]))
        for (i in 1 until data.size) {
            path.lineTo(xOf(i), yOf(data[i]))
        }
        drawPath(path, color, style = Stroke(strokeWidth))

        if (target != null && minimum == null) drawAlarmLimit(yOf(target), limitColor)
    }
}

internal fun DrawScope.drawAlarmRange(minY: Float, maxY: Float, color: Color, limitColor: Color) {
    val top = minOf(minY, maxY)
    val bottom = maxOf(minY, maxY)
    drawRect(
        color = color.copy(alpha = 0.12f),
        topLeft = Offset(0f, top),
        size = Size(size.width, bottom - top),
    )
    drawAlarmLimit(minY, limitColor)
    drawAlarmLimit(maxY, limitColor)
}

internal fun DrawScope.drawAlarmLimit(y: Float, color: Color) {
    if (y in 0f..size.height) {
        drawLine(
            color = color,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 4f)),
            strokeWidth = 1f,
        )
    }
}
