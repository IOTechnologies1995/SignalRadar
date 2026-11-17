package com.example

import com.example.model.BearingConfidence
import com.example.model.BluetoothSourceDetails
import com.example.model.RadioType
import com.example.model.SignalQuality
import com.example.model.SignalSource
import com.example.model.WifiBand
import com.example.model.WifiSourceDetails
import com.example.rf.BearingSolver
import com.example.rf.SignalOptimizationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SignalOptimizationTest {

    @Test
    fun `bearing solver converges toward peak RSSI azimuth during sweep`() {
        val solver = BearingSolver()
        val trueBearing = 125f

        for (deg in 0 until 360 step 15) {
            val delta = abs(BearingSolver.signedAngleDelta(deg.toFloat(), trueBearing))
            // Stronger signal when facing 125 deg, weaker behind
            val simulatedRssi = (-48 - (delta / 180f) * 18f).toInt()
            solver.observe(
                sourceId = "wifi:aa:bb:cc:dd:ee:ff",
                rssiDbm = simulatedRssi,
                deviceAzimuthDeg = deg.toFloat(),
                hasCompass = true,
            )
        }

        val finalEstimate = solver.observe(
            sourceId = "wifi:aa:bb:cc:dd:ee:ff",
            rssiDbm = -48,
            deviceAzimuthDeg = trueBearing,
            hasCompass = true,
        )

        val error = abs(BearingSolver.signedAngleDelta(finalEstimate.azimuthDegrees, trueBearing))
        assertEquals(BearingConfidence.LOCKED, finalEstimate.confidence)
        assertTrue("Expected bearing error <= 20 deg, got $error", error <= 20f)
    }

    @Test
    fun `channel analyzer recommends cleanest non-overlapping 2_4 GHz channel`() {
        val congestedSources = listOf(
            makeWifi("ap1", -48, 2412, 1, false),
            makeWifi("ap2", -52, 2417, 2, false),
            makeWifi("ap3", -50, 2437, 6, false),
            makeWifi("ap4", -55, 2442, 7, false),
        )
        val result = SignalOptimizationEngine.analyzeChannelCongestion(
            wifiSources = congestedSources,
            band = WifiBand.BAND_2_4_GHZ,
        )
        assertEquals(11, result.recommendedChannel)
    }

    @Test
    fun `wifi frequency maps accurately to channel and band`() {
        assertEquals(1, SignalOptimizationEngine.wifiFrequencyToChannel(2412))
        assertEquals(11, SignalOptimizationEngine.wifiFrequencyToChannel(2462))
        assertEquals(36, SignalOptimizationEngine.wifiFrequencyToChannel(5180))
        assertEquals(149, SignalOptimizationEngine.wifiFrequencyToChannel(5745))
        assertEquals(WifiBand.BAND_5_GHZ, SignalOptimizationEngine.wifiFrequencyToBand(5180))
    }

    @Test
    fun `bluetooth distance and quality scoring reflect signal strength`() {
        val nearDistance = BearingSolver.estimateBluetoothDistanceMeters(rssiDbm = -59, txPowerAt1mDbm = -59)
        val farDistance = BearingSolver.estimateBluetoothDistanceMeters(rssiDbm = -88, txPowerAt1mDbm = -59)

        assertEquals(1.0f, nearDistance, 0.05f)
        assertTrue("Expected far BLE estimate > 10m, got $farDistance", farDistance > 10f)
        assertEquals(SignalQuality.EXCELLENT, BearingSolver.rssiToQuality(RadioType.BLUETOOTH, -55))
        assertEquals(SignalQuality.POOR, BearingSolver.rssiToQuality(RadioType.BLUETOOTH, -92))
        assertTrue(BearingSolver.rssiToQualityScore(RadioType.BLUETOOTH, -40) == 100)
        assertTrue(BearingSolver.rssiToQualityScore(RadioType.BLUETOOTH, -100) == 0)
    }

    @Test
    fun `optimization engine warns on 2_4 GHz BLE and Wi-Fi coexistence congestion`() {
        val connectedWifi24 = makeWifi("home_ap", -58, 2437, 6, true)
        val bleSources = listOf(
            makeBluetooth("bt1", -52),
            makeBluetooth("bt2", -60),
            makeBluetooth("bt3", -64),
            makeBluetooth("bt4", -68),
        )
        val allSources = listOf(connectedWifi24) + bleSources
        val congestion24 = SignalOptimizationEngine.analyzeChannelCongestion(listOf(connectedWifi24), WifiBand.BAND_2_4_GHZ)
        val congestion5 = SignalOptimizationEngine.analyzeChannelCongestion(emptyList(), WifiBand.BAND_5_GHZ)

        val advice = SignalOptimizationEngine.generateRecommendations(
            sources = allSources,
            lockedSource = null,
            deviceAzimuthDeg = 0f,
            congestion24 = congestion24,
            congestion5 = congestion5,
        )

        assertTrue(
            "Expected bt_wifi_coexistence recommendation, got ${advice.map { it.id }}",
            advice.any { it.id == "bt_wifi_coexistence" },
        )
    }

    private fun makeWifi(
        id: String,
        rssi: Int,
        freq: Int,
        channel: Int,
        connected: Boolean,
    ): SignalSource = SignalSource(
        id = id,
        displayName = id,
        radioType = RadioType.WIFI,
        rssiDbm = rssi,
        peakRssiDbm = rssi,
        avgRssiDbm = rssi,
        qualityScore = 70,
        quality = SignalQuality.GOOD,
        normalizedRadius = 0.4f,
        estimatedDistanceMeters = 5f,
        azimuthDegrees = 0f,
        bearingConfidence = BearingConfidence.INITIAL,
        sweepCoveragePercent = 0,
        isPrimary = connected,
        lastUpdatedMs = 0L,
        wifiDetails = WifiSourceDetails(
            ssid = id,
            bssid = id,
            frequencyMhz = freq,
            channel = channel,
            band = WifiBand.BAND_2_4_GHZ,
            channelWidthMhz = 20,
            standardLabel = "Wi-Fi 6",
            linkSpeedMbps = null,
            security = "WPA2",
            isConnected = connected,
        ),
    )

    private fun makeBluetooth(
        id: String,
        rssi: Int,
    ): SignalSource = SignalSource(
        id = id,
        displayName = "BLE-$id",
        radioType = RadioType.BLUETOOTH,
        rssiDbm = rssi,
        peakRssiDbm = rssi,
        avgRssiDbm = rssi,
        qualityScore = BearingSolver.rssiToQualityScore(RadioType.BLUETOOTH, rssi),
        quality = BearingSolver.rssiToQuality(RadioType.BLUETOOTH, rssi),
        normalizedRadius = BearingSolver.rssiToNormalizedRadius(RadioType.BLUETOOTH, rssi),
        estimatedDistanceMeters = BearingSolver.estimateBluetoothDistanceMeters(rssi, -59),
        azimuthDegrees = 90f,
        bearingConfidence = BearingConfidence.CALIBRATING,
        sweepCoveragePercent = 40,
        isPrimary = false,
        lastUpdatedMs = 0L,
        bluetoothDetails = BluetoothSourceDetails(
            deviceName = "BLE-$id",
            address = "AA:BB:CC:DD:EE:${id.takeLast(2)}",
            txPowerDbm = -59,
            isConnectable = true,
            advertisingLabel = "BLE Connectable",
            isBonded = false,
        ),
    )
}
