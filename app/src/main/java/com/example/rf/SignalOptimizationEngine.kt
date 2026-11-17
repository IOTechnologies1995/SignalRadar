package com.example.rf

import com.example.model.BearingConfidence
import com.example.model.ChannelCongestionInfo
import com.example.model.ChannelScore
import com.example.model.OptimizationRecommendation
import com.example.model.RadioType
import com.example.model.RecommendationPriority
import com.example.model.SignalSource
import com.example.model.WifiBand
import kotlin.math.abs
import kotlin.math.roundToInt

object SignalOptimizationEngine {

    fun wifiFrequencyToChannel(frequencyMhz: Int): Int {
        return when {
            frequencyMhz == 2484 -> 14
            frequencyMhz in 2412..2472 -> ((frequencyMhz - 2412) / 5) + 1
            frequencyMhz in 5170..5885 -> ((frequencyMhz - 5180) / 5) + 36
            frequencyMhz in 5955..7115 -> ((frequencyMhz - 5955) / 5) + 1
            else -> 0
        }
    }

    fun wifiFrequencyToBand(frequencyMhz: Int): WifiBand {
        return when {
            frequencyMhz >= 5925 -> WifiBand.BAND_6_GHZ
            frequencyMhz >= 4900 -> WifiBand.BAND_5_GHZ
            else -> WifiBand.BAND_2_4_GHZ
        }
    }

    fun analyzeChannelCongestion(
        wifiSources: List<SignalSource>,
        band: WifiBand,
    ): ChannelCongestionInfo {
        val bandSources = wifiSources.filter { it.wifiDetails?.band == band }
        val candidateChannels = when (band) {
            WifiBand.BAND_2_4_GHZ -> listOf(1, 6, 11)
            WifiBand.BAND_5_GHZ -> listOf(36, 40, 44, 48, 149, 153, 157, 161)
            WifiBand.BAND_6_GHZ -> listOf(1, 5, 9, 13, 17, 21, 37, 53)
        }

        val scores = candidateChannels.map { candidate ->
            var interference = 0.0
            var overlappingCount = 0
            var strongestDbm: Int? = null

            for (source in bandSources) {
                val details = source.wifiDetails ?: continue
                if (details.isConnected) continue // Don't penalize our own AP against itself
                val ch = details.channel
                val channelGap = abs(ch - candidate)
                val overlapWeight = when (band) {
                    WifiBand.BAND_2_4_GHZ -> when {
                        channelGap == 0 -> 1.0
                        channelGap <= 4 -> (5.0 - channelGap) / 5.0
                        else -> 0.0
                    }
                    WifiBand.BAND_5_GHZ, WifiBand.BAND_6_GHZ -> when {
                        channelGap == 0 -> 1.0
                        channelGap <= 2 -> 0.45
                        else -> 0.0
                    }
                }

                if (overlapWeight > 0.0) {
                    overlappingCount += 1
                    val powerNorm = ((source.rssiDbm + 100).coerceIn(5, 65)) / 65.0
                    interference += overlapWeight * powerNorm * 35.0
                    if (strongestDbm == null || source.rssiDbm > strongestDbm) {
                        strongestDbm = source.rssiDbm
                    }
                }
            }

            ChannelScore(
                channel = candidate,
                overlappingApCount = overlappingCount,
                congestionScore = interference.roundToInt().coerceIn(0, 100),
                peakRssiDbm = strongestDbm,
            )
        }

        val best = scores.minByOrNull { it.congestionScore * 100 + it.overlappingApCount }
            ?: ChannelScore(candidateChannels.first(), 0, 0, null)

        val summary = if (bandSources.isEmpty()) {
            "No competing ${band.label} access points detected nearby."
        } else {
            "Channel ${best.channel} has the lowest interference (${best.overlappingApCount} overlapping APs)."
        }

        return ChannelCongestionInfo(
            band = band,
            channelScores = scores,
            recommendedChannel = best.channel,
            summary = summary,
        )
    }

    fun generateRecommendations(
        sources: List<SignalSource>,
        lockedSource: SignalSource?,
        deviceAzimuthDeg: Float,
        congestion24: ChannelCongestionInfo,
        congestion5: ChannelCongestionInfo,
    ): List<OptimizationRecommendation> {
        val recommendations = mutableListOf<OptimizationRecommendation>()
        val connectedWifi = sources.firstOrNull { it.wifiDetails?.isConnected == true }
        val servingCell = sources.firstOrNull { it.cellDetails?.isServing == true }
        val wifiSources = sources.filter { it.radioType == RadioType.WIFI }

        // 1. Target Lock Directional Guidance
        if (lockedSource != null) {
            when (lockedSource.bearingConfidence) {
                BearingConfidence.INITIAL -> {
                    recommendations += OptimizationRecommendation(
                        id = "sweep_calibrate",
                        title = "Sweep 360° for Source Bearing",
                        detail = "Slowly rotate your phone in a full circle so SignalRadar can lock the direction of ${lockedSource.displayName}.",
                        priority = RecommendationPriority.HIGH,
                        radioType = lockedSource.radioType,
                    )
                }
                BearingConfidence.CALIBRATING, BearingConfidence.LOCKED -> {
                    val delta = BearingSolver.signedAngleDelta(deviceAzimuthDeg, lockedSource.azimuthDegrees)
                    val absDelta = abs(delta).roundToInt()
                    if (absDelta > 18) {
                        val turnDir = if (delta > 0f) "right" else "left"
                        recommendations += OptimizationRecommendation(
                            id = "align_bearing",
                            title = "Turn $absDelta° $turnDir toward ${lockedSource.displayName}",
                            detail = "Peak signal measured at ${lockedSource.azimuthDegrees.roundToInt()}° ${BearingSolver.cardinalLabel(lockedSource.azimuthDegrees)} (${lockedSource.peakRssiDbm} dBm peak).",
                            priority = RecommendationPriority.HIGH,
                            radioType = lockedSource.radioType,
                        )
                    } else {
                        recommendations += OptimizationRecommendation(
                            id = "aligned_bearing",
                            title = "Aligned with ${lockedSource.displayName} Peak",
                            detail = "Facing ${lockedSource.azimuthDegrees.roundToInt()}° ${BearingSolver.cardinalLabel(lockedSource.azimuthDegrees)}. Move closer along this vector to gain dBm.",
                            priority = RecommendationPriority.LOW,
                            radioType = lockedSource.radioType,
                        )
                    }
                }
            }
        }

        // 2. Wi-Fi Band & Channel Optimization
        if (connectedWifi?.wifiDetails != null) {
            val details = connectedWifi.wifiDetails
            if (details.band == WifiBand.BAND_2_4_GHZ) {
                val matching5Ghz = wifiSources.firstOrNull { candidate ->
                    val cDetails = candidate.wifiDetails
                    cDetails != null &&
                        cDetails.band == WifiBand.BAND_5_GHZ &&
                        cDetails.ssid.equals(details.ssid, ignoreCase = true) &&
                        candidate.rssiDbm >= -72
                }
                if (matching5Ghz != null) {
                    recommendations += OptimizationRecommendation(
                        id = "prefer_5ghz",
                        title = "5 GHz Band Available (${matching5Ghz.rssiDbm} dBm)",
                        detail = "Same SSID detected on 5 GHz Ch ${matching5Ghz.wifiDetails?.channel} with solid strength. Prefer 5 GHz for higher throughput and lower latency.",
                        priority = RecommendationPriority.HIGH,
                        radioType = RadioType.WIFI,
                    )
                }
                val currentChannelScore = congestion24.channelScores.firstOrNull { it.channel == details.channel }
                if (details.channel != congestion24.recommendedChannel &&
                    (currentChannelScore == null || currentChannelScore.overlappingApCount >= 2)
                ) {
                    recommendations += OptimizationRecommendation(
                        id = "wifi_24_channel",
                        title = "Switch 2.4 GHz Router to Channel ${congestion24.recommendedChannel}",
                        detail = "Current Ch ${details.channel} sees congestion. Ch ${congestion24.recommendedChannel} has the lowest co-channel overlap nearby.",
                        priority = RecommendationPriority.MEDIUM,
                        radioType = RadioType.WIFI,
                    )
                }
            } else if (details.band == WifiBand.BAND_5_GHZ) {
                if (connectedWifi.rssiDbm < -74) {
                    recommendations += OptimizationRecommendation(
                        id = "weak_5ghz",
                        title = "5 GHz Edge Signal (${connectedWifi.rssiDbm} dBm)",
                        detail = "5 GHz attenuates quickly through walls. Reposition toward the AP bearing or elevate the router above obstructions.",
                        priority = RecommendationPriority.MEDIUM,
                        radioType = RadioType.WIFI,
                    )
                }
                val current5Score = congestion5.channelScores.firstOrNull { it.channel == details.channel }
                if (current5Score != null && current5Score.overlappingApCount >= 2 && details.channel != congestion5.recommendedChannel) {
                    recommendations += OptimizationRecommendation(
                        id = "wifi_5_channel",
                        title = "Cleaner 5 GHz Channel: ${congestion5.recommendedChannel}",
                        detail = "Ch ${details.channel} shares spectrum with ${current5Score.overlappingApCount} nearby APs. Ch ${congestion5.recommendedChannel} is quieter.",
                        priority = RecommendationPriority.MEDIUM,
                        radioType = RadioType.WIFI,
                    )
                }
            }
        }

        // 3. Cellular RF Diagnostics
        if (servingCell?.cellDetails != null) {
            val cell = servingCell.cellDetails
            if (servingCell.rssiDbm < -105) {
                recommendations += OptimizationRecommendation(
                    id = "cell_weak",
                    title = "Weak ${cell.networkGen} Signal (${servingCell.rssiDbm} dBm)",
                    detail = "Move near an exterior window facing ${servingCell.azimuthDegrees.roundToInt()}° ${BearingSolver.cardinalLabel(servingCell.azimuthDegrees)} or enable Wi-Fi Calling indoors.",
                    priority = RecommendationPriority.HIGH,
                    radioType = RadioType.CELLULAR,
                )
            }
            if ((cell.rsrqDb != null && cell.rsrqDb < -14) || (cell.sinrDb != null && cell.sinrDb < 3)) {
                recommendations += OptimizationRecommendation(
                    id = "cell_interference",
                    title = "High Cellular Interference Detected",
                    detail = "RSRQ ${cell.rsrqDb ?: "--"} dB / SINR ${cell.sinrDb ?: "--"} dB indicates tower congestion or multipath interference.",
                    priority = RecommendationPriority.MEDIUM,
                    radioType = RadioType.CELLULAR,
                )
            }
        }

        // 4. Bluetooth & 2.4 GHz ISM Coexistence Diagnostics
        val bluetoothSources = sources.filter { it.radioType == RadioType.BLUETOOTH }
        if (connectedWifi?.wifiDetails?.band == WifiBand.BAND_2_4_GHZ && bluetoothSources.count { it.rssiDbm >= -70 } >= 4) {
            recommendations += OptimizationRecommendation(
                id = "bt_wifi_coexistence",
                title = "2.4 GHz BLE + Wi-Fi Coexistence Load",
                detail = "${bluetoothSources.count { it.rssiDbm >= -70 }} strong Bluetooth transmitters share the 2.4 GHz ISM band with your Wi-Fi. Moving Wi-Fi to 5 GHz eliminates Bluetooth frequency-hopping interference.",
                priority = RecommendationPriority.MEDIUM,
                radioType = RadioType.BLUETOOTH,
            )
        } else if (lockedSource?.radioType == RadioType.BLUETOOTH && lockedSource.rssiDbm < -82) {
            recommendations += OptimizationRecommendation(
                id = "bt_weak_range",
                title = "Weak BLE Link (${lockedSource.rssiDbm} dBm)",
                detail = "Reduce obstacles or distance toward ${lockedSource.azimuthDegrees.roundToInt()}° ${BearingSolver.cardinalLabel(lockedSource.azimuthDegrees)} to prevent audio dropouts or packet loss.",
                priority = RecommendationPriority.MEDIUM,
                radioType = RadioType.BLUETOOTH,
            )
        }

        if (recommendations.isEmpty()) {
            recommendations += OptimizationRecommendation(
                id = "optimal_state",
                title = "RF Link Operating Cleanly",
                detail = "Primary links show healthy signal margin. Pin a Walk-Test Checkpoint in Sources to compare rooms.",
                priority = RecommendationPriority.LOW,
                radioType = null,
            )
        }

        return recommendations.take(4)
    }
}
