package com.example.model

enum class RadioType {
    WIFI,
    CELLULAR,
    BLUETOOTH,
}

enum class SignalQuality(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    POOR("Poor"),
}

enum class BearingConfidence {
    INITIAL,
    CALIBRATING,
    LOCKED,
}

enum class RadarOrientationMode {
    HEADING_UP,
    NORTH_UP,
}

enum class RadioFilter {
    ALL,
    WIFI,
    CELLULAR,
    BLUETOOTH,
}

enum class WifiBand(val label: String) {
    BAND_2_4_GHZ("2.4 GHz"),
    BAND_5_GHZ("5 GHz"),
    BAND_6_GHZ("6 GHz"),
}

enum class MainTab {
    RADAR,
    ANALYZER,
    SOURCES,
}

enum class RecommendationPriority {
    HIGH,
    MEDIUM,
    LOW,
}

data class WifiSourceDetails(
    val ssid: String,
    val bssid: String,
    val frequencyMhz: Int,
    val channel: Int,
    val band: WifiBand,
    val channelWidthMhz: Int,
    val standardLabel: String,
    val linkSpeedMbps: Int?,
    val security: String,
    val isConnected: Boolean,
)

data class CellularSourceDetails(
    val operatorName: String,
    val networkGen: String,
    val pci: Int?,
    val cellId: Long?,
    val arfcn: Int?,
    val bandLabel: String,
    val rsrpDbm: Int?,
    val rsrqDb: Int?,
    val sinrDb: Int?,
    val cqi: Int?,
    val timingAdvance: Int?,
    val isServing: Boolean,
)

data class BluetoothSourceDetails(
    val deviceName: String,
    val address: String,
    val txPowerDbm: Int?,
    val isConnectable: Boolean,
    val advertisingLabel: String,
    val isBonded: Boolean,
)

data class SignalSource(
    val id: String,
    val displayName: String,
    val radioType: RadioType,
    val rssiDbm: Int,
    val peakRssiDbm: Int,
    val avgRssiDbm: Int,
    val qualityScore: Int,
    val quality: SignalQuality,
    val normalizedRadius: Float,
    val estimatedDistanceMeters: Float?,
    val azimuthDegrees: Float,
    val bearingConfidence: BearingConfidence,
    val sweepCoveragePercent: Int,
    val isPrimary: Boolean,
    val lastUpdatedMs: Long,
    val wifiDetails: WifiSourceDetails? = null,
    val cellDetails: CellularSourceDetails? = null,
    val bluetoothDetails: BluetoothSourceDetails? = null,
)

data class SignalSample(
    val timestampMs: Long,
    val wifiRssiDbm: Int?,
    val cellRssiDbm: Int?,
    val bluetoothRssiDbm: Int? = null,
)

data class OptimizationRecommendation(
    val id: String,
    val title: String,
    val detail: String,
    val priority: RecommendationPriority,
    val radioType: RadioType?,
)

data class ChannelScore(
    val channel: Int,
    val overlappingApCount: Int,
    val congestionScore: Int, // 0 = clean, 100 = heavily congested
    val peakRssiDbm: Int?,
)

data class ChannelCongestionInfo(
    val band: WifiBand,
    val channelScores: List<ChannelScore>,
    val recommendedChannel: Int,
    val summary: String,
)

data class SpotCheckpoint(
    val id: String,
    val label: String,
    val timestampMs: Long,
    val wifiSsid: String?,
    val wifiDbm: Int?,
    val cellLabel: String?,
    val cellDbm: Int?,
    val bluetoothLabel: String? = null,
    val bluetoothDbm: Int? = null,
    val combinedScore: Int,
    val bestChannelHint: String?,
)

data class PermissionStatus(
    val fineLocationGranted: Boolean,
    val phoneStateGranted: Boolean,
    val bluetoothGranted: Boolean = false,
) {
    val allGranted: Boolean
        get() = fineLocationGranted && phoneStateGranted && bluetoothGranted
}
