package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.BearingConfidence
import com.example.model.RadarOrientationMode
import com.example.model.RadioType
import com.example.model.SignalSource
import com.example.ui.theme.BluetoothViolet
import com.example.ui.theme.CellularAmber
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.RadarCyan
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private data class PlottedPoint(
    val source: SignalSource,
    val center: Offset,
)

@Composable
fun RadarScope(
    sources: List<SignalSource>,
    lockedSourceId: String?,
    deviceAzimuthDeg: Float,
    orientationMode: RadarOrientationMode,
    sweepAnimationEnabled: Boolean,
    bestDirectionAzimuthDeg: Float?,
    onSelectSource: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()

    // Unwrap deviceAzimuthDeg continuously so 359° -> 1° never spins 358° backwards
    var unwrappedTargetAzimuth by remember { mutableFloatStateOf(deviceAzimuthDeg) }
    remember(deviceAzimuthDeg) {
        val currentMod = ((unwrappedTargetAzimuth % 360f) + 360f) % 360f
        var delta = deviceAzimuthDeg - currentMod
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        unwrappedTargetAzimuth += delta
        unwrappedTargetAzimuth
    }

    val animatedAzimuth by animateFloatAsState(
        targetValue = unwrappedTargetAzimuth,
        animationSpec = spring(stiffness = 140f, dampingRatio = 0.85f),
        label = "radar_azimuth",
    )

    val infiniteTransition = rememberInfiniteTransition(label = "radar_sweep")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sweep_angle",
    )
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "blip_pulse",
    )

    var lastPlottedPoints by remember { mutableStateOf<List<PlottedPoint>>(emptyList()) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 460.dp)
            .aspectRatio(1f),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("radar_canvas")
                .pointerInput(sources, orientationMode, animatedAzimuth) {
                    detectTapGestures { tapOffset ->
                        val touchRadiusPx = 36.dp.toPx()
                        val hit = lastPlottedPoints
                            .minByOrNull { hypot(it.center.x - tapOffset.x, it.center.y - tapOffset.y) }
                        if (hit != null &&
                            hypot(hit.center.x - tapOffset.x, hit.center.y - tapOffset.y) <= touchRadiusPx
                        ) {
                            onSelectSource(hit.source.id)
                        }
                    }
                }
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = (size.minDimension / 2f) * 0.86f
            val rotationOffset = if (orientationMode == RadarOrientationMode.HEADING_UP) {
                -animatedAzimuth
            } else {
                0f
            }

            // 1. Deep Tactical Dish Backdrop
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF0C1A28),
                        Color(0xFF07101A),
                        Color(0xFF04080E),
                    ),
                    center = center,
                    radius = maxRadius * 1.12f,
                ),
                radius = maxRadius * 1.06f,
                center = center,
            )

            // Outer bezel ring
            drawCircle(
                color = Color(0xFF1F384D),
                radius = maxRadius * 1.04f,
                center = center,
                style = Stroke(width = 1.6.dp.toPx()),
            )

            // 2. Concentric Range Rings & Radial Lines
            val ringFractions = listOf(0.25f, 0.50f, 0.75f, 1.0f)
            val ringLabels = listOf("-45", "-65", "-85", "-105")
            ringFractions.forEachIndexed { idx, fraction ->
                val r = maxRadius * fraction
                drawCircle(
                    color = if (idx == 3) Color(0xFF284863) else Color(0xFF183145),
                    radius = r,
                    center = center,
                    style = Stroke(
                        width = if (idx == 3) 1.4.dp.toPx() else 1.dp.toPx(),
                        pathEffect = if (idx < 3) PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) else null,
                    ),
                )
                drawRingLabel(
                    textMeasurer = textMeasurer,
                    label = ringLabels[idx],
                    offset = Offset(center.x + 5.dp.toPx(), center.y - r + 2.dp.toPx()),
                )
            }

            // 12 radial azimuth lines (every 30 deg) rotated with compass
            for (deg in 0 until 360 step 30) {
                val screenDeg = deg + rotationOffset
                val rad = (screenDeg - 90f) * (PI / 180.0)
                val outerPt = Offset(
                    x = center.x + (cos(rad) * maxRadius).toFloat(),
                    y = center.y + (sin(rad) * maxRadius).toFloat(),
                )
                val isCardinal = deg % 90 == 0
                drawLine(
                    color = if (isCardinal) Color(0xFF23425B) else Color(0xFF132638),
                    start = center,
                    end = outerPt,
                    strokeWidth = if (isCardinal) 1.2.dp.toPx() else 0.8.dp.toPx(),
                )
            }

            // Cardinal markers (N, E, S, W) around outer bezel
            val cardinals = listOf(0f to "N", 90f to "E", 180f to "S", 270f to "W")
            cardinals.forEach { (deg, text) ->
                val screenDeg = deg + rotationOffset
                val rad = (screenDeg - 90f) * (PI / 180.0)
                val labelRadius = maxRadius * 1.11f
                val pt = Offset(
                    x = center.x + (cos(rad) * labelRadius).toFloat(),
                    y = center.y + (sin(rad) * labelRadius).toFloat(),
                )
                val style = TextStyle(
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = if (text == "N") SignalCoral else Color(0xFF7CA4C4),
                )
                val measured = textMeasurer.measure(text, style)
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(pt.x - measured.size.width / 2f, pt.y - measured.size.height / 2f),
                )
            }

            // 3. Optimal Signal Direction Cone (when bearing is calibrating or locked)
            if (bestDirectionAzimuthDeg != null) {
                val coneCenterScreenDeg = bestDirectionAzimuthDeg + rotationOffset - 90f
                val coneRadius = maxRadius * 0.98f
                drawArc(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            SignalEmerald.copy(alpha = 0.24f),
                            SignalEmerald.copy(alpha = 0.04f),
                        ),
                        center = center,
                        radius = coneRadius,
                    ),
                    startAngle = coneCenterScreenDeg - 18f,
                    sweepAngle = 36f,
                    useCenter = true,
                    topLeft = Offset(center.x - coneRadius, center.y - coneRadius),
                    size = Size(coneRadius * 2f, coneRadius * 2f),
                )
            }

            // 4. Sweeping Phosphor Radar Beam
            if (sweepAnimationEnabled) {
                rotate(degrees = sweepAngle, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Transparent,
                                0.72f to Color.Transparent,
                                0.94f to SignalEmerald.copy(alpha = 0.14f),
                                1.00f to SignalEmerald.copy(alpha = 0.36f),
                            ),
                            center = center,
                        ),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = true,
                        topLeft = Offset(center.x - maxRadius, center.y - maxRadius),
                        size = Size(maxRadius * 2f, maxRadius * 2f),
                    )
                    drawLine(
                        color = SignalEmerald.copy(alpha = 0.75f),
                        start = center,
                        end = Offset(center.x + maxRadius, center.y),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }

            // 5. Device Heading Marker
            val headingScreenDeg = if (orientationMode == RadarOrientationMode.HEADING_UP) {
                0f
            } else {
                animatedAzimuth
            }
            drawDeviceHeadingIndicator(
                center = center,
                maxRadius = maxRadius,
                screenBearingDeg = headingScreenDeg,
            )

            // 6. Plot Signal Sources
            val plotted = ArrayList<PlottedPoint>(sources.size)
            val labeledIds = sources
                .sortedWith(
                    compareByDescending<SignalSource> { it.id == lockedSourceId }
                        .thenByDescending { it.isPrimary }
                        .thenByDescending { it.qualityScore }
                )
                .take(6)
                .map { it.id }
                .toSet()

            // Draw non-locked first, locked last so reticle stays crisp on top
            val orderedSources = sources.sortedBy { it.id == lockedSourceId }
            orderedSources.forEach { source ->
                val screenDeg = source.azimuthDegrees + rotationOffset
                val rad = (screenDeg - 90f) * (PI / 180.0)
                val distPx = maxRadius * source.normalizedRadius
                val pt = Offset(
                    x = center.x + (cos(rad) * distPx).toFloat(),
                    y = center.y + (sin(rad) * distPx).toFloat(),
                )
                plotted += PlottedPoint(source = source, center = pt)

                val isLocked = source.id == lockedSourceId
                val baseColor = when (source.radioType) {
                    RadioType.WIFI -> RadarCyan
                    RadioType.CELLULAR -> CellularAmber
                    RadioType.BLUETOOTH -> BluetoothViolet
                }

                // Line from center to locked source
                if (isLocked) {
                    drawLine(
                        color = SignalEmerald.copy(alpha = 0.55f),
                        start = center,
                        end = pt,
                        strokeWidth = 1.4.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                    )
                }

                // Pulse halo on primary or locked source
                if (source.isPrimary || isLocked) {
                    val pulseR = (8.dp.toPx()) + pulseProgress * 14.dp.toPx()
                    drawCircle(
                        color = (if (isLocked) SignalEmerald else baseColor).copy(alpha = (1f - pulseProgress) * 0.55f),
                        radius = pulseR,
                        center = pt,
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                }

                // Glow halo
                val nodeRadius = when {
                    source.isPrimary -> 7.5.dp.toPx()
                    isLocked -> 7.dp.toPx()
                    else -> 5.2.dp.toPx()
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(baseColor.copy(alpha = 0.55f), Color.Transparent),
                        center = pt,
                        radius = nodeRadius * 2.4f,
                    ),
                    radius = nodeRadius * 2.4f,
                    center = pt,
                )

                // Draw distinct geometry: circle for Wi-Fi, triangle for Cellular, diamond for Bluetooth
                when (source.radioType) {
                    RadioType.WIFI -> {
                        drawCircle(
                            color = baseColor,
                            radius = nodeRadius,
                            center = pt,
                        )
                        if (source.isPrimary) {
                            drawCircle(
                                color = Color.White,
                                radius = nodeRadius * 0.4f,
                                center = pt,
                            )
                        }
                    }
                    RadioType.CELLULAR -> {
                        val triPath = Path().apply {
                            moveTo(pt.x, pt.y - nodeRadius * 1.25f)
                            lineTo(pt.x + nodeRadius * 1.1f, pt.y + nodeRadius * 0.9f)
                            lineTo(pt.x - nodeRadius * 1.1f, pt.y + nodeRadius * 0.9f)
                            close()
                        }
                        drawPath(path = triPath, color = baseColor)
                        if (source.isPrimary) {
                            drawCircle(
                                color = Color.White,
                                radius = nodeRadius * 0.32f,
                                center = Offset(pt.x, pt.y + nodeRadius * 0.15f),
                            )
                        }
                    }
                    RadioType.BLUETOOTH -> {
                        val d = nodeRadius * 1.18f
                        val diamondPath = Path().apply {
                            moveTo(pt.x, pt.y - d)
                            lineTo(pt.x + d, pt.y)
                            lineTo(pt.x, pt.y + d)
                            lineTo(pt.x - d, pt.y)
                            close()
                        }
                        drawPath(path = diamondPath, color = baseColor)
                        if (source.isPrimary) {
                            drawCircle(
                                color = Color.White,
                                radius = nodeRadius * 0.35f,
                                center = pt,
                            )
                        }
                    }
                }

                // Dashed ring if bearing is still INITIAL (not yet swept)
                if (source.bearingConfidence == BearingConfidence.INITIAL) {
                    drawCircle(
                        color = baseColor.copy(alpha = 0.45f),
                        radius = nodeRadius + 4.dp.toPx(),
                        center = pt,
                        style = Stroke(
                            width = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)),
                        ),
                    )
                }

                // Target lock bracket reticle
                if (isLocked) {
                    drawTargetReticle(center = pt, radius = nodeRadius + 7.dp.toPx(), color = SignalEmerald)
                }

                // Compact label tag for top/primary/locked blips
                if (source.id in labeledIds) {
                    val shortName = source.displayName.take(11)
                    val tagText = "$shortName ${source.rssiDbm}"
                    val tagStyle = TextStyle(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = if (isLocked || source.isPrimary) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 9.5.sp,
                        color = if (isLocked) SignalEmerald else Color(0xFFDDEBF7),
                    )
                    val measured = textMeasurer.measure(tagText, tagStyle)
                    val labelX = (pt.x + nodeRadius + 5.dp.toPx())
                        .coerceAtMost(size.width - measured.size.width - 4.dp.toPx())
                    val labelY = (pt.y - measured.size.height / 2f)
                        .coerceIn(4.dp.toPx(), size.height - measured.size.height - 4.dp.toPx())

                    drawRoundRect(
                        color = Color(0xCC07101A),
                        topLeft = Offset(labelX - 3.dp.toPx(), labelY - 1.dp.toPx()),
                        size = Size(measured.size.width + 6.dp.toPx(), measured.size.height + 2.dp.toPx()),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    )
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(labelX, labelY),
                    )
                }
            }
            lastPlottedPoints = plotted

            // 7. Center Observer Dot ("YOU")
            drawCircle(
                color = SignalEmerald.copy(alpha = 0.25f),
                radius = 10.dp.toPx(),
                center = center,
            )
            drawCircle(
                color = SignalEmerald,
                radius = 4.5.dp.toPx(),
                center = center,
            )
            drawCircle(
                color = Color.White,
                radius = 2.dp.toPx(),
                center = center,
            )
        }
    }
}

private fun DrawScope.drawRingLabel(
    textMeasurer: TextMeasurer,
    label: String,
    offset: Offset,
) {
    val style = TextStyle(
        fontFamily = JetBrainsMonoFamily,
        fontSize = 9.sp,
        color = Color(0xFF5D819E),
    )
    drawText(
        textLayoutResult = textMeasurer.measure(label, style),
        topLeft = offset,
    )
}

private fun DrawScope.drawDeviceHeadingIndicator(
    center: Offset,
    maxRadius: Float,
    screenBearingDeg: Float,
) {
    rotate(degrees = screenBearingDeg, pivot = center) {
        val tipY = center.y - maxRadius * 1.01f
        val baseY = center.y - maxRadius * 0.90f
        val halfW = 6.dp.toPx()
        val path = Path().apply {
            moveTo(center.x, tipY)
            lineTo(center.x + halfW, baseY)
            lineTo(center.x - halfW, baseY)
            close()
        }
        drawPath(path = path, color = SignalEmerald)
    }
}

private fun DrawScope.drawTargetReticle(
    center: Offset,
    radius: Float,
    color: Color,
) {
    val stroke = 1.8.dp.toPx()
    val corner = radius * 0.48f
    // Top-left
    drawLine(color, Offset(center.x - radius, center.y - radius), Offset(center.x - radius + corner, center.y - radius), stroke)
    drawLine(color, Offset(center.x - radius, center.y - radius), Offset(center.x - radius, center.y - radius + corner), stroke)
    // Top-right
    drawLine(color, Offset(center.x + radius, center.y - radius), Offset(center.x + radius - corner, center.y - radius), stroke)
    drawLine(color, Offset(center.x + radius, center.y - radius), Offset(center.x + radius, center.y - radius + corner), stroke)
    // Bottom-left
    drawLine(color, Offset(center.x - radius, center.y + radius), Offset(center.x - radius + corner, center.y + radius), stroke)
    drawLine(color, Offset(center.x - radius, center.y + radius), Offset(center.x - radius, center.y + radius - corner), stroke)
    // Bottom-right
    drawLine(color, Offset(center.x + radius, center.y + radius), Offset(center.x + radius - corner, center.y + radius), stroke)
    drawLine(color, Offset(center.x + radius, center.y + radius), Offset(center.x + radius, center.y + radius - corner), stroke)
}
