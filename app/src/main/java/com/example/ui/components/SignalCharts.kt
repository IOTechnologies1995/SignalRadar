package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.SignalSample
import com.example.model.SignalSource
import com.example.model.WifiBand
import com.example.ui.theme.BluetoothViolet
import com.example.ui.theme.CellularAmber
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.RadarCyan
import com.example.ui.theme.SignalEmerald
import kotlin.math.pow

@Composable
fun SignalTimelineChart(
    samples: List<SignalSample>,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(176.dp)
            .testTag("signal_timeline_chart")
    ) {
        val leftPad = 42.dp.toPx()
        val rightPad = 12.dp.toPx()
        val topPad = 14.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val minDbm = -120f
        val maxDbm = -30f

        fun yForDbm(dbm: Int): Float {
            val norm = ((dbm - minDbm) / (maxDbm - minDbm)).coerceIn(0f, 1f)
            return topPad + chartH * (1f - norm)
        }

        // Gridlines at -40, -60, -80, -100, -120
        listOf(-40, -60, -80, -100, -120).forEach { dbm ->
            val y = yForDbm(dbm)
            drawLine(
                color = outlineColor,
                start = Offset(leftPad, y),
                end = Offset(leftPad + chartW, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
            )
            val measured = textMeasurer.measure(
                text = "$dbm",
                style = TextStyle(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.5.sp,
                    color = labelColor,
                ),
            )
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(2.dp.toPx(), y - measured.size.height / 2f),
            )
        }

        if (samples.size < 2) {
            val emptyMsg = textMeasurer.measure(
                text = "Collecting live RF samples…",
                style = TextStyle(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    color = labelColor,
                ),
            )
            drawText(
                textLayoutResult = emptyMsg,
                topLeft = Offset(
                    leftPad + (chartW - emptyMsg.size.width) / 2f,
                    topPad + (chartH - emptyMsg.size.height) / 2f,
                ),
            )
            return@Canvas
        }

        val maxPoints = 60
        val stepX = chartW / (maxPoints - 1).coerceAtLeast(1)
        val startOffsetIndex = maxPoints - samples.size

        fun drawSeries(
            color: Color,
            selector: (SignalSample) -> Int?,
        ) {
            val linePath = Path()
            val fillPath = Path()
            var hasStarted = false
            var firstX = 0f
            var lastX = 0f

            samples.forEachIndexed { idx, sample ->
                val value = selector(sample) ?: return@forEachIndexed
                val x = leftPad + (startOffsetIndex + idx) * stepX
                val y = yForDbm(value)
                if (!hasStarted) {
                    hasStarted = true
                    firstX = x
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, topPad + chartH)
                    fillPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
                lastX = x
            }

            if (hasStarted) {
                fillPath.lineTo(lastX, topPad + chartH)
                fillPath.lineTo(firstX, topPad + chartH)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(color.copy(alpha = 0.24f), Color.Transparent),
                        startY = topPad,
                        endY = topPad + chartH,
                    ),
                )
                drawPath(
                    path = linePath,
                    color = color,
                    style = Stroke(
                        width = 2.2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
        }

        drawSeries(BluetoothViolet) { it.bluetoothRssiDbm }
        drawSeries(CellularAmber) { it.cellRssiDbm }
        drawSeries(RadarCyan) { it.wifiRssiDbm }
    }
}

@Composable
fun ChannelSpectrumChart(
    wifiSources: List<SignalSource>,
    band: WifiBand,
    recommendedChannel: Int,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    val bandSources = wifiSources.filter { it.wifiDetails?.band == band }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(186.dp)
            .testTag("channel_spectrum_chart")
    ) {
        val leftPad = 38.dp.toPx()
        val rightPad = 14.dp.toPx()
        val topPad = 16.dp.toPx()
        val bottomPad = 26.dp.toPx()
        val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val channels: List<Int> = when (band) {
            WifiBand.BAND_2_4_GHZ -> (1..13).toList()
            WifiBand.BAND_5_GHZ -> listOf(36, 40, 44, 48, 52, 56, 60, 64, 100, 104, 108, 112, 149, 153, 157, 161, 165)
            WifiBand.BAND_6_GHZ -> listOf(1, 5, 9, 13, 17, 21, 25, 29, 37, 45, 53)
        }

        val minDbm = -100f
        val maxDbm = -25f
        fun yForDbm(dbm: Int): Float {
            val norm = ((dbm - minDbm) / (maxDbm - minDbm)).coerceIn(0.05f, 1f)
            return topPad + chartH * (1f - norm)
        }

        fun xForChannelIndex(indexFloat: Float): Float {
            val denom = (channels.size - 1).coerceAtLeast(1)
            return leftPad + (indexFloat / denom) * chartW
        }

        // Baseline and horizontal dBm grid
        listOf(-30, -50, -70, -90).forEach { dbm ->
            val y = yForDbm(dbm)
            drawLine(
                color = outlineColor,
                start = Offset(leftPad, y),
                end = Offset(leftPad + chartW, y),
                strokeWidth = 0.8.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)),
            )
            val measured = textMeasurer.measure(
                text = "$dbm",
                style = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 9.sp, color = labelColor),
            )
            drawText(measured, topLeft = Offset(2.dp.toPx(), y - measured.size.height / 2f))
        }

        // Baseline
        drawLine(
            color = outlineColor,
            start = Offset(leftPad, topPad + chartH),
            end = Offset(leftPad + chartW, topPad + chartH),
            strokeWidth = 1.2.dp.toPx(),
        )

        // Channel tick labels & Recommended highlight band
        channels.forEachIndexed { idx, ch ->
            val x = xForChannelIndex(idx.toFloat())
            val isRecommended = ch == recommendedChannel
            if (isRecommended) {
                drawLine(
                    color = SignalEmerald.copy(alpha = 0.45f),
                    start = Offset(x, topPad),
                    end = Offset(x, topPad + chartH),
                    strokeWidth = 2.dp.toPx(),
                )
            }

            val showLabel = when (band) {
                WifiBand.BAND_2_4_GHZ -> ch in listOf(1, 3, 6, 9, 11, 13) || isRecommended
                WifiBand.BAND_5_GHZ -> ch in listOf(36, 44, 52, 64, 100, 112, 149, 157, 165) || isRecommended
                WifiBand.BAND_6_GHZ -> idx % 2 == 0 || isRecommended
            }
            if (showLabel) {
                val measured = textMeasurer.measure(
                    text = "$ch",
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = if (isRecommended) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 9.5.sp,
                        color = if (isRecommended) SignalEmerald else labelColor,
                    ),
                )
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(x - measured.size.width / 2f, topPad + chartH + 5.dp.toPx()),
                )
            }
        }

        // Draw parabolic channel curves for each AP in band
        val palette = listOf(RadarCyan, SignalEmerald, CellularAmber, Color(0xFFA78BFA), Color(0xFFFB7185))
        bandSources.forEachIndexed { idx, source ->
            val details = source.wifiDetails ?: return@forEachIndexed
            val chIdx = channels.indexOfFirst { it == details.channel }
                .takeIf { it >= 0 }
                ?: channels.indices.minByOrNull { kotlin.math.abs(channels[it] - details.channel) }
                ?: return@forEachIndexed

            val centerX = xForChannelIndex(chIdx.toFloat())
            val peakY = yForDbm(source.rssiDbm)
            val halfSpanChannels = when (band) {
                WifiBand.BAND_2_4_GHZ -> if (details.channelWidthMhz >= 40) 3.2f else 2.1f
                WifiBand.BAND_5_GHZ, WifiBand.BAND_6_GHZ -> when (details.channelWidthMhz) {
                    160 -> 3.0f
                    80 -> 2.0f
                    40 -> 1.2f
                    else -> 0.75f
                }
            }
            val halfSpanPx = (halfSpanChannels / (channels.size - 1).coerceAtLeast(1)) * chartW
            val baseY = topPad + chartH
            val color = if (details.isConnected) SignalEmerald else palette[idx % palette.size]

            val curvePath = Path().apply {
                moveTo(centerX - halfSpanPx, baseY)
                val steps = 20
                for (s in 0..steps) {
                    val t = -1f + (2f * s / steps)
                    val x = centerX + t * halfSpanPx
                    val heightFactor = (1f - t.pow(2)).coerceAtLeast(0f)
                    val y = baseY - (baseY - peakY) * heightFactor
                    lineTo(x, y)
                }
                lineTo(centerX + halfSpanPx, baseY)
            }

            drawPath(
                path = curvePath,
                color = color.copy(alpha = if (details.isConnected) 0.25f else 0.14f),
            )
            drawPath(
                path = curvePath,
                color = color,
                style = Stroke(width = if (details.isConnected) 2.4.dp.toPx() else 1.5.dp.toPx()),
            )

            // Peak label for top 4 strongest or connected AP
            if (details.isConnected || idx < 4) {
                val tag = details.ssid.take(9)
                val measured = textMeasurer.measure(
                    text = tag,
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = if (details.isConnected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 8.5.sp,
                        color = color,
                    ),
                )
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(
                        (centerX - measured.size.width / 2f).coerceIn(leftPad, leftPad + chartW - measured.size.width),
                        (peakY - measured.size.height - 2.dp.toPx()).coerceAtLeast(0f),
                    ),
                )
            }
        }
    }
}
