package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ChannelCongestionInfo
import com.example.model.RadioType
import com.example.model.SignalSource
import com.example.model.WifiBand
import com.example.rf.SignalOptimizationEngine
import com.example.ui.SignalRadarUiState
import com.example.ui.components.ChannelSpectrumChart
import com.example.ui.components.QualityBadge
import com.example.ui.components.SignalTimelineChart
import com.example.ui.theme.LocalSignalColors
import kotlin.math.roundToInt

@Composable
fun AnalyzerScreen(
    state: SignalRadarUiState,
    onSelectAnalyzerBand: (WifiBand) -> Unit,
    modifier: Modifier = Modifier,
) {
    val signalColors = LocalSignalColors.current
    val wifiSources = state.allSources.filter { it.radioType == RadioType.WIFI }
    val cellSources = state.allSources.filter { it.radioType == RadioType.CELLULAR }
    val btSources = state.allSources.filter { it.radioType == RadioType.BLUETOOTH }

    val activeCongestion: ChannelCongestionInfo = when (state.analyzerBand) {
        WifiBand.BAND_2_4_GHZ -> state.congestion24Ghz
        WifiBand.BAND_5_GHZ -> state.congestion5Ghz
        WifiBand.BAND_6_GHZ -> SignalOptimizationEngine.analyzeChannelCongestion(
            wifiSources = wifiSources,
            band = WifiBand.BAND_6_GHZ,
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("analyzer_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Live 60s dBm Waveform Timeline
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Timeline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.analyzer_timeline_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val wifiValues = state.signalHistory.mapNotNull { it.wifiRssiDbm }
                    val cellValues = state.signalHistory.mapNotNull { it.cellRssiDbm }
                    val btValues = state.signalHistory.mapNotNull { it.bluetoothRssiDbm }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TimelineStatChip(
                            title = "Wi-Fi",
                            color = signalColors.wifi,
                            current = wifiValues.lastOrNull(),
                            avg = wifiValues.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
                            modifier = Modifier.weight(1f),
                        )
                        TimelineStatChip(
                            title = "Cell",
                            color = signalColors.cellular,
                            current = cellValues.lastOrNull(),
                            avg = cellValues.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
                            modifier = Modifier.weight(1f),
                        )
                        TimelineStatChip(
                            title = "BT",
                            color = signalColors.bluetooth,
                            current = btValues.lastOrNull(),
                            avg = btValues.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    SignalTimelineChart(samples = state.signalHistory)
                }
            }
        }

        // 2. Wi-Fi Channel Spectrum & Interference Analyzer
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Wifi,
                                contentDescription = null,
                                tint = signalColors.wifi,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.analyzer_spectrum_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WifiBand.entries.forEach { band ->
                            FilterChip(
                                selected = state.analyzerBand == band,
                                onClick = { onSelectAnalyzerBand(band) },
                                label = { Text(band.label) },
                                modifier = Modifier.testTag("band_chip_${band.name.lowercase()}"),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    ChannelSpectrumChart(
                        wifiSources = wifiSources,
                        band = state.analyzerBand,
                        recommendedChannel = activeCongestion.recommendedChannel,
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Best Channel Banner
                    Surface(
                        color = signalColors.excellent.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, signalColors.excellent.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = signalColors.excellent,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${stringResource(R.string.recommended_channel_label)}: Ch ${activeCongestion.recommendedChannel}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = signalColors.excellent,
                                )
                                Text(
                                    text = activeCongestion.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (activeCongestion.channelScores.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        activeCongestion.channelScores.forEach { score ->
                            ChannelBarRow(
                                channel = score.channel,
                                apCount = score.overlappingApCount,
                                congestion = score.congestionScore,
                                isBest = score.channel == activeCongestion.recommendedChannel,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                }
            }
        }

        // 3. Cellular RF Diagnostics
        item {
            Text(
                text = stringResource(R.string.analyzer_cellular_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (cellSources.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CellTower,
                            contentDescription = null,
                            tint = signalColors.cellular,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "No cellular tower telemetry detected. Check SIM/cellular radio or grant Location & Phone State permissions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(cellSources, key = { it.id }) { cellSource ->
                CellularDiagnosticsCard(source = cellSource)
            }
        }

        // 4. Bluetooth LE Proximity Diagnostics
        item {
            Text(
                text = stringResource(R.string.analyzer_bluetooth_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (btSources.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bluetooth,
                            contentDescription = null,
                            tint = signalColors.bluetooth,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = if (!state.isBluetoothSupported) {
                                "Bluetooth Low Energy hardware is not available on this device."
                            } else if (!state.isBluetoothEnabled) {
                                "Bluetooth radio is turned off. Enable Bluetooth to analyze nearby BLE devices."
                            } else {
                                "No Bluetooth LE transmitters detected in range yet. Tap Scan Now on Radar to refresh."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(btSources.take(8), key = { it.id }) { btSource ->
                BluetoothDiagnosticsCard(source = btSource)
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@Composable
private fun TimelineStatChip(
    title: String,
    color: Color,
    current: Int?,
    avg: Int?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = "$title: ${current?.let { "$it dBm" } ?: "--"}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Avg ${avg?.let { "$it dBm" } ?: "--"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ChannelBarRow(
    channel: Int,
    apCount: Int,
    congestion: Int,
    isBest: Boolean,
) {
    val signalColors = LocalSignalColors.current
    val barColor = when {
        isBest -> signalColors.excellent
        congestion >= 60 -> signalColors.poor
        congestion >= 30 -> signalColors.fair
        else -> signalColors.wifi
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Ch $channel",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isBest) FontWeight.Bold else FontWeight.Normal,
            color = if (isBest) signalColors.excellent else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(54.dp),
        )
        LinearProgressIndicator(
            progress = { (congestion / 100f).coerceIn(0.04f, 1f) },
            modifier = Modifier
                .weight(1f)
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = "$apCount APs",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(48.dp),
        )
    }
}

@Composable
private fun CellularDiagnosticsCard(source: SignalSource) {
    val cell = source.cellDetails ?: return
    val signalColors = LocalSignalColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (cell.isServing) signalColors.cellular.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (cell.isServing) "SERVING TOWER • ${cell.networkGen}" else "NEIGHBOR CELL • ${cell.networkGen}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (cell.isServing) signalColors.cellular else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${cell.operatorName} (${cell.bandLabel})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                QualityBadge(quality = source.quality, score = source.qualityScore)
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RfStatPill("RSRP", cell.rsrpDbm?.let { "$it dBm" } ?: "${source.rssiDbm} dBm", Modifier.weight(1f))
                RfStatPill("RSRQ", cell.rsrqDb?.let { "$it dB" } ?: "--", Modifier.weight(1f))
                RfStatPill("SINR", cell.sinrDb?.let { "$it dB" } ?: "--", Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RfStatPill("PCI", cell.pci?.toString() ?: "--", Modifier.weight(1f))
                RfStatPill("ARFCN", cell.arfcn?.toString() ?: "--", Modifier.weight(1f))
                RfStatPill("CQI / TA", "${cell.cqi ?: "--"} / ${cell.timingAdvance ?: "--"}", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun BluetoothDiagnosticsCard(source: SignalSource) {
    val bt = source.bluetoothDetails ?: return
    val signalColors = LocalSignalColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (bt.isBonded) signalColors.bluetooth.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${bt.advertisingLabel.uppercase()} • ${bt.address}",
                        style = MaterialTheme.typography.labelSmall,
                        color = signalColors.bluetooth,
                    )
                    Text(
                        text = bt.deviceName,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                QualityBadge(quality = source.quality, score = source.qualityScore)
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RfStatPill("RSSI", "${source.rssiDbm} dBm", Modifier.weight(1f))
                RfStatPill(
                    "EST. DIST",
                    source.estimatedDistanceMeters?.let {
                        if (it < 10f) "~${"%.1f".format(it)} m" else "~${it.roundToInt()} m"
                    } ?: "--",
                    Modifier.weight(1f),
                )
                RfStatPill("TX PWR", bt.txPowerDbm?.let { "$it dBm" } ?: "--", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RfStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(10.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
