package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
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
import kotlin.math.min
import kotlin.math.sin

private data class PlottedPoint(
    val source: SignalSource,
    val center: Offset,
)

private const val MIN_RADAR_ZOOM = 1f
private const val MAX_RADAR_ZOOM = 5f

internal fun clampRadarPanNorm(panNorm: Offset, zoom: Float): Offset {
    if (zoom <= 1.01f) return Offset.Zero
    val maxPan = ((zoom - 1f) * 1.12f).coerceAtMost(zoom)
    val dist = hypot(panNorm.x, panNorm.y)
    return if (dist > maxPan && dist > 0f) {
        val scale = maxPan / dist
        Offset(panNorm.x * scale, panNorm.y * scale)
    } else {
        panNorm
    }
}

internal fun applyPinchTransform(
    currentZoom: Float,
    currentPanNorm: Offset,
    zoomChange: Float,
    panDeltaPx: Offset,
    centroidPx: Offset,
    canvasCenterPx: Offset,
    maxRadiusPx: Float,
): Pair<Float, Offset> {
    if (maxRadiusPx <= 1f) return currentZoom to currentPanNorm
    val newZoom = (currentZoom * zoomChange).coerceIn(MIN_RADAR_ZOOM, MAX_RADAR_ZOOM)
    if (newZoom <= 1.01f) return MIN_RADAR_ZOOM to Offset.Zero

    val centroidNorm = Offset(
        x = (centroidPx.x - canvasCenterPx.x) / maxRadiusPx,
        y = (centroidPx.y - canvasCenterPx.y) / maxRadiusPx,
    )
    val panDeltaNorm = Offset(
        x = panDeltaPx.x / maxRadiusPx,
        y = panDeltaPx.y / maxRadiusPx,
    )
    val ratio = newZoom / currentZoom
    val rawPan = Offset(
        x = centroidNorm.x + panDeltaNorm.x - (centroidNorm.x - currentPanNorm.x) * ratio,
        y = centroidNorm.y + panDeltaNorm.y - (centroidNorm.y - currentPanNorm.y) * ratio,
    )
    return newZoom to clampRadarPanNorm(rawPan, newZoom)
}

@Composable
fun RadarScope(
    sources: List<SignalSource>,
    lockedSourceId: String?,
    deviceAzimuthDeg: Float,
    orientationMode: RadarOrientationMode,
    sweepAnimationEnabled: Boolean,
    bestDirectionAzimuthDeg: Float?,
    onSelectSource: (String) -> Unit,
    onSweepPulse: () -> Unit = {},
    onZoomInteraction: () -> Unit = {},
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

    // Synchronize sonar ping audio with radar sweep beam wrapping past 12 o'clock
    val latestOnSweepPulse by rememberUpdatedState(onSweepPulse)
    var sweepPulseArmed by remember { mutableStateOf(false) }
    LaunchedEffect(sweepAngle, sweepAnimationEnabled) {
        if (!sweepAnimationEnabled) {
            sweepPulseArmed = false
            return@LaunchedEffect
        }
        if (sweepAngle > 240f) {
            sweepPulseArmed = true
        } else if (sweepPulseArmed && sweepAngle < 45f) {
            sweepPulseArmed = false
            latestOnSweepPulse()
        }
    }

    // Pinch-zoom & pan state (pan stored in normalized dish-radius coordinates)
    var zoomScale by remember { mutableFloatStateOf(MIN_RADAR_ZOOM) }
    var panNorm by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var lastPlottedPoints by remember { mutableStateOf<List<PlottedPoint>>(emptyList()) }
    var lastTapTimestampMs by remember { mutableLongStateOf(0L) }
    var lastTapPosition by remember { mutableStateOf(Offset.Zero) }

    val latestSources by rememberUpdatedState(sources)
    val latestOnSelectSource by rememberUpdatedState(onSelectSource)
    val latestOnZoomInteraction by rememberUpdatedState(onZoomInteraction)
    val latestOrientation by rememberUpdatedState(orientationMode)
    val latestAzimuth by rememberUpdatedState(animatedAzimuth)

    val isZoomedIn = zoomScale > 1.03f
    val lockedSource = remember(sources, lockedSourceId) {
        lockedSourceId?.let { id -> sources.firstOrNull { it.id == id } }
    }

    fun focusOnSource(target: SignalSource, desiredZoom: Float = 2.8f) {
        val rotOffset = if (latestOrientation == RadarOrientationMode.HEADING_UP) -latestAzimuth else 0f
        val rad = (target.azimuthDegrees + rotOffset - 90f) * (PI / 180.0)
        val worldNorm = Offset(
            x = (cos(rad) * target.normalizedRadius).toFloat(),
            y = (sin(rad) * target.normalizedRadius).toFloat(),
        )
        val clampedZoom = desiredZoom.coerceIn(MIN_RADAR_ZOOM, MAX_RADAR_ZOOM)
        zoomScale = clampedZoom
        panNorm = clampRadarPanNorm(
            Offset(-worldNorm.x * clampedZoom, -worldNorm.y * clampedZoom),
            clampedZoom,
        )
        latestOnZoomInteraction()
    }

    fun stepZoom(multiplier: Float) {
        val nextZoom = (zoomScale * multiplier).coerceIn(MIN_RADAR_ZOOM, MAX_RADAR_ZOOM)
        if (nextZoom <= 1.03f) {
            zoomScale = MIN_RADAR_ZOOM
            panNorm = Offset.Zero
        } else {
            val ratio = nextZoom / zoomScale
            zoomScale = nextZoom
            panNorm = clampRadarPanNorm(Offset(panNorm.x * ratio, panNorm.y * ratio), nextZoom)
        }
        latestOnZoomInteraction()
    }

    fun resetZoom() {
        zoomScale = MIN_RADAR_ZOOM
        panNorm = Offset.Zero
        latestOnZoomInteraction()
    }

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
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    val touchSlopPx = viewConfiguration.touchSlop
                    val tapHitRadiusPx = 36.dp.toPx()
                    val doubleTapSlopPx = 32.dp.toPx()

                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val downPos = firstDown.position
                        var movedPastSlop = false
                        var wasTransformGesture = false
                        var singleTapConsumedElsewhere = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressedChanges = event.changes.filter { it.pressed }

                            if (pressedChanges.size >= 2) {
                                // Two-finger pinch zoom & simultaneous pan
                                wasTransformGesture = true
                                movedPastSlop = true
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = true)
                                val minDim = min(canvasSize.width, canvasSize.height).toFloat()
                                val maxRadiusPx = (minDim / 2f) * 0.86f
                                val centerPx = Offset(canvasSize.width / 2f, canvasSize.height / 2f)

                                val (nextZoom, nextPan) = applyPinchTransform(
                                    currentZoom = zoomScale,
                                    currentPanNorm = panNorm,
                                    zoomChange = zoomChange,
                                    panDeltaPx = panChange,
                                    centroidPx = centroid,
                                    canvasCenterPx = centerPx,
                                    maxRadiusPx = maxRadiusPx,
                                )
                                zoomScale = nextZoom
                                panNorm = nextPan
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (pressedChanges.size == 1) {
                                val change = pressedChanges.first()
                                if (change.isConsumed) {
                                    singleTapConsumedElsewhere = true
                                }
                                val distFromDown = hypot(
                                    change.position.x - downPos.x,
                                    change.position.y - downPos.y,
                                )
                                if (distFromDown > touchSlopPx) {
                                    movedPastSlop = true
                                }
                                // Only pan on single-finger drag when zoomed in so LazyColumn scrolls naturally at 1x
                                if (zoomScale > 1.03f && movedPastSlop) {
                                    wasTransformGesture = true
                                    val delta = change.positionChange()
                                    val minDim = min(canvasSize.width, canvasSize.height).toFloat()
                                    val maxRadiusPx = (minDim / 2f) * 0.86f
                                    if (maxRadiusPx > 1f) {
                                        val nextPan = Offset(
                                            x = panNorm.x + delta.x / maxRadiusPx,
                                            y = panNorm.y + delta.y / maxRadiusPx,
                                        )
                                        panNorm = clampRadarPanNorm(nextPan, zoomScale)
                                    }
                                    change.consume()
                                }
                            } else {
                                // All fingers lifted
                                break
                            }
                        }

                        if (!wasTransformGesture && !movedPastSlop && !singleTapConsumedElsewhere) {
                            val nowMs = System.currentTimeMillis()
                            val isDoubleTap = (nowMs - lastTapTimestampMs) <= 300L &&
                                hypot(downPos.x - lastTapPosition.x, downPos.y - lastTapPosition.y) <= doubleTapSlopPx

                            // Always allow single tap to select a hit blip immediately
                            val hit = lastPlottedPoints
                                .minByOrNull { hypot(it.center.x - downPos.x, it.center.y - downPos.y) }
                            val hitBlip = hit != null &&
                                hypot(hit.center.x - downPos.x, hit.center.y - downPos.y) <= tapHitRadiusPx

                            if (hitBlip && hit != null) {
                                latestOnSelectSource(hit.source.id)
                            }

                            if (isDoubleTap) {
                                lastTapTimestampMs = 0L
                                if (zoomScale > 1.03f) {
                                    zoomScale = MIN_RADAR_ZOOM
                                    panNorm = Offset.Zero
                                } else {
                                    val minDim = min(canvasSize.width, canvasSize.height).toFloat()
                                    val maxRadiusPx = (minDim / 2f) * 0.86f
                                    val centerPx = Offset(canvasSize.width / 2f, canvasSize.height / 2f)
                                    val (nextZoom, nextPan) = applyPinchTransform(
                                        currentZoom = MIN_RADAR_ZOOM,
                                        currentPanNorm = Offset.Zero,
                                        zoomChange = 2.6f,
                                        panDeltaPx = Offset.Zero,
                                        centroidPx = downPos,
                                        canvasCenterPx = centerPx,
                                        maxRadiusPx = maxRadiusPx,
                                    )
                                    zoomScale = nextZoom
                                    panNorm = nextPan
                                }
                                latestOnZoomInteraction()
                            } else {
                                lastTapTimestampMs = nowMs
                                lastTapPosition = downPos
                            }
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

            val panPx = Offset(panNorm.x * maxRadius, panNorm.y * maxRadius)
            val origin = center + panPx
            val scaledRadius = maxRadius * zoomScale

            // 1. Deep Tactical Dish Backdrop (stays anchored to viewport bezel)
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

            // Clip all zoomed internal radar geometry cleanly inside the circular aperture
            val apertureRadius = maxRadius * 1.03f
            val aperturePath = Path().apply {
                addOval(
                    Rect(
                        left = center.x - apertureRadius,
                        top = center.y - apertureRadius,
                        right = center.x + apertureRadius,
                        bottom = center.y + apertureRadius,
                    )
                )
            }

            val plotted = ArrayList<PlottedPoint>(sources.size)

            clipPath(aperturePath) {
                // 2. Concentric Range Rings (plus finer intermediate sub-rings when zoomed in)
                val ringFractions = if (zoomScale >= 2.0f) {
                    listOf(0.125f, 0.25f, 0.375f, 0.50f, 0.625f, 0.75f, 0.875f, 1.0f)
                } else {
                    listOf(0.25f, 0.50f, 0.75f, 1.0f)
                }
                val ringLabels = mapOf(
                    0.25f to "-45",
                    0.50f to "-65",
                    0.75f to "-85",
                    1.0f to "-105",
                )
                ringFractions.forEach { fraction ->
                    val r = scaledRadius * fraction
                    val isMajor = ringLabels.containsKey(fraction)
                    val isOuter = fraction == 1.0f
                    drawCircle(
                        color = when {
                            isOuter -> Color(0xFF284863)
                            isMajor -> Color(0xFF183145)
                            else -> Color(0xFF102334)
                        },
                        radius = r,
                        center = origin,
                        style = Stroke(
                            width = when {
                                isOuter -> 1.4.dp.toPx()
                                isMajor -> 1.dp.toPx()
                                else -> 0.7.dp.toPx()
                            },
                            pathEffect = if (!isOuter) PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) else null,
                        ),
                    )
                    ringLabels[fraction]?.let { label ->
                        val labelPt = Offset(origin.x + 5.dp.toPx(), origin.y - r + 2.dp.toPx())
                        if (hypot(labelPt.x - center.x, labelPt.y - center.y) < apertureRadius * 0.96f) {
                            drawRingLabel(
                                textMeasurer = textMeasurer,
                                label = label,
                                offset = labelPt,
                            )
                        }
                    }
                }

                // 12 radial azimuth lines (every 30 deg) rotated with compass around zoomed origin
                for (deg in 0 until 360 step 30) {
                    val screenDeg = deg + rotationOffset
                    val rad = (screenDeg - 90f) * (PI / 180.0)
                    val outerPt = Offset(
                        x = origin.x + (cos(rad) * scaledRadius).toFloat(),
                        y = origin.y + (sin(rad) * scaledRadius).toFloat(),
                    )
                    val isCardinal = deg % 90 == 0
                    drawLine(
                        color = if (isCardinal) Color(0xFF23425B) else Color(0xFF132638),
                        start = origin,
                        end = outerPt,
                        strokeWidth = if (isCardinal) 1.2.dp.toPx() else 0.8.dp.toPx(),
                    )
                }

                // 3. Optimal Signal Direction Cone (when bearing is calibrating or locked)
                if (bestDirectionAzimuthDeg != null) {
                    val coneCenterScreenDeg = bestDirectionAzimuthDeg + rotationOffset - 90f
                    val coneRadius = scaledRadius * 0.98f
                    drawArc(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                SignalEmerald.copy(alpha = 0.24f),
                                SignalEmerald.copy(alpha = 0.04f),
                            ),
                            center = origin,
                            radius = coneRadius,
                        ),
                        startAngle = coneCenterScreenDeg - 18f,
                        sweepAngle = 36f,
                        useCenter = true,
                        topLeft = Offset(origin.x - coneRadius, origin.y - coneRadius),
                        size = Size(coneRadius * 2f, coneRadius * 2f),
                    )
                }

                // 4. Sweeping Phosphor Radar Beam
                if (sweepAnimationEnabled) {
                    rotate(degrees = sweepAngle, pivot = origin) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                colorStops = arrayOf(
                                    0.00f to Color.Transparent,
                                    0.72f to Color.Transparent,
                                    0.94f to SignalEmerald.copy(alpha = 0.14f),
                                    1.00f to SignalEmerald.copy(alpha = 0.36f),
                                ),
                                center = origin,
                            ),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = true,
                            topLeft = Offset(origin.x - scaledRadius, origin.y - scaledRadius),
                            size = Size(scaledRadius * 2f, scaledRadius * 2f),
                        )
                        drawLine(
                            color = SignalEmerald.copy(alpha = 0.75f),
                            start = origin,
                            end = Offset(origin.x + scaledRadius, origin.y),
                            strokeWidth = 1.6.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }

                // 5. Plot Signal Sources (zoom spreads clustered transmitters apart while keeping blips crisp!)
                val maxLabels = if (zoomScale >= 2.2f) 16 else if (zoomScale >= 1.4f) 10 else 6
                val labeledIds = sources
                    .sortedWith(
                        compareByDescending<SignalSource> { it.id == lockedSourceId }
                            .thenByDescending { it.isPrimary }
                            .thenByDescending { it.qualityScore }
                    )
                    .take(maxLabels)
                    .map { it.id }
                    .toSet()

                val orderedSources = sources.sortedBy { it.id == lockedSourceId }
                orderedSources.forEach { source ->
                    val screenDeg = source.azimuthDegrees + rotationOffset
                    val rad = (screenDeg - 90f) * (PI / 180.0)
                    val distPx = scaledRadius * source.normalizedRadius
                    val pt = Offset(
                        x = origin.x + (cos(rad) * distPx).toFloat(),
                        y = origin.y + (sin(rad) * distPx).toFloat(),
                    )

                    val isVisibleInAperture = hypot(pt.x - center.x, pt.y - center.y) <= apertureRadius + 18.dp.toPx()
                    if (isVisibleInAperture) {
                        plotted += PlottedPoint(source = source, center = pt)
                    }

                    val isLocked = source.id == lockedSourceId
                    val baseColor = when (source.radioType) {
                        RadioType.WIFI -> RadarCyan
                        RadioType.CELLULAR -> CellularAmber
                        RadioType.BLUETOOTH -> BluetoothViolet
                    }

                    // Line from center observer to locked source
                    if (isLocked) {
                        drawLine(
                            color = SignalEmerald.copy(alpha = 0.55f),
                            start = origin,
                            end = pt,
                            strokeWidth = 1.4.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                        )
                    }

                    if (!isVisibleInAperture) return@forEach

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

                    // Crisp fixed-size blip radii so zooming isolates clustered transmitters instead of inflating them
                    val nodeRadius = when {
                        source.isPrimary -> 7.5.dp.toPx()
                        isLocked -> 7.dp.toPx()
                        else -> 5.4.dp.toPx()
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

                    // Dashed ring if bearing is still INITIAL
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

                    // Label tag for top/primary/locked blips (more labels appear as user zooms in)
                    if (source.id in labeledIds || zoomScale >= 2.8f) {
                        val shortName = source.displayName.take(if (zoomScale >= 2.0f) 14 else 11)
                        val tagText = "$shortName ${source.rssiDbm}"
                        val tagStyle = TextStyle(
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = if (isLocked || source.isPrimary) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 9.5.sp,
                            color = if (isLocked) SignalEmerald else Color(0xFFDDEBF7),
                        )
                        val measured = textMeasurer.measure(tagText, tagStyle)
                        val labelX = (pt.x + nodeRadius + 5.dp.toPx())
                            .coerceIn(
                                center.x - apertureRadius + 6.dp.toPx(),
                                center.x + apertureRadius - measured.size.width - 6.dp.toPx(),
                            )
                        val labelY = (pt.y - measured.size.height / 2f)
                            .coerceIn(
                                center.y - apertureRadius + 6.dp.toPx(),
                                center.y + apertureRadius - measured.size.height - 6.dp.toPx(),
                            )

                        drawRoundRect(
                            color = Color(0xCC07101A),
                            topLeft = Offset(labelX - 3.dp.toPx(), labelY - 1.dp.toPx()),
                            size = Size(measured.size.width + 6.dp.toPx(), measured.size.height + 2.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        )
                        drawText(
                            textLayoutResult = measured,
                            topLeft = Offset(labelX, labelY),
                        )
                    }
                }

                // 6. Observer Dot ("YOU") at radar origin
                drawCircle(
                    color = SignalEmerald.copy(alpha = 0.25f),
                    radius = 10.dp.toPx(),
                    center = origin,
                )
                drawCircle(
                    color = SignalEmerald,
                    radius = 4.5.dp.toPx(),
                    center = origin,
                )
                drawCircle(
                    color = Color.White,
                    radius = 2.dp.toPx(),
                    center = origin,
                )
            }
            lastPlottedPoints = plotted

            // 7. Outer Bezel Ring (unclipped so rim stays razor sharp)
            drawCircle(
                color = if (isZoomedIn) SignalEmerald.copy(alpha = 0.45f) else Color(0xFF1F384D),
                radius = maxRadius * 1.04f,
                center = center,
                style = Stroke(width = 1.6.dp.toPx()),
            )

            // 8. Cardinal Markers (N, E, S, W) around outer bezel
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

            // 9. Device Heading Marker on outer bezel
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
        }

        // Top-left live zoom scale badge when zoomed in
        AnimatedVisibility(
            visible = isZoomedIn,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp),
        ) {
            Surface(
                color = Color(0xD907131E),
                border = BorderStroke(1.dp, SignalEmerald.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("radar_zoom_badge"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${"%.1f".format(zoomScale)}×",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = SignalEmerald,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "ZOOM",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 9.sp,
                        color = Color(0xFF9AC0DB),
                    )
                }
            }
        }

        // Bottom-left Focus on Locked Transmitter button
        if (lockedSource != null) {
            Surface(
                color = Color(0xCC091622),
                border = BorderStroke(1.dp, Color(0xFF23425B)),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
            ) {
                IconButton(
                    onClick = { focusOnSource(lockedSource) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("radar_focus_target_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = stringResource(R.string.action_focus_target),
                        tint = SignalEmerald,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Bottom-right Zoom Controls (+ / - / Reset)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedVisibility(visible = isZoomedIn, enter = fadeIn(), exit = fadeOut()) {
                Surface(
                    color = Color(0xCC091622),
                    border = BorderStroke(1.dp, SignalEmerald.copy(alpha = 0.45f)),
                    shape = CircleShape,
                ) {
                    IconButton(
                        onClick = { resetZoom() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("radar_zoom_reset_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CenterFocusStrong,
                            contentDescription = stringResource(R.string.action_zoom_reset),
                            tint = SignalEmerald,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Surface(
                color = Color(0xCC091622),
                border = BorderStroke(1.dp, Color(0xFF23425B)),
                shape = RoundedCornerShape(24.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = { stepZoom(1.45f) },
                        enabled = zoomScale < MAX_RADAR_ZOOM - 0.05f,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("radar_zoom_in_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.action_zoom_in),
                            tint = if (zoomScale < MAX_RADAR_ZOOM - 0.05f) Color(0xFFDDEBF7) else Color(0xFF4A657A),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = { stepZoom(1f / 1.45f) },
                        enabled = isZoomedIn,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("radar_zoom_out_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = stringResource(R.string.action_zoom_out),
                            tint = if (isZoomedIn) Color(0xFFDDEBF7) else Color(0xFF4A657A),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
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
