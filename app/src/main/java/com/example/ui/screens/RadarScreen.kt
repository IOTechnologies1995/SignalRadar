package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CompassCalibration
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BearingConfidence
import com.example.model.RadarOrientationMode
import com.example.model.RadioFilter
import com.example.model.RadioType
import com.example.model.SignalSource
import com.example.rf.BearingSolver
import com.example.ui.SignalRadarUiState
import com.example.ui.components.BluetoothDisabledBanner
import com.example.ui.components.PermissionBannerCard
import com.example.ui.components.QualityBadge
import com.example.ui.components.RadarScope
import com.example.ui.components.RecommendationCard
import com.example.ui.components.WifiDisabledBanner
import com.example.ui.theme.LocalSignalColors
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun RadarScreen(
    state: SignalRadarUiState,
    onSelectSource: (String) -> Unit,
    onSelectFilter: (RadioFilter) -> Unit,
    onToggleOrientationMode: () -> Unit,
    onToggleSweepAnimation: () -> Unit,
    onToggleSoundEffects: () -> Unit,
    onResetSweepCalibration: () -> Unit,
    onManualScan: () -> Unit,
    onToggleTheme: () -> Unit,
    onSweepPulse: () -> Unit,
    onZoomInteraction: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= 760.dp

        if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1.05f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    RadarTopHudBar(
                        state = state,
                        onToggleSoundEffects = onToggleSoundEffects,
                        onToggleSweepAnimation = onToggleSweepAnimation,
                        onManualScan = onManualScan,
                        onToggleTheme = onToggleTheme,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    RadarControlsRow(
                        radioFilter = state.radioFilter,
                        orientationMode = state.orientationMode,
                        onSelectFilter = onSelectFilter,
                        onToggleOrientationMode = onToggleOrientationMode,
                        onResetSweepCalibration = onResetSweepCalibration,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    RadarScopeSection(
                        state = state,
                        onSelectSource = onSelectSource,
                        onSweepPulse = onSweepPulse,
                        onZoomInteraction = onZoomInteraction,
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(0.95f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    if (!state.permissionStatus.allGranted) {
                        item {
                            PermissionBannerCard(
                                onGrantClick = onRequestPermissions,
                                onOpenSettingsClick = onOpenAppSettings,
                            )
                        }
                    }
                    if (!state.isWifiEnabled) {
                        item {
                            WifiDisabledBanner(onOpenWifiSettings = onOpenWifiSettings)
                        }
                    }
                    if (state.isBluetoothSupported && !state.isBluetoothEnabled) {
                        item {
                            BluetoothDisabledBanner(onOpenBluetoothSettings = onOpenBluetoothSettings)
                        }
                    }
                    item {
                        TargetLockCard(
                            lockedSource = state.lockedSource,
                            deviceAzimuthDeg = state.deviceAzimuthDeg,
                            hasCompass = state.hasCompassSensor,
                        )
                    }
                    item {
                        Text(
                            text = stringResource(R.string.optimization_header),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    items(state.recommendations, key = { it.id }) { rec ->
                        RecommendationCard(recommendation = rec)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    RadarTopHudBar(
                        state = state,
                        onToggleSoundEffects = onToggleSoundEffects,
                        onToggleSweepAnimation = onToggleSweepAnimation,
                        onManualScan = onManualScan,
                        onToggleTheme = onToggleTheme,
                    )
                }

                if (!state.permissionStatus.allGranted) {
                    item {
                        PermissionBannerCard(
                            onGrantClick = onRequestPermissions,
                            onOpenSettingsClick = onOpenAppSettings,
                        )
                    }
                }

                if (!state.isWifiEnabled) {
                    item {
                        WifiDisabledBanner(onOpenWifiSettings = onOpenWifiSettings)
                    }
                }

                if (state.isBluetoothSupported && !state.isBluetoothEnabled) {
                    item {
                        BluetoothDisabledBanner(onOpenBluetoothSettings = onOpenBluetoothSettings)
                    }
                }

                item {
                    RadarControlsRow(
                        radioFilter = state.radioFilter,
                        orientationMode = state.orientationMode,
                        onSelectFilter = onSelectFilter,
                        onToggleOrientationMode = onToggleOrientationMode,
                        onResetSweepCalibration = onResetSweepCalibration,
                    )
                }

                item {
                    RadarScopeSection(
                        state = state,
                        onSelectSource = onSelectSource,
                        onSweepPulse = onSweepPulse,
                        onZoomInteraction = onZoomInteraction,
                    )
                }

                item {
                    TargetLockCard(
                        lockedSource = state.lockedSource,
                        deviceAzimuthDeg = state.deviceAzimuthDeg,
                        hasCompass = state.hasCompassSensor,
                    )
                }

                item {
                    Text(
                        text = stringResource(R.string.optimization_header),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                items(state.recommendations, key = { it.id }) { rec ->
                    RecommendationCard(recommendation = rec)
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun RadarTopHudBar(
    state: SignalRadarUiState,
    onToggleSoundEffects: () -> Unit,
    onToggleSweepAnimation: () -> Unit,
    onManualScan: () -> Unit,
    onToggleTheme: () -> Unit,
) {
    val signalColors = LocalSignalColors.current
    val primaryWifi = state.allSources.firstOrNull { it.radioType == RadioType.WIFI && it.isPrimary }
        ?: state.allSources.filter { it.radioType == RadioType.WIFI }.maxByOrNull { it.rssiDbm }
    val primaryCell = state.allSources.firstOrNull { it.radioType == RadioType.CELLULAR && it.isPrimary }
        ?: state.allSources.filter { it.radioType == RadioType.CELLULAR }.maxByOrNull { it.rssiDbm }
    val primaryBt = state.allSources.firstOrNull { it.radioType == RadioType.BLUETOOTH && it.isPrimary }
        ?: state.allSources.filter { it.radioType == RadioType.BLUETOOTH }.maxByOrNull { it.rssiDbm }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(signalColors.excellent)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "SignalRadar",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${state.deviceAzimuthDeg.roundToInt()}° ${BearingSolver.cardinalLabel(state.deviceAzimuthDeg)} • LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleSoundEffects,
                        modifier = Modifier.testTag("toggle_sound_button"),
                    ) {
                        Icon(
                            imageVector = if (state.soundEffectsEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                            contentDescription = if (state.soundEffectsEnabled) {
                                stringResource(R.string.action_sound_on)
                            } else {
                                stringResource(R.string.action_sound_off)
                            },
                            tint = if (state.soundEffectsEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    IconButton(
                        onClick = onToggleSweepAnimation,
                        modifier = Modifier.testTag("toggle_sweep_button"),
                    ) {
                        Icon(
                            imageVector = if (state.sweepAnimationEnabled) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.sweepAnimationEnabled) "Pause sweep" else "Resume sweep",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onManualScan,
                        modifier = Modifier.testTag("manual_scan_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.action_refresh_scan),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(
                        onClick = onToggleTheme,
                        modifier = Modifier.testTag("toggle_theme_button"),
                    ) {
                        Icon(
                            imageVector = if (state.darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "Toggle theme",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TelemetryPill(
                    icon = Icons.Rounded.Wifi,
                    tint = signalColors.wifi,
                    label = primaryWifi?.let { "${it.displayName.take(10)} ${it.rssiDbm} dBm" }
                        ?: "Wi-Fi: --",
                    modifier = Modifier.weight(1f),
                )
                TelemetryPill(
                    icon = Icons.Rounded.CellTower,
                    tint = signalColors.cellular,
                    label = primaryCell?.let {
                        "${it.cellDetails?.networkGen ?: "Cell"} ${it.rssiDbm} dBm"
                    } ?: "Cell: --",
                    modifier = Modifier.weight(1f),
                )
                TelemetryPill(
                    icon = Icons.Rounded.Bluetooth,
                    tint = signalColors.bluetooth,
                    label = primaryBt?.let { "${it.displayName.take(9)} ${it.rssiDbm}" }
                        ?: "BT: --",
                    modifier = Modifier.weight(0.92f),
                )
            }
        }
    }
}

@Composable
private fun TelemetryPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = tint.copy(alpha = 0.11f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.28f)),
        shape = RoundedCornerShape(10.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RadarControlsRow(
    radioFilter: RadioFilter,
    orientationMode: RadarOrientationMode,
    onSelectFilter: (RadioFilter) -> Unit,
    onToggleOrientationMode: () -> Unit,
    onResetSweepCalibration: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioFilter.entries.forEach { filter ->
            val label = when (filter) {
                RadioFilter.ALL -> stringResource(R.string.filter_all)
                RadioFilter.WIFI -> stringResource(R.string.filter_wifi)
                RadioFilter.CELLULAR -> stringResource(R.string.filter_cellular)
                RadioFilter.BLUETOOTH -> stringResource(R.string.filter_bluetooth)
            }
            FilterChip(
                selected = radioFilter == filter,
                onClick = { onSelectFilter(filter) },
                label = { Text(label) },
                modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}"),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }

        FilterChip(
            selected = orientationMode == RadarOrientationMode.HEADING_UP,
            onClick = onToggleOrientationMode,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Explore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            label = {
                Text(
                    if (orientationMode == RadarOrientationMode.HEADING_UP) {
                        stringResource(R.string.mode_heading_up)
                    } else {
                        stringResource(R.string.mode_north_up)
                    }
                )
            },
            modifier = Modifier.testTag("orientation_mode_chip"),
        )

        OutlinedButton(
            onClick = onResetSweepCalibration,
            modifier = Modifier.testTag("reset_sweep_button"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.CompassCalibration,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.action_reset_sweep),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun RadarScopeSection(
    state: SignalRadarUiState,
    onSelectSource: (String) -> Unit,
    onSweepPulse: () -> Unit,
    onZoomInteraction: () -> Unit,
) {
    val signalColors = LocalSignalColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RadarScope(
            sources = state.filteredSources,
            lockedSourceId = state.lockedSource?.id,
            deviceAzimuthDeg = state.deviceAzimuthDeg,
            orientationMode = state.orientationMode,
            sweepAnimationEnabled = state.sweepAnimationEnabled,
            bestDirectionAzimuthDeg = state.bestDirectionAzimuthDeg,
            onSelectSource = onSelectSource,
            onSweepPulse = onSweepPulse,
            onZoomInteraction = onZoomInteraction,
        )

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendDot(color = signalColors.wifi, text = "Wi-Fi (${state.filteredSources.count { it.radioType == RadioType.WIFI }})")
            Spacer(modifier = Modifier.width(12.dp))
            LegendDot(color = signalColors.cellular, text = "Cell (${state.filteredSources.count { it.radioType == RadioType.CELLULAR }})")
            Spacer(modifier = Modifier.width(12.dp))
            LegendDot(color = signalColors.bluetooth, text = "BT (${state.filteredSources.count { it.radioType == RadioType.BLUETOOTH }})")
            Spacer(modifier = Modifier.width(12.dp))
            LegendDot(color = signalColors.excellent, text = stringResource(R.string.radar_zoom_hint))
        }
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TargetLockCard(
    lockedSource: SignalSource?,
    deviceAzimuthDeg: Float,
    hasCompass: Boolean,
) {
    val signalColors = LocalSignalColors.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("target_lock_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
    ) {
        if (lockedSource == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Rounded.GpsFixed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.radar_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.radar_empty_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Card
        }

        val accent = when (lockedSource.radioType) {
            RadioType.WIFI -> signalColors.wifi
            RadioType.CELLULAR -> signalColors.cellular
            RadioType.BLUETOOTH -> signalColors.bluetooth
        }
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = when (lockedSource.radioType) {
                            RadioType.WIFI -> Icons.Rounded.Wifi
                            RadioType.CELLULAR -> Icons.Rounded.CellTower
                            RadioType.BLUETOOTH -> Icons.Rounded.Bluetooth
                        },
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.target_lock_header).uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = lockedSource.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                QualityBadge(quality = lockedSource.quality, score = lockedSource.qualityScore)
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Primary RF Readout Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricBox(
                    label = "LIVE",
                    value = "${lockedSource.rssiDbm} dBm",
                    valueColor = accent,
                    modifier = Modifier.weight(1f),
                )
                MetricBox(
                    label = "PEAK",
                    value = "${lockedSource.peakRssiDbm} dBm",
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                MetricBox(
                    label = if (lockedSource.radioType == RadioType.CELLULAR) "BAND" else "DIST",
                    value = if (lockedSource.radioType != RadioType.CELLULAR) {
                        lockedSource.estimatedDistanceMeters?.let {
                            if (it < 10f) "~${"%.1f".format(it)} m" else "~${it.roundToInt()} m"
                        } ?: "--"
                    } else {
                        lockedSource.cellDetails?.bandLabel ?: "--"
                    },
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Technical Sub-specs
            val subSpec = lockedSource.wifiDetails?.let { w ->
                "${w.band.label} • Ch ${w.channel} (${w.channelWidthMhz} MHz) • ${w.standardLabel} • ${w.security}" +
                    (w.linkSpeedMbps?.let { " • $it Mbps" } ?: "")
            } ?: lockedSource.cellDetails?.let { c ->
                buildString {
                    append(c.networkGen)
                    c.rsrpDbm?.let { append(" • RSRP $it dBm") }
                    c.rsrqDb?.let { append(" • RSRQ $it dB") }
                    c.sinrDb?.let { append(" • SINR $it dB") }
                }
            } ?: lockedSource.bluetoothDetails?.let { bt ->
                buildString {
                    append(bt.advertisingLabel)
                    append(" • ${bt.address}")
                    bt.txPowerDbm?.let { append(" • TX $it dBm") }
                }
            }.orEmpty()

            if (subSpec.isNotBlank()) {
                Text(
                    text = subSpec,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            // Directional Sweep Progress & Turn Cue
            val delta = BearingSolver.signedAngleDelta(deviceAzimuthDeg, lockedSource.azimuthDegrees)
            val absDelta = abs(delta).roundToInt()
            val directionCue = when {
                !hasCompass -> "Compass sensor unavailable on device"
                lockedSource.bearingConfidence == BearingConfidence.INITIAL ->
                    stringResource(R.string.bearing_confidence_initial)
                absDelta <= 15 -> stringResource(R.string.turn_aligned)
                delta > 0 -> "Turn $absDelta° right (${lockedSource.azimuthDegrees.roundToInt()}° ${BearingSolver.cardinalLabel(lockedSource.azimuthDegrees)})"
                else -> "Turn $absDelta° left (${lockedSource.azimuthDegrees.roundToInt()}° ${BearingSolver.cardinalLabel(lockedSource.azimuthDegrees)})"
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = directionCue,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (lockedSource.bearingConfidence == BearingConfidence.LOCKED) {
                        signalColors.excellent
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = "Sweep ${lockedSource.sweepCoveragePercent}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { (lockedSource.sweepCoveragePercent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

@Composable
private fun MetricBox(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
