package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.RadioFilter
import com.example.model.RadioType
import com.example.model.SignalSource
import com.example.model.SpotCheckpoint
import com.example.rf.BearingSolver
import com.example.ui.SignalRadarUiState
import com.example.ui.SourceSortMode
import com.example.ui.components.QualityBadge
import com.example.ui.theme.LocalSignalColors
import kotlin.math.roundToInt

@Composable
fun SourcesScreen(
    state: SignalRadarUiState,
    onSearchQueryChange: (String) -> Unit,
    onSelectSortMode: (SourceSortMode) -> Unit,
    onSelectFilter: (RadioFilter) -> Unit,
    onLocateSource: (String) -> Unit,
    onPinSpot: (String) -> Unit,
    onDeleteSpot: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var spotLabel by rememberSaveable { mutableStateOf("") }
    val signalColors = LocalSignalColors.current
    val bestSpotId = state.spotCheckpoints.maxByOrNull { it.combinedScore }?.id

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("sources_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Walk-Test Room Comparison Section
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.AddLocationAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.walk_test_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Snapshot live Wi-Fi & Cellular readings in each room to find the optimal placement.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = spotLabel,
                            onValueChange = { spotLabel = it },
                            placeholder = { Text("Room / spot (e.g. Desk)") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("spot_label_input"),
                        )
                        Button(
                            onClick = {
                                onPinSpot(spotLabel)
                                spotLabel = ""
                            },
                            modifier = Modifier.testTag("pin_spot_button"),
                        ) {
                            Text(stringResource(R.string.pin_spot_cta))
                        }
                    }

                    if (state.spotCheckpoints.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        state.spotCheckpoints.forEach { spot ->
                            SpotCheckpointRow(
                                spot = spot,
                                isBest = spot.id == bestSpotId && state.spotCheckpoints.size > 1,
                                onDelete = { onDeleteSpot(spot.id) },
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                }
            }
        }

        // Sources Directory Header & Controls
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${stringResource(R.string.sources_directory_title)} (${state.filteredSources.size})",
                    style = MaterialTheme.typography.titleMedium,
                )

                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Filter by SSID, BSSID, carrier, Bluetooth…") },
                    leadingIcon = {
                        Icon(imageVector = Icons.Rounded.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(imageVector = Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sources_search_input"),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RadioFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = state.radioFilter == filter,
                            onClick = { onSelectFilter(filter) },
                            label = {
                                Text(
                                    when (filter) {
                                        RadioFilter.ALL -> stringResource(R.string.filter_all)
                                        RadioFilter.WIFI -> stringResource(R.string.filter_wifi)
                                        RadioFilter.CELLULAR -> stringResource(R.string.filter_cellular)
                                        RadioFilter.BLUETOOTH -> stringResource(R.string.filter_bluetooth)
                                    }
                                )
                            },
                        )
                    }
                    SourceSortMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.sortMode == mode,
                            onClick = { onSelectSortMode(mode) },
                            label = { Text("Sort: ${mode.label}") },
                            modifier = Modifier.testTag("sort_chip_${mode.name.lowercase()}"),
                        )
                    }
                }
            }
        }

        if (state.filteredSources.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = "No matching RF sources detected right now.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(state.filteredSources, key = { it.id }) { source ->
                SourceDirectoryCard(
                    source = source,
                    isLocked = source.id == state.lockedSource?.id,
                    wifiColor = signalColors.wifi,
                    cellColor = signalColors.cellular,
                    bluetoothColor = signalColors.bluetooth,
                    onLocate = { onLocateSource(source.id) },
                )
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@Composable
private fun SpotCheckpointRow(
    spot: SpotCheckpoint,
    isBest: Boolean,
    onDelete: () -> Unit,
) {
    val signalColors = LocalSignalColors.current
    Surface(
        color = if (isBest) {
            signalColors.excellent.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
        border = if (isBest) BorderStroke(1.dp, signalColors.excellent.copy(alpha = 0.4f)) else null,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isBest) {
                Icon(
                    imageVector = Icons.Rounded.EmojiEvents,
                    contentDescription = "Best spot",
                    tint = signalColors.excellent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${spot.label} • Score ${spot.combinedScore}%",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isBest) signalColors.excellent else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Wi-Fi: ${spot.wifiDbm?.let { "$it dBm" } ?: "--"}  |  Cell: ${spot.cellDbm?.let { "$it dBm" } ?: "--"}  |  BT: ${spot.bluetoothDbm?.let { "$it dBm" } ?: "--"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete checkpoint",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SourceDirectoryCard(
    source: SignalSource,
    isLocked: Boolean,
    wifiColor: androidx.compose.ui.graphics.Color,
    cellColor: androidx.compose.ui.graphics.Color,
    bluetoothColor: androidx.compose.ui.graphics.Color,
    onLocate: () -> Unit,
) {
    val accent = when (source.radioType) {
        RadioType.WIFI -> wifiColor
        RadioType.CELLULAR -> cellColor
        RadioType.BLUETOOTH -> bluetoothColor
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("source_card_${source.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (isLocked) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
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
                        imageVector = when (source.radioType) {
                            RadioType.WIFI -> Icons.Rounded.Wifi
                            RadioType.CELLULAR -> Icons.Rounded.CellTower
                            RadioType.BLUETOOTH -> Icons.Rounded.Bluetooth
                        },
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = source.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = source.wifiDetails?.let { w ->
                            "${w.band.label} • Ch ${w.channel} • ${w.bssid}"
                        } ?: source.cellDetails?.let { c ->
                            "${c.bandLabel} • ${c.networkGen} • ${if (c.isServing) "Serving" else "Neighbor"}"
                        } ?: source.bluetoothDetails?.let { bt ->
                            "${bt.advertisingLabel} • ${bt.address}"
                        }.orEmpty()
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                QualityBadge(quality = source.quality, score = source.qualityScore)
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val distText = source.estimatedDistanceMeters?.let { "~${it.roundToInt()} m • " } ?: ""
                Text(
                    text = "${source.rssiDbm} dBm • $distText${source.azimuthDegrees.roundToInt()}° ${BearingSolver.cardinalLabel(source.azimuthDegrees)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(
                    onClick = onLocate,
                    modifier = Modifier.testTag("locate_source_${source.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.locate_on_radar))
                }
            }
        }
    }
}
