package com.example.rf

import com.example.model.BearingConfidence
import com.example.model.RadioType
import com.example.model.SignalQuality
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

data class BearingEstimate(
    val azimuthDegrees: Float,
    val confidence: BearingConfidence,
    val sweepCoveragePercent: Int,
    val peakRssiDbm: Int,
    val avgRssiDbm: Int,
)

/**
 * Tracks directional RSSI observations across 36 angular sectors (10° each) per signal source
 * as the user sweeps/rotates the device, computing a circular weighted peak bearing.
 */
class BearingSolver {
    private class SourceHistory(
        val initialAzimuth: Float,
    ) {
        val sectorRssi = mutableMapOf<Int, Double>()
        var peakRssi: Int = Int.MIN_VALUE
        var sumRssi: Long = 0L
        var count: Int = 0
        var lastBearing: Float = initialAzimuth
    }

    private val histories = mutableMapOf<String, SourceHistory>()

    fun reset() {
        histories.clear()
    }

    fun observe(
        sourceId: String,
        rssiDbm: Int,
        deviceAzimuthDeg: Float,
        hasCompass: Boolean,
    ): BearingEstimate {
        val history = histories.getOrPut(sourceId) {
            SourceHistory(initialAzimuth = deterministicInitialAzimuth(sourceId))
        }

        if (rssiDbm > history.peakRssi) {
            history.peakRssi = rssiDbm
        }
        history.sumRssi += rssiDbm.toLong()
        history.count += 1

        if (hasCompass) {
            val normalizedAz = normalizeAngle(deviceAzimuthDeg)
            val sector = ((normalizedAz / 10f).toInt()).coerceIn(0, 35)
            val prev = history.sectorRssi[sector]
            history.sectorRssi[sector] = if (prev == null) {
                rssiDbm.toDouble()
            } else {
                prev * 0.65 + rssiDbm * 0.35
            }
        }

        val coveragePercent = ((history.sectorRssi.size / 36f) * 100f).roundToInt().coerceIn(0, 100)
        val avgRssi = (history.sumRssi / history.count.coerceAtLeast(1)).toInt()

        val (bearing, confidence) = computeBearingAndConfidence(history, coveragePercent)
        history.lastBearing = bearing

        return BearingEstimate(
            azimuthDegrees = bearing,
            confidence = confidence,
            sweepCoveragePercent = coveragePercent,
            peakRssiDbm = history.peakRssi,
            avgRssiDbm = avgRssi,
        )
    }

    private fun computeBearingAndConfidence(
        history: SourceHistory,
        coveragePercent: Int,
    ): Pair<Float, BearingConfidence> {
        val bins = history.sectorRssi
        if (bins.size < 3) {
            return history.initialAzimuth to BearingConfidence.INITIAL
        }

        val minRssi = bins.values.minOrNull() ?: return history.initialAzimuth to BearingConfidence.INITIAL
        val maxRssi = bins.values.maxOrNull() ?: return history.initialAzimuth to BearingConfidence.INITIAL
        val spread = maxRssi - minRssi

        if (spread < 1.2) {
            val conf = if (coveragePercent >= 50) BearingConfidence.CALIBRATING else BearingConfidence.INITIAL
            return history.lastBearing to conf
        }

        // Exponentially weight sectors near the strongest observed RSSI
        var sumSin = 0.0
        var sumCos = 0.0
        var totalWeight = 0.0
        for ((sector, rssi) in bins) {
            val centerRad = ((sector * 10.0 + 5.0) * PI) / 180.0
            val weight = exp((rssi - maxRssi) * 0.45)
            sumSin += sin(centerRad) * weight
            sumCos += cos(centerRad) * weight
            totalWeight += weight
        }

        val estimatedBearing = if (totalWeight > 0.0) {
            val deg = Math.toDegrees(atan2(sumSin, sumCos)).toFloat()
            normalizeAngle(deg)
        } else {
            history.initialAzimuth
        }

        val confidence = when {
            bins.size >= 16 && spread >= 2.0 -> BearingConfidence.LOCKED
            bins.size >= 4 -> BearingConfidence.CALIBRATING
            else -> BearingConfidence.INITIAL
        }

        return estimatedBearing to confidence
    }

    companion object {
        fun normalizeAngle(angleDeg: Float): Float {
            val mod = angleDeg % 360f
            return if (mod < 0f) mod + 360f else mod
        }

        /**
         * Returns signed shortest angular delta in [-180, +180] from [currentDeg] to [targetDeg].
         * Positive = turn right (clockwise), Negative = turn left (counter-clockwise).
         */
        fun signedAngleDelta(currentDeg: Float, targetDeg: Float): Float {
            val diff = (targetDeg - currentDeg + 540f) % 360f - 180f
            return diff
        }

        fun cardinalLabel(azimuthDeg: Float): String {
            val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
            val index = ((normalizeAngle(azimuthDeg) + 22.5f) / 45f).toInt() % 8
            return dirs[index]
        }

        fun deterministicInitialAzimuth(sourceId: String): Float {
            val hash = abs(sourceId.hashCode())
            return ((hash % 36) * 10f)
        }

        fun estimateWifiDistanceMeters(frequencyMhz: Int, rssiDbm: Int): Float {
            if (frequencyMhz <= 0) return 10f
            val freq = frequencyMhz.toDouble().coerceAtLeast(2400.0)
            // Indoor log-distance path loss approximation
            val expVal = (27.55 - (20.0 * log10(freq)) + abs(rssiDbm.toDouble())) / 24.0
            return 10.0.pow(expVal).toFloat().coerceIn(0.4f, 180f)
        }

        fun estimateBluetoothDistanceMeters(rssiDbm: Int, txPowerAt1mDbm: Int?): Float {
            // Standard BLE 1m reference is ~-59 dBm when txPower isn't advertised (or txPower - 41 dB for raw TxPower)
            val reference1m = when {
                txPowerAt1mDbm != null && txPowerAt1mDbm in -100..-30 -> txPowerAt1mDbm
                txPowerAt1mDbm != null && txPowerAt1mDbm in -20..20 -> txPowerAt1mDbm - 60
                else -> -59
            }
            val pathLossExponent = 2.3
            val ratio = (reference1m - rssiDbm) / (10.0 * pathLossExponent)
            return 10.0.pow(ratio).toFloat().coerceIn(0.2f, 80f)
        }

        fun rssiToQualityScore(radioType: RadioType, rssiDbm: Int): Int {
            return when (radioType) {
                RadioType.WIFI -> {
                    // -35 dBm -> 100, -95 dBm -> 0
                    (((rssiDbm + 95f) / 60f) * 100f).roundToInt().coerceIn(0, 100)
                }
                RadioType.CELLULAR -> {
                    // -65 dBm -> 100, -125 dBm -> 0
                    (((rssiDbm + 125f) / 60f) * 100f).roundToInt().coerceIn(0, 100)
                }
                RadioType.BLUETOOTH -> {
                    // -40 dBm -> 100, -100 dBm -> 0
                    (((rssiDbm + 100f) / 60f) * 100f).roundToInt().coerceIn(0, 100)
                }
            }
        }

        fun rssiToQuality(radioType: RadioType, rssiDbm: Int): SignalQuality {
            return when (radioType) {
                RadioType.WIFI -> when {
                    rssiDbm >= -55 -> SignalQuality.EXCELLENT
                    rssiDbm >= -67 -> SignalQuality.GOOD
                    rssiDbm >= -80 -> SignalQuality.FAIR
                    else -> SignalQuality.POOR
                }
                RadioType.CELLULAR -> when {
                    rssiDbm >= -80 -> SignalQuality.EXCELLENT
                    rssiDbm >= -95 -> SignalQuality.GOOD
                    rssiDbm >= -110 -> SignalQuality.FAIR
                    else -> SignalQuality.POOR
                }
                RadioType.BLUETOOTH -> when {
                    rssiDbm >= -60 -> SignalQuality.EXCELLENT
                    rssiDbm >= -72 -> SignalQuality.GOOD
                    rssiDbm >= -85 -> SignalQuality.FAIR
                    else -> SignalQuality.POOR
                }
            }
        }

        /**
         * Maps signal strength to normalized radar radius:
         * strong signals sit closer to center (0.14f), weak signals near outer rim (0.90f).
         */
        fun rssiToNormalizedRadius(radioType: RadioType, rssiDbm: Int): Float {
            val quality = rssiToQualityScore(radioType, rssiDbm) / 100f
            return (0.90f - quality * 0.74f).coerceIn(0.14f, 0.90f)
        }
    }
}
